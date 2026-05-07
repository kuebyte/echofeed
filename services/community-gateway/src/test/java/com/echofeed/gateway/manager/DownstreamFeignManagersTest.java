package com.echofeed.gateway.manager;

import com.echofeed.api.pool.client.CommunityPoolFeignClient;
import com.echofeed.api.pool.dto.ClickedPostsResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.ExposureItemDTO;
import com.echofeed.api.pool.dto.ExposureQueryResponse;
import com.echofeed.api.pool.dto.FeaturedForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.FeaturedForwardIndexItemDTO;
import com.echofeed.api.pool.dto.InvertedIndexResponse;
import com.echofeed.api.post.client.CommunityCommentFeignClient;
import com.echofeed.api.post.client.CommunityPinFeignClient;
import com.echofeed.api.post.client.CommunityPostFeignClient;
import com.echofeed.api.post.client.CommunityPostProxyFeignClient;
import com.echofeed.api.post.client.ContributionRankFeignClient;
import com.echofeed.api.post.dto.clue.ClueSubmitResponse;
import com.echofeed.api.post.dto.clue.SubmitClueRequest;
import com.echofeed.api.post.dto.comment.CommentCreatedDTO;
import com.echofeed.api.post.dto.comment.CommentListResponse;
import com.echofeed.api.post.dto.comment.CreateCommentRequest;
import com.echofeed.api.post.dto.comment.ListCommentsQuery;
import com.echofeed.api.post.dto.common.CommentApiResponse;
import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.post.ActivePinsResponse;
import com.echofeed.api.post.dto.post.ActiveScenePinDTO;
import com.echofeed.api.post.dto.post.LikeResultDTO;
import com.echofeed.api.post.dto.post.MediaItemDTO;
import com.echofeed.api.post.dto.post.PostDetailBatchResponse;
import com.echofeed.api.post.dto.post.PostDetailDTO;
import com.echofeed.api.post.dto.post.PostIdItemDTO;
import com.echofeed.api.post.dto.post.PostIdListResponse;
import com.echofeed.api.post.dto.post.PostPublicAuthorDTO;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.converter.FeedCardConverter;
import com.echofeed.gateway.converter.FeedCardConverterImpl;
import com.echofeed.gateway.exception.ClueBusinessException;
import com.echofeed.gateway.exception.CommentGatewayException;
import com.echofeed.gateway.exception.DownstreamPassthroughException;
import com.echofeed.gateway.metrics.GatewayMetrics;
import com.echofeed.gateway.model.ActiveScenePin;
import com.echofeed.gateway.model.PostProjection;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * OpenFeign 下游管理器单元测试（替代原手起 HttpServer 的 {@code DownstreamHttpClientTest}）：
 * 覆盖 {@link PoolDownstreamManager}、{@link PostDownstreamManager}、{@link CommentDownstreamManager}
 * 的强类型契约映射、64 位 ID、{@code Set<Long>} 语义及精确错误分类。
 */
class DownstreamFeignManagersTest {

