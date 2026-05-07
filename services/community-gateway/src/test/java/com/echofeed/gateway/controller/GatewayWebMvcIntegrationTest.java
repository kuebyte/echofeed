package com.echofeed.gateway.controller;

import com.echofeed.api.pool.client.CommunityPoolFeignClient;
import com.echofeed.api.pool.dto.ClickedPostsResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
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
import com.echofeed.api.post.dto.comment.CreateCommentRequest;
import com.echofeed.api.post.dto.common.CommentApiResponse;
import com.echofeed.api.post.dto.common.PostApiResponse;
import com.echofeed.api.post.dto.common.SuccessResponse;
import com.echofeed.api.post.dto.post.ActivePinsResponse;
import com.echofeed.api.post.dto.post.CreatePostResponse;
import com.echofeed.api.post.dto.post.LikeResultDTO;
import com.echofeed.api.post.dto.post.PostDetailBatchResponse;
import com.echofeed.api.post.dto.post.PostDetailDTO;
import com.echofeed.api.post.dto.post.PostPublicAuthorDTO;
import com.echofeed.api.post.dto.post.TagDTO;
import com.echofeed.api.post.dto.post.UpdateOwnPostRequest;
import com.echofeed.api.post.dto.rank.CreatorScoreItemDTO;
import com.echofeed.api.post.dto.rank.FeaturedPostsResponseDTO;
import com.echofeed.api.post.dto.rank.RankedSpaceDTO;
import com.echofeed.api.post.dto.rank.ScoreRulesResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceDetailResponseDTO;
import com.echofeed.api.post.dto.rank.SpaceRankResponseDTO;
import com.echofeed.api.post.dto.tag.TagTreeNodeDTO;
import com.echofeed.api.post.dto.tag.TagTreeResponse;
import com.echofeed.api.post.dto.template.TemplateGroupListResponse;
import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.api.account.dto.UserSpacesResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.dao.GatewayRedisDao;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 网关端到端 WebMvc 全链路集成测试：
 * 仅 Mock 外部依赖边界（7 个 OpenFeign 客户端与 Redis DAO），完整验证全部 32 条业务路由 + {@code /healthz}、
 * 鉴权拦截器、频道准入门禁、评论开关门禁、Bean Validation 400、CORS、64 位 StringID 与跨空间互动提醒契约。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.autoconfigure.exclude=org.redisson.spring.starter.RedissonAutoConfigurationV2,org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,io.github.kuebyte.base.redis.autoconfigure.BaseRedisAutoConfiguration"
        }
)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GatewayWebMvcIntegrationTest {

    private static final String TEST_DCC_PROPERTY_SOURCE = "test-gateway-dcc";
    private static final long ALICE_UID = 9007199254740991L;
    private static final long BOB_UID = 9007199254740992L;
    private static final long CAROL_UID = 9007199254740988L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GatewayDynamicConfigService dynamicConfig;

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @MockitoBean
    private AccountFeignClient accountFeignClient;

    @MockitoBean
    private CommunityPoolFeignClient poolFeignClient;

    @MockitoBean
    private CommunityPostFeignClient postFeignClient;

    @MockitoBean
    private CommunityPinFeignClient pinFeignClient;

    @MockitoBean
    private CommunityPostProxyFeignClient postProxyFeignClient;

    @MockitoBean
    private CommunityCommentFeignClient commentFeignClient;

    @MockitoBean
    private ContributionRankFeignClient contributionRankFeignClient;

    @MockitoBean
    private GatewayRedisDao redisDao;

    @BeforeEach
    void resetDefaults() {
        applyDynamicConfigYaml("""
                echofeed:
                  dcc:
                    gateway:
                      community:
                        default_scene: discover
                        valid_scenes: [discover, featured]
                        pin_v2_enabled: true
                        disable_scene_policy: false
                        entry:
                          enabled: true
                          title: 发现广场
                          space_whitelist_ids: []
                          new_tag_online_start_unix: 0
                          new_tag_global_offline_unix: 1999999999
                      channels:
                        discover:
                          page_size_default: 20
                          page_size_max: 50
                          like_rate_limit_per_minute: 60
                        featured:
                          page_size_default: 10
                          page_size_max: 24
                          like_rate_limit_per_minute: 2
                      fallback:
                        enabled: true
                        use_local_cache: false
                        post_all_fallback_enabled: true
                      admission:
                        enabled: false
                        user_space_cache_ttl: 60
                        channels:
                          discover:
                            comments_enabled: true
                          featured:
                            comments_enabled: true
                """);

        when(accountFeignClient.verifyToken("Bearer valid-user-token"))
                .thenReturn(ApiResponse.ok(VerifyTokenResultDTO.builder()
                        .userId(ALICE_UID).username("alice").nickname("爱丽丝")
                        .avatarUrl("https://img/a.png").role("creator").primarySpaceId(101L)
                        .build()));
        when(accountFeignClient.verifyToken("Bearer scene-user-token"))
                .thenReturn(ApiResponse.ok(VerifyTokenResultDTO.builder()
                        .userId(BOB_UID).username("bob").nickname("鲍勃")
                        .avatarUrl("https://img/b.png").role("creator").primarySpaceId(101L)
                        .build()));
        when(accountFeignClient.verifyToken("Bearer batch-check-token"))
                .thenReturn(ApiResponse.ok(VerifyTokenResultDTO.builder()
                        .userId(CAROL_UID).username("carol").nickname("卡罗尔")
                        .avatarUrl("https://img/c.png").role("creator").primarySpaceId(101L)
                        .build()));
        when(accountFeignClient.verifyToken("Bearer invalid-token"))
                .thenThrow(new FeignDownstreamException("verifyToken", 401, 401, 401, "invalid signature", "unauthorized"));

        when(accountFeignClient.getUserSpaces(anyLong()))
                .thenReturn(ApiResponse.ok(UserSpacesResponse.builder()
                        .userId(ALICE_UID)
                        .spaces(List.of(UserSpaceMembershipDTO.builder().spaceId(101L).build()))
                        .build()));

        when(redisDao.readSessionExposed(anyString())).thenReturn(Set.of());
        when(pinFeignClient.listActivePins(anyString()))
                .thenReturn(ApiResponse.ok(ActivePinsResponse.builder().scene("discover").list(List.of()).build()));
    }

    @Test
    void healthzAndCorsPreflightWorkWithoutAuth() throws Exception {
        mockMvc.perform(get("/healthz"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"))
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"));

        mockMvc.perform(options("/api/v1/community/feed"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));

        String origin = "http://localhost:5173";
        mockMvc.perform(get("/healthz").header("Origin", origin))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        mockMvc.perform(options("/api/v1/community/feed")
                        .header("Origin", origin)
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("GET")))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("Authorization")));
    }

    @Test
    void optionalAuthAllowsGuestFeedAndRejectsInvalidBearerToken() throws Exception {
        long postId = 9007199254740993L;
        when(poolFeignClient.queryInvertedIndex(anyString(), eq("discover"), anyInt()))
                .thenReturn(ApiResponse.ok(InvertedIndexResponse.builder().postIds(List.of(postId)).total(1).build()));
        when(poolFeignClient.batchGetDiscoverForwardIndex(any()))
                .thenReturn(ApiResponse.ok(DiscoverForwardIndexBatchResponse.builder()
                        .items(List.of(DiscoverForwardIndexItemDTO.builder()
                                .postId(postId).status("0").title("发现流示例帖").publishTime(1_700_000_000L).updatedAt(1_700_000_000L).build()))
                        .build()));
        when(postFeignClient.batchGetPostDetails(any()))
                .thenReturn(PostApiResponse.<PostDetailBatchResponse>builder()
                        .code(0).message("ok")
                        .data(PostDetailBatchResponse.builder().list(List.of(samplePostDetail(postId))).build())
                        .build());

        // 1. 游客态访问公开 discover Feed，64 位 ID 统一字符串化输出
        mockMvc.perform(get("/api/v1/community/feed").param("scene", "discover"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.list[0].id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.list[0].post_id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.list[0].source_space_id").value("101"))
                .andExpect(jsonPath("$.data.list[0].tags[0].id").value("80001"))
                .andExpect(jsonPath("$.data.list[0].isSelf").value(false));

        // 2. 携带非法 Token 访问公开 Feed -> 拒绝并返回 status=401, code=101, reason=unauthorized
        mockMvc.perform(get("/api/v1/community/feed")
                        .header("Authorization", "Bearer invalid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(101))
                .andExpect(jsonPath("$.reason").value("unauthorized"));

        // 3. 登录态 discover 缺省 session_id -> 400 invalid_params
        mockMvc.perform(get("/api/v1/community/feed")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value("invalid_params"));

        // 4. featured 场景输出强类型 FeaturedFeedCardVO（含 detail_url 与 comments_enabled）
        when(poolFeignClient.queryInvertedIndex(anyString(), eq("featured"), anyInt()))
                .thenReturn(ApiResponse.ok(InvertedIndexResponse.builder().postIds(List.of(postId)).total(1).build()));
        when(poolFeignClient.batchGetFeaturedForwardIndex(any()))
                .thenReturn(ApiResponse.ok(FeaturedForwardIndexBatchResponse.builder()
                        .items(List.of(FeaturedForwardIndexItemDTO.builder()
                                .postId(postId).postStatus(1).publishedAt(1_700_000_000L).updatedAt(1_700_000_000L).likeCount(12).build()))
                        .build()));
        mockMvc.perform(get("/api/v1/community/feed").param("scene", "featured"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.list[0].detail_url").value("http://127.0.0.1:3000/posts/9007199254740993?post_type=1"))
                .andExpect(jsonPath("$.data.list[0].comments_enabled").value(true));
    }

    @Test
    void channelAdmissionAndCommentGateEnforceRulesAndAllowInteractionReminders() throws Exception {
        // 1. 白名单门禁 -> 423 whitelist_blocked
        applyDynamicConfigYaml("""
                echofeed:
                  dcc:
                    gateway:
                      admission:
                        enabled: true
                        channels:
                          discover:
                            whitelist_enabled: true
                            space_whitelist_ids: [999]
                            comments_enabled: true
                """);
        mockMvc.perform(get("/api/v1/community/entry")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(423))
                .andExpect(jsonPath("$.code").value(423))
                .andExpect(jsonPath("$.reason").value("whitelist_blocked"));

        // 2. 全天时段门禁 -> 403 time_locked；豁免空间放行
        applyDynamicConfigYaml("""
                echofeed:
                  dcc:
                    gateway:
                      admission:
                        enabled: true
                        channels:
                          discover:
                            time_range_enabled: true
                            control_time_start: 0
                            control_time_end: 1440
                            exempt_space_ids: [777]
                            comments_enabled: true
                """);
        mockMvc.perform(get("/api/v1/community/entry")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.reason").value("time_locked"))
                .andExpect(jsonPath("$.data.next_open_at").value("24:00"));

        when(redisDao.getCommunityClicked(anyLong(), anyString())).thenReturn(0L);
        mockMvc.perform(get("/api/v1/community/entry")
                        .header("Authorization", "Bearer valid-user-token")
                        .header("X-Space-Id", "777"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.show_entry").value(true));

        // 3. 每日浏览时长上限 -> 429 duration_exceeded
        applyDynamicConfigYaml("""
                echofeed:
                  dcc:
                    gateway:
                      admission:
                        enabled: true
                        channels:
                          featured:
                            daily_duration_limit_enabled: true
                            daily_duration_limit_seconds: 1800
                            comments_enabled: true
                """);
        when(redisDao.getUserBrowseDurationForScene("featured", ALICE_UID)).thenReturn(1900);
        when(redisDao.getUserBrowseDurationUpdatedAtForScene("featured", ALICE_UID)).thenReturn(1_700_000_000L);
        mockMvc.perform(get("/api/v1/community/entry")
                        .param("scene", "featured")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.reason").value("duration_exceeded"))
                .andExpect(jsonPath("$.data.accumulated_seconds").value(1900));

        // 4. 评论开关关闭门禁：POST /comments 被 403 comments_disabled 拦截，
        // 但本人删评（POST /comments/delete）与 4 个互动提醒接口（commentGate=false，含跨空间 X-Space-Id）全部正常放行！
        applyDynamicConfigYaml("""
                echofeed:
                  dcc:
                    gateway:
                      admission:
                        enabled: true
                        channels:
                          discover:
                            comments_enabled: false
                """);
        mockMvc.perform(post("/api/v1/community/comments")
                        .param("scene", "discover")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"postId\":\"9007199254740993\",\"content\":\"test\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.reason").value("comments_disabled"));

        when(commentFeignClient.deleteComment(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentDeletedDTO>builder()
                        .code(0).message("ok")
                        .data(CommentDeletedDTO.builder().commentId(9007199254740999L).status("deleted").build())
                        .build());
        mockMvc.perform(post("/api/v1/community/comments/delete")
                        .param("scene", "discover")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"commentId\":\"9007199254740999\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.commentId").value("9007199254740999"));

        when(commentFeignClient.listInteractionReminders(any()))
                .thenReturn(CommentApiResponse.<CommentReminderPageDTO>builder()
                        .code(0).message("ok").data(CommentReminderPageDTO.builder().items(List.of()).build()).build());
        when(commentFeignClient.getUnreadReminderCount("discover"))
                .thenReturn(CommentApiResponse.<CommentUnreadCountDTO>builder()
                        .code(0).message("ok").data(CommentUnreadCountDTO.builder().unreadCount(2).build()).build());
        when(commentFeignClient.markRemindersRead(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentReadResultDTO>builder()
                        .code(0).message("ok").data(CommentReadResultDTO.builder().scene("discover").changedCount(1).unreadCount(1).build()).build());
        when(commentFeignClient.markAllRemindersRead(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentReadAllResultDTO>builder()
                        .code(0).message("ok").data(CommentReadAllResultDTO.builder().scene("discover").changedCount(1).completedAt(1_700_000_000L).build()).build());

        // 跨空间 X-Space-Id=999 同样不返回 403
        mockMvc.perform(get("/api/v1/community/interaction-reminders")
                        .header("Authorization", "Bearer valid-user-token")
                        .header("X-Space-Id", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/v1/community/interaction-reminders/unread-count")
                        .header("Authorization", "Bearer valid-user-token")
                        .header("X-Space-Id", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(2));
        mockMvc.perform(post("/api/v1/community/interaction-reminders/read")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reminderIds\":[\"3001\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/v1/community/interaction-reminders/read-all")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void postCrudLikeTagsTemplatesValidationAndBrowseDurationMatchContract() throws Exception {
        long postId = 9007199254740995L;

        // 1. 未登录发帖拒绝 + Bean Validation 400（title 超长 201 字符触发 @Valid @Size）
        mockMvc.perform(post("/api/v1/community/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"t\",\"content\":\"c\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(101));

        mockMvc.perform(post("/api/v1/community/posts")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + "a".repeat(201) + "\",\"content\":\"正文\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value("invalid_params"));

        // 2. 发帖 / 编辑（路径 ID 注入）/ 删帖 / 单帖详情
        when(postProxyFeignClient.createOwnPost(eq("idem-1"), any()))
                .thenReturn(PostApiResponse.<CreatePostResponse>builder()
                        .code(0).message("ok")
                        .data(CreatePostResponse.builder().id(postId).postId(postId).created(true).build())
                        .build());
        mockMvc.perform(post("/api/v1/community/posts")
                        .header("Authorization", "Bearer valid-user-token")
                        .header("X-Idempotency-Key", "idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"新帖\",\"content\":\"正文\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.post_id").value("9007199254740995"));

        ArgumentCaptor<UpdateOwnPostRequest> updateCaptor = ArgumentCaptor.forClass(UpdateOwnPostRequest.class);
        when(postProxyFeignClient.updateOwnPost(updateCaptor.capture()))
                .thenReturn(PostApiResponse.<SuccessResponse>builder()
                        .code(0).message("ok").data(SuccessResponse.builder().success(true).build()).build());
        mockMvc.perform(put("/api/v1/community/posts/9007199254740995")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"修改标题\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true));
        assertThat(updateCaptor.getValue().getId()).isEqualTo(postId);

        when(postProxyFeignClient.deleteOwnPost(any()))
                .thenReturn(PostApiResponse.<SuccessResponse>builder()
                        .code(0).message("ok").data(SuccessResponse.builder().success(true).build()).build());
        mockMvc.perform(delete("/api/v1/community/posts/9007199254740995")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true));

        when(postProxyFeignClient.getPostDetail(eq(postId), eq(null)))
                .thenReturn(PostApiResponse.<PostDetailDTO>builder()
                        .code(0).message("ok").data(samplePostDetail(postId)).build());
        mockMvc.perform(get("/api/v1/community/posts/9007199254740995"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("9007199254740995"));

        // 3. 点赞（@Valid 缺失 action -> 400；discover 整数；路径别名；featured 格式化与限流 405）
        mockMvc.perform(post("/api/v1/community/posts/like")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"9007199254740995\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value("invalid_params"));

        when(postFeignClient.likePost(any()))
                .thenReturn(PostApiResponse.<LikeResultDTO>builder()
                        .code(0).message("ok")
                        .data(LikeResultDTO.builder().success(true).alreadyLiked(false).displayLikeCount(12500).status(0).build())
                        .build());
        mockMvc.perform(post("/api/v1/community/posts/like")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"9007199254740995\",\"action\":\"like\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.is_liked").value(true))
                .andExpect(jsonPath("$.data.display_like_count").value(12500));

        mockMvc.perform(post("/api/v1/community/posts/9007199254740995/like")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"like\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.is_liked").value(true));

        // 4. 标签名称去重 + 模板组双入口 + 入口点击 + 浏览时长
        when(postFeignClient.getTagsTree(any()))
                .thenReturn(PostApiResponse.<TagTreeResponse>builder()
                        .code(0).message("ok")
                        .data(TagTreeResponse.builder().list(List.of(
                                TagTreeNodeDTO.builder().id(9007199254740992L).name("技术").build(),
                                TagTreeNodeDTO.builder().id(9007199254740999L).name("技术").build(),
                                TagTreeNodeDTO.builder().id(9007199254740993L).name("生活").build()
                        )).build())
                        .build());
        mockMvc.perform(get("/api/v1/community/tags/names").param("target_audience", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.names.length()").value(2))
                .andExpect(jsonPath("$.data.names[0].id").value("9007199254740992"));

        when(postProxyFeignClient.getAvailableTemplateGroups(any()))
                .thenReturn(PostApiResponse.<TemplateGroupListResponse>builder()
                        .code(0).message("ok").data(TemplateGroupListResponse.builder().list(List.of()).build()).build());
        mockMvc.perform(get("/api/v1/community/template-groups").param("target_audience", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list").isArray());
        mockMvc.perform(post("/api/v1/community/template-groups/available")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target_audience\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list").isArray());

        mockMvc.perform(post("/api/v1/community/entry/click")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(true));

        when(redisDao.getUserBrowseDurationForScene("featured", ALICE_UID)).thenReturn(300);
        when(redisDao.getUserBrowseDurationUpdatedAtForScene("featured", ALICE_UID)).thenReturn(1_700_000_100L);
        mockMvc.perform(get("/api/v1/community/browse-duration")
                        .param("scene", "featured")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accumulated_seconds").value(300))
                .andExpect(jsonPath("$.data.allowed").value(true));

        // 5. featured 点赞格式化计数与每分钟限流（like_rate_limit_per_minute=2）
        when(poolFeignClient.batchGetFeaturedForwardIndex(any()))
                .thenReturn(ApiResponse.ok(FeaturedForwardIndexBatchResponse.builder()
                        .items(List.of(FeaturedForwardIndexItemDTO.builder().postId(postId).postStatus(1).build()))
                        .build()));
        mockMvc.perform(post("/api/v1/community/posts/like")
                        .param("scene", "featured")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"9007199254740995\",\"action\":\"like\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.display_like_count").value("1w+"));
        mockMvc.perform(post("/api/v1/community/posts/like")
                        .param("scene", "featured")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"9007199254740995\",\"action\":\"like\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/v1/community/posts/like")
                        .param("scene", "featured")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"9007199254740995\",\"action\":\"like\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(405))
                .andExpect(jsonPath("$.reason").value("like_rate_limit"));
    }

    @Test
    void all11CommentEndpointsErrorSemanticsAndRequestSizeLimitMatchContract() throws Exception {
        ArgumentCaptor<CreateCommentRequest> createCaptor = ArgumentCaptor.forClass(CreateCommentRequest.class);
        when(commentFeignClient.createComment(eq("discover"), createCaptor.capture()))
                .thenReturn(CommentApiResponse.<CommentCreatedDTO>builder()
                        .code(0).message("ok")
                        .data(CommentCreatedDTO.builder().commentId(9007199254740999L).build())
                        .build());
        when(commentFeignClient.listComments(any()))
                .thenReturn(CommentApiResponse.<CommentListResponse>builder()
                        .code(0).message("ok").data(CommentListResponse.builder().build()).build());
        when(commentFeignClient.listReplies(any()))
                .thenReturn(CommentApiResponse.<CommentPageDTO>builder()
                        .code(0).message("ok").data(CommentPageDTO.builder().build()).build());
        when(commentFeignClient.likeComment(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentLikedDTO>builder()
                        .code(0).message("ok").data(CommentLikedDTO.builder().build()).build());
        when(commentFeignClient.locateComment(any()))
                .thenReturn(CommentApiResponse.<CommentLocateResultDTO>builder()
                        .code(0).message("ok").data(CommentLocateResultDTO.builder().build()).build());
        when(commentFeignClient.getCommentSummary(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentSummaryResponse>builder()
                        .code(0).message("ok").data(CommentSummaryResponse.builder().build()).build());
        when(commentFeignClient.deleteComment(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentDeletedDTO>builder()
                        .code(0).message("ok").data(CommentDeletedDTO.builder().build()).build());
        when(commentFeignClient.listInteractionReminders(any()))
                .thenReturn(CommentApiResponse.<CommentReminderPageDTO>builder()
                        .code(0).message("ok").data(CommentReminderPageDTO.builder().build()).build());
        when(commentFeignClient.getUnreadReminderCount("discover"))
                .thenReturn(CommentApiResponse.<CommentUnreadCountDTO>builder()
                        .code(0).message("ok").data(CommentUnreadCountDTO.builder().unreadCount(1).build()).build());
        when(commentFeignClient.markRemindersRead(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentReadResultDTO>builder()
                        .code(0).message("ok").data(CommentReadResultDTO.builder().build()).build());
        when(commentFeignClient.markAllRemindersRead(eq("discover"), any()))
                .thenReturn(CommentApiResponse.<CommentReadAllResultDTO>builder()
                        .code(0).message("ok").data(CommentReadAllResultDTO.builder().build()).build());

        mockMvc.perform(post("/api/v1/community/comments").header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"postId\":\"9007199254740993\",\"content\":\"hi\",\"ext\":\"v\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.commentId").value("9007199254740999"));
        assertThat(createCaptor.getValue().getPostId()).isEqualTo(9007199254740993L);
        assertThat(createCaptor.getValue().getExtraFields()).containsEntry("ext", "v");

        mockMvc.perform(get("/api/v1/community/comments").param("postId", "1001").header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/v1/community/comments/replies").param("commentId", "2001").header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/v1/community/comments/like").header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"commentId\":\"2001\",\"action\":\"like\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/v1/community/comments/locate").param("postId", "1001").param("commentId", "2001").header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/v1/community/comments/summary").header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"postIds\":[\"1001\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/v1/community/comments/delete").header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"commentId\":\"2001\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/v1/community/interaction-reminders").header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(get("/api/v1/community/interaction-reminders/unread-count").header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/v1/community/interaction-reminders/read").header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reminderIds\":[\"3001\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(post("/api/v1/community/interaction-reminders/read-all").header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));

        // 严格非法 ID（如 "+1001"）被网关反序列化拒绝并返回 HTTP 200 code 400 invalid_argument
        mockMvc.perform(post("/api/v1/community/comments")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"postId\":\"+1001\",\"content\":\"bad\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value("invalid_argument"));

        // 非法 scene -> HTTP 200 code 400 invalid_scene
        mockMvc.perform(get("/api/v1/community/comments")
                        .param("scene", "unknown")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value("invalid_scene"));

        // 超大请求体（> 64KiB）-> HTTP 200 code 413 request_too_large
        String oversizedBody = "{\"postId\":\"1001\",\"content\":\"" + "a".repeat(70000) + "\"}";
        mockMvc.perform(post("/api/v1/community/comments")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversizedBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(413))
                .andExpect(jsonPath("$.reason").value("request_too_large"));

        // 写超时/5xx 按操作与场景返回精确 result_unknown 文案
        when(commentFeignClient.createComment(eq("discover"), any())).thenThrow(new RuntimeException("timeout"));
        when(commentFeignClient.createComment(eq("featured"), any())).thenThrow(new RuntimeException("timeout"));
        when(commentFeignClient.markAllRemindersRead(eq("discover"), any())).thenThrow(new RuntimeException("timeout"));

        mockMvc.perform(post("/api/v1/community/comments").param("scene", "discover")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"postId\":\"1001\",\"content\":\"hi\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.reason").value("result_unknown"))
                .andExpect(jsonPath("$.message").value("请求结果待确认，请保留原请求号与原参数确认发布结果"));

        mockMvc.perform(post("/api/v1/community/comments").param("scene", "featured")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"postId\":\"1001\",\"content\":\"hi\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.reason").value("result_unknown"))
                .andExpect(jsonPath("$.message").value("请求结果待确认，请刷新评论列表与评论机会状态"));

        mockMvc.perform(post("/api/v1/community/interaction-reminders/read-all")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.reason").value("result_unknown"))
                .andExpect(jsonPath("$.message").value("请求结果待确认，请刷新消息列表和未读数后再决定是否全部已读"));
    }

    @Test
    void contributionRankClueAndUploadPresignMatchContract() throws Exception {
        // 1. 贡献榜 4 个接口 + 403 space_detail_forbidden 原样透传 + 5xx upstream_unavailable
        when(contributionRankFeignClient.getContributionRank("2026-04"))
                .thenReturn(PostApiResponse.<SpaceRankResponseDTO>builder()
                        .code(0).message("ok")
                        .data(SpaceRankResponseDTO.builder()
                                .topSpaces(List.of(RankedSpaceDTO.builder()
                                        .rank(1).spaceId(101L).spaceName("公共广场").score(88).creatorCount(3).build()))
                                .build())
                        .build());
        when(contributionRankFeignClient.getSpaceDetail(eq(null), eq(101L), eq(null), eq(null)))
                .thenReturn(PostApiResponse.<SpaceDetailResponseDTO>builder()
                        .code(0).message("ok")
                        .data(SpaceDetailResponseDTO.builder()
                                .spaceId(101L)
                                .creators(List.of(CreatorScoreItemDTO.builder()
                                        .rank(1).creatorId(ALICE_UID).creatorName("爱丽丝").score(88).build()))
                                .build())
                        .build());
        when(contributionRankFeignClient.getSpaceDetail(eq(null), eq(999L), eq(null), eq(null)))
                .thenThrow(new FeignDownstreamException(
                        "getSpaceDetail", 403, 403, 403, "仅可查看已加入空间详情", "space_detail_forbidden"));
        when(contributionRankFeignClient.getFeaturedPosts(eq(null), eq(101L), eq(null), eq(null)))
                .thenReturn(PostApiResponse.<FeaturedPostsResponseDTO>builder()
                        .code(0).message("ok")
                        .data(FeaturedPostsResponseDTO.builder().spaceName("公共广场").total(1).list(List.of()).build())
                        .build());
        when(contributionRankFeignClient.getRules())
                .thenReturn(PostApiResponse.<ScoreRulesResponseDTO>builder()
                        .code(0).message("ok")
                        .data(ScoreRulesResponseDTO.builder().items(List.of()).months(List.of("2026-04")).build())
                        .build());

        mockMvc.perform(get("/api/v1/community/contribution-rank")
                        .param("month", "2026-04")
                        .param("scene", "discover")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.top_spaces[0].space_id").value("101"));

        mockMvc.perform(get("/api/v1/community/contribution-rank/space-detail")
                        .param("space_id", "101")
                        .param("scene", "featured")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.creators[0].creator_id").value("9007199254740991"));

        // 精确验证 403 space_detail_forbidden
        mockMvc.perform(get("/api/v1/community/contribution-rank/space-detail")
                        .param("space_id", "999")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.reason").value("space_detail_forbidden"));

        mockMvc.perform(get("/api/v1/community/contribution-rank/featured-posts")
                        .param("space_id", "101")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));

        mockMvc.perform(get("/api/v1/community/contribution-rank/rules")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.months[0]").value("2026-04"));

        // 2. 线索提交：multipart 预签名 URL + JSON 入口 + 非受信任 URL 拦截
        when(postFeignClient.submitClue(any()))
                .thenReturn(PostApiResponse.<ClueSubmitResponse>builder()
                        .code(0).message("ok")
                        .data(ClueSubmitResponse.builder().success(true).clueId(777L).submittedAt(1_700_000_000L).anonymousEnabled(true).build())
                        .build());

        mockMvc.perform(multipart("/api/v1/community/clues")
                        .param("description", "优质社区线索")
                        .param("content_source", "1")
                        .param("anonymousEnabled", "true")
                        .param("images", "http://127.0.0.1:9000/community-media/community/clue/20260415/a.jpg")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.clue_id").value("777"))
                .andExpect(jsonPath("$.data.anonymousEnabled").value(true));

        mockMvc.perform(post("/api/v1/community/clues")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "description": "JSON 线索投稿",
                                  "content_source": 1,
                                  "anonymousEnabled": true,
                                  "image_urls": ["http://127.0.0.1:9000/community-media/community/clue/20260415/b.png"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.clue_id").value("777"));

        mockMvc.perform(multipart("/api/v1/community/clues")
                        .param("description", "非法外链图片")
                        .param("content_source", "1")
                        .param("images", "https://evil.example.com/community/clue/bad.jpg")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.reason").value("invalid_image_url"));

        // 3. MinIO 离线双 Endpoint 预签名（JSON 与 Form 双入口）
        mockMvc.perform(post("/api/v1/upload/universal-presigned-url")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"business_type\":\"community_clue\",\"file_name\":\"shot.png\",\"content_type\":\"image/png\",\"file_size\":4096}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.method").value("PUT"))
                .andExpect(jsonPath("$.data.object_key").value(startsWith("community/clue/")))
                .andExpect(jsonPath("$.data.headers['Content-Type']").value("image/png"));

        mockMvc.perform(post("/api/v1/upload/universal-presigned-url")
                        .header("Authorization", "Bearer valid-user-token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("businessType", "community_post")
                        .param("fileName", "cover.jpg")
                        .param("contentType", "image/jpeg"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.object_key").value(startsWith("community/post/")));
    }

    @Test
    void batchPostsAndFeaturedLikeUseSingleBatchForwardStatusCheckAndBodySceneFallback() throws Exception {
        // 1. 批量查帖单次正排批查识别离线帖，零 N+1 循环
        when(poolFeignClient.batchGetDiscoverForwardIndex(any()))
                .thenReturn(ApiResponse.ok(DiscoverForwardIndexBatchResponse.builder()
                        .items(List.of(
                                DiscoverForwardIndexItemDTO.builder().postId(101L).status("0").build(),
                                DiscoverForwardIndexItemDTO.builder().postId(102L).status("1").build(),
                                DiscoverForwardIndexItemDTO.builder().postId(103L).status("0").build()
                        ))
                        .build()));

        mockMvc.perform(get("/api/v1/community/posts").param("postIds", "101,102,103"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value(CommunityConstants.FEED_CARD_STATUS_OFFLINE))
                .andExpect(jsonPath("$.data.posts.length()").value(1))
                .andExpect(jsonPath("$.data.posts[0].id").value("102"));

        verify(poolFeignClient, times(1)).batchGetDiscoverForwardIndex(any());
        verify(postFeignClient, never()).batchGetPostDetails(any());

        // 2. featured 点赞离线拦截返回 410 post_removed 且不调用 likePost
        when(poolFeignClient.batchGetFeaturedForwardIndex(any()))
                .thenReturn(ApiResponse.ok(FeaturedForwardIndexBatchResponse.builder()
                        .items(List.of(FeaturedForwardIndexItemDTO.builder().postId(888L).postStatus(0).build()))
                        .build()));

        mockMvc.perform(post("/api/v1/community/posts/like")
                        .header("Authorization", "Bearer batch-check-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"888\",\"action\":\"like\",\"scene\":\"featured\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(CommunityConstants.CODE_GONE))
                .andExpect(jsonPath("$.reason").value(CommunityConstants.REASON_POST_REMOVED));
        verify(postFeignClient, never()).likePost(any());

        // 3. 点赞场景解析：Body scene 兜底与 Query 优先
        when(poolFeignClient.batchGetFeaturedForwardIndex(any()))
                .thenReturn(ApiResponse.ok(FeaturedForwardIndexBatchResponse.builder()
                        .items(List.of(FeaturedForwardIndexItemDTO.builder().postId(9007199254740995L).postStatus(1).build()))
                        .build()));
        when(postFeignClient.likePost(any()))
                .thenReturn(PostApiResponse.<LikeResultDTO>builder()
                        .code(0).message("ok")
                        .data(LikeResultDTO.builder().success(true).alreadyLiked(false).displayLikeCount(12500).status(0).build())
                        .build());

        mockMvc.perform(post("/api/v1/community/posts/like")
                        .header("Authorization", "Bearer scene-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"9007199254740995\",\"action\":\"like\",\"scene\":\"featured\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.display_like_count").value("1w+"));

        mockMvc.perform(post("/api/v1/community/posts/like")
                        .param("scene", "discover")
                        .header("Authorization", "Bearer scene-user-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"post_id\":\"9007199254740995\",\"action\":\"like\",\"scene\":\"featured\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.display_like_count").value(12500));
    }

    @Test
    void environmentChangeEventHotReloadsAndRetainsSnapshotOnInvalidConfig() throws Exception {
        applyDynamicConfigYaml("""
                echofeed:
                  dcc:
                    gateway:
                      community:
                        feed_recall_limit: 166
                        ranking:
                          pin_bonus: 280
                      admission:
                        enabled: true
                        channels:
                          discover:
                            whitelist_enabled: true
                            space_whitelist_ids: [888]
                """);
        assertThat(dynamicConfig.getFeedRecallLimit()).isEqualTo(166);
        assertThat(dynamicConfig.getScoringWeights().pinBonus()).isEqualTo(280);
        long validVersion = dynamicConfig.getVersion();

        applyDynamicConfigYaml("""
                echofeed:
                  dcc:
                    gateway:
                      community:
                        feed_recall_limit: 9999
                        ranking:
                          pin_bonus: -50
                      admission:
                        enabled: false
                """);
        assertThat(dynamicConfig.getVersion()).isEqualTo(validVersion);
        assertThat(dynamicConfig.getFeedRecallLimit()).isEqualTo(166);
        assertThat(dynamicConfig.isAdmissionEnabled()).isTrue();

        mockMvc.perform(get("/api/v1/community/entry")
                        .header("Authorization", "Bearer valid-user-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(423))
                .andExpect(jsonPath("$.reason").value("whitelist_blocked"));
    }

    private void applyDynamicConfigYaml(String yamlContent) {
        try {
            List<PropertySource<?>> loaded = new YamlPropertySourceLoader().load(
                    TEST_DCC_PROPERTY_SOURCE,
                    new ByteArrayResource(yamlContent.getBytes(StandardCharsets.UTF_8))
            );
            assertThat(loaded).hasSize(1);
            PropertySource<?> source = loaded.get(0);
            if (environment.getPropertySources().contains(TEST_DCC_PROPERTY_SOURCE)) {
                environment.getPropertySources().replace(TEST_DCC_PROPERTY_SOURCE, source);
            } else {
                environment.getPropertySources().addFirst(source);
            }
            eventPublisher.publishEvent(new EnvironmentChangeEvent(Set.of(
                    GatewayDynamicConfigService.CONFIG_PREFIX + ".community",
                    GatewayDynamicConfigService.CONFIG_PREFIX + ".admission",
                    GatewayDynamicConfigService.CONFIG_PREFIX + ".channels",
                    GatewayDynamicConfigService.CONFIG_PREFIX + ".fallback"
            )));
        } catch (IOException ex) {
            throw new IllegalStateException("加载测试动态配置 YAML 失败", ex);
        }
    }

    private static PostDetailDTO samplePostDetail(long id) {
        return PostDetailDTO.builder()
                .id(id)
                .postId(id)
                .postType(CommunityConstants.POST_TYPE_IMAGE)
                .title("示例卡片")
                .coverType(CommunityConstants.COVER_TYPE_IMAGE)
                .coverImageUrl("http://127.0.0.1:9000/community-media/cover.jpg")
                .summary("摘要")
                .content("正文内容")
                .status(1)
                .sourceSpaceId(101L)
                .sourceSpaceName("公共广场")
                .sourceAuthor("爱丽丝")
                .sourceAuthorAvatar("https://img/a.png")
                .targetAudience(List.of(CommunityConstants.TARGET_AUDIENCE_DISCOVER, CommunityConstants.TARGET_AUDIENCE_FEATURED))
                .baseLikeCount(10)
                .realLikeCount(2)
                .liked(false)
                .pinned(false)
                .featured(true)
                .anonymousEnabled(false)
                .self(false)
                .author(PostPublicAuthorDTO.builder().displayName("爱丽丝").avatar("https://img/a.png").self(false).build())
                .tags(List.of(TagDTO.builder().id(80001L).name("精选").categoryId(10L).build()))
                .createdAt(1_700_000_000L)
                .publishedAt(1_700_000_000L)
                .updatedAt(1_700_000_000L)
                .build();
    }
}
