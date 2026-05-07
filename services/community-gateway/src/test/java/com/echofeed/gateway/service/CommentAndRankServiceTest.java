package com.echofeed.gateway.service;

import com.echofeed.api.post.client.CommunityCommentFeignClient;
import com.echofeed.api.post.client.ContributionRankFeignClient;
import com.echofeed.api.post.dto.comment.CommentCreatedDTO;
import com.echofeed.api.post.dto.comment.CommentDeletedDTO;
import com.echofeed.api.post.dto.comment.CommentLikedDTO;
import com.echofeed.api.post.dto.comment.CommentListResponse;
import com.echofeed.api.post.dto.comment.CommentLocateResultDTO;
import com.echofeed.api.post.dto.comment.CommentPageDTO;
import com.echofeed.api.post.dto.comment.CommentReadAllResultDTO;
import com.echofeed.api.post.dto.comment.CommentReadResultDTO;
import com.echofeed.api.post.dto.comment.CommentReminderPageDTO;
import com.echofeed.api.post.dto.comment.CommentSummaryResponse;
import com.echofeed.api.post.dto.comment.CommentUnreadCountDTO;
import com.echofeed.api.post.dto.common.CommentApiResponse;
import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.rank.FeaturedPostsResponseDTO;
import com.echofeed.api.post.dto.rank.ScoreRulesResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceDetailResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceRankResponseDTO;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.gateway.converter.FeedCardConverterImpl;
import com.echofeed.gateway.converter.GatewayPostDtoConverterImpl;
import com.echofeed.gateway.dto.CommentSummaryReqDTO;
import com.echofeed.gateway.dto.CreateCommentReqDTO;
import com.echofeed.gateway.dto.DeleteCommentReqDTO;
import com.echofeed.gateway.dto.LikeCommentReqDTO;
import com.echofeed.gateway.dto.MarkRemindersReadReqDTO;
import com.echofeed.gateway.dto.ReadAllRemindersReqDTO;
import com.echofeed.gateway.exception.CommentGatewayException;
import com.echofeed.gateway.exception.DownstreamPassthroughException;
import com.echofeed.gateway.manager.CommentDownstreamManager;
import com.echofeed.gateway.manager.PostDownstreamManager;
import com.echofeed.gateway.metrics.GatewayMetrics;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 评论 11 个强类型服务方法与月度贡献榜 4 个强类型服务方法单元测试。
 */
class CommentAndRankServiceTest {

    private final UserContext user = UserContext.builder()
            .userId(9007199254740991L)
            .spaceId(101L)
            .role("creator")
            .username("alice")
            .token("valid-token")
            .authenticated(true)
            .build();

