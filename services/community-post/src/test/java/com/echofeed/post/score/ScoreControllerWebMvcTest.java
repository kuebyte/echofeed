package com.echofeed.post.score;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.json.JsonUtils;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.security.web.CurrentUserArgumentResolver;
import com.echofeed.post.MyBatisPlusTestSupport;
import com.echofeed.post.common.PublicPostBatchReader;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.exception.PostExceptionHandler;
import com.echofeed.post.interceptor.PostAuthInterceptor;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.score.controller.AdminScoreController;
import com.echofeed.post.score.controller.ContributionRankController;
import com.echofeed.post.score.converter.ScoreConverter;
import com.echofeed.post.score.entity.ScoreContentFeatureRow;
import com.echofeed.post.score.entity.ScoreContentStateEntity;
import com.echofeed.post.score.entity.ScoreCreatorMonthSnapshotEntity;
import com.echofeed.post.score.entity.ScoreLedgerEntity;
import com.echofeed.post.score.entity.ScoreLedgerSummaryRow;
import com.echofeed.post.score.entity.ScoreLedgerViewRow;
import com.echofeed.post.score.entity.ScoreMonthPublicationEntity;
import com.echofeed.post.score.entity.ScoreSnapshotBatchEntity;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import com.echofeed.post.score.enums.ScoreBatchStatus;
import com.echofeed.post.score.enums.ScoreEvent;
import com.echofeed.post.score.enums.ScoreRankStatus;
import com.echofeed.post.score.enums.ScoreSource;
import com.echofeed.post.score.manager.ScoreCalculationManager;
import com.echofeed.post.score.mapper.ScoreContentMapper;
import com.echofeed.post.score.mapper.ScoreContentStateMapper;
import com.echofeed.post.score.mapper.ScoreCreatorMonthSnapshotMapper;
import com.echofeed.post.score.mapper.ScoreLedgerMapper;
import com.echofeed.post.score.mapper.ScoreMonthPublicationMapper;
import com.echofeed.post.score.mapper.ScoreSnapshotBatchMapper;
import com.echofeed.post.score.mapper.ScoreSpaceMonthSnapshotMapper;
import com.echofeed.post.score.service.AdminScoreQueryService;
import com.echofeed.post.score.service.ContributionRankQueryService;
import com.echofeed.post.score.service.ScoreBatchService;
import com.echofeed.post.score.service.ScoreReconcileService;
import com.echofeed.post.score.util.ScoreTimeHelper;
import com.echofeed.post.vo.post.PostDetailVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C 端贡献榜与管理端积分控制器 WebMvc 契约测试：
 * 覆盖 {@link PostAuthInterceptor} + {@link CurrentUserArgumentResolver} + JSR-303 {@code @Valid} 校验、
 * 64 位字符串 ID、{@code space_detail_forbidden}、非法 {@code size} 静默回退 0、{@code X-Space-Id} 回退、
 * {@code FeatureVO} 驼峰键、强类型 {@link PostDetailVO} 精选列表与管理端全部批次别名路由。
 */
class ScoreControllerWebMvcTest {

    private static final String JWT_SECRET = "score-webmvc-test-secret-key-32-bytes";
    private static final String JWT_ISSUER = "echofeed-account";
    private static final long BIG_SPACE_1 = 9007199254740993L;
    private static final long BIG_SPACE_4 = 9007199254740997L;
    private static final long BIG_SPACE_MY = 9007199254740999L;
    private static final long BIG_CREATOR_ID = 9007199254741001L;
    private static final long BIG_POST_ID = 9007199254741005L;

    private static final Instant START = ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant();
    private static final Instant NOW = ZonedDateTime.of(2026, 12, 15, 13, 0, 0, 0, ScoreTimeHelper.ZONE).toInstant();
    private static final LocalDate DEC = LocalDate.of(2026, 12, 1);

    private ObjectMapper objectMapper;
    private ScoreContentMapper contentMapper;
    private ScoreContentStateMapper stateMapper;
    private ScoreLedgerMapper ledgerMapper;
    private ScoreSnapshotBatchMapper batchMapper;
    private ScoreMonthPublicationMapper publicationMapper;
    private ScoreSpaceMonthSnapshotMapper spaceSnapshotMapper;
    private ScoreCreatorMonthSnapshotMapper creatorSnapshotMapper;
    private MockMvc mockMvc;

    private String userToken;
    private String noSpaceUserToken;
    private String adminToken;

