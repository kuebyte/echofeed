package com.echofeed.pool;

import com.echofeed.api.pool.dto.BrowseDurationResultDTO;
import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.ExposureItemDTO;
import com.echofeed.api.pool.dto.FeaturedForwardIndexItemDTO;
import com.echofeed.api.pool.dto.FeedRankResponseDTO;
import com.echofeed.api.pool.dto.RankedPostItemDTO;
import com.echofeed.api.pool.dto.RecoveryStatusResponseDTO;
import com.echofeed.api.pool.dto.ScoreComponentsDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.exception.GlobalExceptionHandler;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import com.echofeed.pool.config.PoolProperties;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.controller.HealthzController;
import com.echofeed.pool.controller.PoolQueryController;
import com.echofeed.pool.controller.PoolRecoveryController;
import com.echofeed.pool.interceptor.InternalTokenInterceptor;
import com.echofeed.pool.service.FeedQueryService;
import com.echofeed.pool.service.FeedRankService;
import com.echofeed.pool.service.RecoveryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Arrays;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 覆盖内容池全部 HTTP 路由、强类型双正排接口、过渡兼容路径、{@code @Valid} 校验、StringID 输出、
 * {@code ApiResponse} 统一响应信封与 {@link InternalTokenInterceptor} 内部令牌保护契约测试。
 */
@ExtendWith(MockitoExtension.class)
class PoolControllerWebMvcTest {

    @Mock
    private FeedQueryService queryService;
    @Mock
    private FeedRankService rankService;
    @Mock
    private RecoveryService recoveryService;

    private LocalValidatorFactoryBean validator;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = buildMockMvc(new InternalTokenValidator(""), new PoolProperties());
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    private MockMvc buildMockMvc(InternalTokenValidator tokenValidator, PoolProperties props) {
        InternalTokenInterceptor interceptor = new InternalTokenInterceptor(tokenValidator, props);
        return MockMvcBuilders.standaloneSetup(
                        new HealthzController(),
                        new PoolQueryController(queryService, rankService),
                        new PoolRecoveryController(recoveryService)
                )
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .addMappedInterceptors(new String[]{"/internal/**"}, interceptor)
                .build();
    }

    @Test
    void healthzShouldReturnUnifiedApiResponse() throws Exception {
        mockMvc.perform(get("/healthz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.status").value("ok"))
                .andExpect(jsonPath("$.data.service").value("community-pool"));
    }

