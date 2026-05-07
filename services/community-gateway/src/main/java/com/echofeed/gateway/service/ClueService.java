package com.echofeed.gateway.service;

import com.echofeed.api.post.dto.clue.ClueSubmitResponse;
import com.echofeed.api.post.dto.clue.SubmitClueRequest;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.storage.StorageProperties;
import com.echofeed.gateway.dto.SubmitClueReqDTO;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.manager.PostDownstreamManager;
import com.echofeed.gateway.vo.ClueSubmitVO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 社区投稿线索提交服务：
 * <ul>
 *     <li>统一支持前端 {@code multipart/form-data} 表单文本字段（含预签名直传 {@code images} / {@code image_urls}）与 {@code application/json} 提交；</li>
 *     <li>彻底移除未使用的 90MB Multipart 二进制文件读入堆内存逻辑，仅放行受信任存储域名下的 {@code community/clue/} 预签名直传 URL；</li>
 *     <li>严格执行描述 Unicode 长度、意向标签上限、联系方式与内容来源校验。</li>
 * </ul>
 */
@Service
public class ClueService {

    private static final int MAX_CLUE_IMAGES = 9;
    private static final String CLUE_IMAGE_OBJECT_KEY_PREFIX = "community/clue/";
    private static final int MAX_CLUE_DESCRIPTION_LEN = 20000;
    private static final int MAX_CLUE_INTENT_TAGS = 6;

    private final PostDownstreamManager postManager;
    private final ObjectMapper objectMapper;
    private final Set<String> trustedOrigins;
    private final String bucket;

    @Autowired
    public ClueService(
            PostDownstreamManager postManager,
            ObjectMapper objectMapper,
            ObjectProvider<StorageProperties> storagePropertiesProvider
    ) {
        this(postManager, objectMapper, storagePropertiesProvider != null ? storagePropertiesProvider.getIfAvailable() : null);
    }

    public ClueService(
            PostDownstreamManager postManager,
            ObjectMapper objectMapper,
            StorageProperties storageProperties
    ) {
        this.postManager = postManager;
        this.objectMapper = objectMapper;
        this.trustedOrigins = new HashSet<>();
        String resolvedBucket = "";
        if (storageProperties != null) {
            resolvedBucket = trimSlashes(storageProperties.getBucket());
            addOrigin(storageProperties.getPublicBaseUrl());
            addOrigin(storageProperties.getPublicEndpoint());
            addOrigin(storageProperties.resolveInternalEndpoint());
            String internal = storageProperties.resolveInternalEndpoint();
            if (!resolvedBucket.isEmpty() && !internal.isEmpty()) {
                try {
                    URI uri = URI.create(internal);
                    if (uri.getHost() != null
                            && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                        String hostPort = uri.getPort() > 0 ? uri.getHost() + ":" + uri.getPort() : uri.getHost();
                        trustedOrigins.add((uri.getScheme() + "://" + resolvedBucket + "." + hostPort).toLowerCase(Locale.ROOT));
                    }
                } catch (Exception ignored) {
                    // 忽略非法 endpoint 配置
                }
            }
        }
        this.bucket = resolvedBucket;
    }

    /**
     * 处理 JSON 入口提交的投稿线索。
     */
    public ClueSubmitVO submitJson(SubmitClueReqDTO dto, UserContext user) {
        long uid = requireAuthenticatedUserId(user);
        if (dto == null) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：请求体格式非法", "invalid_params");
        }
        boolean anonymousEnabled = Boolean.TRUE.equals(dto.getAnonymousEnabled());
        String description = dto.getDescription() != null ? dto.getDescription() : "";
        List<Long> intentTags = dto.getIntentTags() != null ? dto.getIntentTags() : List.of();
        String contactValue = dto.getContactValue() != null ? dto.getContactValue() : "";
        int contactType = validateContact(contactValue, dto.getContactType());
        int contentSource = validateContentSource(dto.getContentSource());
        List<String> imageUrls = validateAndNormalizeImageUrlList(dto.getImageUrls());

