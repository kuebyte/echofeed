package com.echofeed.post.comment.util;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.config.CommunityPostProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 评论游标与排序快照 HMAC-SHA256 签发与验签器（支持多 keyId 轮换读旧写新）。
 * <p>
 * <b>【外部协议契约严格冻结】</b>
 * 编码格式固定为 {@code base64RawUrl(json).base64RawUrl(hmacSha256)}，
 * 外层签名信封字段 {@code version / keyId / kind / ranking / cursor} 严禁改名，确保线上在途游标平滑兼容。
 */
@Slf4j
@Component
public class CommentCursorSigner {

    private static final int MIN_KEY_BYTES = 32;
    private static final String HMAC_ALG = "HmacSHA256";
    private static final Base64.Encoder RAW_URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder RAW_URL_DECODER = Base64.getUrlDecoder();

    private final ObjectMapper objectMapper;
    private final String activeKeyId;
    private final Map<String, byte[]> keyMap;
    @Getter
    private final boolean configured;

    /**
     * Spring 启动装配构造函数：若游标密钥配置缺失或不合法，仅关闭签名能力而不阻断服务启动。
     */
    @Autowired
    public CommentCursorSigner(CommunityPostProperties properties, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        CommunityPostProperties.CommentsConfig cfg = properties != null ? properties.getComments() : null;
        String keyId = cfg != null ? cfg.getCursorKeyId() : null;
        Map<String, String> keys = cfg != null ? cfg.getCursorKeys() : null;
        Map<String, byte[]> validated = validateKeys(keyId, keys);
        if (validated == null) {
            log.warn("评论游标签名密钥未就绪或长度不足 32 字节，游标分页功能将返回 configuration_unavailable");
            this.activeKeyId = "";
            this.keyMap = Collections.emptyMap();
            this.configured = false;
        } else {
            this.activeKeyId = keyId.trim();
            this.keyMap = Collections.unmodifiableMap(validated);
            this.configured = true;
        }
    }

    /**
     * 供单元测试构造自定义配置的签名器。
     */
    public CommentCursorSigner(CommunityPostProperties properties) {
        this(properties, new ObjectMapper());
    }

    /**
     * 显式构造签名器（供单元测试与独立校验使用），密钥不合法时直接抛出 {@code invalid_argument}。
     */
    public static CommentCursorSigner create(String keyId, Map<String, String> keys) {
        Map<String, byte[]> validated = validateKeys(keyId, keys);
        if (validated == null) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        return new CommentCursorSigner(keyId.trim(), validated, new ObjectMapper());
    }

    private CommentCursorSigner(String activeKeyId, Map<String, byte[]> keyMap, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.activeKeyId = activeKeyId;
        this.keyMap = Collections.unmodifiableMap(keyMap);
        this.configured = true;
    }

    /**
     * 签发排序上下文令牌（kind = "ranking"）。
     */
    public String encodeRanking(CommentRanking ranking) {
        requireConfigured();
        return encode(new SignedPayload(1, activeKeyId, "ranking", ranking, null));
    }

    /**
     * 校验并解析排序上下文令牌。
     */
    public CommentRanking decodeRanking(String raw, CommentScope expectedScope, Instant now) {
        requireConfigured();
        SignedPayload payload = decode(raw, "ranking", expectedScope, now);
        return payload.ranking();
    }

    /**
     * 签发分页游标令牌（kind = "cursor"）。
     */
    public String encodeCursor(CommentCursorPayload cursor) {
        requireConfigured();
        return encode(new SignedPayload(1, activeKeyId, "cursor", cursor.ranking(), cursor));
    }

