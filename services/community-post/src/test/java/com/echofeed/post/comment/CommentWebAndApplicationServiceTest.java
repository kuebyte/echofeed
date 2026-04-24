package com.echofeed.post.comment;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.json.JsonUtils;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.security.web.CurrentUserArgumentResolver;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.controller.AdminCommentController;
import com.echofeed.post.comment.controller.InternalCommentController;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.dto.PinCommentReqDTO;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.enums.CommentScene;
import com.echofeed.post.comment.exception.CommentControllerAdvice;
import com.echofeed.post.comment.interceptor.CommentAuthInterceptor;
import com.echofeed.post.comment.interceptor.CommentRequestBodyLimitFilter;
import com.echofeed.post.comment.interceptor.CommentResponseSizeAdvice;
import com.echofeed.post.comment.interceptor.CommentStrictJsonMessageConverter;
import com.echofeed.post.comment.manager.CommentIdentityManager;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.echofeed.post.comment.service.AdminCommentService;
import com.echofeed.post.comment.service.CommentCommandService;
import com.echofeed.post.comment.service.CommentQueryService;
import com.echofeed.post.comment.service.CommentReminderService;
import com.echofeed.post.comment.vo.AdminAuditItemVO;
import com.echofeed.post.comment.vo.AdminCommentDetailVO;
import com.echofeed.post.comment.vo.AdminManagePageVO;
import com.echofeed.post.comment.vo.AdminMutationVO;
import com.echofeed.post.comment.vo.AdminOperationItemVO;
import com.echofeed.post.comment.vo.AdminOperationPageVO;
import com.echofeed.post.comment.vo.CommentAdminPageVO;
import com.echofeed.post.comment.vo.CommentDeletedVO;
import com.echofeed.post.comment.vo.CommentLikedVO;
import com.echofeed.post.comment.vo.CommentPageVO;
import com.echofeed.post.comment.vo.CommentPinnedVO;
import com.echofeed.post.comment.vo.CommentReadAllVO;
import com.echofeed.post.comment.vo.CommentReadVO;
import com.echofeed.post.comment.vo.CommentReminderPageVO;
import com.echofeed.post.comment.vo.CommentSummaryItemVO;
import com.echofeed.post.comment.vo.CommentSummaryVO;
import com.echofeed.post.comment.vo.CommentUnreadVO;
import com.echofeed.post.comment.vo.CommentViewVO;
import com.echofeed.post.comment.vo.DiscoverCommentCreatedVO;
import com.echofeed.post.comment.vo.DiscoverCommentLocateVO;
import com.echofeed.post.comment.vo.FeaturedAuthorVO;
import com.echofeed.post.comment.vo.FeaturedCommentCreatedVO;
import com.echofeed.post.comment.vo.FeaturedCommentListVO;
import com.echofeed.post.comment.vo.PostSettingMutationVO;
import com.echofeed.post.comment.vo.SceneSettingMutationVO;
import com.echofeed.post.comment.vo.SceneSettingVO;
import com.echofeed.post.common.AuthContext;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.config.DynamicPostConfigService;
import com.echofeed.post.manager.AccountManager;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 评论扁平 Spring MVC 控制器（11 条内部路由 + 15 条管理端路由）、{@code @Valid} + {@code JsonNullable}、
 * 声明式拦截器、严格协议校验、4 MiB 响应预算及 Micrometer 指标综合端到端测试。
 */
class CommentWebAndApplicationServiceTest {

    private static final String JWT_SECRET = "test-jwt-secret-key-for-comment-web-mvc-32chars!";
    private static final String SERVICE_TOKEN = "dev-only-change-me-internal-token";
    private static final String REQ_UUID = "550e8400-e29b-41d4-a716-446655440000";
    private static final long BIG_ID = 9_007_199_254_740_993L;