    private final FeedCardConverter converter = new FeedCardConverterImpl();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void poolDownstreamManagerHandlesInvertedForwardExposureAndClickedAsSet() {
        CommunityPoolFeignClient poolFeign = Mockito.mock(CommunityPoolFeignClient.class);
        PoolDownstreamManager manager = new PoolDownstreamManager(poolFeign, converter, objectMapper);

        // 1. 倒排召回
        when(poolFeign.queryInvertedIndex("community:feed:inverted:discover", "discover", 50))
                .thenReturn(ApiResponse.ok(InvertedIndexResponse.builder()
                        .postIds(List.of(9007199254740993L, 2002L))
                        .total(2L)
                        .build()));
        assertThat(manager.recallInverted("discover", 50)).containsExactly(9007199254740993L, 2002L);

        // 2. 发现流强类型正排（含封面回退与标签 JSON 解析）
        DiscoverForwardIndexItemDTO discoverItem = DiscoverForwardIndexItemDTO.builder()
                .postId(9007199254740993L)
                .status("0")
                .title("发现流测试帖")
                .cover("https://cdn/fallback.jpg")
                .tags("[{\"id\":\"11\",\"name\":\"Java\",\"category_id\":\"1\"}]")
                .validViewUv(120)
                .completeReadUv(60)
                .isPinned("1")
                .build();
        when(poolFeign.batchGetDiscoverForwardIndex(any()))
                .thenReturn(ApiResponse.ok(DiscoverForwardIndexBatchResponse.builder()
                        .items(List.of(discoverItem))
                        .build()));
        List<PostProjection> discoverPosts = manager.batchGetForwardIndex(
                List.of(9007199254740993L), CommunityConstants.COMMUNITY_TYPE_DISCOVER);
        assertThat(discoverPosts).hasSize(1);
        assertThat(discoverPosts.get(0).getId()).isEqualTo(9007199254740993L);
        assertThat(discoverPosts.get(0).isOnline()).isTrue();
        assertThat(discoverPosts.get(0).isPinned()).isTrue();
        assertThat(discoverPosts.get(0).getCoverImageUrl()).isEqualTo("https://cdn/fallback.jpg");
        assertThat(discoverPosts.get(0).getTags()).hasSize(1);
        assertThat(discoverPosts.get(0).getTags().get(0).getName()).isEqualTo("Java");

        // 2b. 发现流记录主键 posts.id（67）与正排 Hash 业务 post_id（88971847891322）分离时，projection.id 必须保留记录主键 67
        DiscoverForwardIndexItemDTO splitIdItem = DiscoverForwardIndexItemDTO.builder()
                .postId(88971847891322L)
                .status("0")
                .title("双 ID 分离测试帖")
                .build();
        when(poolFeign.batchGetDiscoverForwardIndex(any()))
                .thenReturn(ApiResponse.ok(DiscoverForwardIndexBatchResponse.builder()
                        .items(List.of(splitIdItem))
                        .build()));
        List<PostProjection> splitIdPosts = manager.batchGetForwardIndex(
                List.of(67L), CommunityConstants.COMMUNITY_TYPE_DISCOVER);
        assertThat(splitIdPosts).hasSize(1);
        assertThat(splitIdPosts.get(0).getId()).isEqualTo(67L);
        assertThat(splitIdPosts.get(0).getPostId()).isEqualTo(88971847891322L);

        // 3. 精选流强类型正排
        FeaturedForwardIndexItemDTO featuredItem = FeaturedForwardIndexItemDTO.builder()
                .postId(8001L)
                .postStatus(1)
                .publishedAt(1700000100L)
                .updatedAt(1700000200L)
                .likeCount(42L)
                .build();
        when(poolFeign.batchGetFeaturedForwardIndex(any()))
                .thenReturn(ApiResponse.ok(FeaturedForwardIndexBatchResponse.builder()
                        .items(List.of(featuredItem))
                        .build()));
        List<PostProjection> featuredPosts = manager.batchGetForwardIndex(
                List.of(8001L), CommunityConstants.COMMUNITY_TYPE_FEATURED);
        assertThat(featuredPosts).hasSize(1);
        assertThat(featuredPosts.get(0).isOnline()).isTrue();
        assertThat(featuredPosts.get(0).getRealLikeCount()).isEqualTo(42);

        // 4. 用户累计曝光与已点击 Set<Long>
        when(poolFeign.queryUserPostExposure(any()))
                .thenReturn(ApiResponse.ok(ExposureQueryResponse.builder()
                        .items(List.of(ExposureItemDTO.builder().postId(9007199254740993L).exposureCount(4L).build()))
                        .build()));
        Map<Long, Integer> exposures = manager.getUserPostExposure(7L, List.of(9007199254740993L));
        assertThat(exposures).containsEntry(9007199254740993L, 4);

        when(poolFeign.queryUserClickedPosts(7L))
                .thenReturn(ApiResponse.ok(ClickedPostsResponse.builder()
                        .postIds(List.of(9007199254740993L, 2002L))
                        .build()));
        Set<Long> clicked = manager.getUserClicked(7L);
        assertThat(clicked).containsExactlyInAnyOrder(9007199254740993L, 2002L);
    }

