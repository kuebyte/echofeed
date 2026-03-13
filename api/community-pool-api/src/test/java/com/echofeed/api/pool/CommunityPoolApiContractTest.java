package com.echofeed.api.pool;

import com.echofeed.api.pool.client.CommunityPoolFeignClient;
import com.echofeed.api.pool.dto.BatchForwardIndexRequest;
import com.echofeed.api.pool.dto.BrowseDurationResultDTO;
import com.echofeed.api.pool.dto.ClickedPostsResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.ExposureItemDTO;
import com.echofeed.api.pool.dto.ExposureQueryRequest;
import com.echofeed.api.pool.dto.ExposureQueryResponse;
import com.echofeed.api.pool.dto.FeaturedForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.FeaturedForwardIndexItemDTO;
import com.echofeed.api.pool.dto.FeedRankRequestDTO;
import com.echofeed.api.pool.dto.FeedRankResponseDTO;
import com.echofeed.api.pool.dto.InvertedIndexResponse;
import com.echofeed.api.pool.dto.RankedPostItemDTO;
import com.echofeed.api.pool.dto.RecoveryRunRequestDTO;
import com.echofeed.api.pool.dto.RecoveryStatusResponseDTO;
import com.echofeed.api.pool.dto.ScoreComponentsDTO;
import io.github.kuebyte.base.core.response.ApiResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code community-pool-api} Feign 契约元数据与 DTO JSON 序列化/反序列化单元测试。
 */
class CommunityPoolApiContractTest {