    /**
     * 校验并解析分页游标令牌：完整校验版本、HMAC 签名、过期时间、作用域、端点、根评论 ID、方向、排序版本及锚点合法性。
     */
    public CommentCursorPayload decodeCursor(
            String raw,
            CommentScope expectedScope,
            String expectedEndpoint,
            long expectedRootId,
            Instant now
    ) {
        requireConfigured();
        SignedPayload payload = decode(raw, "cursor", expectedScope, now);
        CommentCursorPayload cursor = payload.cursor();
        if (cursor == null
                || cursor.ranking() == null
                || !cursor.ranking().equals(payload.ranking())
                || !expectedEndpoint.equals(cursor.endpoint())
                || cursor.rootId() != expectedRootId
                || (!"before".equals(cursor.direction()) && !"after".equals(cursor.direction()))
                || cursor.anchor() == null
                || cursor.anchor().id() <= 0L
                || cursor.anchor().tier() < 0
                || cursor.anchor().tier() > 2
                || cursor.anchor().likeCount() < 0L) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }
        // 非互动提醒接口必须严格绑定排序版本号，防止旧游标缺少点赞锚点导致漏数或重复
        if (!"reminders".equals(expectedEndpoint) && !CommentConstants.CURSOR_ORDER_V1.equals(cursor.order())) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }
        return cursor;
    }

    private void requireConfigured() {
        if (!configured) {
            throw CommentErrorCode.CONFIGURATION_UNAVAILABLE.toException();
        }
    }

    private String encode(SignedPayload payload) {
        byte[] jsonBytes;
        try {
            jsonBytes = objectMapper.writeValueAsBytes(payload);
        } catch (JsonProcessingException ex) {
            throw CommentErrorCode.INTERNAL_ERROR.toException(ex);
        }
        byte[] sig = hmacSha256(jsonBytes, keyMap.get(activeKeyId));
        return RAW_URL_ENCODER.encodeToString(jsonBytes) + "." + RAW_URL_ENCODER.encodeToString(sig);
    }

    private SignedPayload decode(String raw, String expectedKind, CommentScope expectedScope, Instant now) {
        if (raw == null || raw.isEmpty() || raw.length() > CommentConstants.MAX_CURSOR_LEN) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }
        int dotIdx = raw.indexOf('.');
        if (dotIdx <= 0 || dotIdx != raw.lastIndexOf('.') || dotIdx == raw.length() - 1) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }
        String bodyPart = raw.substring(0, dotIdx);
        String sigPart = raw.substring(dotIdx + 1);
        // 严格要求无填充 RawURL Base64，拒绝 '=' 填充或非法字符
        if (bodyPart.indexOf('=') >= 0 || sigPart.indexOf('=') >= 0) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }

        byte[] jsonBytes;
        byte[] providedSig;
        try {
            jsonBytes = RAW_URL_DECODER.decode(bodyPart);
            providedSig = RAW_URL_DECODER.decode(sigPart);
        } catch (IllegalArgumentException ex) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }

        SignedPayload payload;
        try {
            payload = objectMapper.readValue(jsonBytes, SignedPayload.class);
        } catch (Exception ex) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }

        if (payload == null
                || payload.version() != 1
                || !expectedKind.equals(payload.kind())
                || payload.keyId() == null
                || payload.ranking() == null) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }

        byte[] secret = keyMap.get(payload.keyId());
        if (secret == null) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }

        byte[] expectedSig = hmacSha256(jsonBytes, secret);
        if (!MessageDigest.isEqual(providedSig, expectedSig)) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }

        CommentRanking ranking = payload.ranking();
        long nowSec = (now != null ? now : Instant.now()).getEpochSecond();
        if (!ranking.scope().equals(expectedScope)
                || ranking.issuedAt() > nowSec
                || ranking.expiresAt() <= ranking.issuedAt()) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }
        if (ranking.expiresAt() <= nowSec) {
            throw CommentErrorCode.CURSOR_EXPIRED.toException();
        }
        return payload;
    }

    private static byte[] hmacSha256(byte[] data, byte[] key) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(key, HMAC_ALG));
            return mac.doFinal(data);
        } catch (Exception ex) {
            throw new IllegalStateException("评论游标计算 HMAC-SHA256 失败", ex);
        }
    }

    private static Map<String, byte[]> validateKeys(String keyId, Map<String, String> keys) {
        if (keyId == null || keyId.isBlank() || keys == null || keys.isEmpty()) {
            return null;
        }
        String activeSecret = keys.get(keyId.trim());
        if (activeSecret == null || activeSecret.getBytes(StandardCharsets.UTF_8).length < MIN_KEY_BYTES) {
            return null;
        }
        Map<String, byte[]> copied = new LinkedHashMap<>(keys.size());
        for (Map.Entry<String, String> entry : keys.entrySet()) {
            String k = entry.getKey();
            String v = entry.getValue();
            if (k == null || k.isBlank() || v == null || v.getBytes(StandardCharsets.UTF_8).length < MIN_KEY_BYTES) {
                return null;
            }
            copied.put(k, v.getBytes(StandardCharsets.UTF_8));
        }
        return copied;
    }

    /**
     * 外部冻结的游标签名封装信封（字段名不可变）。
     */
    private record SignedPayload(
            int version,
            String keyId,
            String kind,
            CommentRanking ranking,
            @JsonInclude(JsonInclude.Include.NON_NULL) CommentCursorPayload cursor
    ) {
    }
}