    @Test
    void postDownstreamManagerMapsDetailsPinsLikesCluesAndContributionRankForbidden() {
        CommunityPostFeignClient postFeign = Mockito.mock(CommunityPostFeignClient.class);
        CommunityPinFeignClient pinFeign = Mockito.mock(CommunityPinFeignClient.class);
        CommunityPostProxyFeignClient proxyFeign = Mockito.mock(CommunityPostProxyFeignClient.class);
        ContributionRankFeignClient rankFeign = Mockito.mock(ContributionRankFeignClient.class);

        PostDownstreamManager manager = new PostDownstreamManager(
                postFeign, pinFeign, proxyFeign, rankFeign, converter);

        // 1. 批量详情含视频封面覆盖、媒体分离与公开作者白名单
        PostDetailDTO detail = PostDetailDTO.builder()
                .id(9007199254740993L)
                .postId(9007199254740993L)
                .title("视频帖")
                .status(1)
                .postType(CommunityConstants.POST_TYPE_VIDEO)
                .coverUrl("https://cdn/video-cover.jpg")
                .liked(true)
                .anonymousEnabled(false)
                .self(true)
                .author(PostPublicAuthorDTO.builder().displayName("爱丽丝").avatar("https://cdn/a.png").self(true).build())
                .media(List.of(
                        MediaItemDTO.builder().type(1).url("https://cdn/img1.jpg").build(),
                        MediaItemDTO.builder().type(2).url("https://cdn/v1.mp4").duration(35).build()
                ))
                .build();
        when(postFeign.batchGetPostDetails(any()))
                .thenReturn(PostApiResponse.<PostDetailBatchResponse>builder()
                        .code(0).message("ok")
                        .data(PostDetailBatchResponse.builder().list(List.of(detail)).build())
                        .build());
        List<PostProjection> projections = manager.batchGetPostDetails(List.of(9007199254740993L), 1, 7L);
        assertThat(projections).hasSize(1);
        assertThat(projections.get(0).getCoverImageUrl()).isEqualTo("https://cdn/video-cover.jpg");
        assertThat(projections.get(0).getVideoUrl()).isEqualTo("https://cdn/v1.mp4");
        assertThat(projections.get(0).getVideoDuration()).isEqualTo(35);
        assertThat(projections.get(0).getImages()).containsExactly("https://cdn/img1.jpg");
        assertThat(projections.get(0).getLiked()).isTrue();
        assertThat(projections.get(0).getSelf()).isTrue();

        // 2. 全量兜底 ID 与活跃置顶
        when(postFeign.getAllPostIds(any()))
                .thenReturn(PostApiResponse.<PostIdListResponse>builder()
                        .code(0).message("ok")
                        .data(PostIdListResponse.builder()
                                .list(List.of(PostIdItemDTO.builder().id(101L).createdAt(1700000000L).build()))
                                .build())
                        .build());
        assertThat(manager.getAllPostIds(200)).containsExactly(101L);

        when(pinFeign.listActivePins("discover"))
                .thenReturn(ApiResponse.ok(ActivePinsResponse.builder()
                        .scene("discover")
                        .list(List.of(ActiveScenePinDTO.builder()
                                .postRecordId(500L)
                                .pinType("strong")
                                .expireAt(1999999999L)
                                .build()))
                        .build()));
        List<ActiveScenePin> pins = manager.getActiveScenePins("discover");
        assertThat(pins).hasSize(1);
        assertThat(pins.get(0).getPostRecordId()).isEqualTo(500L);

        // 3. 点赞下架（code=20030002）转换为 postOffline=true
        when(postFeign.likePost(any()))
                .thenReturn(PostApiResponse.<LikeResultDTO>builder().code(20030002).message("offline").build());
        PostDownstreamManager.ToggleLikeOutcome offlineOutcome = manager.toggleLike(7L, 500L, "like");
        assertThat(offlineOutcome.postOffline()).isTrue();
        assertThat(offlineOutcome.status()).isEqualTo(CommunityConstants.FEED_CARD_STATUS_OFFLINE);

        // 4. 投稿线索匿名态不一致强制归类 result_unknown；白名单错误精确透出
        SubmitClueRequest clueReq = SubmitClueRequest.builder()
                .anonymousEnabled(true)
                .description("匿名线索")
                .contentSource(1)
                .build();
        when(postFeign.submitClue(any()))
                .thenReturn(PostApiResponse.<ClueSubmitResponse>builder()
                        .code(0).message("ok")
                        .data(ClueSubmitResponse.builder().success(true).clueId(99L).anonymousEnabled(false).build())
                        .build());
        assertThatThrownBy(() -> manager.submitClue(clueReq))
                .isInstanceOf(ClueBusinessException.class)
                .satisfies(ex -> assertThat(((ClueBusinessException) ex).toPublicError().reason()).isEqualTo("result_unknown"));

        when(postFeign.submitClue(any()))
                .thenThrow(new FeignDownstreamException("submitClue", 429, 429, 429, "too fast", "rate_limited"));
        assertThatThrownBy(() -> manager.submitClue(clueReq))
                .isInstanceOf(ClueBusinessException.class)
                .satisfies(ex -> {
                    ClueBusinessException.PublicClueError pub = ((ClueBusinessException) ex).toPublicError();
                    assertThat(pub.code()).isEqualTo(429);
                    assertThat(pub.reason()).isEqualTo("rate_limited");
                });

        // 5. 贡献榜 403 space_detail_forbidden 原样透传 DownstreamPassthroughException；5xx 映射 upstream_unavailable
        when(rankFeign.getSpaceDetail(eq("2026-04"), eq(999L), any(), any()))
                .thenThrow(new FeignDownstreamException(
                        "getSpaceDetail", 403, 403, 403, "仅可查看已加入空间详情", "space_detail_forbidden"));
        assertThatThrownBy(() -> manager.getSpaceDetail("2026-04", 999L, null, null))
                .isInstanceOf(DownstreamPassthroughException.class)
                .satisfies(ex -> {
                    DownstreamPassthroughException pe = (DownstreamPassthroughException) ex;
                    assertThat(pe.getHttpStatus()).isEqualTo(403);
                    assertThat(pe.getReason()).isEqualTo("space_detail_forbidden");
                });

        when(rankFeign.getContributionRank(any()))
                .thenThrow(new FeignDownstreamException("getContributionRank", 503, 503, 503, "down", "upstream_unavailable"));
        assertThatThrownBy(() -> manager.getContributionRank("2026-04"))
                .isInstanceOf(CommentGatewayException.class)
                .satisfies(ex -> {
                    CommentGatewayException ce = (CommentGatewayException) ex;
                    assertThat(ce.getHttpStatus()).isEqualTo(500);
                    assertThat(ce.getReason()).isEqualTo("upstream_unavailable");
                });
    }

