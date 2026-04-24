package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.echofeed.api.account.dto.UserInfoDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.id.IdGenerator;
import io.github.kuebyte.base.mybatis.typehandler.SmallIntArrayTypeHandler;
import com.echofeed.post.MyBatisPlusTestSupport;
import com.echofeed.post.common.ScoreReconcileHook;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.config.DynamicPostConfigService;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.converter.PostConverter;
import com.echofeed.post.dto.post.AdminPostListReqDTO;
import com.echofeed.post.dto.post.AdminUpdatePostReqDTO;
import com.echofeed.post.dto.post.CreateOwnPostReqDTO;
import com.echofeed.post.dto.post.PostDashboardReqDTO;
import com.echofeed.post.dto.post.PostPinReqDTO;
import com.echofeed.post.dto.post.PostUnpinReqDTO;
import com.echofeed.post.dto.post.UpdateOwnPostReqDTO;
import com.echofeed.post.entity.MediaItem;
import com.echofeed.post.entity.MediaListJsonbTypeHandler;
import com.echofeed.post.entity.PostAdminLogEntity;
import com.echofeed.post.entity.PostDashboardRow;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostLikeCountsRow;
import com.echofeed.post.entity.PostScenePinEntity;
import com.echofeed.post.entity.PostStatisticsEntity;
import com.echofeed.post.enums.ContentSource;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.PostStatus;
import com.echofeed.post.enums.PostType;
import com.echofeed.post.enums.PublishMode;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.manager.PostCacheManager;
import com.echofeed.post.manager.PostMetricsManager;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.mapper.PostAdminLogMapper;
import com.echofeed.post.mapper.PostLikeRecordMapper;
import com.echofeed.post.mapper.PostMapper;
import com.echofeed.post.mapper.PostPublishTaskMapper;
import com.echofeed.post.mapper.PostScenePinMapper;
import com.echofeed.post.mapper.PostStatisticsMapper;
import com.echofeed.post.mapper.PostTagRelationMapper;
import com.echofeed.post.mq.PostChangeEvent;
import com.echofeed.post.mq.PostEventPublisher;
import com.echofeed.post.vo.common.PageListVO;
import com.echofeed.post.vo.post.CreatePostVO;
import com.echofeed.post.vo.post.DashboardPostVO;
import com.echofeed.post.vo.post.LikeResultVO;
import com.echofeed.post.vo.post.PinResultVO;
import com.echofeed.post.vo.post.PostDetailVO;
import com.echofeed.post.vo.post.PostSummaryVO;
import com.echofeed.post.vo.tag.TagVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 帖子领域规则与拆分后五大核心服务（命令、查询、置顶、看板、点赞）及 Caffeine 指标缓存单元测试。
 */
@ExtendWith(MockitoExtension.class)
class PostDomainAndServiceTest {

    @Mock
    private PostMapper postMapper;
    @Mock
    private PostTagRelationMapper tagRelMapper;
    @Mock
    private PostLikeRecordMapper likeRecordMapper;
    @Mock
    private PostStatisticsMapper statisticsMapper;
    @Mock
    private PostScenePinMapper scenePinMapper;
    @Mock
    private PostPublishTaskMapper publishTaskMapper;
    @Mock
    private PostAdminLogMapper postAdminLogMapper;
    @Mock
    private TagService tagService;
    @Mock
    private ClueService clueService;
    @Mock
    private PostCacheManager postCacheManager;
    @Mock
    private PostEventPublisher eventPublisher;
    @Mock
    private PostMetricsManager metricsManager;
    @Mock
    private AccountManager accountManager;
    @Mock
    private IdGenerator idGenerator;
    @Mock
    private ObjectProvider<ScoreReconcileHook> scoreHookProvider;
    @Mock
    private ScoreReconcileHook scoreReconcileHook;

    private PostCommandService commandService;
    private PostQueryService queryService;
    private PostPinService pinService;
    private PostDashboardService dashboardService;
    private PostLikeService likeService;

    @BeforeAll
    static void initMyBatisLambdaCache() {
        MyBatisPlusTestSupport.initCoreEntityLambdaCache();
    }