    private AccountFeignClient accountFeignClient;
    private CommentCommandService commandService;
    private CommentQueryService queryService;
    private CommentReminderService reminderService;
    private AdminCommentService adminCommentService;
    private SimpleMeterRegistry meterRegistry;
    private CommentResponseSizeAdvice responseSizeAdvice;
    private MockMvc mockMvc;

    private String userBearer;
    private String adminBearer;

    @BeforeEach
    void setUp() {
        CommunityPostProperties props = new CommunityPostProperties();
        props.getComments().getAuth().setServiceCredentials(Map.of("community-gateway", SERVICE_TOKEN));
        JwtTokenProvider jwtProvider = new JwtTokenProvider(JWT_SECRET, "echofeed-account");
        JwtTokenVerifier jwtVerifier = new JwtTokenVerifier(JWT_SECRET, "echofeed-account");
        accountFeignClient = mock(AccountFeignClient.class);
        commandService = mock(CommentCommandService.class);
        queryService = mock(CommentQueryService.class);
        reminderService = mock(CommentReminderService.class);
        adminCommentService = mock(AdminCommentService.class);
        meterRegistry = new SimpleMeterRegistry();

        InternalTokenValidator tokenValidator = new InternalTokenValidator(
                "", Map.of("community-gateway", SERVICE_TOKEN));
        AccountManager accountManager = new AccountManager(
                accountFeignClient, jwtVerifier, tokenValidator, props);
        CommentIdentityManager identityManager = new CommentIdentityManager(accountManager);
        DynamicPostConfigService dynamicConfig = new DynamicPostConfigService(props);
        CommentSettingsManager settingsManager = new CommentSettingsManager(props, dynamicConfig);
        CommentAuthInterceptor authInterceptor = new CommentAuthInterceptor(identityManager, settingsManager, meterRegistry);
        CommentControllerAdvice controllerAdvice = new CommentControllerAdvice(authInterceptor);
        responseSizeAdvice = new CommentResponseSizeAdvice(JsonUtils.defaultMapper());

        CommentStrictJsonMessageConverter strictConverter = new CommentStrictJsonMessageConverter(
                JsonUtils.defaultMapper(), settingsManager);
        MappingJackson2HttpMessageConverter standardConverter = new MappingJackson2HttpMessageConverter(
                JsonUtils.defaultMapper());

        mockMvc = MockMvcBuilders.standaloneSetup(
                        new InternalCommentController(commandService, queryService, reminderService),
                        new AdminCommentController(adminCommentService)
                )
                .addInterceptors(authInterceptor)
                .addFilters(new CommentRequestBodyLimitFilter(settingsManager))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
                .setMessageConverters(strictConverter, standardConverter)
                .setControllerAdvice(controllerAdvice, responseSizeAdvice)
                .build();

        userBearer = "Bearer " + jwtProvider.signAccessToken(1001L, "alice", "user", Duration.ofMinutes(10));
        adminBearer = "Bearer " + jwtProvider.signAccessToken(9001L, "ops", "admin", Duration.ofMinutes(10));

        VerifyTokenResultDTO verified = VerifyTokenResultDTO.builder()
                .userId(1001L)
                .username("alice")
                .nickname("爱丽丝")
                .role("user")
                .primarySpaceId(100L)
                .build();
        when(accountFeignClient.verifyToken(userBearer)).thenReturn(ApiResponse.ok(verified));
    }