    @Test
    void commentServiceDispatchesAll11StronglyTypedOperationsAndValidatesScene() {
        CommunityCommentFeignClient commentFeign = Mockito.mock(CommunityCommentFeignClient.class);
        CommentDownstreamManager manager = new CommentDownstreamManager(commentFeign, GatewayMetrics.noop());
        CommentService service = new CommentService(manager, new GatewayPostDtoConverterImpl());

        when(commentFeign.createComment(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentCreatedDTO>builder()
                        .code(0).message("ok").data(CommentCreatedDTO.builder().commentId(9007199254740999L).build()).build());
        when(commentFeign.listComments(any()))
                .thenReturn(CommentApiResponse.<CommentListResponse>builder()
                        .code(0).message("ok").data(CommentListResponse.builder().build()).build());
        when(commentFeign.listReplies(any()))
                .thenReturn(CommentApiResponse.<CommentPageDTO>builder()
                        .code(0).message("ok").data(CommentPageDTO.builder().build()).build());
        when(commentFeign.likeComment(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentLikedDTO>builder()
                        .code(0).message("ok").data(CommentLikedDTO.builder().build()).build());
        when(commentFeign.locateComment(any()))
                .thenReturn(CommentApiResponse.<CommentLocateResultDTO>builder()
                        .code(0).message("ok").data(CommentLocateResultDTO.builder().build()).build());
        when(commentFeign.getCommentSummary(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentSummaryResponse>builder()
                        .code(0).message("ok").data(CommentSummaryResponse.builder().build()).build());
        when(commentFeign.deleteComment(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentDeletedDTO>builder()
                        .code(0).message("ok").data(CommentDeletedDTO.builder().build()).build());
        when(commentFeign.listInteractionReminders(any()))
                .thenReturn(CommentApiResponse.<CommentReminderPageDTO>builder()
                        .code(0).message("ok").data(CommentReminderPageDTO.builder().build()).build());
        when(commentFeign.getUnreadReminderCount("discover"))
                .thenReturn(CommentApiResponse.<CommentUnreadCountDTO>builder()
                        .code(0).message("ok").data(CommentUnreadCountDTO.builder().unreadCount(3).build()).build());
        when(commentFeign.markRemindersRead(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentReadResultDTO>builder()
                        .code(0).message("ok").data(CommentReadResultDTO.builder().build()).build());
        when(commentFeign.markAllRemindersRead(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentReadAllResultDTO>builder()
                        .code(0).message("ok").data(CommentReadAllResultDTO.builder().build()).build());

        CreateCommentReqDTO createReq = new CreateCommentReqDTO();
        createReq.setPostId(9007199254740993L);
        createReq.setContent("hi");
        assertThat(service.createComment(null, createReq, user).getData().getCommentId())
                .isEqualTo(9007199254740999L);

        assertThat(service.listComments(null, "9007199254740993", null, null, user).getCode()).isZero();
        assertThat(service.listReplies("discover", "2001", null, null, "10", user).getCode()).isZero();

        LikeCommentReqDTO likeReq = new LikeCommentReqDTO();
        likeReq.setCommentId(2001L);
        likeReq.setAction("like");
        assertThat(service.likeComment(null, likeReq, user).getCode()).isZero();

        assertThat(service.locateComment(null, "1001", "2001", user).getCode()).isZero();

        CommentSummaryReqDTO summaryReq = new CommentSummaryReqDTO();
        summaryReq.setPostIds(List.of(1001L));
        assertThat(service.getCommentSummary(null, summaryReq, user).getCode()).isZero();

        DeleteCommentReqDTO deleteReq = new DeleteCommentReqDTO();
        deleteReq.setCommentId(2001L);
        assertThat(service.deleteComment(null, deleteReq, user).getCode()).isZero();

        assertThat(service.listInteractionReminders(null, null, user).getCode()).isZero();
        assertThat(service.getUnreadReminderCount(null, user).getData().getUnreadCount()).isEqualTo(3);

        MarkRemindersReadReqDTO readReq = new MarkRemindersReadReqDTO();
        readReq.setReminderIds(List.of(3001L));
        assertThat(service.markRemindersRead(null, readReq, user).getCode()).isZero();
        assertThat(service.markAllRemindersRead(null, new ReadAllRemindersReqDTO(), user).getCode()).isZero();

        // 非法 scene 与非法 ID 校验
        assertThatThrownBy(() -> service.getUnreadReminderCount("bad_scene", user))
                .isInstanceOf(CommentGatewayException.class)
                .satisfies(ex -> assertThat(((CommentGatewayException) ex).getReason()).isEqualTo("invalid_scene"));
        assertThatThrownBy(() -> service.listComments("discover", "0012", null, null, user))
                .isInstanceOf(CommentGatewayException.class)
                .satisfies(ex -> assertThat(((CommentGatewayException) ex).getReason()).isEqualTo("invalid_argument"));
    }

    @Test
    void contributionRankServiceForwardsAll4EndpointsAndHandlesInvalidSizeGracefully() {
        ContributionRankFeignClient rankFeign = Mockito.mock(ContributionRankFeignClient.class);
        PostDownstreamManager postManager = new PostDownstreamManager(
                null, null, null, rankFeign, new FeedCardConverterImpl());
        ContributionRankService service = new ContributionRankService(postManager);

        when(rankFeign.getContributionRank("2026-04"))
                .thenReturn(PostApiResponse.<SpaceRankResponseDTO>builder()
                        .code(0).message("ok").data(SpaceRankResponseDTO.builder().build()).build());
        when(rankFeign.getSpaceDetail("2026-04", 101L, "c1", null))
                .thenReturn(PostApiResponse.<SpaceDetailResponseDTO>builder()
                        .code(0).message("ok").data(SpaceDetailResponseDTO.builder().build()).build());
        when(rankFeign.getFeaturedPosts("2026-04", 101L, null, 20))
                .thenReturn(PostApiResponse.<FeaturedPostsResponseDTO>builder()
                        .code(0).message("ok").data(FeaturedPostsResponseDTO.builder().build()).build());
        when(rankFeign.getRules())
                .thenReturn(PostApiResponse.<ScoreRulesResponseDTO>builder()
                        .code(0).message("ok").data(ScoreRulesResponseDTO.builder().build()).build());

        assertThat(service.getContributionRank("2026-04").isSuccess()).isTrue();
        // 非法 size 字符串静默回退为 null（使用下游默认分页大小）
        assertThat(service.getSpaceDetail("2026-04", "101", "c1", "not-a-num").isSuccess()).isTrue();
        assertThat(service.getFeaturedPosts("2026-04", "101", null, "20").isSuccess()).isTrue();
        assertThat(service.getRules().isSuccess()).isTrue();

        verify(rankFeign).getSpaceDetail("2026-04", 101L, "c1", null);
        verify(rankFeign).getFeaturedPosts("2026-04", 101L, null, 20);

        // 403 space_detail_forbidden 原样透传
        when(rankFeign.getSpaceDetail("2026-04", 999L, null, null))
                .thenThrow(new FeignDownstreamException(
                        "getSpaceDetail", 403, 403, 403, "仅可查看已加入空间详情", "space_detail_forbidden"));
        assertThatThrownBy(() -> service.getSpaceDetail("2026-04", "999", null, null))
                .isInstanceOf(DownstreamPassthroughException.class)
                .satisfies(ex -> {
                    DownstreamPassthroughException pe = (DownstreamPassthroughException) ex;
                    assertThat(pe.getHttpStatus()).isEqualTo(403);
                    assertThat(pe.getReason()).isEqualTo("space_detail_forbidden");
                });
    }
}
