package com.echofeed.post.web;

import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.security.web.CurrentUserArgumentResolver;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.controller.HealthController;
import com.echofeed.post.controller.admin.AdminFeedController;
import com.echofeed.post.controller.admin.AdminPostController;
import com.echofeed.post.controller.app.PublicClueController;
import com.echofeed.post.controller.app.PublicPostController;
import com.echofeed.post.controller.app.PublicTemplateGroupController;
import com.echofeed.post.controller.internal.InternalPinController;
import com.echofeed.post.dto.post.AdminUpdatePostReqDTO;
import com.echofeed.post.dto.post.CreateOwnPostReqDTO;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.exception.PostExceptionHandler;
import com.echofeed.post.interceptor.PostAuthInterceptor;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.service.ClueService;
import com.echofeed.post.service.DictService;
import com.echofeed.post.service.FeedRebuildService;
import com.echofeed.post.service.PostCommandService;
import com.echofeed.post.service.PostDashboardService;
import com.echofeed.post.service.PostLikeService;
import com.echofeed.post.service.PostPinService;
import com.echofeed.post.service.PostQueryService;
import com.echofeed.post.service.TemplateGroupService;
import com.echofeed.post.vo.common.PageListVO;
import com.echofeed.post.vo.feed.FeedRebuildResultVO;
import com.echofeed.post.vo.post.ActiveScenePinVO;
import com.echofeed.post.vo.post.CreatePostVO;
import com.echofeed.post.vo.post.LikeResultVO;
import com.echofeed.post.vo.post.LikeStatusMapVO;
import com.echofeed.post.vo.post.PostDetailVO;
import com.echofeed.post.vo.post.PostPublicAuthorVO;
import com.echofeed.post.vo.templategroup.TemplateGroupVO;
import com.echofeed.post.vo.templategroup.TemplateItemVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openapitools.jackson.nullable.JsonNullableModule;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 帖子、线索、模板组、内部置顶、C 端点赞安全收紧与管理端统一拦截器鉴权 MockMvc 切片测试。
 */
@ExtendWith(MockitoExtension.class)
class PostWebSliceTest {

    private static final String JWT_SECRET = "dev-only-change-me-jwt-secret-32chars";
    private static final String JWT_ISSUER = "echofeed-account";
    private static final String INTERNAL_TOKEN = "dev-only-change-me-internal-token";

    @Mock
    private PostCommandService postCommandService;
    @Mock
    private PostQueryService postQueryService;
    @Mock
    private PostPinService postPinService;
    @Mock
    private PostDashboardService postDashboardService;
    @Mock
    private PostLikeService postLikeService;
    @Mock
    private ClueService clueService;
    @Mock
    private TemplateGroupService templateGroupService;
    @Mock
    private FeedRebuildService feedRebuildService;

