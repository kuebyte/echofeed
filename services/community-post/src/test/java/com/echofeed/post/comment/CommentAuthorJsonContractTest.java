package com.echofeed.post.comment;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.json.JsonUtils;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.dto.CreateCommentReqDTO;
import com.echofeed.post.comment.dto.PinCommentReqDTO;
import com.echofeed.post.comment.entity.CommentEntity;
import com.echofeed.post.comment.interceptor.CommentStrictJsonMessageConverter;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.echofeed.post.comment.util.CommentAuthorPresenter;
import com.echofeed.post.comment.vo.CommentAuthorVO;
import com.echofeed.post.comment.vo.CommentViewVO;
import com.echofeed.post.comment.vo.DiscoverCommentLocateVO;
import com.echofeed.post.comment.vo.FeaturedAuthorVO;
import com.echofeed.post.config.CommunityPostProperties;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 评论作者 JSON 金标准契约（无禁用字段、64-bit ID 字符串化、匿名严格 3 字段白名单、
 * discover/featured 差异化契约）及严格请求反序列化（含 {@code JsonNullable} 三态）测试。
 */
class CommentAuthorJsonContractTest {

    private static final long BIG_ID = 9_007_199_254_740_993L;

    @Test
    void shouldSerializeRealNameAuthorWithSpaceFieldsAndStringIdsAndNoForbiddenFields() throws Exception {
        CommentEntity row = new CommentEntity();
        row.setAuthorId(BIG_ID);
        row.setAuthorName("测试作者");
        row.setAuthorSpaceId(BIG_ID + 1L);
        row.setAuthorSpaceName("后端架构圈");
        row.setAnonymous(false);

        CommentAuthorVO author = CommentAuthorPresenter.presentDiscoverCommentAuthor(row, BIG_ID);
        String json = JsonUtils.toJson(author);
        JsonNode node = JsonUtils.defaultMapper().readTree(json);

        assertTrue(node.get("userId").isTextual());
        assertEquals(Long.toString(BIG_ID), node.get("userId").asText());
        assertTrue(node.get("spaceId").isTextual());
        assertEquals(Long.toString(BIG_ID + 1L), node.get("spaceId").asText());
        assertEquals("后端架构圈", node.get("spaceName").asText());
        assertEquals("作者", node.get("avatarText").asText());
        assertTrue(node.get("isSelf").asBoolean());

        // 严格白名单字段校验：仅允许标准 7 个实名字段，杜绝任何废弃扩展字段
        Set<String> fieldNames = new HashSet<>();
        node.fieldNames().forEachRemaining(fieldNames::add);
        assertEquals(
                Set.of("isSelf", "userId", "displayName", "avatarText", "spaceId", "spaceName", "avatarUrl"),
                fieldNames
        );
    }

    @Test
    void shouldSerializeAnonymousDiscoverAuthorWithStrictWhitelistAndFailFastOnMissingNo() throws Exception {
        CommentEntity row = new CommentEntity();
        row.setAuthorId(BIG_ID);
        row.setAuthorName("真实姓名不可泄露");
        row.setAuthorSpaceId(BIG_ID + 2L);
        row.setAuthorSpaceName("真实圈子不可泄露");
        row.setAnonymous(true);
        row.setAnonymousNo(7L);

        CommentAuthorVO author = CommentAuthorPresenter.presentDiscoverCommentAuthor(row, BIG_ID);
        String json = JsonUtils.toJson(author);
        JsonNode node = JsonUtils.defaultMapper().readTree(json);

        assertEquals(3, node.size());
        assertEquals("匿名用户7", node.get("displayName").asText());
        assertEquals(CommentConstants.ANONYMOUS_AVATAR, node.get("avatar").asText());
        assertTrue(node.get("isSelf").asBoolean());
        assertFalse(node.has("userId"));
        assertFalse(node.has("spaceId"));
        assertFalse(node.has("spaceName"));
        assertFalse(node.has("avatarText"));
        assertFalse(node.has("avatarUrl"));

        // 缺失匿名编号时必须立即拒绝构造，禁止回退实名
        row.setAnonymousNo(null);
        BusinessException missingNoEx = assertThrows(BusinessException.class,
                () -> CommentAuthorPresenter.presentDiscoverCommentAuthor(row, BIG_ID));
        assertEquals(CommentConstants.REASON_INTERNAL_ERROR, missingNoEx.getReason());
    }