    @BeforeEach
    void setUp() {
        CommunityPostProperties props = new CommunityPostProperties();
        DynamicPostConfigService dynConfig = new DynamicPostConfigService(props);
        lenient().when(scoreHookProvider.getIfAvailable()).thenReturn(scoreReconcileHook);

        commandService = new PostCommandService(
                postMapper,
                tagRelMapper,
                statisticsMapper,
                scenePinMapper,
                publishTaskMapper,
                postAdminLogMapper,
                tagService,
                clueService,
                postCacheManager,
                eventPublisher,
                accountManager,
                idGenerator,
                PostTransactionHelper.noOp(),
                PostConverter.INSTANCE,
                new ObjectMapper(),
                scoreHookProvider
        );
        likeService = new PostLikeService(postMapper, likeRecordMapper, postCacheManager, eventPublisher);
        queryService = new PostQueryService(
                postMapper,
                scenePinMapper,
                publishTaskMapper,
                tagService,
                likeService,
                postCacheManager,
                metricsManager,
                accountManager
        );
        pinService = new PostPinService(postMapper, scenePinMapper, postCacheManager, eventPublisher, dynConfig);
        dashboardService = new PostDashboardService(postMapper, tagService, props);
    }

    @Test
    void fieldLengthAndVideoCoverValidationRules() {
        // 标题超过 50 字符触发 POST_TITLE_TOO_LONG
        String longTitle = "标".repeat(51);
        BusinessException titleEx = assertThrows(BusinessException.class,
                () -> PostDomainRules.validateFieldLengths(longTitle, "正常正文", ""));
        assertEquals(PostErrorCode.POST_TITLE_TOO_LONG.getCode(), titleEx.getCode());

        // 正文超过 1000 字符触发 POST_CONTENT_TOO_LONG
        String longContent = "文".repeat(1001);
        BusinessException contentEx = assertThrows(BusinessException.class,
                () -> PostDomainRules.validateFieldLengths("正常标题", longContent, ""));
        assertEquals(PostErrorCode.POST_CONTENT_TOO_LONG.getCode(), contentEx.getCode());

        // 视频帖缺少封面报错
        BusinessException videoCoverEx = assertThrows(BusinessException.class,
                () -> PostDomainRules.validatePostTypeFields(
                        PostType.VIDEO.getCode(), List.of(), "https://cdn.example.com/a.mp4", "", ""));
        assertEquals(PostErrorCode.POST_VIDEO_COVER_URL_REQUIRED.getCode(), videoCoverEx.getCode());

        // 视频时长超过 600 秒报错
        MediaItem longVideo = new MediaItem("https://cdn.example.com/a.mp4", PostConstants.MEDIA_TYPE_VIDEO);
        longVideo.setDuration(601);
        assertThrows(BusinessException.class, () -> PostDomainRules.validateMedia(List.of(longVideo)));

        // 背景色格式校验
        BusinessException colorEx = assertThrows(BusinessException.class,
                () -> PostDomainRules.validateCoverBackgroundColor("FF5733"));
        assertEquals(PostErrorCode.POST_COVER_BG_COLOR_FORMAT.getCode(), colorEx.getCode());
    }

    @Test
    void scheduledPublishTimeAndRequestHashRules() {
        long now = 1_700_000_000L;
        // 定时时间不足最小延迟拒绝
        BusinessException soonEx = assertThrows(BusinessException.class,
                () -> PostDomainRules.validatePublishSchedule(
                        PublishMode.SCHEDULED, now + 20, now, PostConstants.SCHEDULED_PUBLISH_MIN_DELAY_CLIENT_SEC));
        assertEquals(PostErrorCode.POST_SCHEDULED_AT_TOO_SOON.getCode(), soonEx.getCode());

        // 传入毫秒级时间戳拒绝
        BusinessException msEx = assertThrows(BusinessException.class,
                () -> PostDomainRules.validatePublishSchedule(
                        PublishMode.SCHEDULED, now * 1000L, now, PostConstants.SCHEDULED_PUBLISH_MIN_DELAY_ADMIN_SEC));
        assertEquals(PostErrorCode.POST_SCHEDULED_AT_INVALID.getCode(), msEx.getCode());

        // 相同参数产生相同 SHA256，不同内容产生不同摘要
        String h1 = PostDomainRules.computeScheduledRequestHash(101L, "标题", "正文", 1, List.of(1), now + 1000);
        String h2 = PostDomainRules.computeScheduledRequestHash(101L, "标题", "正文", 1, List.of(1), now + 1000);
        String h3 = PostDomainRules.computeScheduledRequestHash(101L, "标题变更", "正文", 1, List.of(1), now + 1000);
        assertEquals(h1, h2);
        assertNotEquals(h1, h3);
        assertEquals(64, h1.length());
    }