    @Test
    void internalTokenInterceptorShouldEnforceTokenWhenConfiguredAndAllowHealthz() throws Exception {
        MockMvc securedMvc = buildMockMvc(new InternalTokenValidator("secret-internal-token-123"), new PoolProperties());

        // /healthz 不受 /internal/** 拦截器限制
        securedMvc.perform(get("/healthz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 缺失 X-Internal-Token 返回 401 ApiResponse
        securedMvc.perform(get("/internal/v1/community/recovery/status"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        // 错误 X-Internal-Token 返回 401 ApiResponse
        securedMvc.perform(get("/internal/v1/community/recovery/status")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, "wrong-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        // 正确 X-Internal-Token 放行
        when(recoveryService.status()).thenReturn(RecoveryStatusResponseDTO.builder().running(false).build());
        securedMvc.perform(get("/internal/v1/community/recovery/status")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, "secret-internal-token-123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.running").value(false));

        // 强制模式未配置令牌时应拒绝请求
        PoolProperties strictProps = new PoolProperties();
        strictProps.setRequireInternalToken(true);
        MockMvc strictMvc = buildMockMvc(new InternalTokenValidator(""), strictProps);
        strictMvc.perform(get("/internal/v1/community/recovery/status"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void invertedIndexEndpointShouldValidateAndSerializePostIdsAsStrings() throws Exception {
        when(queryService.resolveInvertedIndexName("discover", null))
                .thenReturn(PoolRedisKeys.DISCOVER_INVERTED_INDEX);
        when(queryService.queryInvertedIndex(PoolRedisKeys.DISCOVER_INVERTED_INDEX, 8))
                .thenReturn(new FeedQueryService.InvertedQueryResult(List.of(200L, 100L), 2L, false));

        mockMvc.perform(get("/internal/v1/community/inverted-index")
                        .param("index_name", "discover")
                        .param("limit", "8"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.post_ids[0]").value("200"))
                .andExpect(jsonPath("$.data.post_ids[1]").value("100"));

        // limit 超界触发参数校验返回 400
        mockMvc.perform(get("/internal/v1/community/inverted-index")
                        .param("index_name", "discover")
                        .param("limit", "201"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void stronglyTypedDualForwardIndexEndpointsShouldValidateAndReturnTypedItems() throws Exception {
        DiscoverForwardIndexItemDTO discoverItem = DiscoverForwardIndexItemDTO.builder()
                .postId(9007199254740993L)
                .title("发现流强类型帖")
                .spaceName("系统架构圈")
                .status("online")
                .validViewUv(66L)
                .completeReadUv(33L)
                .build();
        when(queryService.batchQueryDiscoverForwardIndex(eq(List.of(9007199254740993L))))
                .thenReturn(List.of(discoverItem));

        mockMvc.perform(post("/internal/v1/community/forward-index/discover/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"post_ids":["9007199254740993"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items[0].post_id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.items[0].title").value("发现流强类型帖"))
                .andExpect(jsonPath("$.data.items[0].space_name").value("系统架构圈"))
                .andExpect(jsonPath("$.data.items[0].valid_view_uv").value(66));

        // 空 post_ids 必须触发 @Valid 返回 400
        mockMvc.perform(post("/internal/v1/community/forward-index/discover/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"post_ids":[]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // 强类型精选流端点
        FeaturedForwardIndexItemDTO featuredItem = FeaturedForwardIndexItemDTO.builder()
                .postId(101L)
                .publishedAt(1700000000L)
                .likeCount(5L)
                .postStatus(1)
                .updatedAt(1700000010L)
                .build();
        when(queryService.batchQueryFeaturedForwardIndex(eq(List.of(101L, 999L))))
                .thenReturn(Arrays.asList(featuredItem, null));

        mockMvc.perform(post("/internal/v1/community/forward-index/featured/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"post_ids":["101", 999]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items[0].post_id").value("101"))
                .andExpect(jsonPath("$.data.items[0].like_count").value(5))
                .andExpect(jsonPath("$.data.items[1]").doesNotExist());
    }

    @Test
    void legacyForwardIndexBatchCompatEndpointShouldRouteAndValidate() throws Exception {
        when(queryService.resolveCommunityTypeFromScene("featured")).thenReturn(PoolConstants.COMMUNITY_TYPE_FEATURED);
        when(queryService.batchQueryFeaturedForwardIndex(eq(List.of(101L, 999L))))
                .thenReturn(Arrays.asList(new FeaturedForwardIndexItemDTO(101L, 1700000000L, 5L, 1, 1700000010L), null));

        mockMvc.perform(post("/internal/v1/community/forward-index/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scene":"featured","post_ids":["101","999"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items[0].post_id").value("101"))
                .andExpect(jsonPath("$.data.items[0].like_count").value(5))
                .andExpect(jsonPath("$.data.items[1]").doesNotExist());

        mockMvc.perform(post("/internal/v1/community/forward-index/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"community_type":9,"post_ids":[101]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void exposureAndClickedEndpointsShouldWorkAndPropagateErrorsAs500() throws Exception {
        when(queryService.queryExposure(888L, List.of(101L, 102L)))
                .thenReturn(List.of(new ExposureItemDTO(101L, 3L), new ExposureItemDTO(102L, 0L)));

        mockMvc.perform(post("/internal/v1/community/post/exposure")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"user_id":"888","post_ids":["101","102"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].post_id").value("101"))
                .andExpect(jsonPath("$.data.items[0].exposure_count").value(3));

        // 负数 user_id 触发 @Valid 返回 400
        mockMvc.perform(post("/internal/v1/community/post/exposure")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"user_id":0,"post_ids":["101"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        when(queryService.queryClicked(888L)).thenReturn(List.of(101L, 202L));
        mockMvc.perform(get("/internal/v1/community/post/clicked").param("user_id", "888"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.post_ids[0]").value("101"))
                .andExpect(jsonPath("$.data.post_ids[1]").value("202"));

        when(queryService.queryClicked(999L)).thenThrow(new RuntimeException("redis down"));
        mockMvc.perform(get("/internal/v1/community/post/clicked").param("user_id", "999"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500));
    }

    @Test
    void browseDurationValidateShouldDefaultToFeaturedScene() throws Exception {
        when(queryService.validScenes()).thenReturn(List.of("discover", "featured"));
        when(queryService.validateBrowseDurationForScene("featured", 888L))
                .thenReturn(new BrowseDurationResultDTO(false, 0L, 2000L));

        mockMvc.perform(get("/internal/v1/community/browse-duration/validate").param("user_id", "888"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allowed").value(false))
                .andExpect(jsonPath("$.data.accumulated_seconds").value(2000));

        mockMvc.perform(get("/internal/v1/community/browse-duration/validate")
                        .param("user_id", "888")
                        .param("scene", "bogus"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void feedRankEndpointShouldSerializeLargeIdsAsStrings() throws Exception {
        RankedPostItemDTO item = RankedPostItemDTO.builder()
                .id(9007199254740993L)
                .postId(9007199254740993L)
                .title("高精 64 位 ID 帖子")
                .spaceName("公共广场")
                .pinned(true)
                .build();

        ScoreComponentsDTO comp = ScoreComponentsDTO.builder()
                .postId(9007199254740993L)
                .pinBonus(200)
                .finalScore(350.0)
                .build();

        FeedRankResponseDTO resp = FeedRankResponseDTO.builder()
                .scene("discover")
                .sessionId("sid-1")
                .pageIndex(0)
                .pageSize(20)
                .total(1)
                .hasMore(false)
                .degraded(false)
                .list(List.of(item))
                .debugInfo(List.of(comp))
                .build();

        when(rankService.rankFeed(any())).thenReturn(resp);

        mockMvc.perform(post("/internal/v1/community/feed/rank")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scene":"discover","user_id":"9007199254740999","session_id":"sid-1","debug":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.list[0].post_id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.debug_info[0].post_id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.debug_info[0].pin_bonus").value(200));
    }

    @Test
    void recoveryEndpointsShouldHandleValidationConflictAndStatus() throws Exception {
        mockMvc.perform(post("/internal/v1/community/recovery/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scene":"discover","dry_run":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value("recovery started"))
                .andExpect(jsonPath("$.data.dry_run").value(true));

        mockMvc.perform(post("/internal/v1/community/recovery/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"forward_only":true,"inverted_only":true}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        doThrow(BusinessException.conflict("recovery already running")).when(recoveryService).runAsync(any());
        mockMvc.perform(post("/internal/v1/community/recovery/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scene":"both"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));

        RecoveryStatusResponseDTO statusResp = RecoveryStatusResponseDTO.builder().running(false).build();
        when(recoveryService.status()).thenReturn(statusResp);

        mockMvc.perform(get("/internal/v1/community/recovery/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.running").value(false));
    }
}