    @BeforeAll
    static void initMyBatisPlusLambdaCache() {
        MyBatisPlusTestSupport.initEntityLambdaCache(
                ScoreContentStateEntity.class,
                ScoreLedgerEntity.class,
                ScoreSnapshotBatchEntity.class,
                ScoreMonthPublicationEntity.class,
                ScoreSpaceMonthSnapshotEntity.class,
                ScoreCreatorMonthSnapshotEntity.class
        );
    }

    @BeforeEach
    void setUp() {
        objectMapper = JsonUtils.createObjectMapper(false);
        JwtTokenProvider jwtProvider = new JwtTokenProvider(JWT_SECRET, JWT_ISSUER);
        JwtTokenVerifier jwtVerifier = new JwtTokenVerifier(JWT_SECRET, JWT_ISSUER);
        AccountFeignClient accountFeignClient = mock(AccountFeignClient.class);

        contentMapper = mock(ScoreContentMapper.class);
        stateMapper = mock(ScoreContentStateMapper.class);
        ledgerMapper = mock(ScoreLedgerMapper.class);
        batchMapper = mock(ScoreSnapshotBatchMapper.class);
        publicationMapper = mock(ScoreMonthPublicationMapper.class);
        spaceSnapshotMapper = mock(ScoreSpaceMonthSnapshotMapper.class);
        creatorSnapshotMapper = mock(ScoreCreatorMonthSnapshotMapper.class);

        userToken = jwtProvider.signAccessToken(10001L, "creator_a", "creator", Duration.ofHours(1));
        noSpaceUserToken = jwtProvider.signAccessToken(10002L, "user_no_space", "user", Duration.ofHours(1));
        adminToken = jwtProvider.signAccessToken(10099L, "ops_admin", "admin", Duration.ofHours(1));

        when(accountFeignClient.verifyToken("Bearer " + userToken)).thenReturn(ApiResponse.ok(
                VerifyTokenResultDTO.builder()
                        .userId(10001L).username("creator_a").role("creator").primarySpaceId(BIG_SPACE_MY).build()));
        when(accountFeignClient.verifyToken("Bearer " + noSpaceUserToken)).thenReturn(ApiResponse.ok(
                VerifyTokenResultDTO.builder()
                        .userId(10002L).username("user_no_space").role("user").primarySpaceId(0L).build()));
        when(accountFeignClient.listSpaces(1, 100, null, null)).thenReturn(ApiResponse.ok(
                SpacePageResponse.builder()
                        .items(List.of(
                                SpaceInfoDTO.builder().spaceId(BIG_SPACE_1).name("开源架构空间").build(),
                                SpaceInfoDTO.builder().spaceId(888L).name("新成立零分空间").build()))
                        .total(2L).page(1).pageSize(100).build()));

        ScoreMonthPublicationEntity pub = new ScoreMonthPublicationEntity();
        pub.setBatchId(42L);
        pub.setMonth(DEC);
        pub.setCutoffAt(ScoreTimeHelper.cutoffFor(NOW));
        pub.setPublishedAt(NOW);
        pub.setRevised(false);
        pub.setDelayed(false);
        when(publicationMapper.selectOne(any())).thenReturn(pub);

        ScoreSpaceMonthSnapshotEntity top1 = spaceSnapshot(BIG_SPACE_1, "开源架构空间", 120, 1, 5, 3);
        ScoreSpaceMonthSnapshotEntity rank4 = spaceSnapshot(BIG_SPACE_4, "第四名空间", 40, 4, 2, 1);
        ScoreSpaceMonthSnapshotEntity mySpace = spaceSnapshot(BIG_SPACE_MY, "我的技术空间", 30, 5, 1, 0);

        when(spaceSnapshotMapper.selectSnapshots(42L, DEC, null, 0, 3)).thenReturn(List.of(top1));
        when(spaceSnapshotMapper.selectSnapshots(42L, DEC, null, 0, 0)).thenReturn(List.of(top1, rank4, mySpace));
        when(spaceSnapshotMapper.selectOne(any())).thenAnswer(inv -> {
            Object wrapper = inv.getArgument(0);
            if (wrapper instanceof com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> aw) {
                // MyBatis-Plus LambdaQueryWrapper 的参数映射惰性生成，需先触发 getSqlSegment() 填充 paramNameValuePairs
                aw.getSqlSegment();
                var params = aw.getParamNameValuePairs();
                if (params.containsValue(BIG_SPACE_1)) {
                    return top1;
                }
                if (params.containsValue(BIG_SPACE_4)) {
                    return rank4;
                }
                if (params.containsValue(BIG_SPACE_MY)) {
                    return mySpace;
                }
            }
            return null;
        });

        ScoreCreatorMonthSnapshotEntity creatorRow = new ScoreCreatorMonthSnapshotEntity();
        creatorRow.setUserId(BIG_CREATOR_ID);
        creatorRow.setUserName("架构师小李");
        creatorRow.setPoints(60);
        when(creatorSnapshotMapper.selectCount(any())).thenReturn(1L);
        when(creatorSnapshotMapper.selectPositiveCreators(eq(42L), eq(DEC), anyLong(), anyInt(), anyInt()))
                .thenReturn(List.of(creatorRow));

        when(contentMapper.selectFeaturedPostIds(DEC, BIG_SPACE_1, 0, 20)).thenReturn(List.of(BIG_POST_ID));
        when(contentMapper.countFeaturedPosts(DEC, BIG_SPACE_1)).thenReturn(1L);

        AccountManager accountManager = new AccountManager(
                accountFeignClient, jwtVerifier, null, new CommunityPostProperties());
        PublicPostBatchReader postBatchReader = (postIds, viewerUserId) -> {
            PostDetailVO vo = new PostDetailVO();
            vo.setId(postIds.getFirst());
            vo.setPostId(postIds.getFirst());
            vo.setTitle("高并发演进实践");
            return List.of(vo);
        };

        ScoreCalculationManager calculationManager = ScoreCalculationManager.forTest(
                START, Set.of(), Clock.fixed(NOW, ScoreTimeHelper.ZONE));
        ScoreReconcileService reconcileService = new ScoreReconcileService(
                contentMapper, stateMapper, ledgerMapper, calculationManager, PostTransactionHelper.noOp(), null, null);
        ScoreBatchService batchService = new ScoreBatchService(
                reconcileService, calculationManager, batchMapper, ledgerMapper, publicationMapper,
                spaceSnapshotMapper, creatorSnapshotMapper, PostTransactionHelper.noOp());
        ContributionRankQueryService rankQueryService = new ContributionRankQueryService(
                calculationManager, publicationMapper, spaceSnapshotMapper, creatorSnapshotMapper,
                contentMapper, ScoreConverter.INSTANCE, accountManager, postBatchReader);
        AdminScoreQueryService adminQueryService = new AdminScoreQueryService(
                calculationManager, publicationMapper, spaceSnapshotMapper, ledgerMapper,
                contentMapper, ScoreConverter.INSTANCE, accountManager);

        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders.standaloneSetup(
                        new ContributionRankController(rankQueryService),
                        new AdminScoreController(reconcileService, adminQueryService, batchService))
                .addInterceptors(new PostAuthInterceptor(accountManager))
                .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
                .setValidator(validator)
                .setControllerAdvice(new PostExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(objectMapper))
                .build();
    }