    private static final long LARGE_POST_ID = 9_007_199_254_740_993L;
    private static final long LARGE_USER_ID = 9_007_199_254_740_995L;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void feignClientMetadataAndRoutesShouldMatchPoolService() throws Exception {
        FeignClient ann = CommunityPoolFeignClient.class.getAnnotation(FeignClient.class);
        assertThat(ann).isNotNull();
        assertThat(ann.name()).isEqualTo("community-pool");
        assertThat(ann.contextId()).isEqualTo("communityPoolClient");

        assertThat(CommunityPoolFeignClient.class.getMethod("queryInvertedIndex", String.class, String.class, Integer.class)
                .getAnnotation(GetMapping.class).value()).containsExactly("/internal/v1/community/inverted-index");
        assertThat(CommunityPoolFeignClient.class.getMethod("batchGetDiscoverForwardIndex", BatchForwardIndexRequest.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/internal/v1/community/forward-index/discover/batch");
        assertThat(CommunityPoolFeignClient.class.getMethod("batchGetFeaturedForwardIndex", BatchForwardIndexRequest.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/internal/v1/community/forward-index/featured/batch");
        assertThat(CommunityPoolFeignClient.class.getMethod("queryUserPostExposure", ExposureQueryRequest.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/internal/v1/community/post/exposure");
        assertThat(CommunityPoolFeignClient.class.getMethod("queryUserClickedPosts", Long.class)
                .getAnnotation(GetMapping.class).value()).containsExactly("/internal/v1/community/post/clicked");
        assertThat(CommunityPoolFeignClient.class.getMethod("validateBrowseDuration", Long.class, String.class)
                .getAnnotation(GetMapping.class).value()).containsExactly("/internal/v1/community/browse-duration/validate");
        assertThat(CommunityPoolFeignClient.class.getMethod("rankFeed", FeedRankRequestDTO.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/internal/v1/community/feed/rank");
        assertThat(CommunityPoolFeignClient.class.getMethod("triggerRecovery", RecoveryRunRequestDTO.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/internal/v1/community/recovery/run");
        assertThat(CommunityPoolFeignClient.class.getMethod("getRecoveryStatus")
                .getAnnotation(GetMapping.class).value()).containsExactly("/internal/v1/community/recovery/status");
    }

    @Test
    void forwardIndexDtosShouldAcceptNumericAndStringPostIdsAndSerializeAsStrings() throws Exception {
        String discoverEnvelope = """
                {
                  "code": 0,
                  "message": "ok",
                  "data": {
                    "items": [
                      {
                        "post_id": 9007199254740993,
                        "title": "发现流帖子",
                        "summary": "摘要",
                        "status": "0",
                        "publish_time": 1735689600,
                        "is_pinned": "1",
                        "pinned_expire_at": 1735776000,
                        "real_like_count": 12,
                        "base_like_count": 5,
                        "valid_view_uv": 88,
                        "complete_read_uv": 33,
                        "exposure_count": 200,
                        "post_type": 2,
                        "cover_type": 1,
                        "cover_url": "https://cdn.example.com/c.jpg",
                        "video_url": "https://cdn.example.com/v.mp4",
                        "video_duration": 45,
                        "content_source": 1,
                        "target_audience": [1, 2],
                        "updated_at": 1735690000
                      }
                    ]
                  }
                }
                """;
        ApiResponse<DiscoverForwardIndexBatchResponse> discoverResp = objectMapper.readValue(
                discoverEnvelope, new TypeReference<>() {
                });
        assertThat(discoverResp.isSuccess()).isTrue();
        DiscoverForwardIndexItemDTO item = discoverResp.getData().getItems().get(0);
        assertThat(item.getPostId()).isEqualTo(LARGE_POST_ID);
        assertThat(item.getValidViewUv()).isEqualTo(88L);
        assertThat(item.getCompleteReadUv()).isEqualTo(33L);
        assertThat(item.getTargetAudience()).containsExactly(1, 2);

        JsonNode serializedDiscover = objectMapper.readTree(objectMapper.writeValueAsString(item));
        assertThat(serializedDiscover.get("post_id").isTextual()).isTrue();
        assertThat(serializedDiscover.get("post_id").asText()).isEqualTo(Long.toString(LARGE_POST_ID));

        String featuredJson = """
                {
                  "items": [
                    {
                      "post_id": "9007199254740993",
                      "published_at": 1735689600,
                      "like_count": 99,
                      "post_status": 1,
                      "updated_at": 1735690000
                    }
                  ]
                }
                """;
        FeaturedForwardIndexBatchResponse featuredResp = objectMapper.readValue(
                featuredJson, FeaturedForwardIndexBatchResponse.class);
        FeaturedForwardIndexItemDTO featuredItem = featuredResp.getItems().get(0);
        assertThat(featuredItem.getPostId()).isEqualTo(LARGE_POST_ID);
        assertThat(featuredItem.getLikeCount()).isEqualTo(99L);
        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(featuredItem)).get("post_id").isTextual()).isTrue();
    }

    @Test
    void exposureClickedBrowseDurationAndRankDtosShouldMatchSnakeCaseContract() throws Exception {
        ExposureQueryRequest exposureReq = ExposureQueryRequest.builder()
                .userId(LARGE_USER_ID)
                .postIds(List.of(LARGE_POST_ID))
                .build();
        JsonNode reqNode = objectMapper.readTree(objectMapper.writeValueAsString(exposureReq));
        assertThat(reqNode.get("user_id").asText()).isEqualTo(Long.toString(LARGE_USER_ID));
        assertThat(reqNode.get("post_ids").get(0).asText()).isEqualTo(Long.toString(LARGE_POST_ID));

        ExposureQueryResponse exposureResp = objectMapper.readValue(
                "{\"items\":[{\"post_id\":9007199254740993,\"exposure_count\":7}]}",
                ExposureQueryResponse.class
        );
        ExposureItemDTO expItem = exposureResp.getItems().get(0);
        assertThat(expItem.getPostId()).isEqualTo(LARGE_POST_ID);
        assertThat(expItem.getExposureCount()).isEqualTo(7L);

        InvertedIndexResponse inverted = objectMapper.readValue(
                "{\"post_ids\":[\"9007199254740993\",9007199254740995],\"total\":120}",
                InvertedIndexResponse.class
        );
        assertThat(inverted.getPostIds()).containsExactly(LARGE_POST_ID, LARGE_USER_ID);
        assertThat(inverted.getTotal()).isEqualTo(120L);

        ClickedPostsResponse clicked = objectMapper.readValue(
                "{\"post_ids\":[\"9007199254740993\"]}",
                ClickedPostsResponse.class
        );
        assertThat(clicked.getPostIds()).containsExactly(LARGE_POST_ID);

        BrowseDurationResultDTO duration = objectMapper.readValue(
                "{\"allowed\":false,\"remaining_seconds\":0,\"accumulated_seconds\":3600}",
                BrowseDurationResultDTO.class
        );
        assertThat(duration.isAllowed()).isFalse();
        assertThat(duration.getAccumulatedSeconds()).isEqualTo(3600L);

        FeedRankResponseDTO rankResp = FeedRankResponseDTO.builder()
                .scene("discover")
                .sessionId("sess-1")
                .pageIndex(0)
                .pageSize(20)
                .hasMore(true)
                .total(50)
                .list(List.of(RankedPostItemDTO.builder()
                        .id(LARGE_POST_ID)
                        .postId(LARGE_POST_ID)
                        .title("rank-post")
                        .score(95.5)
                        .build()))
                .debugInfo(List.of(ScoreComponentsDTO.builder()
                        .postId(LARGE_POST_ID)
                        .base(50)
                        .finalScore(95.5)
                        .build()))
                .build();
        JsonNode rankNode = objectMapper.readTree(objectMapper.writeValueAsString(rankResp));
        assertThat(rankNode.get("list").get(0).get("post_id").asText()).isEqualTo(Long.toString(LARGE_POST_ID));
        assertThat(rankNode.get("debug_info").get(0).get("final").asDouble()).isEqualTo(95.5);

        RecoveryStatusResponseDTO statusResp = objectMapper.readValue(
                "{\"running\":true,\"started_at\":1735689600000,\"last_result\":{\"total_processed\":10,\"dry_run\":true}}",
                RecoveryStatusResponseDTO.class
        );
        assertThat(statusResp.isRunning()).isTrue();
        assertThat(statusResp.getLastResult().getTotalProcessed()).isEqualTo(10);
    }

    @Test
    void poolRequestDtosShouldEnforceBeanValidationConstraints() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            assertThat(validator.validate(BatchForwardIndexRequest.builder().postIds(List.of()).build())).isNotEmpty();
            assertThat(validator.validate(BatchForwardIndexRequest.builder().postIds(List.of(0L)).build())).isNotEmpty();
            assertThat(validator.validate(BatchForwardIndexRequest.builder().postIds(List.of(LARGE_POST_ID)).build())).isEmpty();

            assertThat(validator.validate(ExposureQueryRequest.builder().userId(0L).postIds(List.of(LARGE_POST_ID)).build())).isNotEmpty();
            assertThat(validator.validate(ExposureQueryRequest.builder().userId(LARGE_USER_ID).postIds(List.of(LARGE_POST_ID)).build())).isEmpty();

            assertThat(validator.validate(FeedRankRequestDTO.builder().pageIndex(-1).pageSize(0).build())).isNotEmpty();
            assertThat(validator.validate(FeedRankRequestDTO.builder().scene("discover").pageIndex(0).pageSize(20).build())).isEmpty();
        }
    }
}