    @Test
    void commentDownstreamManagerDistinguishesReadVsWriteFailuresAndValidatesEnvelope() {
        CommunityCommentFeignClient commentFeign = Mockito.mock(CommunityCommentFeignClient.class);
        CommentDownstreamManager manager = new CommentDownstreamManager(commentFeign, GatewayMetrics.noop());

        // 1. 读接口 5xx -> upstream_unavailable
        when(commentFeign.listComments(any()))
                .thenThrow(new FeignDownstreamException("listComments", 503, 503, 503, "boom", "internal_error"));
        assertThatThrownBy(() -> manager.listComments(ListCommentsQuery.builder().scene("discover").postId(100L).build()))
                .isInstanceOf(CommentGatewayException.class)
                .satisfies(ex -> {
                    CommentGatewayException ce = (CommentGatewayException) ex;
                    assertThat(ce.getHttpStatus()).isEqualTo(500);
                    assertThat(ce.getReason()).isEqualTo("upstream_unavailable");
                });

        // 2. 写接口超时/异常 -> result_unknown 且携带按场景定制的提示语
        when(commentFeign.createComment(eq("discover"), any())).thenThrow(new RuntimeException("read timed out"));
        assertThatThrownBy(() -> manager.createComment("discover", CreateCommentRequest.builder().postId(100L).content("hi").build()))
                .isInstanceOf(CommentGatewayException.class)
                .satisfies(ex -> {
                    CommentGatewayException ce = (CommentGatewayException) ex;
                    assertThat(ce.getReason()).isEqualTo("result_unknown");
                    assertThat(ce.getMessage()).isEqualTo(CommentDownstreamManager.MSG_CREATE_DISCOVER_UNKNOWN);
                });

        when(commentFeign.createComment(eq("featured"), any())).thenThrow(new RuntimeException("read timed out"));
        assertThatThrownBy(() -> manager.createComment("featured", CreateCommentRequest.builder().postId(100L).content("hi").build()))
                .isInstanceOf(CommentGatewayException.class)
                .satisfies(ex -> assertThat(ex.getMessage()).isEqualTo(CommentDownstreamManager.MSG_CREATE_FEATURED_UNKNOWN));

        // 3. 畸形信封（code=0 但 data=null）视作传输失败
        Mockito.doReturn(CommentApiResponse.<CommentListResponse>builder().code(0).message("ok").data(null).build())
                .when(commentFeign).listComments(any());
        assertThatThrownBy(() -> manager.listComments(ListCommentsQuery.builder().scene("discover").postId(100L).build()))
                .isInstanceOf(CommentGatewayException.class)
                .satisfies(ex -> assertThat(((CommentGatewayException) ex).getReason()).isEqualTo("upstream_unavailable"));

        // 4. 正常成功返回透传
        CommentApiResponse<CommentCreatedDTO> okResp = CommentApiResponse.<CommentCreatedDTO>builder()
                .code(0).message("ok")
                .data(CommentCreatedDTO.builder().commentId(9007199254740999L).build())
                .build();
        Mockito.doReturn(okResp).when(commentFeign).createComment(eq("discover"), any());
        assertThat(manager.createComment("discover", CreateCommentRequest.builder().postId(100L).content("ok").build())
                .getData().getCommentId()).isEqualTo(9007199254740999L);
    }
}
