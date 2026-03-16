package com.echofeed.api.post;

import com.echofeed.api.post.dto.clue.ClueSubmitResponse;
import com.echofeed.api.post.dto.clue.SubmitClueRequest;
import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.post.ActivePinsResponse;
import com.echofeed.api.post.dto.post.ActiveScenePinDTO;
import com.echofeed.api.post.dto.post.CreateOwnPostRequest;
import com.echofeed.api.post.dto.post.CreatePostResponse;
import com.echofeed.api.post.dto.post.PostDetailBatchResponse;
import com.echofeed.api.post.dto.post.PostDetailDTO;
import com.echofeed.api.post.dto.rank.FeaturedPostsResponseDTO;
import com.echofeed.api.post.dto.rank.ScoreRulesResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceDetailResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceRankResponseDTO;
import com.echofeed.api.post.dto.tag.TagTreeResponse;
import com.echofeed.api.post.dto.template.TemplateGroupListResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 帖子、置顶、标签、模板组、线索与月度贡献榜 DTO JSON 契约序列化/反序列化单元测试。
 */
class PostAndRankDtoContractTest {

    private static final long LARGE_POST_ID = 9_007_199_254_740_993L;
    private static final long LARGE_BIZ_ID = 9_007_199_254_740_995L;
    private static final long LARGE_SPACE_ID = 9_007_199_254_740_999L;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void postDetailAndCreateResponseShouldPreserveMixedCamelSnakeAndStringIdContract() throws Exception {
        String batchJson = """
                {
                  "code": 0,
                  "message": "",
                  "data": {
                    "list": [
                      {
                        "id": "9007199254740993",
                        "post_id": 9007199254740995,
                        "title": "架构实践",
                        "anonymousEnabled": true,
                        "anonymous_eligible": true,
                        "isSelf": true,
                        "source_space_id": "9007199254740999",
                        "author": {
                          "displayName": "匿名用户1",
                          "avatar": "anon_avatar",
                          "isSelf": true
                        },
                        "is_liked": true,
                        "is_pinned": false,
                        "is_featured": true,
                        "scheduledAt": 1735689600,
                        "scheduleFailureCode": "NONE",
                        "tags": [{"id": "9007199254740993", "name": "Java", "category_id": 100}]
                      }
                    ]
                  }
                }
                """;

        PostApiResponse<PostDetailBatchResponse> resp = objectMapper.readValue(batchJson, new TypeReference<>() {
        });
        assertThat(resp.isSuccess()).isTrue();
        PostDetailDTO detail = resp.getData().getList().get(0);
        assertThat(detail.getId()).isEqualTo(LARGE_POST_ID);
        assertThat(detail.getPostId()).isEqualTo(LARGE_BIZ_ID);
        assertThat(detail.getSourceSpaceId()).isEqualTo(LARGE_SPACE_ID);
        assertThat(detail.getAnonymousEnabled()).isTrue();
        assertThat(detail.getSelf()).isTrue();
        assertThat(detail.getAuthor().getDisplayName()).isEqualTo("匿名用户1");
        assertThat(detail.getScheduledAt()).isEqualTo(1735689600L);

        JsonNode reserialized = objectMapper.readTree(objectMapper.writeValueAsString(detail));
        assertThat(reserialized.get("id").isTextual()).isTrue();
        assertThat(reserialized.get("post_id").asText()).isEqualTo(Long.toString(LARGE_BIZ_ID));
        assertThat(reserialized.get("anonymousEnabled").asBoolean()).isTrue();
        assertThat(reserialized.get("isSelf").asBoolean()).isTrue();

        CreatePostResponse created = CreatePostResponse.builder()
                .id(LARGE_POST_ID)
                .postId(LARGE_POST_ID)
                .bizPostId(LARGE_BIZ_ID)
                .created(true)
                .build();
        JsonNode createdNode = objectMapper.readTree(objectMapper.writeValueAsString(created));
        assertThat(createdNode.get("id").asText()).isEqualTo(Long.toString(LARGE_POST_ID));
        assertThat(createdNode.get("post_id").asText()).isEqualTo(Long.toString(LARGE_POST_ID));
        assertThat(createdNode.get("biz_post_id").asText()).isEqualTo(Long.toString(LARGE_BIZ_ID));
        assertThat(createdNode.get("created").asBoolean()).isTrue();
    }

    @Test
    void createOwnPostRequestShouldRetainExtensionFieldsAndSupportAliases() throws Exception {
        String raw = """
                {
                  "title": "新帖子",
                  "anonymous_enabled": true,
                  "space_id": "9007199254740999",
                  "publish_mode": "scheduled",
                  "scheduled_at": 1735699999,
                  "tag_ids": ["9007199254740993", 9007199254740995],
                  "custom_ext_flag": "keep-me"
                }
                """;
        CreateOwnPostRequest req = objectMapper.readValue(raw, CreateOwnPostRequest.class);
        assertThat(req.getAnonymousEnabled()).isTrue();
        assertThat(req.getSourceSpaceId()).isEqualTo(LARGE_SPACE_ID);
        assertThat(req.getPublishMode()).isEqualTo("scheduled");
        assertThat(req.getScheduledAt()).isEqualTo(1735699999L);
        assertThat(req.getTagIds()).containsExactly(LARGE_POST_ID, LARGE_BIZ_ID);
        assertThat(req.getExtraFields()).containsEntry("custom_ext_flag", "keep-me");

        JsonNode out = objectMapper.readTree(objectMapper.writeValueAsString(req));
        assertThat(out.get("anonymousEnabled").asBoolean()).isTrue();
        assertThat(out.get("source_space_id").asText()).isEqualTo(Long.toString(LARGE_SPACE_ID));
        assertThat(out.get("custom_ext_flag").asText()).isEqualTo("keep-me");
        assertThat(out.has("extraFields")).isFalse();
    }