    @Test
    void shouldSerializeFeaturedAuthorWithoutIsSelfField() throws Exception {
        // 1. 精选频道实名作者：省略 isSelf，保留 userId/displayName/avatarUrl
        CommentEntity realRow = new CommentEntity();
        realRow.setAuthorId(BIG_ID);
        realRow.setAuthorName("精选作者");
        realRow.setAuthorAvatarUrl("https://cdn.example.com/u.png");
        realRow.setAnonymous(false);
        realRow.setStatus(CommentConstants.STATUS_PUBLISHED);

        FeaturedAuthorVO realFeatured = CommentAuthorPresenter.presentFeaturedCommentAuthor(realRow, BIG_ID);
        JsonNode realNode = JsonUtils.defaultMapper().readTree(JsonUtils.toJson(realFeatured));
        assertFalse(realNode.has("isSelf"));
        assertEquals(Long.toString(BIG_ID), realNode.get("userId").asText());
        assertEquals("精选作者", realNode.get("displayName").asText());
        assertEquals("https://cdn.example.com/u.png", realNode.get("avatarUrl").asText());

        // 2. 精选频道匿名作者：仅 displayName + avatarUrl，无 userId 与 isSelf
        CommentEntity anonRow = new CommentEntity();
        anonRow.setAuthorId(BIG_ID);
        anonRow.setAuthorName("绝不可泄露");
        anonRow.setAnonymous(true);
        anonRow.setAnonymousNickname("清风漫步的星河旅人");
        anonRow.setAnonymousAvatarKey("avatars/anon-1.png");
        anonRow.setStatus(CommentConstants.STATUS_PUBLISHED);

        FeaturedAuthorVO anonFeatured = CommentAuthorPresenter.presentFeaturedCommentAuthor(anonRow, BIG_ID);
        JsonNode anonNode = JsonUtils.defaultMapper().readTree(JsonUtils.toJson(anonFeatured));
        assertFalse(anonNode.has("isSelf"));
        assertFalse(anonNode.has("userId"));
        assertEquals("清风漫步的星河旅人", anonNode.get("displayName").asText());
        assertEquals("avatars/anon-1.png", anonNode.get("avatarUrl").asText());
    }

    @Test
    void shouldStringifyAll64BitIdsInViewLocateAndReplyTo() throws Exception {
        CommentViewVO view = new CommentViewVO();
        view.setId(BIG_ID);
        view.setPostId(BIG_ID + 10L);
        view.setParentId(BIG_ID + 20L);
        view.setRootId(BIG_ID + 30L);
        view.setScene(CommentConstants.SCENE_DISCOVER);
        view.setPinned(true);
        view.setHot(false);
        view.setFeatured(true);
        view.setMine(true);
        view.setAnonymous(false);
        view.setAuthor(CommentAuthorPresenter.presentRealAuthor(BIG_ID + 40L, "张三", BIG_ID + 50L, "技术空间", false));
        view.setReplyTo(CommentAuthorPresenter.presentReplyTo(BIG_ID + 20L, BIG_ID + 60L, "李四", true, 3L, BIG_ID, false));

        JsonNode viewNode = JsonUtils.defaultMapper().readTree(JsonUtils.toJson(view));
        assertEquals(Long.toString(BIG_ID), viewNode.get("id").asText());
        assertEquals(Long.toString(BIG_ID + 10L), viewNode.get("postId").asText());
        assertEquals(Long.toString(BIG_ID + 20L), viewNode.get("parentId").asText());
        assertEquals(Long.toString(BIG_ID + 30L), viewNode.get("rootId").asText());
        assertTrue(viewNode.get("isPinned").asBoolean());
        assertFalse(viewNode.get("isHot").asBoolean());
        assertTrue(viewNode.get("isFeatured").asBoolean());
        assertTrue(viewNode.get("isMine").asBoolean());
        assertFalse(viewNode.get("isAnonymous").asBoolean());

        JsonNode replyToNode = viewNode.get("replyTo");
        assertTrue(replyToNode.get("isAnonymous").asBoolean());
        assertEquals("3", replyToNode.get("anonymousNo").asText());
        assertEquals(Long.toString(BIG_ID + 20L), replyToNode.get("commentId").asText());
        assertFalse(replyToNode.has("userId"));

        // Locate 64-bit pathIds 字符串数组校验
        DiscoverCommentLocateVO locate = new DiscoverCommentLocateVO();
        locate.setScene(CommentConstants.SCENE_DISCOVER);
        locate.setTargetStatus(CommentConstants.TARGET_AVAILABLE);
        locate.setTargetCommentId(BIG_ID);
        locate.setRootCommentId(BIG_ID + 30L);
        locate.setPathIds(List.of(BIG_ID + 30L, BIG_ID));
        JsonNode locateNode = JsonUtils.defaultMapper().readTree(JsonUtils.toJson(locate));
        assertEquals(Long.toString(BIG_ID), locateNode.get("targetCommentId").asText());
        assertEquals(Long.toString(BIG_ID + 30L), locateNode.get("pathIds").get(0).asText());
        assertEquals(Long.toString(BIG_ID), locateNode.get("pathIds").get(1).asText());
    }