    @Test
    void createOwnPostPreloadsRpcBeforeDbEnforcesClientDefaultsAndTriggersScoreHook() {
        UserInfoDTO authorInfo = new UserInfoDTO();
        authorInfo.setUserId(10086L);
        authorInfo.setNickname("林浅");
        when(accountManager.getUser(10086L)).thenReturn(authorInfo);
        when(accountManager.getSpaceName(88L)).thenReturn("创作者空间");
        when(idGenerator.nextId(PostConstants.BIZ_TAG_POST)).thenReturn(9001001L);
        doAnswer(inv -> {
            PostEntity entity = inv.getArgument(0);
            entity.setId(5001L);
            return 1;
        }).when(postMapper).insert(any(PostEntity.class));
        when(eventPublisher.buildEvent(any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(new PostChangeEvent());

        CreateOwnPostReqDTO req = new CreateOwnPostReqDTO();
        req.setTitle("今日社区分享");
        req.setContent("分享一段精彩内容");
        req.setPostType(PostType.IMAGE.getCode());
        req.setImageUrls(List.of("https://cdn.example.com/1.png"));
        req.setTagIds(List.of(10L, 20L));

        CreatePostVO result = commandService.createOwnPost(req, 10086L, "creator", 88L, "", "req-1");
        assertTrue(result.isCreated());
        assertEquals(5001L, result.getId());
        assertEquals(9001001L, result.getBizPostId());

        // 严守事务边界：外部 account-service RPC 必须先于数据库 insert 完成
        InOrder order = inOrder(accountManager, postMapper);
        order.verify(accountManager).getUser(10086L);
        order.verify(accountManager).getSpaceName(88L);
        order.verify(postMapper).insert(any(PostEntity.class));

        // C 端固定服务端兜底字段：target_audience=[1]、base_like_count=0、creator -> contentSource=1
        ArgumentCaptor<PostEntity> cap = ArgumentCaptor.forClass(PostEntity.class);
        verify(postMapper).insert(cap.capture());
        assertEquals((short) PostStatus.PUBLISHED.getCode(), cap.getValue().getStatus());
        assertEquals(10086L, cap.getValue().getContributorUserId());
        assertEquals(List.of(TargetAudience.DISCOVER.getCode()), cap.getValue().getTargetAudience());
        assertEquals(0, cap.getValue().getBaseLikeCount());
        assertEquals(ContentSource.CREATOR.getCode(), cap.getValue().getContentSource().intValue());
        assertEquals("林浅", cap.getValue().getSourceAuthor());
        assertEquals("创作者空间", cap.getValue().getSourceSpace());

        verify(tagRelMapper).batchInsert(eq(5001L), eq(List.of(10L, 20L)), anyLong());
        verify(statisticsMapper).initZeroIfMissing(eq(5001L), anyLong());
        verify(eventPublisher).publishWithOutboxFallback(any());
        verify(scoreReconcileHook).onPostPublished(eq(5001L), eq(10086L), eq(88L), any());
    }

    @Test
    void createOwnScheduledPostStrictlyRequiresIdempotencyKey() {
        CreateOwnPostReqDTO req = new CreateOwnPostReqDTO();
        req.setTitle("定时发帖测试");
        req.setContent("定时内容");
        req.setPostType(PostType.TEXT.getCode());
        req.setCoverUrl("https://cdn.example.com/c.png");
        req.setPublishMode(PublishMode.SCHEDULED.getCode());
        req.setScheduledAt(Instant.now().getEpochSecond() + 3600);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> commandService.createOwnPost(req, 10086L, "user", 88L, "   ", "req-sched"));
        assertEquals(PostErrorCode.PARAM_INVALID.getCode(), ex.getCode());
        verify(postMapper, never()).insert(any(PostEntity.class));
    }

    @Test
    void updateOwnPostRejectsNonOwnerAndAllowsAdmin() {
        PostEntity existing = new PostEntity();
        existing.setId(5001L);
        existing.setCreatedBy(1001L);
        existing.setContributorUserId(1001L);
        existing.setStatus((short) PostStatus.PUBLISHED.getCode());
        existing.setIsDeleted(false);
        existing.setPostType((long) PostType.TEXT.getCode());
        existing.setCoverUrl("https://cdn.example.com/c.png");
        existing.setTargetAudience(List.of(1));
        when(postMapper.findByIdOrPostId(5001L)).thenReturn(existing);

        UpdateOwnPostReqDTO req = new UpdateOwnPostReqDTO();
        req.setTitle("越权修改");

        // 非作者非管理员被拒绝 403 (code 102)
        BusinessException forbidden = assertThrows(BusinessException.class,
                () -> commandService.updateOwnPost(5001L, req, 2002L, "user"));
        assertEquals(PostErrorCode.UNAUTHORIZED.getCode(), forbidden.getCode());
        verify(postMapper, never()).update(isNull(), any());
        verify(postMapper, never()).updateById(any(PostEntity.class));

        // 管理员可放行（通过 LambdaUpdateWrapper 精准更新）
        commandService.updateOwnPost(5001L, req, 9999L, "admin");
        verify(postMapper).update(isNull(), any(LambdaUpdateWrapper.class));
        verify(postMapper, never()).updateById(any(PostEntity.class));
    }

    @Test
    void unpublishPostPersistsReasonNoteIntoAdminAuditLog() {
        PostEntity post = new PostEntity();
        post.setId(7101L);
        post.setStatus((short) PostStatus.PUBLISHED.getCode());
        post.setIsDeleted(false);
        post.setTargetAudience(List.of(1));
        when(postMapper.findByIdOrPostId(7101L)).thenReturn(post);
        when(eventPublisher.buildEvent(any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(new PostChangeEvent());

        commandService.unpublishPost(7101L, "content_violation", "涉嫌外部广告导流", 9001L, "ops_alice");

        ArgumentCaptor<PostAdminLogEntity> logCaptor = ArgumentCaptor.forClass(PostAdminLogEntity.class);
        verify(postAdminLogMapper).insertPostAdminLog(logCaptor.capture());
        PostAdminLogEntity saved = logCaptor.getValue();
        assertEquals("post", saved.getScope());
        assertEquals("unpublish", saved.getAction());
        assertEquals(7101L, saved.getPostId());
        assertEquals(9001L, saved.getOperatorId());
        assertEquals("ops_alice", saved.getOperatorName());
        assertTrue(saved.getAfterState().contains("content_violation"));
        assertTrue(saved.getAfterState().contains("涉嫌外部广告导流"));
        verify(postCacheManager).evictPostDetail(7101L);
        verify(scoreReconcileHook).onPostRemoved(eq(7101L), any());
    }

    @Test
    void anonymousPostDetailMasksAuthorAndComputesIsSelfOnlyFromVerifiedViewer() {
        PostEntity entity = new PostEntity();
        entity.setId(777L);
        entity.setPostId(888777L);
        entity.setTitle("匿名心声");
        entity.setContent("匿名内容");
        entity.setStatus((short) PostStatus.PUBLISHED.getCode());
        entity.setIsDeleted(false);
        entity.setAnonymousEnabled(true);
        entity.setCreatedBy(3001L);
        entity.setContributorUserId(3001L);
        entity.setSourceAuthor("真实姓名");
        entity.setSourceSpace("真实空间");
        entity.setSourceSpaceId(55L);
        entity.setTargetAudience(List.of(1));

        when(postMapper.findByIdOrPostId(888777L)).thenReturn(entity);
        when(tagService.batchGetTagsByPostIds(List.of(777L))).thenReturn(Map.of(777L, List.of(new TagVO(1L, "讨论", 1L))));
        when(metricsManager.getRawStats(777L)).thenReturn(new PostStatisticsEntity());

        // 陌生人（即使传入 body user_id=3001 作为点赞查询主体，但 verifiedViewerUserId=0）不能看到 isSelf=true
        PostDetailVO strangerView = queryService.getPublicPostDetail(888777L, 3001L, 0L);
        assertFalse(strangerView.isSelf());
        assertEquals(PostConstants.ANON_AUTHOR_NAME, strangerView.getSourceAuthor());
        assertNull(strangerView.getSourceAuthorUserId());
        assertEquals("", strangerView.getSourceSpace());
        assertEquals(0L, strangerView.getSourceSpaceId());

        // 作者本人通过真实 JWT 核验（verifiedViewerUserId=3001）可见 isSelf=true，但依然保持匿名展示脱敏
        PostDetailVO ownerView = queryService.getPublicPostDetail(888777L, 3001L, 3001L);
        assertTrue(ownerView.isSelf());
        assertTrue(ownerView.getAuthor().isSelf());
        assertEquals(PostConstants.ANON_AUTHOR_NAME, ownerView.getAuthor().getDisplayName());
    }

    @Test
    void cachedPostDetailRefreshesExpiredPinAndFeaturedState() {
        long now = Instant.now().getEpochSecond();
        PostEntity entity = new PostEntity();
        entity.setId(778L);
        entity.setPostId(778L);
        entity.setStatus((short) PostStatus.PUBLISHED.getCode());
        entity.setIsDeleted(false);
        entity.setIsPinned(true);
        entity.setPinnedAt(now - 7200);
        entity.setPinnedExpireAt(now - 60); // 已过期
        entity.setIsFeatured(true);
        entity.setRealLikeCount(18);
        entity.setDisplayLikeCount(28);
        entity.setTargetAudience(List.of(1));

        PostDetailVO staleCached = new PostDetailVO();
        staleCached.setId(778L);
        staleCached.setPostId(778L);
        staleCached.setPinned(true);
        staleCached.setPinnedAt(now - 7200);
        staleCached.setPinnedExpireAt(now - 60);
        staleCached.setFeatured(false);
        staleCached.setRealLikeCount(5);

        when(postMapper.findByIdOrPostId(778L)).thenReturn(entity);
        when(postCacheManager.getPostDetail(778L)).thenReturn(staleCached);

        PostDetailVO view = queryService.getPublicPostDetail(778L, 0L, 0L);
        assertFalse(view.isPinned(), "缓存命中时已过期的置顶态必须被实时修正为 false");
        assertNull(view.getPinnedAt());
        assertNull(view.getPinnedExpireAt());
        assertTrue(view.isFeatured(), "缓存命中时精选态必须与主表实时同步");
        assertEquals(18, view.getRealLikeCount());
        assertEquals(28, view.getDisplayLikeCount());
    }

    @Test
    void likeAndUnlikeAreIdempotentAndBatchQueryUsesSet() {
        PostEntity post = new PostEntity();
        post.setId(601L);
        post.setStatus((short) PostStatus.PUBLISHED.getCode());
        post.setIsDeleted(false);
        post.setBaseLikeCount(5);
        post.setRealLikeCount(2);
        post.setDisplayLikeCount(7);
        when(postCacheManager.allowLikeAction(101L)).thenReturn(true);
        when(postMapper.findByIdOrPostId(601L)).thenReturn(post);
        when(likeRecordMapper.insertIgnore(eq(601L), eq(101L), anyShort(), anyLong())).thenReturn(1, 0);
        when(postMapper.incLikeCountReturning(eq(601L), anyLong())).thenReturn(new PostLikeCountsRow(3, 8));
        when(eventPublisher.buildEvent(any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(new PostChangeEvent());

        // 首次点赞递增（通过 UPDATE ... RETURNING 原子回传）
        LikeResultVO first = likeService.likePost(601L, 101L, 1);
        assertTrue(first.isSuccess());
        assertTrue(first.isLiked());
        assertFalse(first.isAlreadyLiked());
        assertFalse(first.isNotLiked());
        assertEquals(0, first.getStatus());
        assertEquals(3, first.getRealLikeCount());
        assertEquals(8, first.getDisplayLikeCount());
        verify(postMapper).incLikeCountReturning(eq(601L), anyLong());

        // 重复点赞幂等不重复递增，且 already_liked=true
        LikeResultVO dup = likeService.likePost(601L, 101L, 1);
        assertTrue(dup.isSuccess());
        assertTrue(dup.isLiked());
        assertTrue(dup.isAlreadyLiked());
        assertEquals(3, dup.getRealLikeCount());

        // 取消点赞
        when(likeRecordMapper.delete(any(LambdaQueryWrapper.class))).thenReturn(1, 0);
        when(postMapper.decLikeCountReturning(eq(601L), anyLong())).thenReturn(new PostLikeCountsRow(2, 7));
        LikeResultVO unliked = likeService.unlikePost(601L, 101L);
        assertTrue(unliked.isSuccess());
        assertFalse(unliked.isLiked());
        assertFalse(unliked.isNotLiked());
        assertEquals(2, unliked.getRealLikeCount());
        assertEquals(7, unliked.getDisplayLikeCount());
        verify(postMapper).decLikeCountReturning(eq(601L), anyLong());

        // 重复取消点赞幂等且 not_liked=true
        LikeResultVO dupUnlike = likeService.unlikePost(601L, 101L);
        assertTrue(dupUnlike.isSuccess());
        assertFalse(dupUnlike.isLiked());
        assertTrue(dupUnlike.isNotLiked());

        // 批量查点赞态命中缓存 SMISMEMBER 直接返回 Set<Long>
        when(postCacheManager.batchGetLikedPostIdsIfCached(101L, List.of(601L, 602L))).thenReturn(Set.of(601L));
        Set<Long> likedSet = likeService.batchGetLikedPostIds(101L, List.of(601L, 602L));
        assertEquals(Set.of(601L), likedSet);
    }

    @Test
    void pinPostEvictsOldestWhenMaxCountReachedAndMultiSceneUnpinPreservesRemainingPin() {
        long now = Instant.now().getEpochSecond();
        PostEntity target = new PostEntity();
        target.setId(300L);
        target.setStatus((short) PostStatus.PUBLISHED.getCode());
        target.setIsDeleted(false);
        target.setIsPinned(false);
        target.setTargetAudience(List.of(1));

        PostEntity oldest = new PostEntity();
        oldest.setId(100L);
        oldest.setIsPinned(true);
        oldest.setPinnedAt(now - 3600);
        oldest.setTargetAudience(List.of(1));

        PostEntity second = new PostEntity();
        second.setId(200L);
        second.setIsPinned(true);
        second.setPinnedAt(now - 1800);
        second.setTargetAudience(List.of(1));

        when(postMapper.findByIdOrPostId(300L)).thenReturn(target);
        when(postMapper.lockActivePinnedPosts(anyLong())).thenReturn(List.of(oldest, second));
        when(eventPublisher.buildEvent(any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(new PostChangeEvent());

        PostPinReqDTO req = new PostPinReqDTO();
        req.setId(300L);
        PinResultVO res = pinService.pinPost(req, 1L);
        assertTrue(res.isSuccess());
        assertEquals(100L, res.getUnpinnedPostId());
        assertFalse(oldest.getIsPinned());
        assertTrue(target.getIsPinned());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<PostEntity>> wrapperCaptor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(postMapper, times(2)).update(isNull(), wrapperCaptor.capture());
        verify(postMapper, never()).updateById(any(PostEntity.class));
        // 被挤出的旧置顶帖必须显式置空 pinned_at 与 pinned_expire_at
        LambdaUpdateWrapper<PostEntity> evictWrapper = wrapperCaptor.getAllValues().getFirst();
        assertTrue(evictWrapper.getSqlSet().contains("pinned_at="));
        assertTrue(evictWrapper.getSqlSet().contains("pinned_expire_at="));
        assertTrue(evictWrapper.getParamNameValuePairs().containsValue(null));

        // 多场景取消 discover 置顶时，若 featured 仍有生效置顶，主表 is_pinned 必须保持 true 并对齐剩余置顶过期时间
        PostScenePinEntity remainingFeatured = new PostScenePinEntity();
        remainingFeatured.setScene("featured");
        remainingFeatured.setPostRecordId(300L);
        remainingFeatured.setPinnedAt(now - 300);
        remainingFeatured.setExpireAt(now + 7200);
        when(scenePinMapper.findActiveByPost(eq(300L), anyLong())).thenReturn(List.of(remainingFeatured));

        PostUnpinReqDTO unpinDiscover = new PostUnpinReqDTO();
        unpinDiscover.setId(300L);
        unpinDiscover.setScene("discover");
        pinService.unpinPost(unpinDiscover, 1L);
        assertTrue(target.getIsPinned());
        assertEquals(now + 7200, target.getPinnedExpireAt());

        // 当全部场景置顶均清空时，主表 is_pinned 才置为 false
        when(scenePinMapper.findActiveByPost(eq(300L), anyLong())).thenReturn(List.of());
        PostUnpinReqDTO unpinFeatured = new PostUnpinReqDTO();
        unpinFeatured.setId(300L);
        unpinFeatured.setScene("featured");
        pinService.unpinPost(unpinFeatured, 1L);
        assertFalse(target.getIsPinned());
        assertNull(target.getPinnedExpireAt());
    }

    @Test
    @SuppressWarnings("unchecked")
    void bug02NullFieldUpdatesUseLambdaUpdateWrapperWithoutOverwritingCounters() {
        long now = Instant.now().getEpochSecond();
        PostEntity post = new PostEntity();
        post.setId(8801L);
        post.setStatus((short) PostStatus.PUBLISHED.getCode());
        post.setIsDeleted(false);
        post.setIsPinned(true);
        post.setPinnedAt(now - 600);
        post.setPinnedExpireAt(now + 3600);
        post.setPostType((long) PostType.VIDEO.getCode());
        post.setVideoUrl("https://cdn.example.com/demo.mp4");
        post.setVideoVid("vid-01");
        post.setCoverUrl("https://cdn.example.com/cover.png");
        post.setCoverBackgroundColor("#112233");
        post.setSummary("原摘要");
        post.setContent("原正文");
        post.setSourceSpaceId(55L);
        post.setTemplateGroupId(66L);
        post.setTemplateItemId(77L);
        post.setRealLikeCount(99);
        post.setIsFeatured(true);
        post.setTargetAudience(List.of(1));

        when(postMapper.findByIdOrPostId(8801L)).thenReturn(post);
        when(eventPublisher.buildEvent(any(), any(), any(), anyLong(), any(), any(), any()))
                .thenReturn(new PostChangeEvent());

        // 1. 取消置顶必须显式置空 pinned_at / pinned_expire_at，且不触碰点赞/精选列
        PostUnpinReqDTO unpinReq = new PostUnpinReqDTO();
        unpinReq.setId(8801L);
        pinService.unpinPost(unpinReq, 9001L);

        // 2. 下架且不传原因必须显式置空 unpublish_reason / current_publish_task_id / pinned_at / pinned_expire_at
        commandService.unpublishPost(8801L, "", "", 9001L, "ops");

        // 3. 重新上架必须显式置空 unpublish_reason / current_publish_task_id
        commandService.publishPost(8801L, 9001L);

        // 4. 编辑帖子：视频切图文、清空摘要/正文/背景色/空间/模板关联，且更新 target_audience 与 media
        AdminUpdatePostReqDTO updateReq = new AdminUpdatePostReqDTO();
        updateReq.setPostType(PostType.TEXT.getCode());
        updateReq.setSummary("");
        updateReq.setContent("");
        updateReq.setCoverBackgroundColor("");
        updateReq.setSourceSpaceId(0L);
        updateReq.setTemplateGroupId(0L);
        updateReq.setTemplateItemId(0L);
        updateReq.setTargetAudience(List.of(1, 2));
        updateReq.setImageUrls(List.of("https://cdn.example.com/new.png"));
        commandService.updateAdminPost(8801L, updateReq, 9001L);

        ArgumentCaptor<LambdaUpdateWrapper<PostEntity>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(postMapper, times(4)).update(isNull(), captor.capture());
        verify(postMapper, never()).updateById(any(PostEntity.class));

        List<LambdaUpdateWrapper<PostEntity>> wrappers = captor.getAllValues();

        // 校验 unpin
        String unpinSet = wrappers.get(0).getSqlSet();
        assertTrue(unpinSet.contains("is_pinned="));
        assertTrue(unpinSet.contains("pinned_at="));
        assertTrue(unpinSet.contains("pinned_expire_at="));
        assertFalse(unpinSet.contains("real_like_count"));
        assertFalse(unpinSet.contains("is_featured"));

        // 校验 unpublish
        String unpublishSet = wrappers.get(1).getSqlSet();
        assertTrue(unpublishSet.contains("unpublish_reason="));
        assertTrue(unpublishSet.contains("current_publish_task_id="));
        assertTrue(unpublishSet.contains("pinned_at="));
        assertTrue(unpublishSet.contains("pinned_expire_at="));
        assertFalse(unpublishSet.contains("real_like_count"));

        // 校验 publish
        String publishSet = wrappers.get(2).getSqlSet();
        assertTrue(publishSet.contains("unpublish_reason="));
        assertTrue(publishSet.contains("current_publish_task_id="));
        assertFalse(publishSet.contains("real_like_count"));

        // 校验 updateAdminPost
        LambdaUpdateWrapper<PostEntity> editWrapper = wrappers.get(3);
        String editSet = editWrapper.getSqlSet();
        assertTrue(editSet.contains("video_url="));
        assertTrue(editSet.contains("source_space_id="));
        assertTrue(editSet.contains("template_group_id="));
        assertTrue(editSet.contains("template_item_id="));
        assertTrue(editSet.contains("cover_background_color="));
        assertTrue(editSet.contains("summary="));
        assertTrue(editSet.contains("content="));
        assertTrue(editSet.contains(SmallIntArrayTypeHandler.class.getName()));
        assertTrue(editSet.contains(MediaListJsonbTypeHandler.class.getName()));
        assertFalse(editSet.contains("real_like_count"));
        assertFalse(editSet.contains("display_like_count"));
        assertFalse(editSet.contains("is_featured"));
        assertNull(post.getVideoUrl());
        assertNull(post.getSourceSpaceId());
        assertNull(post.getTemplateGroupId());
        assertNull(post.getTemplateItemId());
        assertNull(post.getCoverBackgroundColor());
        assertEquals("", post.getSummary());
        assertEquals("", post.getContent());
    }

    @Test
    void bug03ListAdminPostsShortCircuitsOnEmptyOutOfRangePage() {
        Page<PostEntity> emptyPage = new Page<>(10, 20, 25L);
        emptyPage.setRecords(List.of());
        when(postMapper.selectAdminPage(
                any(Page.class), anyString(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), anyLong()))
                .thenReturn(emptyPage);

        AdminPostListReqDTO req = new AdminPostListReqDTO();
        req.setPage(10);
        req.setPageSize(20);
        req.setScene("discover");

        PageListVO<PostSummaryVO> result = queryService.listAdminPosts(req);
        assertEquals(25L, result.getTotal());
        assertTrue(result.getList().isEmpty());
        // 越界空页必须直接短路，严禁触发空集合 IN () 批量关联查询
        verify(tagService, never()).batchGetTagsByPostIds(anyCollection());
        verify(publishTaskMapper, never()).findLatestByPostIds(anyCollection());
        verify(scenePinMapper, never()).findActiveBySceneAndPosts(anyString(), anyCollection(), anyLong());
    }

    @Test
    void dashboardDelegatesSortingToPgAndComputesRates() {
        PostDashboardRow row = new PostDashboardRow();
        row.setId(901L);
        row.setTitle("高并发调优");
        row.setPublishedAt(1_700_000_000L);
        row.setTargetAudience(List.of(1));
        row.setContentSource((short) 1);
        row.setSourceSpace("架构空间");
        row.setSourceAuthor("张工");
        row.setRealLikeCount(25);
        row.setExposureCount(500L);
        row.setValidViewCount(100L);
        row.setFinishReadCount(60L);

        Page<PostDashboardRow> pgPage = new Page<>(1, 20, 1L);
        pgPage.setRecords(List.of(row));
        when(postMapper.selectDashboardPage(
                any(Page.class), eq("高并发\\%"), isNull(), isNull(), isNull(), isNull(), eq("like_count"), eq(false)))
                .thenReturn(pgPage);
        when(tagService.batchGetTagsByPostIds(List.of(901L)))
                .thenReturn(Map.of(901L, List.of(new TagVO(1L, "性能", 1L))));

        PostDashboardReqDTO req = new PostDashboardReqDTO();
        req.setKeyword("高并发%");
        req.setSortBy("like_count");
        req.setSortOrder("desc");

        PageListVO<DashboardPostVO> out = dashboardService.getDashboard(req);
        assertEquals(1L, out.getTotal());
        DashboardPostVO item = out.getList().getFirst();
        assertEquals(901L, item.getPostId());
        assertEquals(0.2, item.getClickRate(), 1e-6);
        assertEquals(0.25, item.getLikeRate(), 1e-6);
        assertEquals(0.6, item.getFinishReadRate(), 1e-6);
        verify(postMapper).selectDashboardPage(
                any(Page.class), eq("高并发\\%"), any(), any(), any(), any(), eq("like_count"), anyBoolean());
    }

    @Test
    void bug04PostMetricsManagerCaffeineBoundedCacheEnforcesMaxSizeAndTtl() throws InterruptedException {
        CommunityPostProperties props = new CommunityPostProperties();
        props.getMetricsProvider().setCacheMaxSize(3);
        props.getMetricsProvider().setCacheTtl(Duration.ofSeconds(30));
        PostMetricsManager manager = new PostMetricsManager(statisticsMapper, props);

        when(statisticsMapper.findByPostId(anyLong())).thenAnswer(inv -> {
            long id = inv.getArgument(0);
            PostStatisticsEntity e = new PostStatisticsEntity();
            e.setPostId(id);
            e.setValidViewCount(id * 10);
            return e;
        });
        when(statisticsMapper.findByPostIds(anyCollection())).thenAnswer(inv -> {
            @SuppressWarnings("unchecked")
            List<Long> ids = List.copyOf(inv.getArgument(0));
            return ids.stream().map(id -> {
                PostStatisticsEntity e = new PostStatisticsEntity();
                e.setPostId(id);
                e.setValidViewCount(id * 10);
                return e;
            }).toList();
        });

        // 写入 1、2、3 后命中上限 3
        assertEquals(10L, manager.getRawStats(1L).getValidViewCount());
        assertEquals(20L, manager.getRawStats(2L).getValidViewCount());
        assertEquals(30L, manager.getRawStats(3L).getValidViewCount());
        assertEquals(3, manager.cacheSize());

        // 再次命中 1 不回源，继续写入 4 后容量仍严格受限于 3
        assertEquals(10L, manager.getRawStats(1L).getValidViewCount());
        verify(statisticsMapper, times(1)).findByPostId(1L);
        assertEquals(40L, manager.getRawStats(4L).getValidViewCount());
        assertEquals(3, manager.cacheSize());

        // 批量加载超过上限条目后仍严格受限于 cacheMaxSize=3
        Map<Long, PostStatisticsEntity> batch = manager.batchGetRawStats(List.of(10L, 11L, 12L, 13L, 14L));
        assertEquals(5, batch.size());
        assertTrue(manager.cacheSize() <= 3);

        // 显式驱逐生效
        int sizeBeforeEvict = manager.cacheSize();
        manager.evict(14L);
        assertTrue(manager.cacheSize() <= sizeBeforeEvict);

        // 构造短 TTL 实例验证 expireAfterWrite 到期回源
        CommunityPostProperties shortTtlProps = new CommunityPostProperties();
        shortTtlProps.getMetricsProvider().setCacheMaxSize(10);
        shortTtlProps.getMetricsProvider().setCacheTtl(Duration.ofMillis(25));
        PostMetricsManager shortTtlManager = new PostMetricsManager(statisticsMapper, shortTtlProps);
        shortTtlManager.getRawStats(100L);
        verify(statisticsMapper, times(1)).findByPostId(100L);
        Thread.sleep(45L);
        shortTtlManager.getRawStats(100L);
        verify(statisticsMapper, times(2)).findByPostId(100L);
    }
}