    @Test
    void cluePinTagTemplateAndContributionRankDtosShouldMatchWireSchema() throws Exception {
        SubmitClueRequest clueReq = SubmitClueRequest.builder()
                .anonymousEnabled(true)
                .intentTags(List.of(LARGE_POST_ID))
                .description("线索描述")
                .contactType(2)
                .contactValue("wx_123")
                .contentSource(1)
                .userId(LARGE_BIZ_ID)
                .build();
        JsonNode clueReqNode = objectMapper.readTree(objectMapper.writeValueAsString(clueReq));
        assertThat(clueReqNode.get("anonymousEnabled").asBoolean()).isTrue();
        assertThat(clueReqNode.get("intent_tags").get(0).asText()).isEqualTo(Long.toString(LARGE_POST_ID));

        ClueSubmitResponse clueResp = objectMapper.readValue(
                "{\"success\":true,\"id\":\"9007199254740993\",\"clue_id\":\"9007199254740993\",\"submitted_at\":1735689600,\"anonymousEnabled\":true}",
                ClueSubmitResponse.class
        );
        assertThat(clueResp.isSuccess()).isTrue();
        assertThat(clueResp.getClueId()).isEqualTo(LARGE_POST_ID);

        ActivePinsResponse pins = ActivePinsResponse.builder()
                .scene("discover")
                .list(List.of(ActiveScenePinDTO.builder()
                        .postId(LARGE_POST_ID)
                        .postRecordId(LARGE_POST_ID)
                        .scene("discover")
                        .pinType("normal")
                        .pinnedAt(100L)
                        .expireAt(200L)
                        .build()))
                .build();
        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(pins))
                .get("list").get(0).get("post_record_id").asText()).isEqualTo(Long.toString(LARGE_POST_ID));

        TagTreeResponse tagTree = objectMapper.readValue(
                "{\"list\":[{\"id\":\"9007199254740993\",\"name\":\"技术\",\"target_audience\":1,\"sort_order\":1,\"children\":[{\"id\":9007199254740995,\"name\":\"Spring\",\"target_audience\":1}]}]}",
                TagTreeResponse.class
        );
        assertThat(tagTree.getList().get(0).getChildren().get(0).getId()).isEqualTo(LARGE_BIZ_ID);

        TemplateGroupListResponse tplResp = objectMapper.readValue(
                "{\"list\":[{\"id\":\"9007199254740993\",\"name\":\"封面组\",\"usage_count\":3,\"target_audience\":1,\"status\":1,\"items\":[{\"id\":\"9007199254740995\",\"image_url\":\"https://cdn/1.png\",\"sort_order\":1}]}]}",
                TemplateGroupListResponse.class
        );
        assertThat(tplResp.getList().get(0).getItems().get(0).getId()).isEqualTo(LARGE_BIZ_ID);

        // 贡献榜 4 接口响应体校验（含错误 reason 字段透传）
        PostApiResponse<SpaceRankResponseDTO> rankResp = objectMapper.readValue("""
                {
                  "code": 0,
                  "message": "",
                  "data": {
                    "status": "ready",
                    "month": "2026-01",
                    "months": ["2026-01", "2025-12"],
                    "revised": false,
                    "top_spaces": [{"rank": 1, "space_id": "9007199254740999", "space_name": "研发", "score": 300, "creator_count": 5}],
                    "my_space": {"space_id": "9007199254740999", "space_name": "研发", "score": 300},
                    "no_space": false
                  }
                }
                """, new TypeReference<>() {
        });
        assertThat(rankResp.getData().getTopSpaces().get(0).getSpaceId()).isEqualTo(LARGE_SPACE_ID);

        PostApiResponse<SpaceDetailResponseDTO> forbiddenDetail = objectMapper.readValue(
                "{\"code\":403,\"message\":\"forbidden\",\"reason\":\"space_detail_forbidden\"}",
                new TypeReference<>() {
                });
        assertThat(forbiddenDetail.isSuccess()).isFalse();
        assertThat(forbiddenDetail.getReason()).isEqualTo("space_detail_forbidden");

        FeaturedPostsResponseDTO featuredPosts = objectMapper.readValue(
                "{\"space_name\":\"研发\",\"total\":1,\"list\":[{\"id\":\"9007199254740993\",\"title\":\"精选贴\"}],\"next_cursor\":\"c1\"}",
                FeaturedPostsResponseDTO.class
        );
        assertThat(featuredPosts.getList().get(0).getId()).isEqualTo(LARGE_POST_ID);

        ScoreRulesResponseDTO rules = objectMapper.readValue(
                "{\"items\":[{\"content_type\":\"POST\",\"base_points\":10,\"featured_points\":30}],\"months\":[\"2026-01\"]}",
                ScoreRulesResponseDTO.class
        );
        assertThat(rules.getItems().get(0).getFeaturedPoints()).isEqualTo(30);
    }
}