        return doSubmit(uid, anonymousEnabled, intentTags, description, contactType, contactValue, contentSource, imageUrls);
    }

    /**
     * 处理 multipart/form-data 或表单入口提交的投稿线索（仅处理文本与预签名图片 URL 字段，严禁读入原始图片字节）。
     */
    public ClueSubmitVO submitForm(
            List<String> anonymousEnabledValues,
            List<String> descriptionValues,
            List<String> intentTagValues,
            String contactTypeRaw,
            String contactValueRaw,
            String contentSourceRaw,
            List<String> imageUrlValues,
            UserContext user
    ) {
        long uid = requireAuthenticatedUserId(user);

        // 1. 严格校验 anonymousEnabled（仅接受单值 true/false）
        boolean anonymousEnabled = false;
        if (anonymousEnabledValues != null && !anonymousEnabledValues.isEmpty()) {
            if (anonymousEnabledValues.size() != 1
                    || (!"true".equals(anonymousEnabledValues.get(0)) && !"false".equals(anonymousEnabledValues.get(0)))) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：anonymousEnabled 仅支持 true/false", "invalid_params");
            }
            anonymousEnabled = "true".equals(anonymousEnabledValues.get(0));
        }

        // 2. 解析 description
        String description = (descriptionValues != null && !descriptionValues.isEmpty())
                ? String.join("", descriptionValues) : "";

        // 3. 解析 intent_tags（跳过非数字项，最多 6 项）
        List<Long> intentTags = new ArrayList<>();
        if (intentTagValues != null) {
            for (String raw : intentTagValues) {
                if (raw == null) {
                    continue;
                }
                try {
                    intentTags.add(Long.parseLong(raw.trim()));
                } catch (NumberFormatException ignored) {
                    // 忽略非数字标签项
                }
            }
        }

        // 4. 校验联系方式
        String contactValue = contactValueRaw != null ? contactValueRaw : "";
        Integer parsedContactType = null;
        if (!contactValue.isEmpty()) {
            if (contactTypeRaw == null || contactTypeRaw.isBlank()) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：contact_type 必填", "invalid_params");
            }
            try {
                parsedContactType = Integer.parseInt(contactTypeRaw.trim());
            } catch (NumberFormatException ex) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：联系方式类型仅支持电话/微信", "invalid_params");
            }
        }
        int contactType = validateContact(contactValue, parsedContactType);

        // 5. 校验 content_source（必填且限 1 或 2）
        if (contentSourceRaw == null || contentSourceRaw.isBlank()) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：content_source 必填", "invalid_params");
        }
        int parsedContentSource;
        try {
            parsedContentSource = Integer.parseInt(contentSourceRaw.trim());
        } catch (NumberFormatException ex) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：内容来源仅支持 1 或 2", "invalid_params");
        }
        int contentSource = validateContentSource(parsedContentSource);

        // 6. 解析并校验直传图片 URL 列表（兼容单值、重复字段与 JSON 数组字符串）
        List<String> parsedUrls = parseRawClueImageUrls(imageUrlValues);
        List<String> imageUrls = validateAndNormalizeImageUrlList(parsedUrls);

        return doSubmit(uid, anonymousEnabled, intentTags, description, contactType, contactValue, contentSource, imageUrls);
    }

    /**
     * 校验单个线索图片直传 URL 是否指向受信任的对象存储域名与 {@code community/clue/} 目录前缀。
     */
    public boolean isValidClueImageUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            URI parsed = URI.create(raw.trim());
            String scheme = parsed.getScheme();
            String host = parsed.getHost();
            if (scheme == null || host == null || host.isBlank()
                    || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                return false;
            }
            String authority = parsed.getPort() > 0 ? host + ":" + parsed.getPort() : host;
            String origin = (scheme + "://" + authority).toLowerCase(Locale.ROOT);
            if (!trustedOrigins.contains(origin)) {
                return false;
            }
            String cleanPath = parsed.getPath() != null ? parsed.getPath() : "";
            while (cleanPath.startsWith("/")) {
                cleanPath = cleanPath.substring(1);
            }
            if (cleanPath.startsWith(CLUE_IMAGE_OBJECT_KEY_PREFIX)) {
                return true;
            }
            return !bucket.isEmpty() && cleanPath.startsWith(bucket + "/" + CLUE_IMAGE_OBJECT_KEY_PREFIX);
        } catch (Exception ex) {
            return false;
        }
    }

    private ClueSubmitVO doSubmit(
            long uid,
            boolean anonymousEnabled,
            List<Long> intentTags,
            String description,
            int contactType,
            String contactValue,
            int contentSource,
            List<String> imageUrls
    ) {
        if (description.isEmpty()) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：description 必填", "invalid_params");
        }
        if (description.codePointCount(0, description.length()) > MAX_CLUE_DESCRIPTION_LEN) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：描述长度超限", "description_too_long");
        }
        if (intentTags.size() > MAX_CLUE_INTENT_TAGS) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：意向标签最多 6 项", "invalid_params");
        }

        SubmitClueRequest request = SubmitClueRequest.builder()
                .anonymousEnabled(anonymousEnabled)
                .intentTags(intentTags)
                .description(description)
                .images(imageUrls)
                .contactType(contactType)
                .contactValue(contactValue)
                .contentSource(contentSource)
                .userId(uid)
                .build();

        ClueSubmitResponse result = postManager.submitClue(request);
        String clueIdText = result.getClueId() != null
                ? Long.toString(result.getClueId())
                : (result.getId() != null ? Long.toString(result.getId()) : "");
        return new ClueSubmitVO(clueIdText, result.getSubmittedAt(), Boolean.TRUE.equals(result.getAnonymousEnabled()));
    }

    private List<String> parseRawClueImageUrls(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> urls = new ArrayList<>();
        for (String raw : values) {
            String value = raw != null ? raw.trim() : "";
            if (value.isEmpty()) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：图片 URL 非法", "invalid_image_url");
            }
            if (value.startsWith("[")) {
                try {
                    List<String> arr = objectMapper.readValue(value, new TypeReference<List<String>>() {
                    });
                    if (arr == null) {
                        throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                                "参数错误：图片 URL 非法", "invalid_image_url");
                    }
                    for (String item : arr) {
                        String u = item != null ? item.trim() : "";
                        if (u.isEmpty()) {
                            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                                    "参数错误：图片 URL 非法", "invalid_image_url");
                        }
                        urls.add(u);
                    }
                } catch (BusinessException ex) {
                    throw ex;
                } catch (Exception ex) {
                    throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                            "参数错误：图片 URL 非法", "invalid_image_url");
                }
            } else {
                urls.add(value);
            }
        }
        return urls;
    }

    private List<String> validateAndNormalizeImageUrlList(List<String> rawUrls) {
        if (rawUrls == null || rawUrls.isEmpty()) {
            return List.of();
        }
        if (rawUrls.size() > MAX_CLUE_IMAGES) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：图片最多 " + MAX_CLUE_IMAGES + " 张", "image_count_exceeded");
        }
        List<String> normalized = new ArrayList<>(rawUrls.size());
        for (String imageUrl : rawUrls) {
            if (!isValidClueImageUrl(imageUrl)) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：图片 URL 非法", "invalid_image_url");
            }
            normalized.add(imageUrl.trim());
        }
        return normalized;
    }

    private static int validateContact(String contactValue, Integer contactType) {
        if (contactValue == null || contactValue.isEmpty()) {
            return 0;
        }
        if (contactType == null) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：contact_type 必填", "invalid_params");
        }
        if (contactType != 1 && contactType != 2) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：联系方式类型仅支持电话/微信", "invalid_params");
        }
        return contactType;
    }

    private static int validateContentSource(Integer contentSource) {
        if (contentSource == null) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS, "参数错误：content_source 必填", "invalid_params");
        }
        if (contentSource != 1 && contentSource != 2) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：内容来源仅支持 1 或 2", "invalid_params");
        }
        return contentSource;
    }

    private static long requireAuthenticatedUserId(UserContext user) {
        if (user == null || !user.isAuthenticated() || user.getUserId() == null || user.getUserId() <= 0L) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
        return user.getUserId();
    }

    private void addOrigin(String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        String trimmed = raw.trim();
        try {
            URI uri = URI.create(trimmed.contains("://") ? trimmed : "https://" + trimmed);
            if (uri.getHost() != null && !uri.getHost().isBlank()) {
                String scheme = uri.getScheme() != null ? uri.getScheme() : "https";
                String authority = uri.getPort() > 0 ? uri.getHost() + ":" + uri.getPort() : uri.getHost();
                trustedOrigins.add((scheme + "://" + authority).toLowerCase(Locale.ROOT));
            }
        } catch (Exception ignored) {
            // 忽略非法配置项
        }
    }

    private static String trimSlashes(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        while (s.startsWith("/")) {
            s = s.substring(1);
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}
