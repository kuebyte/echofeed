package com.echofeed.post.comment;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.util.CommentCursorPayload;
import com.echofeed.post.comment.util.CommentCursorSigner;
import com.echofeed.post.comment.util.CommentRanking;
import com.echofeed.post.comment.util.CommentScope;
import com.echofeed.post.comment.util.CommentSortKey;
import com.echofeed.post.config.CommunityPostProperties;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HMAC 游标与排序快照签发、验签、密钥轮换、过期及篡改拦截单元测试。
 */
class CommentCursorTest {

    private static final String KEY_V1 = "test-comment-cursor-secret-key-v1-32bytes";
    private static final String KEY_V2 = "test-comment-cursor-secret-key-v2-32bytes";

    @Test
    void shouldEncodeAndDecodeRankingAndCursorRoundTrip() {
        CommentCursorSigner signer = CommentCursorSigner.create("v1", Map.of("v1", KEY_V1));
        Instant now = Instant.ofEpochSecond(1_700_000_100L);
        CommentScope scope = new CommentScope(1001L, 2002L, CommentConstants.SCENE_DISCOVER, 3003L, "public");
        CommentRanking ranking = new CommentRanking(
                1001L, 2002L, CommentConstants.SCENE_DISCOVER, 3003L, "public",
                500L, 400L, 400L, 410L, 410L,
                now.getEpochSecond() - 10, now.getEpochSecond() + 900
        );

        String rankingToken = signer.encodeRanking(ranking);
        assertFalse(rankingToken.contains("="));
        assertEquals(ranking, signer.decodeRanking(rankingToken, scope, now));

        CommentCursorPayload cursor = new CommentCursorPayload(
                ranking, "roots", 0L, "after", CommentConstants.CURSOR_ORDER_V1,
                new CommentSortKey(2, 12L, 1_700_000_050L, 488L)
        );
        String cursorToken = signer.encodeCursor(cursor);
        CommentCursorPayload decoded = signer.decodeCursor(cursorToken, scope, "roots", 0L, now);
        assertEquals(cursor, decoded);
    }

    @Test
    void shouldSupportKeyRotationReadOldWriteNew() {
        CommentCursorSigner oldSigner = CommentCursorSigner.create("v1", Map.of("v1", KEY_V1));
        Map<String, String> rotatedKeys = new LinkedHashMap<>();
        rotatedKeys.put("v1", KEY_V1);
        rotatedKeys.put("v2", KEY_V2);
        CommentCursorSigner newSigner = CommentCursorSigner.create("v2", rotatedKeys);

        Instant now = Instant.ofEpochSecond(1_700_000_100L);
        CommentScope scope = new CommentScope(10L, 20L, CommentConstants.SCENE_DISCOVER, 30L, "public");
        CommentRanking ranking = new CommentRanking(
                10L, 20L, CommentConstants.SCENE_DISCOVER, 30L, "public",
                99L, 0L, 0L, 0L, 0L,
                now.getEpochSecond() - 5, now.getEpochSecond() + 600
        );

        String oldToken = oldSigner.encodeRanking(ranking);
        assertEquals(ranking, newSigner.decodeRanking(oldToken, scope, now));
    }

    @Test
    void shouldRejectExpiredAndTamperedAndCrossScopeCursors() {
        CommentCursorSigner signer = CommentCursorSigner.create("v1", Map.of("v1", KEY_V1));
        Instant issued = Instant.ofEpochSecond(1_700_000_000L);
        CommentScope scope = new CommentScope(10L, 20L, CommentConstants.SCENE_DISCOVER, 30L, "public");
        CommentRanking ranking = new CommentRanking(
                10L, 20L, CommentConstants.SCENE_DISCOVER, 30L, "public",
                100L, 0L, 0L, 0L, 0L,
                issued.getEpochSecond(), issued.getEpochSecond() + 60
        );
        CommentCursorPayload cursor = new CommentCursorPayload(
                ranking, "replies", 55L, "after", CommentConstants.CURSOR_ORDER_V1,
                new CommentSortKey(2, 3L, issued.getEpochSecond(), 77L)
        );
        String token = signer.encodeCursor(cursor);

        // 1. 过期游标拦截
        BusinessException expired = assertThrows(BusinessException.class, () ->
                signer.decodeCursor(token, scope, "replies", 55L, issued.plusSeconds(61)));
        assertEquals(CommentConstants.REASON_CURSOR_EXPIRED, expired.getReason());

        // 2. 篡改载荷拦截
        String[] parts = token.split("\\.");
        byte[] tamperedPayload = ("{\"version\":1,\"keyId\":\"v1\"}").getBytes(StandardCharsets.UTF_8);
        String tamperedToken = Base64.getUrlEncoder().withoutPadding().encodeToString(tamperedPayload) + "." + parts[1];
        BusinessException tampered = assertThrows(BusinessException.class, () ->
                signer.decodeCursor(tamperedToken, scope, "replies", 55L, issued.plusSeconds(10)));
        assertEquals(CommentConstants.REASON_INVALID_CURSOR, tampered.getReason());

        // 3. 篡改签名拦截
        String badSig = parts[0] + "." + parts[1].substring(0, parts[1].length() - 2) + "AA";
        BusinessException badSigEx = assertThrows(BusinessException.class, () ->
                signer.decodeCursor(badSig, scope, "replies", 55L, issued.plusSeconds(10)));
        assertEquals(CommentConstants.REASON_INVALID_CURSOR, badSigEx.getReason());

        // 4. 跨作用域（不同用户 / 不同端点 / 不同 rootId）拦截
        CommentScope otherActorScope = new CommentScope(999L, 20L, CommentConstants.SCENE_DISCOVER, 30L, "public");
        assertEquals(CommentConstants.REASON_INVALID_CURSOR, assertThrows(BusinessException.class, () ->
                signer.decodeCursor(token, otherActorScope, "replies", 55L, issued.plusSeconds(10))).getReason());

        assertEquals(CommentConstants.REASON_INVALID_CURSOR, assertThrows(BusinessException.class, () ->
                signer.decodeCursor(token, scope, "roots", 55L, issued.plusSeconds(10))).getReason());

        assertEquals(CommentConstants.REASON_INVALID_CURSOR, assertThrows(BusinessException.class, () ->
                signer.decodeCursor(token, scope, "replies", 56L, issued.plusSeconds(10))).getReason());
    }

    @Test
    void shouldFailSafelyWhenSignerKeyTooShort() {
        CommunityPostProperties props = new CommunityPostProperties();
        props.getComments().setCursorKeys(Map.of("v1", "short-key"));
        CommentCursorSigner unconfigured = new CommentCursorSigner(props);
        assertFalse(unconfigured.isConfigured());

        CommentRanking ranking = new CommentRanking(
                1L, 1L, CommentConstants.SCENE_DISCOVER, 1L, "public", 0L, 0L, 0L, 0L, 0L, 100L, 200L);
        BusinessException ex = assertThrows(BusinessException.class, () -> unconfigured.encodeRanking(ranking));
        assertEquals(CommentConstants.REASON_CONFIGURATION_UNAVAILABLE, ex.getReason());
        assertTrue(CommentErrorCode.CONFIGURATION_UNAVAILABLE.resolveFor(CommentOperationType.LIST, null)
                .httpStatus().is5xxServerError());
    }
}