    @Test
    void contributionRankReturnsStrictNewJsonContractAndHandlesNoSpaceAndHeaderFallback() throws Exception {
        // 未登录 -> 401
        mockMvc.perform(get("/api/v1/community/contribution-rank"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101));

        // 正常所属空间用户 -> 验证精确 JSON 契约字段集合与 64 位字符串 ID
        MvcResult result = mockMvc.perform(get("/api/v1/community/contribution-rank")
                        .header("Authorization", "Bearer " + userToken)
                        .param("month", "2026-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value(ScoreRankStatus.OK.getCode()))
                .andExpect(jsonPath("$.data.month").value("2026-12"))
                .andExpect(jsonPath("$.data.months", hasSize(2)))
                .andExpect(jsonPath("$.data.no_space").value(false))
                .andExpect(jsonPath("$.data.top_spaces", hasSize(1)))
                .andExpect(jsonPath("$.data.top_spaces[0].rank").value(1))
                .andExpect(jsonPath("$.data.top_spaces[0].space_id").value(Long.toString(BIG_SPACE_1)))
                .andExpect(jsonPath("$.data.top_spaces[0].space_name").value("开源架构空间"))
                .andExpect(jsonPath("$.data.top_spaces[0].score").value(120))
                .andExpect(jsonPath("$.data.top_spaces[0].creator_count").value(5))
                .andExpect(jsonPath("$.data.my_space.space_id").value(Long.toString(BIG_SPACE_MY)))
                .andExpect(jsonPath("$.data.my_space.space_name").value("我的技术空间"))
                .andExpect(jsonPath("$.data.my_space.score").value(30))
                .andReturn();

        JsonNode dataNode = objectMapper.readTree(result.getResponse().getContentAsString()).get("data");
        Set<String> dataKeys = new HashSet<>();
        dataNode.fieldNames().forEachRemaining(dataKeys::add);
        assertEquals(
                Set.of("status", "month", "months", "published_at", "revised", "top_spaces", "my_space", "no_space"),
                dataKeys,
                "贡献榜首页 JSON 字段集合必须严格匹配契约"
        );
        Set<String> topSpaceKeys = new HashSet<>();
        dataNode.get("top_spaces").get(0).fieldNames().forEachRemaining(topSpaceKeys::add);
        assertEquals(Set.of("rank", "space_id", "space_name", "score", "creator_count"), topSpaceKeys);
        Set<String> mySpaceKeys = new HashSet<>();
        dataNode.get("my_space").fieldNames().forEachRemaining(mySpaceKeys::add);
        assertEquals(Set.of("space_id", "space_name", "score"), mySpaceKeys);

        // 无空间用户 -> no_space=true, my_space=null
        mockMvc.perform(get("/api/v1/community/contribution-rank")
                        .header("Authorization", "Bearer " + noSpaceUserToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.no_space").value(true))
                .andExpect(jsonPath("$.data.my_space").value(nullValue()))
                .andExpect(jsonPath("$.data.top_spaces", hasSize(1)));

        // 无 primary_space_id 时允许回退 X-Space-Id 请求头
        mockMvc.perform(get("/api/v1/community/contribution-rank")
                        .header("Authorization", "Bearer " + noSpaceUserToken)
                        .header("X-Space-Id", Long.toString(BIG_SPACE_MY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.no_space").value(false))
                .andExpect(jsonPath("$.data.my_space.space_id").value(Long.toString(BIG_SPACE_MY)));
    }

    @Test
    void spaceDetailEnforcesAuthAndSilentlyFallsBackInvalidSize() throws Exception {
        // Top 3 空间放行 + 非法 size 静默回退 0（默认 20）
        mockMvc.perform(get("/api/v1/community/contribution-rank/space-detail")
                        .header("Authorization", "Bearer " + userToken)
                        .param("month", "2026-12")
                        .param("space_id", Long.toString(BIG_SPACE_1))
                        .param("size", "not-a-number"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.space_id").value(Long.toString(BIG_SPACE_1)))
                .andExpect(jsonPath("$.data.space_name").value("开源架构空间"))
                .andExpect(jsonPath("$.data.creator_total").value(1))
                .andExpect(jsonPath("$.data.creators", hasSize(1)))
                .andExpect(jsonPath("$.data.creators[0].creator_id").value(Long.toString(BIG_CREATOR_ID)))
                .andExpect(jsonPath("$.data.creators[0].creator_name").value("架构师小李"))
                .andExpect(jsonPath("$.data.creators[0].score").value(60));

        // 自身所属空间（排名第 5）放行
        mockMvc.perform(get("/api/v1/community/contribution-rank/space-detail")
                        .header("Authorization", "Bearer " + userToken)
                        .param("space_id", Long.toString(BIG_SPACE_MY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.space_id").value(Long.toString(BIG_SPACE_MY)));

        // 非前三且非本空间 -> HTTP 403 + reason="space_detail_forbidden"
        mockMvc.perform(get("/api/v1/community/contribution-rank/space-detail")
                        .header("Authorization", "Bearer " + userToken)
                        .param("space_id", Long.toString(BIG_SPACE_4)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.reason").value("space_detail_forbidden"))
                .andExpect(jsonPath("$.message").value("暂无查看该空间贡献明细的权限"));
    }

    @Test
    void featuredPostsEnrichesPostDetailVOAndRulesIsPublicWithoutAuth() throws Exception {
        // featured-posts 在 Service 内补全强类型 PostDetailVO，非法 size 静默回退 0
        mockMvc.perform(get("/api/v1/community/contribution-rank/featured-posts")
                        .header("Authorization", "Bearer " + userToken)
                        .param("space_id", Long.toString(BIG_SPACE_1))
                        .param("size", "abc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.space_name").value("开源架构空间"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list", hasSize(1)))
                .andExpect(jsonPath("$.data.list[0].id").value(Long.toString(BIG_POST_ID)))
                .andExpect(jsonPath("$.data.list[0].title").value("高并发演进实践"))
                .andExpect(jsonPath("$.data.next_cursor").value(nullValue()));

        // rules 完全免鉴权公开访问
        mockMvc.perform(get("/api/v1/community/contribution-rank/rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[0].content_type").value("POST"))
                .andExpect(jsonPath("$.data.items[0].base_points").value(10))
                .andExpect(jsonPath("$.data.items[0].featured_points").value(20))
                .andExpect(jsonPath("$.data.items[1].content_type").value("COMMENT"))
                .andExpect(jsonPath("$.data.items[1].base_points").value(2))
                .andExpect(jsonPath("$.data.items[1].featured_points").value(8))
                .andExpect(jsonPath("$.data.months[0]").value("2026-12"))
                .andExpect(jsonPath("$.data.months[1]").value("2026-11"));
    }

    @Test
    void adminEndpointsEnforceAdminJwtValidationFeatureCamelCaseAndBatchAliases() throws Exception {
        // 缺少 JWT -> 401
        mockMvc.perform(post("/api/admin/v1/posts/feature")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(101));

        // 非管理员角色 JWT -> 403
        mockMvc.perform(post("/api/admin/v1/posts/feature")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"123\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(102));

        // @Valid JSR-303 校验：非法 id / content_type 均返回 HTTP 400 (code=100)
        mockMvc.perform(post("/api/admin/v1/posts/feature")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(100));

        mockMvc.perform(post("/api/admin/v1/community/score/records")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_type\":9,\"content_id\":\"1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(100));

        mockMvc.perform(post("/api/admin/v1/community/contribution/records")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\":\"2026-12\",\"content_type\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(100));

        // 管理员精选/取消精选帖子与评论（校验 FeatureVO 驼峰键 isFeatured / firstFeaturedAt）
        when(contentMapper.updatePostFeatured(BIG_POST_ID, true, NOW, DEC)).thenReturn(1);
        when(contentMapper.updatePostFeatured(BIG_POST_ID, false, NOW, DEC)).thenReturn(1);
        when(contentMapper.updateCommentFeatured(777L, true, NOW, DEC)).thenReturn(1);
        when(contentMapper.updateCommentFeatured(777L, false, NOW, DEC)).thenReturn(1);
        ScoreContentFeatureRow feat = new ScoreContentFeatureRow();
        feat.setId(BIG_POST_ID);
        feat.setIsFeatured(true);
        feat.setFirstFeaturedAt(NOW);
        when(contentMapper.selectPostContentFeatures(List.of(BIG_POST_ID))).thenReturn(List.of(feat));
        when(contentMapper.selectCommentContentFeatures(List.of(777L))).thenReturn(List.of());

        mockMvc.perform(post("/api/admin/v1/posts/feature")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + BIG_POST_ID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(Long.toString(BIG_POST_ID)))
                .andExpect(jsonPath("$.data.isFeatured").value(true))
                .andExpect(jsonPath("$.data.firstFeaturedAt").value(NOW.getEpochSecond()));

        mockMvc.perform(post("/api/admin/v1/posts/unfeature")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + BIG_POST_ID + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isFeatured").value(false));

        mockMvc.perform(post("/api/admin/v1/community/comments/feature")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":777}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("777"))
                .andExpect(jsonPath("$.data.isFeatured").value(true));

        mockMvc.perform(post("/api/admin/v1/community/comments/unfeature")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"777\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isFeatured").value(false));

        // 单条内容积分明细、月度贡献汇总与月度积分明细
        ScoreLedgerEntity ledgerRow = new ScoreLedgerEntity();
        ledgerRow.setId(1L);
        ledgerRow.setContentType((short) 1);
        ledgerRow.setContentId(BIG_POST_ID);
        ledgerRow.setSource(ScoreSource.POST_BASE.getCode());
        ledgerRow.setEvent(ScoreEvent.GRANT.getCode());
        ledgerRow.setDelta(10);
        ledgerRow.setUserId(BIG_CREATOR_ID);
        ledgerRow.setSpaceId(BIG_SPACE_1);
        ledgerRow.setAttributedMonth(DEC);
        ledgerRow.setOccurredAt(NOW);
        ledgerRow.setOriginOccurredAt(NOW);
        when(ledgerMapper.selectList(any())).thenReturn(List.of(ledgerRow));

        mockMvc.perform(post("/api/admin/v1/community/score/records")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content_type\":1,\"content_id\":\"" + BIG_POST_ID + "\",\"page\":1,\"page_size\":20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total_points").value(10))
                .andExpect(jsonPath("$.data.list[0].creator_id").value(Long.toString(BIG_CREATOR_ID)))
                .andExpect(jsonPath("$.data.list[0].space_id").value(Long.toString(BIG_SPACE_1)));

        mockMvc.perform(post("/api/admin/v1/community/contribution/monthly")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\":\"2026-12\",\"page\":1,\"page_size\":20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(4))
                .andExpect(jsonPath("$.data.list[0].space_id").value(Long.toString(BIG_SPACE_1)));

        ScoreLedgerViewRow viewRow = new ScoreLedgerViewRow();
        viewRow.setId(55L);
        viewRow.setContentType((short) 1);
        viewRow.setContentId(BIG_POST_ID);
        viewRow.setSource(ScoreSource.POST_BASE.getCode());
        viewRow.setEvent(ScoreEvent.GRANT.getCode());
        viewRow.setDelta(10);
        viewRow.setUserId(BIG_CREATOR_ID);
        viewRow.setUserName("架构师小李");
        viewRow.setSpaceId(BIG_SPACE_1);
        viewRow.setSpaceName("开源架构空间");
        viewRow.setAttributedMonth(DEC);
        viewRow.setOccurredAt(NOW);
        viewRow.setOriginOccurredAt(NOW);
        viewRow.setContentTitle("高并发演进实践");
        viewRow.setContentDeleted(false);
        when(ledgerMapper.summarizeMonthLedger(eq(DEC), any(), isNull(), isNull(), eq((short) 1)))
                .thenReturn(new ScoreLedgerSummaryRow(1L, 10));
        when(ledgerMapper.selectMonthLedgerIds(eq(DEC), any(), isNull(), isNull(), eq((short) 1), eq(0), eq(20)))
                .thenReturn(List.of(55L));
        when(ledgerMapper.selectLedgerViewsByIds(List.of(55L))).thenReturn(List.of(viewRow));

        mockMvc.perform(post("/api/admin/v1/community/contribution/records")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\":\"2026-12\",\"content_type\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.net_points").value(10))
                .andExpect(jsonPath("$.data.list[0].id").value("55"))
                .andExpect(jsonPath("$.data.list[0].creator_id").value(Long.toString(BIG_CREATOR_ID)));

        // 快照批次运行主路由及全部 3 个别名路由
        when(batchMapper.startBatch(any(), eq(ScoreBatchStatus.RUNNING.getCode()), any(), any(),
                eq(ScoreBatchStatus.FAILED.getCode()), any())).thenReturn(99L);
        when(contentMapper.selectCreatorPostBatch(0L, 200)).thenReturn(List.of());
        when(contentMapper.selectDiscoverCommentBatch(0L, 200)).thenReturn(List.of());
        when(ledgerMapper.aggregateSpaceSnapshots(any(), any())).thenReturn(List.of());
        when(ledgerMapper.aggregateCreatorSnapshots(any(), any())).thenReturn(List.of());
        when(publicationMapper.selectList(any())).thenReturn(List.of());

        for (String path : List.of(
                "/api/admin/v1/community/score/batch/run",
                "/api/admin/v1/community/contribution-rank/batch/run",
                "/api/admin/v1/community/contribution-rank/snapshot/run",
                "/api/admin/v1/community/contribution-rank/publish"
        )) {
            mockMvc.perform(post(path)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.data.batch_id").value("99"))
                    .andExpect(jsonPath("$.data.skipped").value(false))
                    .andExpect(jsonPath("$.data.months").value(2));
        }

        // 非 12:00 Asia/Shanghai 的 cutoff_at 返回 400
        mockMvc.perform(post("/api/admin/v1/community/score/batch/run")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cutoff_at\":\"2026-12-15T11:30:00+08:00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(100));
    }

    private static ScoreSpaceMonthSnapshotEntity spaceSnapshot(
            long spaceId, String name, int total, Integer rank, int contributors, int featuredPosts
    ) {
        ScoreSpaceMonthSnapshotEntity row = new ScoreSpaceMonthSnapshotEntity();
        row.setSpaceId(spaceId);
        row.setSpaceName(name);
        row.setTotalPoints(total);
        row.setPostBase(total);
        row.setPostFeatured(0);
        row.setCommentBase(0);
        row.setCommentFeatured(0);
        row.setContributorCount(contributors);
        row.setFeaturedPostCount(featuredPosts);
        row.setRank(rank);
        return row;
    }
}