    @Test
    void shouldRouteAll11InternalEndpointsWithFlatControllerAndMetrics() throws Exception {
        // 1. POST /internal/v1/community/comments (discover, 含 String 形态 64-bit ID 与跨空间 X-Space-Id)
        DiscoverCommentCreatedVO created = new DiscoverCommentCreatedVO();
        created.setCommentId(BIG_ID);
        created.setPostId(BIG_ID + 1L);
        created.setRootId(BIG_ID);
        created.setStatus("published");
        created.setScene(CommentConstants.SCENE_DISCOVER);
        when(commandService.createComment(any(CommentActor.class), eq(CommentConstants.SCENE_DISCOVER), any(), any()))
                .thenReturn(created);

        mockMvc.perform(post("/internal/v1/community/comments")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_X_SPACE_ID, "200")
                        .header(AuthContext.HEADER_SERVICE_NAME, "gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .header(AuthContext.HEADER_X_REQUEST_ID, "req-create-1")
                        .content("{\"postId\":\"" + (BIG_ID + 1L) + "\",\"parentId\":0,\"content\":\"测试评论\",\"clientRequestId\":\"" + REQ_UUID + "\",\"isAnonymous\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("SUCCESS"))
                .andExpect(jsonPath("$.requestId").value("req-create-1"))
                .andExpect(jsonPath("$.data.commentId").value(Long.toString(BIG_ID)));

        Timer createTimer = meterRegistry.find(CommentConstants.METRIC_OPERATION_DURATION)
                .tag("operation", "create").tag("scene", "discover").tag("outcome", "success").timer();
        assertNotNull(createTimer);
        assertEquals(1L, createTimer.count());

        // 1b. POST /internal/v1/community/comments?scene=featured（不要求 clientRequestId）
        FeaturedCommentCreatedVO featuredCreated = new FeaturedCommentCreatedVO();
        featuredCreated.setCommentId(777L);
        featuredCreated.setPostId(500L);
        featuredCreated.setScene(CommentConstants.SCENE_FEATURED);
        featuredCreated.setStatus("pendingSelection");
        when(commandService.createComment(any(CommentActor.class), eq(CommentConstants.SCENE_FEATURED), any(), any()))
                .thenReturn(featuredCreated);

        mockMvc.perform(post("/internal/v1/community/comments")
                        .param("scene", "featured")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content("{\"postId\":500,\"content\":\"精选发评\",\"isAnonymous\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.commentId").value("777"));

        // 2. GET /internal/v1/community/comments (discover + featured)
        CommentPageVO discoverPage = new CommentPageVO();
        discoverPage.setScene(CommentConstants.SCENE_DISCOVER);
        when(queryService.listComments(any(), eq(CommentConstants.SCENE_DISCOVER), eq(500L), eq(""), eq("")))
                .thenReturn(discoverPage);
        mockMvc.perform(get("/internal/v1/community/comments")
                        .param("postId", "500")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scene").value("discover"));

        CommentViewVO featuredView = new CommentViewVO();
        featuredView.setAnonymous(true);
        featuredView.setAuthor(FeaturedAuthorVO.builder()
                .displayName("清风漫步的星河旅人")
                .avatarUrl("https://cdn.example.com/avatars/anon-1.png")
                .build());
        FeaturedCommentListVO featuredList = new FeaturedCommentListVO();
        featuredList.setScene(CommentConstants.SCENE_FEATURED);
        featuredList.setItems(List.of(featuredView));
        featuredList.setHasMore(true);
        featuredList.setNextCursor("cur-next");
        when(queryService.listComments(any(), eq(CommentConstants.SCENE_FEATURED), eq(500L), eq(""), eq("")))
                .thenReturn(featuredList);

        mockMvc.perform(get("/internal/v1/community/comments")
                        .param("scene", "featured")
                        .param("postId", "500")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasMore").value(true))
                .andExpect(jsonPath("$.data.nextCursor").value("cur-next"))
                .andExpect(jsonPath("$.data.items[0].author.avatarUrl").value("https://cdn.example.com/avatars/anon-1.png"));

        // 3. GET /internal/v1/community/comments/replies
        when(queryService.listReplies(any(), eq(CommentConstants.SCENE_DISCOVER), eq(800L), eq(""), eq(""), eq(25)))
                .thenReturn(discoverPage);
        mockMvc.perform(get("/internal/v1/community/comments/replies")
                        .param("commentId", "800")
                        .param("pageSize", "25")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 4. POST /internal/v1/community/comments/delete
        when(commandService.deleteComment(any(), eq(CommentConstants.SCENE_DISCOVER), any()))
                .thenReturn(new CommentDeletedVO(CommentConstants.SCENE_DISCOVER, 800L, 3L));
        mockMvc.perform(post("/internal/v1/community/comments/delete")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content("{\"commentId\":\"800\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.removedPublicCount").value(3))
                .andExpect(jsonPath("$.data.status").value("deleted"));

        // 5. POST /internal/v1/community/comments/like
        when(commandService.likeComment(any(), eq(CommentConstants.SCENE_DISCOVER), any()))
                .thenReturn(new CommentLikedVO(CommentConstants.SCENE_DISCOVER, 800L, true, 12L, true));
        mockMvc.perform(post("/internal/v1/community/comments/like")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content("{\"commentId\":800,\"action\":\"like\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.likedByMe").value(true))
                .andExpect(jsonPath("$.data.likeCount").value(12));

        // 6. GET /internal/v1/community/comments/locate
        DiscoverCommentLocateVO locateRes = new DiscoverCommentLocateVO();
        locateRes.setScene(CommentConstants.SCENE_DISCOVER);
        locateRes.setTargetStatus(CommentConstants.TARGET_AVAILABLE);
        locateRes.setTargetCommentId(801L);
        when(queryService.locateComment(any(), eq(CommentConstants.SCENE_DISCOVER), eq(500L), eq(801L)))
                .thenReturn(locateRes);
        mockMvc.perform(get("/internal/v1/community/comments/locate")
                        .param("postId", "500")
                        .param("commentId", "801")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targetStatus").value("available"));

        // 7. POST /internal/v1/community/comments/summary
        CommentSummaryItemVO summaryItem = new CommentSummaryItemVO();
        summaryItem.setPostId(500L);
        when(queryService.getCommentSummary(any(), eq(CommentConstants.SCENE_DISCOVER), eq(List.of(500L, 501L))))
                .thenReturn(new CommentSummaryVO(CommentConstants.SCENE_DISCOVER, List.of(summaryItem)));
        mockMvc.perform(post("/internal/v1/community/comments/summary")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content("{\"postIds\":[500,\"501\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].postId").value("500"));

        // 8. GET /internal/v1/community/interaction-reminders
        CommentReminderPageVO reminderPage = new CommentReminderPageVO();
        reminderPage.setScene(CommentConstants.SCENE_DISCOVER);
        reminderPage.setUnreadCount(4L);
        when(reminderService.listReminders(any(), eq(CommentConstants.SCENE_DISCOVER), eq(""))).thenReturn(reminderPage);
        mockMvc.perform(get("/internal/v1/community/interaction-reminders")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(4));

        // 9. GET /internal/v1/community/interaction-reminders/unread-count
        when(reminderService.getUnreadCount(any(), eq(CommentConstants.SCENE_DISCOVER)))
                .thenReturn(new CommentUnreadVO(CommentConstants.SCENE_DISCOVER, 7L));
        mockMvc.perform(get("/internal/v1/community/interaction-reminders/unread-count")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(7));

        // 10. POST /internal/v1/community/interaction-reminders/read
        when(reminderService.markRemindersRead(any(), eq(CommentConstants.SCENE_DISCOVER), eq(List.of(10L, 11L))))
                .thenReturn(new CommentReadVO(CommentConstants.SCENE_DISCOVER, 2L, 7L));
        mockMvc.perform(post("/internal/v1/community/interaction-reminders/read")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content("{\"reminderIds\":[10,\"11\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.changedCount").value(2))
                .andExpect(jsonPath("$.data.unreadCount").value(7));

        // 11. POST /internal/v1/community/interaction-reminders/read-all（支持纯空白体）
        when(reminderService.markAllRemindersRead(any(), eq(CommentConstants.SCENE_DISCOVER)))
                .thenReturn(new CommentReadAllVO(CommentConstants.SCENE_DISCOVER, 5L, 1_700_000_000L));
        mockMvc.perform(post("/internal/v1/community/interaction-reminders/read-all")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content("   "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.changedCount").value(5));
    }

    @Test
    void shouldRouteAll15AdminEndpointsAcrossDiscoverAndFeaturedScenes() throws Exception {
        // 1. PUT /api/admin/v1/community/posts/comment-pin（JsonNullable 显式 null 取消置顶）
        when(adminCommentService.pinComment(any(), eq(CommentConstants.SCENE_DISCOVER), any()))
                .thenReturn(new CommentPinnedVO(CommentConstants.SCENE_DISCOVER, 500L, 800L, null));
        mockMvc.perform(put("/api/admin/v1/community/posts/comment-pin")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"postId\":500,\"commentId\":null,\"expectedPinnedId\":\"800\",\"clientRequestId\":\"" + REQ_UUID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.previousPinnedId").value("800"));

        ArgumentCaptor<PinCommentReqDTO> pinCaptor = ArgumentCaptor.forClass(PinCommentReqDTO.class);
        verify(adminCommentService).pinComment(any(), eq(CommentConstants.SCENE_DISCOVER), pinCaptor.capture());
        assertTrue(pinCaptor.getValue().getCommentId().isPresent());
        assertNull(pinCaptor.getValue().getCommentId().get());
        assertEquals(800L, pinCaptor.getValue().getExpectedPinnedId().get());

        // 2. GET /api/admin/v1/community/posts/comments
        CommentAdminPageVO adminPage = new CommentAdminPageVO();
        adminPage.setScene(CommentConstants.SCENE_DISCOVER);
        adminPage.setPostId(500L);
        adminPage.setPinnedCommentId(800L);
        when(adminCommentService.listPostComments(any(), eq(CommentConstants.SCENE_DISCOVER), eq(500L), eq(0L), eq(""), eq("")))
                .thenReturn(adminPage);
        mockMvc.perform(get("/api/admin/v1/community/posts/comments")
                        .param("postId", "500")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.postId").value("500"))
                .andExpect(jsonPath("$.data.pinnedCommentId").value("800"));

        // 3. POST /api/admin/v1/community/posts/comment-setting/update (featured)
        when(adminCommentService.updatePostCommentSetting(any(), eq(CommentScene.FEATURED), any()))
                .thenReturn(new PostSettingMutationVO(99L, 500L, false));
        mockMvc.perform(post("/api/admin/v1/community/posts/comment-setting/update")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"postId\":\"500\",\"enabled\":false,\"clientRequestId\":\"" + REQ_UUID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commentsEnabled").value(false));

        // 4 & 10. discover & featured /list（支持空请求体与 isFeatured 筛选）
        AdminManagePageVO managePage = new AdminManagePageVO(List.of(), 0L, 1, 20, 0L);
        when(adminCommentService.listManageComments(any(), any(CommentScene.class), any())).thenReturn(managePage);
        mockMvc.perform(post("/api/admin/v1/community/comments/list")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"isFeatured\":true,\"page\":1,\"pageSize\":20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/admin/v1/community/featured-comments/list")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 5 & 11. discover & featured /detail（含真实 auditRecords 与 recentOperations 序列化）
        AdminCommentDetailVO detail = new AdminCommentDetailVO();
        detail.setId(800L);
        AdminAuditItemVO auditItem = new AdminAuditItemVO();
        auditItem.setProvider("local");
        auditItem.setResult("pass");
        detail.setAuditRecords(List.of(auditItem));
        AdminOperationItemVO opItem = new AdminOperationItemVO();
        opItem.setId(501L);
        opItem.setAction("pin");
        detail.setRecentOperations(List.of(opItem));
        when(adminCommentService.getCommentDetail(any(), eq(CommentScene.DISCOVER), eq(800L))).thenReturn(detail);
        when(adminCommentService.getCommentDetail(any(), eq(CommentScene.FEATURED), eq(801L))).thenReturn(detail);

        mockMvc.perform(post("/api/admin/v1/community/comments/detail")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"commentId\":800}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("800"))
                .andExpect(jsonPath("$.data.auditRecords[0].provider").value("local"))
                .andExpect(jsonPath("$.data.recentOperations[0].id").value("501"));
        mockMvc.perform(post("/api/admin/v1/community/featured-comments/detail")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"commentId\":\"801\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("800"));

        // 6 & 12. discover & featured /action
        AdminMutationVO mutation = new AdminMutationVO();
        mutation.setOperationId(1001L);
        mutation.setCommentId(800L);
        mutation.setStatus("selected");
        when(adminCommentService.executeCommentAction(any(), eq(CommentScene.DISCOVER), any())).thenReturn(mutation);
        when(adminCommentService.executeCommentAction(any(), eq(CommentScene.FEATURED), any())).thenReturn(mutation);

        mockMvc.perform(post("/api/admin/v1/community/comments/action")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"commentId\":800,\"action\":\"pin\",\"clientRequestId\":\"" + REQ_UUID + "\",\"expectedPinnedCommentId\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.operationId").value("1001"));
        mockMvc.perform(post("/api/admin/v1/community/featured-comments/action")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"commentId\":\"801\",\"action\":\"select\",\"clientRequestId\":\"" + REQ_UUID + "\",\"expectedVersion\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("selected"));

        // 7 & 13. discover & featured /operations
        AdminOperationPageVO opPage = new AdminOperationPageVO(List.of(), 0L, 1, 20);
        when(adminCommentService.listCommentOperations(any(), any(CommentScene.class), any())).thenReturn(opPage);
        mockMvc.perform(post("/api/admin/v1/community/comments/operations")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"commentId\":800}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/v1/community/featured-comments/operations")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"commentId\":801,\"page\":1,\"pageSize\":10}"))
                .andExpect(status().isOk());

        // 8 & 14. discover & featured /scene-setting
        SceneSettingVO settingResp = new SceneSettingVO();
        settingResp.setScene(CommentConstants.SCENE_DISCOVER);
        settingResp.setEnabled(true);
        settingResp.setUpdatedAt(Instant.now());
        when(adminCommentService.getSceneSetting(any(), any(CommentScene.class))).thenReturn(settingResp);
        mockMvc.perform(post("/api/admin/v1/community/comments/scene-setting")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true));
        mockMvc.perform(post("/api/admin/v1/community/featured-comments/scene-setting")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{}"))
                .andExpect(status().isOk());

        // 9 & 15. discover & featured /scene-setting/update
        SceneSettingMutationVO settingMut = new SceneSettingMutationVO();
        settingMut.setOperationId(2002L);
        settingMut.setEnabled(true);
        settingMut.setNewAnonymousEnabled(true);
        settingMut.setVersion(2L);
        when(adminCommentService.updateSceneSetting(any(), any(CommentScene.class), any())).thenReturn(settingMut);
        mockMvc.perform(post("/api/admin/v1/community/comments/scene-setting/update")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"enabled\":true,\"newAnonymousEnabled\":true,\"expectedVersion\":1,\"clientRequestId\":\"" + REQ_UUID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.operationId").value("2002"));
        mockMvc.perform(post("/api/admin/v1/community/featured-comments/scene-setting/update")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"enabled\":false,\"expectedVersion\":1,\"clientRequestId\":\"" + REQ_UUID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.operationId").value("2002"));
    }

    @Test
    void shouldEnforceStrictProtocolSecurityAndBoundaryConstraints() throws Exception {
        // 1. 拒绝重复 JSON 键、未知字段（如 anonymous）、显式 null
        mockMvc.perform(post("/internal/v1/community/comments")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content("{\"postId\":1,\"postId\":2,\"content\":\"hi\",\"clientRequestId\":\"" + REQ_UUID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_INVALID_ARGUMENT));

        mockMvc.perform(post("/internal/v1/community/comments")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content("{\"postId\":1,\"content\":\"hi\",\"clientRequestId\":\"" + REQ_UUID + "\",\"anonymous\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_INVALID_ARGUMENT));

        mockMvc.perform(post("/internal/v1/community/comments")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content("{\"postId\":1,\"parentId\":null,\"content\":\"hi\",\"clientRequestId\":\"" + REQ_UUID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_INVALID_ARGUMENT));

        // 2. 拒绝置顶请求缺失必填键（@Valid + JsonNullable 区分键缺失与显式 null）
        mockMvc.perform(put("/api/admin/v1/community/posts/comment-pin")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"postId\":500,\"expectedPinnedId\":null,\"clientRequestId\":\"" + REQ_UUID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_INVALID_ARGUMENT));

        // 3. 精选场景配置更新禁止传入 newAnonymousEnabled
        when(adminCommentService.updateSceneSetting(any(), eq(CommentScene.FEATURED), any()))
                .thenThrow(CommentErrorCode.INVALID_ARGUMENT.toException());
        mockMvc.perform(post("/api/admin/v1/community/featured-comments/scene-setting/update")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"enabled\":true,\"newAnonymousEnabled\":true,\"expectedVersion\":0,\"clientRequestId\":\"" + REQ_UUID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_INVALID_ARGUMENT));

        // 4. 重复查询参数、未声明查询参数、空 scene=
        mockMvc.perform(get("/internal/v1/community/comments?postId=1&postId=2")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_INVALID_ARGUMENT));

        mockMvc.perform(get("/internal/v1/community/comments?postId=1&unknownParam=1")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_INVALID_ARGUMENT));

        mockMvc.perform(get("/internal/v1/community/comments?scene=&postId=1")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_INVALID_SCENE));

        // 5. 重复单值头拒绝；非法 X-Space-Id 返回 401 unauthenticated
        mockMvc.perform(get("/internal/v1/community/comments")
                        .param("postId", "1")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_INVALID_ARGUMENT));

        mockMvc.perform(get("/internal/v1/community/comments")
                        .param("postId", "1")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_X_SPACE_ID, "0")
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_UNAUTHENTICATED));

        // 6. 请求体超过 64 KiB 返回 413 request_too_large
        String hugeBody = "{\"postId\":1,\"content\":\"" + "a".repeat(70_000) + "\",\"clientRequestId\":\"" + REQ_UUID + "\"}";
        mockMvc.perform(post("/internal/v1/community/comments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN)
                        .content(hugeBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(413))
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_REQUEST_TOO_LARGE));

        // 7. 精选场景禁用操作（如 replies）返回 403 permission_denied
        mockMvc.perform(get("/internal/v1/community/comments/replies")
                        .param("scene", "featured")
                        .param("commentId", "10")
                        .header(AuthContext.HEADER_AUTHORIZATION, userBearer)
                        .header(AuthContext.HEADER_SERVICE_NAME, "community-gateway")
                        .header(AuthContext.HEADER_SERVICE_TOKEN, SERVICE_TOKEN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_PERMISSION_DENIED));

        // 8. 4 MiB 响应预算校验（LOCATE 返回 locate_too_complex，其余返回 500 internal_error）
        Map<String, String> oversized = Map.of("blob", "x".repeat(CommentConstants.MAX_RESPONSE_BYTES + 1024));
        BusinessException locateOver = assertThrows(BusinessException.class, () ->
                responseSizeAdvice.enforceMaxBytes(oversized, CommentOperationType.LOCATE));
        assertEquals(CommentConstants.REASON_LOCATE_TOO_COMPLEX, locateOver.getReason());
        assertEquals(400, CommentErrorCode.LOCATE_TOO_COMPLEX.resolveFor(CommentOperationType.LOCATE, null).code());

        BusinessException listOver = assertThrows(BusinessException.class, () ->
                responseSizeAdvice.enforceMaxBytes(oversized, CommentOperationType.LIST));
        assertEquals(CommentConstants.REASON_INTERNAL_ERROR, listOver.getReason());
        assertEquals(500, CommentErrorCode.INTERNAL_ERROR.resolveFor(CommentOperationType.LIST, null).code());
    }

    @Test
    void shouldResolveOperationSpecificErrorMappingsAndRecordFailureMetrics() throws Exception {
        // 1. featuredCreate 审核拒绝与结果待确认精确文案
        assertEquals("内容未通过安全检测，本帖评论机会已使用",
                CommentErrorCode.CONTENT_REJECTED.resolveFor(CommentOperationType.FEATURED_CREATE, null).message());
        assertEquals("内容未通过安全检测，请修改后重试",
                CommentErrorCode.CONTENT_REJECTED.resolveFor(CommentOperationType.CREATE, null).message());
        assertEquals("请求结果待确认，请保留原请求号与原参数确认发布结果",
                CommentErrorCode.RESULT_UNKNOWN.resolveFor(CommentOperationType.CREATE, null).message());
        assertEquals("请求结果待确认，请刷新评论列表与评论机会状态",
                CommentErrorCode.RESULT_UNKNOWN.resolveFor(CommentOperationType.FEATURED_CREATE, null).message());
        assertEquals("请求结果待确认，请刷新消息列表和未读数后再决定是否全部已读",
                CommentErrorCode.RESULT_UNKNOWN.resolveFor(CommentOperationType.MARK_ALL_READ, null).message());

        // 2. 管理端动作与详情的精确状态码映射（HTTP 端到端验证）
        when(adminCommentService.executeCommentAction(any(), eq(CommentScene.FEATURED), any()))
                .thenThrow(CommentErrorCode.POST_UNAVAILABLE.toException());
        mockMvc.perform(post("/api/admin/v1/community/featured-comments/action")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"commentId\":900,\"action\":\"select\",\"clientRequestId\":\"" + REQ_UUID + "\",\"expectedVersion\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.reason").value(CommentConstants.REASON_POST_UNAVAILABLE))
                .andExpect(jsonPath("$.message").value("帖子已不可操作，请刷新后重试"));

        when(adminCommentService.executeCommentAction(any(), eq(CommentScene.DISCOVER), any()))
                .thenThrow(CommentErrorCode.COMMENT_UNAVAILABLE.toException());
        mockMvc.perform(post("/api/admin/v1/community/comments/action")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"commentId\":901,\"action\":\"pin\",\"clientRequestId\":\"" + REQ_UUID + "\",\"expectedPinnedCommentId\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(409))
                .andExpect(jsonPath("$.message").value("评论已不可操作，请刷新后重试"));

        when(adminCommentService.getCommentDetail(any(), eq(CommentScene.DISCOVER), eq(902L)))
                .thenThrow(CommentErrorCode.COMMENT_UNAVAILABLE.toException());
        mockMvc.perform(post("/api/admin/v1/community/comments/detail")
                        .header(AuthContext.HEADER_AUTHORIZATION, adminBearer)
                        .content("{\"commentId\":902}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("评论不存在"));

        // 验证失败指标已按强类型 operation + scene + outcome + reason 记录
        Timer errTimer = meterRegistry.find(CommentConstants.METRIC_OPERATION_DURATION)
                .tag("operation", "admin_detail")
                .tag("scene", "discover")
                .tag("outcome", "error")
                .tag("reason", CommentConstants.REASON_COMMENT_UNAVAILABLE)
                .timer();
        assertNotNull(errTimer);
        assertEquals(1L, errTimer.count());
    }
}
