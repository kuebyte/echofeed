package com.echofeed.api.post;

import com.echofeed.api.post.dto.comment.CommentAuthorDTO;
import com.echofeed.api.post.dto.comment.CommentCreatedDTO;
import com.echofeed.api.post.dto.comment.CommentListResponse;
import com.echofeed.api.post.dto.comment.CommentLocateResultDTO;
import com.echofeed.api.post.dto.comment.CommentReminderPageDTO;
import com.echofeed.api.post.dto.comment.CommentSummaryRequest;
import com.echofeed.api.post.dto.comment.CreateCommentRequest;
import com.echofeed.api.post.dto.comment.LikeCommentRequest;
import com.echofeed.api.post.dto.comment.PinCommentRequest;
import com.echofeed.api.post.dto.common.CommentApiResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.openapitools.jackson.nullable.JsonNullable;
import org.openapitools.jackson.nullable.JsonNullableModule;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 评论与互动提醒 DTO JSON 契约测试：
 * 重点覆盖 {@code JsonNullable<Long>} 三态语义、64-bit Long <-> String 无损转换、
 * 驼峰字段契约及 {@code @JsonAnyGetter/@JsonAnySetter} 扩展字段保留。
 */
class CommentDtoContractTest {

    private static final long LARGE_POST_ID = 9_007_199_254_740_993L;
    private static final long LARGE_COMMENT_ID = 9_007_199_254_740_995L;
    private static final long LARGE_PREV_PIN_ID = 9_007_199_254_740_997L;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JsonNullableModule());

    @Test
    void pinCommentRequestShouldPreserveThreeStateJsonNullableSemanticsWith64BitIds() throws Exception {
        // 1. 键缺失状态：isPresent() == false，且序列化回 JSON 时省略键
        String missingKeysJson = """
                {
                  "postId": "9007199254740993",
                  "clientRequestId": "req-missing"
                }
                """;
        PinCommentRequest missingReq = objectMapper.readValue(missingKeysJson, PinCommentRequest.class);
        assertThat(missingReq.getPostId()).isEqualTo(LARGE_POST_ID);
        assertThat(missingReq.getCommentId().isPresent()).isFalse();
        assertThat(missingReq.getExpectedPinnedId().isPresent()).isFalse();

        JsonNode missingOut = objectMapper.readTree(objectMapper.writeValueAsString(missingReq));
        assertThat(missingOut.has("commentId")).isFalse();
        assertThat(missingOut.has("expectedPinnedId")).isFalse();

        // 2. 显式 null 状态（取消置顶）：isPresent() == true 且 get() == null，序列化显式输出 null
        String explicitNullJson = """
                {
                  "postId": 9007199254740993,
                  "commentId": null,
                  "expectedPinnedId": null,
                  "clientRequestId": "req-unpin"
                }
                """;
        PinCommentRequest nullReq = objectMapper.readValue(explicitNullJson, PinCommentRequest.class);
        assertThat(nullReq.getPostId()).isEqualTo(LARGE_POST_ID);
        assertThat(nullReq.getCommentId().isPresent()).isTrue();
        assertThat(nullReq.getCommentId().get()).isNull();
        assertThat(nullReq.getExpectedPinnedId().isPresent()).isTrue();
        assertThat(nullReq.getExpectedPinnedId().get()).isNull();

        JsonNode nullOut = objectMapper.readTree(objectMapper.writeValueAsString(nullReq));
        assertThat(nullOut.has("commentId")).isTrue();
        assertThat(nullOut.get("commentId").isNull()).isTrue();
        assertThat(nullOut.has("expectedPinnedId")).isTrue();
        assertThat(nullOut.get("expectedPinnedId").isNull()).isTrue();

        // 3. 显式 64-bit ID 状态（兼收 String 与 Number，输出强转 String）
        String explicitIdJson = """
                {
                  "postId": "9007199254740993",
                  "commentId": "9007199254740995",
                  "expectedPinnedId": 9007199254740997,
                  "clientRequestId": "req-pin"
                }
                """;
        PinCommentRequest idReq = objectMapper.readValue(explicitIdJson, PinCommentRequest.class);
        assertThat(idReq.getCommentId().isPresent()).isTrue();
        assertThat(idReq.getCommentId().get()).isEqualTo(LARGE_COMMENT_ID);
        assertThat(idReq.getExpectedPinnedId().isPresent()).isTrue();
        assertThat(idReq.getExpectedPinnedId().get()).isEqualTo(LARGE_PREV_PIN_ID);

        JsonNode idOut = objectMapper.readTree(objectMapper.writeValueAsString(idReq));
        assertThat(idOut.get("postId").isTextual()).isTrue();
        assertThat(idOut.get("commentId").isTextual()).isTrue();
        assertThat(idOut.get("commentId").asText()).isEqualTo(Long.toString(LARGE_COMMENT_ID));
        assertThat(idOut.get("expectedPinnedId").isTextual()).isTrue();
        assertThat(idOut.get("expectedPinnedId").asText()).isEqualTo(Long.toString(LARGE_PREV_PIN_ID));

        // 4. 通过 Builder 显式构造 JsonNullable.of(null) 校验
        PinCommentRequest built = PinCommentRequest.builder()
                .postId(LARGE_POST_ID)
                .commentId(JsonNullable.of(null))
                .expectedPinnedId(JsonNullable.of(LARGE_PREV_PIN_ID))
                .clientRequestId("req-builder")
                .build();
        JsonNode builtNode = objectMapper.readTree(objectMapper.writeValueAsString(built));
        assertThat(builtNode.get("commentId").isNull()).isTrue();
        assertThat(builtNode.get("expectedPinnedId").asText()).isEqualTo(Long.toString(LARGE_PREV_PIN_ID));
    }

    @Test
    void commentRequestAndResponsesShouldPreserveCamelCaseAndExtensionFields() throws Exception {
        CreateCommentRequest createReq = CreateCommentRequest.builder()
                .postId(LARGE_POST_ID)
                .parentId(0L)
                .content("很有启发！")
                .clientRequestId("idem-123")
                .anonymous(true)
                .build();
        createReq.putExtraField("clientVersion", "2.1.0");

        JsonNode reqNode = objectMapper.readTree(objectMapper.writeValueAsString(createReq));
        assertThat(reqNode.get("postId").asText()).isEqualTo(Long.toString(LARGE_POST_ID));
        assertThat(reqNode.get("isAnonymous").asBoolean()).isTrue();
        assertThat(reqNode.get("clientRequestId").asText()).isEqualTo("idem-123");
        assertThat(reqNode.get("clientVersion").asText()).isEqualTo("2.1.0");
        assertThat(reqNode.has("extraFields")).isFalse();

        // 发现流匿名评论响应信封 + 扩展字段无损透传校验
        String discoverListEnvelope = """
                {
                  "code": 0,
                  "message": "ok",
                  "serverTime": 1735689600,
                  "requestId": "req-abc",
                  "data": {
                    "scene": "discover",
                    "rankingContext": "rk-1",
                    "summary": {
                      "publicCommentCount": 12,
                      "publicRootCount": 8,
                      "submitEnabled": true,
                      "futureMetric": 99
                    },
                    "items": [
                      {
                        "id": "9007199254740995",
                        "postId": "9007199254740993",
                        "parentId": "0",
                        "rootId": "9007199254740995",
                        "level": 1,
                        "scene": "discover",
                        "isAnonymous": true,
                        "anonymousNo": "7",
                        "isPinned": false,
                        "isHot": true,
                        "isFeatured": false,
                        "isMine": true,
                        "content": "匿名回复内容",
                        "author": {
                          "displayName": "匿名用户7",
                          "avatar": "anon_avatar",
                          "isSelf": true,
                          "badge": "vip"
                        },
                        "extTag": "exp-a"
                      }
                    ],
                    "hasBefore": false,
                    "hasAfter": true,
                    "afterCursor": "cur-next",
                    "customTopFlag": true
                  }
                }
                """;
        CommentApiResponse<CommentListResponse> listResp = objectMapper.readValue(
                discoverListEnvelope, new TypeReference<>() {
                });
        assertThat(listResp.isSuccess()).isTrue();
        assertThat(listResp.getRequestId()).isEqualTo("req-abc");
        CommentListResponse page = listResp.getData();
        assertThat(page.getHasAfter()).isTrue();
        assertThat(page.getAfterCursor()).isEqualTo("cur-next");
        assertThat(page.getExtraFields()).containsEntry("customTopFlag", true);
        assertThat(page.getSummary().getExtraFields()).containsEntry("futureMetric", 99);

        CommentAuthorDTO author = page.getItems().get(0).getAuthor();
        assertThat(author.getDisplayName()).isEqualTo("匿名用户7");
        assertThat(author.getUserId()).isNull();
        assertThat(author.getExtraFields()).containsEntry("badge", "vip");

        // 重新序列化确保匿名作者不泄漏 userId、且扩展字段扁平保留
        JsonNode reserializedList = objectMapper.readTree(objectMapper.writeValueAsString(page));
        assertThat(reserializedList.get("customTopFlag").asBoolean()).isTrue();
        assertThat(reserializedList.get("items").get(0).get("id").isTextual()).isTrue();
        assertThat(reserializedList.get("items").get(0).get("extTag").asText()).isEqualTo("exp-a");
        assertThat(reserializedList.get("items").get(0).get("author").has("userId")).isFalse();
        assertThat(reserializedList.get("items").get(0).get("author").get("badge").asText()).isEqualTo("vip");

        // 精选流定位与发评契约校验
        CommentLocateResultDTO featuredLocate = objectMapper.readValue("""
                {
                  "targetStatus": "found",
                  "before": [],
                  "target": {"id": "9007199254740995", "postId": "9007199254740993", "content": "精选评论"},
                  "after": []
                }
                """, CommentLocateResultDTO.class);
        assertThat(featuredLocate.getTargetStatus()).isEqualTo("found");
        assertThat(featuredLocate.getTarget().getId()).isEqualTo(LARGE_COMMENT_ID);

        CommentCreatedDTO created = objectMapper.readValue("""
                {
                  "commentId": "9007199254740995",
                  "postId": "9007199254740993",
                  "parentId": "0",
                  "rootId": "9007199254740995",
                  "level": 1,
                  "status": "published",
                  "scene": "featured",
                  "opportunity": {"available": false, "myCommentId": "9007199254740995"}
                }
                """, CommentCreatedDTO.class);
        assertThat(created.getCommentId()).isEqualTo(LARGE_COMMENT_ID);
        assertThat(created.getOpportunity().getMyCommentId()).isEqualTo(LARGE_COMMENT_ID);

        CommentReminderPageDTO reminderPage = objectMapper.readValue("""
                {
                  "unreadCount": 3,
                  "scene": "discover",
                  "hasMore": false,
                  "items": [
                    {
                      "id": "9007199254740997",
                      "postId": "9007199254740993",
                      "targetCommentId": "9007199254740995",
                      "isRead": false,
                      "actor": {"displayName": "匿名用户1", "avatar": "anon_avatar"}
                    }
                  ]
                }
                """, CommentReminderPageDTO.class);
        assertThat(reminderPage.getUnreadCount()).isEqualTo(3L);
        assertThat(reminderPage.getItems().get(0).getId()).isEqualTo(LARGE_PREV_PIN_ID);
        assertThat(reminderPage.getItems().get(0).isRead()).isFalse();

        CommentSummaryRequest summaryReq = CommentSummaryRequest.builder()
                .postIds(List.of(LARGE_POST_ID))
                .build();
        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(summaryReq))
                .get("postIds").get(0).asText()).isEqualTo(Long.toString(LARGE_POST_ID));
    }

    @Test
    void commentRequestDtosShouldEnforceBeanValidationConstraints() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            assertThat(validator.validate(CreateCommentRequest.builder().postId(0L).content(" ").build())).isNotEmpty();
            assertThat(validator.validate(CreateCommentRequest.builder().postId(LARGE_POST_ID).content("正常评论").build())).isEmpty();

            assertThat(validator.validate(LikeCommentRequest.builder().commentId(LARGE_COMMENT_ID).action("invalid").build())).isNotEmpty();
            assertThat(validator.validate(LikeCommentRequest.builder().commentId(LARGE_COMMENT_ID).action("like").build())).isEmpty();

            assertThat(validator.validate(PinCommentRequest.builder().postId(LARGE_POST_ID).clientRequestId("").build())).isNotEmpty();
            assertThat(validator.validate(PinCommentRequest.builder().postId(LARGE_POST_ID).clientRequestId("req-1").build())).isEmpty();
        }
    }
}