    private JwtTokenProvider jwtTokenProvider;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        jwtTokenProvider = new JwtTokenProvider(JWT_SECRET, JWT_ISSUER);
        JwtTokenVerifier jwtTokenVerifier = new JwtTokenVerifier(JWT_SECRET, JWT_ISSUER);
        InternalTokenValidator internalTokenValidator = new InternalTokenValidator(
                INTERNAL_TOKEN,
                Map.of("community-gateway", INTERNAL_TOKEN)
        );
        CommunityPostProperties props = new CommunityPostProperties();
        props.getComments().getAuth().setServiceCredentials(Map.of("community-gateway", INTERNAL_TOKEN));
        AccountManager accountManager = new AccountManager(
                null, jwtTokenVerifier, internalTokenValidator, props);

        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JsonNullableModule());

        mockMvc = MockMvcBuilders.standaloneSetup(
                        new HealthController(),
                        new PublicPostController(postCommandService, postQueryService, postLikeService),
                        new AdminPostController(
                                postCommandService, postQueryService, postPinService, postDashboardService, new DictService()),
                        new InternalPinController(postPinService),
                        new PublicClueController(clueService),
                        new PublicTemplateGroupController(templateGroupService),
                        new AdminFeedController(feedRebuildService)
                )
                .addInterceptors(new PostAuthInterceptor(accountManager))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
                .setControllerAdvice(new PostExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    @Test
    void healthzReturnsStandardApiResponseEnvelope() throws Exception {
        mockMvc.perform(get("/healthz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.response_time").isNumber());
    }

    @Test
    void publicPostDetailSupportsBothIdAndPostIdAndStringIds() throws Exception {
        PostDetailVO vo = new PostDetailVO();
        vo.setId(9007199254740991L);
        vo.setPostId(9007199254740991L);
        vo.setTitle("兼容性验证");
        vo.setSourceSpaceId(88L);
        vo.setSourceSpace("架构空间");
        PostPublicAuthorVO author = new PostPublicAuthorVO();
        author.setDisplayName("匿名用户");
        author.setAvatar("/assets/anonymous-user.svg");
        author.setSelf(false);
        vo.setAuthor(author);
        when(postQueryService.getPublicPostDetail(9007199254740991L, 0L, 0L)).thenReturn(vo);

        mockMvc.perform(get("/api/v1/posts/detail").param("post_id", "9007199254740991"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value("9007199254740991"))
                .andExpect(jsonPath("$.data.source_space_id").value("88"))
                .andExpect(jsonPath("$.data.author.displayName").value("匿名用户"))
                .andExpect(jsonPath("$.data.author.avatar").value("/assets/anonymous-user.svg"))
                .andExpect(jsonPath("$.data.author.isSelf").value(false))
                .andExpect(jsonPath("$.data.author.display_name").doesNotExist())
                .andExpect(jsonPath("$.data.author.is_self").doesNotExist())
                .andExpect(jsonPath("$.data.author.space_id").doesNotExist())
                .andExpect(jsonPath("$.data.author.space_name").doesNotExist());

        mockMvc.perform(post("/api/v1/posts/detail")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"9007199254740991\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("兼容性验证"));
    }

    @Test
    void publicLikeEndpointsRejectUnverifiedUserIdAndAllowJwtOrVerifiedGateway() throws Exception {
        String userToken = jwtTokenProvider.signAccessToken(2001L, "alice", "user", Duration.ofHours(1));

        // 1. 仅传裸 X-User-Id 或 Body user_id（无 JWT / 无内部凭证）-> 严格返回 401 (code 101)
        mockMvc.perform(post("/api/v1/posts/like")
                        .header("X-User-Id", "2001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"5001\",\"user_id\":\"2001\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101));

        mockMvc.perform(post("/api/v1/posts/unlike")
                        .header("X-User-Id", "2001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"5001\",\"user_id\":\"2001\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101));

        mockMvc.perform(post("/api/v1/posts/like-status")
                        .header("X-User-Id", "2001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_ids\":[\"5001\"],\"user_id\":\"2001\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101));

        // 2. 携带合法 JWT -> 放行，且严格使用 JWT 中的 userId=2001
        when(postLikeService.likePost(5001L, 2001L, 0))
                .thenReturn(new LikeResultVO(true, true, false, false, 0, 1, 1));
        mockMvc.perform(post("/api/v1/posts/like")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"5001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.liked").value(true));

        // 3. 携带合法内部凭证 + X-User-Id -> 放行（供网关验签后透传）
        when(postLikeService.batchLikeStatus(List.of(5001L), 2002L))
                .thenReturn(new LikeStatusMapVO(Map.of("5001", true)));
        mockMvc.perform(post("/api/v1/posts/like-status")
                        .header("X-Internal-Token", INTERNAL_TOKEN)
                        .header("X-User-Id", "2002")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_ids\":[\"5001\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.liked_map.5001").value(true));
    }

    @Test
    void publicCreateOwnPostDtoIsolatesOperationalFields() throws Exception {
        String userToken = jwtTokenProvider.signAccessToken(2001L, "alice", "user", Duration.ofHours(1));
        when(postCommandService.createOwnPost(any(), eq(2001L), eq("user"), anyLong(), any(), anyString()))
                .thenReturn(CreatePostVO.of(100L, 100L, true));

        // 即使恶意传入 is_pinned / is_featured / target_audience / base_like_count，C 端 DTO 物理忽略不透传
        mockMvc.perform(post("/api/v1/posts/create")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"合法标题\",\"content\":\"正文\",\"is_pinned\":true,\"is_featured\":true,\"target_audience\":[2],\"base_like_count\":999}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value("100"));

        ArgumentCaptor<CreateOwnPostReqDTO> cap = ArgumentCaptor.forClass(CreateOwnPostReqDTO.class);
        verify(postCommandService).createOwnPost(cap.capture(), eq(2001L), eq("user"), anyLong(), any(), anyString());
        assertEquals("合法标题", cap.getValue().getTitle());
    }

    @Test
    void publicClueRejectsNullOrStringAnonymousEnabled() throws Exception {
        mockMvc.perform(post("/api/v1/clues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_id\":\"101\",\"intent_tags\":[\"1\"],\"description\":\"desc\",\"contact_type\":1,\"contact_value\":\"13800000000\",\"anonymousEnabled\":null}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(100));

        mockMvc.perform(post("/api/v1/clues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_id\":\"101\",\"intent_tags\":[\"1\"],\"description\":\"desc\",\"contact_type\":1,\"contact_value\":\"13800000000\",\"anonymousEnabled\":\"true\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(100));

        when(clueService.submitClue(any(), eq(101L), anyLong())).thenReturn(7001L);
        mockMvc.perform(post("/api/v1/clues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_id\":\"101\",\"intent_tags\":[\"1\"],\"description\":\"desc\",\"contact_type\":1,\"contact_value\":\"13800000000\",\"anonymousEnabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.id").value("7001"))
                .andExpect(jsonPath("$.data.anonymousEnabled").value(true));
    }

    @Test
    void publicTemplateGroupsGetEndpointFiltersByAudience() throws Exception {
        TemplateGroupVO group = new TemplateGroupVO();
        group.setId(5001L);
        group.setName("夏日主题");
        group.setTargetAudience(1L);
        group.setItems(List.of(new TemplateItemVO(6001L, "https://cdn.example.com/t1.png", 1L)));
        when(templateGroupService.getAvailableByAudience(1)).thenReturn(List.of(group));

        mockMvc.perform(get("/api/v1/template-groups").param("target_audience", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.list[0].id").value("5001"))
                .andExpect(jsonPath("$.data.list[0].items[0].id").value("6001"));
    }

    @Test
    void adminEndpointsEnforceAdminJwtPreserveSingularDictRouteAndDetectBaseLikeCount() throws Exception {
        String userToken = jwtTokenProvider.signAccessToken(1002L, "bob", "user", Duration.ofHours(1));
        String adminToken = jwtTokenProvider.signAccessToken(1001L, "root", "admin", Duration.ofHours(1));

        // 缺少 JWT -> 401
        mockMvc.perform(post("/api/admin/v1/posts/list")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101));

        // 普通用户 JWT -> 403
        mockMvc.perform(post("/api/admin/v1/posts/list")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(102));

        // 管理员 JWT -> 200
        when(postQueryService.listAdminPosts(any())).thenReturn(PageListVO.empty());
        mockMvc.perform(post("/api/admin/v1/posts/list")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 完整保留单数历史路由 /api/admin/v1/post/batch_dict_tree
        mockMvc.perform(post("/api/admin/v1/post/batch_dict_tree")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta_dict_types\":[\"source_type_enum\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.source_type_enum").isArray());

        // 管理端 update 无需 JsonNode，准确识别显式传入 base_like_count（含 null）并触发业务错误码
        doAnswer(inv -> {
            AdminUpdatePostReqDTO req = inv.getArgument(1);
            if (req.isBaseLikeCountProvided()) {
                throw new BusinessException(PostErrorCode.POST_BASE_LIKE_IMMUTABLE);
            }
            return null;
        }).when(postCommandService).updateAdminPost(eq(801L), any(AdminUpdatePostReqDTO.class), eq(1001L));

        mockMvc.perform(post("/api/admin/v1/posts/update")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"801\",\"base_like_count\":null}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(PostErrorCode.POST_BASE_LIKE_IMMUTABLE.getCode()));

        mockMvc.perform(post("/api/admin/v1/posts/update")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"801\",\"title\":\"允许修改标题\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        ArgumentCaptor<AdminUpdatePostReqDTO> updateCaptor = ArgumentCaptor.forClass(AdminUpdatePostReqDTO.class);
        verify(postCommandService, org.mockito.Mockito.times(2))
                .updateAdminPost(eq(801L), updateCaptor.capture(), eq(1001L));
        assertTrue(updateCaptor.getAllValues().get(0).isBaseLikeCountProvided());
        assertFalse(updateCaptor.getAllValues().get(1).isBaseLikeCountProvided());

        // Feed 重建管理接口校验 admin JWT
        when(feedRebuildService.isValidScene("discover")).thenReturn(true);
        when(feedRebuildService.rebuildScene("discover"))
                .thenReturn(new FeedRebuildResultVO("discover", 10, 10, 10, 42));
        mockMvc.perform(post("/api/admin/v1/feed/rebuild")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scene\":\"discover\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true))
                .andExpect(jsonPath("$.data.scene").value("discover"))
                .andExpect(jsonPath("$.data.result.scanned_posts").value(10));
    }

    @Test
    void internalPinsActiveValidatesServiceHeadersAndGatewayAlias() throws Exception {
        // 缺失服务头 -> 401
        mockMvc.perform(get("/internal/v1/community/pins/active").param("scene", "discover"))
                .andExpect(status().isUnauthorized());

        // 错误 Token -> 403
        mockMvc.perform(get("/internal/v1/community/pins/active")
                        .param("scene", "discover")
                        .header("X-Service-Name", "gateway")
                        .header("X-Service-Token", "wrong-token"))
                .andExpect(status().isForbidden());

        // 合法服务头（兼容 gateway 别名）-> 200
        when(postPinService.listActiveScenePins("discover")).thenReturn(List.of(
                new ActiveScenePinVO(801L, "discover", "strong", 1700000000L, 1700100000L)
        ));
        mockMvc.perform(get("/internal/v1/community/pins/active")
                        .param("scene", "discover")
                        .header("X-Service-Name", "gateway")
                        .header("X-Service-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].post_id").value("801"))
                .andExpect(jsonPath("$.data.list[0].post_record_id").value("801"));

        // 共享 X-Internal-Token 同样放行
        mockMvc.perform(get("/internal/v1/community/pins/active")
                        .param("scene", "discover")
                        .header("X-Internal-Token", INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].post_id").value("801"));
    }
}