    @Test
    void shouldRejectDuplicateAndTrailingJsonAndSupportJsonNullableThreeStates() throws Exception {
        CommentSettingsManager settings = new CommentSettingsManager(new CommunityPostProperties(), null);
        CommentStrictJsonMessageConverter converter = new CommentStrictJsonMessageConverter(
                JsonUtils.defaultMapper(), settings);

        // 1. 兼容 JSON String 形态的 64 位 ID
        CreateCommentReqDTO valid = (CreateCommentReqDTO) converter.read(
                CreateCommentReqDTO.class,
                CreateCommentReqDTO.class,
                jsonInput("{\"postId\":\"" + BIG_ID + "\",\"parentId\":\"0\",\"content\":\"hello\",\"clientRequestId\":\"550e8400-e29b-41d4-a716-446655440000\"}")
        );
        assertEquals(BIG_ID, valid.getPostId());
        assertEquals(0L, valid.parentIdOrZero());

        // 2. 拒绝重复 JSON 键
        assertThrows(HttpMessageNotReadableException.class, () -> converter.read(
                CreateCommentReqDTO.class,
                CreateCommentReqDTO.class,
                jsonInput("{\"postId\":1,\"postId\":2,\"content\":\"hi\",\"clientRequestId\":\"550e8400-e29b-41d4-a716-446655440000\"}")
        ));

        // 3. 拒绝尾随 JSON
        assertThrows(HttpMessageNotReadableException.class, () -> converter.read(
                CreateCommentReqDTO.class,
                CreateCommentReqDTO.class,
                jsonInput("{\"postId\":1,\"content\":\"hi\",\"clientRequestId\":\"550e8400-e29b-41d4-a716-446655440000\"}{}")
        ));

        // 4. 拒绝未知字段
        BusinessException unknownEx = assertThrows(BusinessException.class, () -> converter.read(
                CreateCommentReqDTO.class,
                CreateCommentReqDTO.class,
                jsonInput("{\"postId\":1,\"content\":\"hi\",\"anonymous\":true}")
        ));
        assertEquals(CommentConstants.REASON_INVALID_ARGUMENT, unknownEx.getReason());

        // 5. JsonNullable 三态校验：键缺失 vs 显式 null 取消置顶 vs 数值/字符串置顶 ID
        PinCommentReqDTO missingKey = (PinCommentReqDTO) converter.read(
                PinCommentReqDTO.class,
                PinCommentReqDTO.class,
                jsonInput("{\"postId\":500,\"expectedPinnedId\":null,\"clientRequestId\":\"550e8400-e29b-41d4-a716-446655440000\"}")
        );
        assertFalse(missingKey.isCommentIdKeyPresent());
        assertTrue(missingKey.isExpectedPinnedIdKeyPresent());
        assertNull(missingKey.getExpectedPinnedId().get());

        PinCommentReqDTO explicitUnpin = (PinCommentReqDTO) converter.read(
                PinCommentReqDTO.class,
                PinCommentReqDTO.class,
                jsonInput("{\"postId\":500,\"commentId\":null,\"expectedPinnedId\":\"" + BIG_ID + "\",\"clientRequestId\":\"550e8400-e29b-41d4-a716-446655440000\"}")
        );
        assertTrue(explicitUnpin.isCommentIdKeyPresent());
        assertNull(explicitUnpin.getCommentId().get());
        assertEquals(BIG_ID, explicitUnpin.getExpectedPinnedId().get());
    }

    private static HttpInputMessage jsonInput(String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return new HttpInputMessage() {
            @Override
            public InputStream getBody() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public HttpHeaders getHeaders() {
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);
                return headers;
            }
        };
    }
}
