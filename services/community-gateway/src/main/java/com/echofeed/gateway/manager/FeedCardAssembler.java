package com.echofeed.gateway.manager;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.converter.FeedCardConverter;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.model.ActiveScenePin;
import com.echofeed.gateway.model.EntryNacosConfig;
import com.echofeed.gateway.model.PostProjection;
import com.echofeed.gateway.model.ScoredPost;
import com.echofeed.gateway.vo.EntryVO;
import com.echofeed.gateway.vo.FeaturedFeedCardVO;
import com.echofeed.gateway.vo.FeedCardVO;
import com.echofeed.gateway.vo.PostAuthorVO;
import com.echofeed.gateway.vo.PostTagVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Feed 卡片装配、权威详情回填、匿名与场景可见性安全校验及格式化器（依托 MapStruct {@link FeedCardConverter}）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FeedCardAssembler {

    private static final int MAX_DETAIL_BATCH_SIZE = 50;
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final PostDownstreamManager postManager;
    private final FeedCardConverter feedCardConverter;
    private final GatewayDynamicConfigService dynamicConfig;

    /**
     * 校验匿名帖作者覆盖信息是否完整一致，防止真实身份外泄。
     */
    public boolean isValidAnonymousPostAuthor(PostProjection p) {
        if (p == null) {
            return false;
        }
        if (p.getAnonymousEnabled() == null || !p.getAnonymousEnabled()) {
            return true;
        }
        PostAuthorVO author = p.getAuthor();
        if (author == null) {
            return false;
        }
        if (author.getDisplayName() == null || author.getDisplayName().isBlank()) {
            return false;
        }
        if (author.getAvatar() == null || author.getAvatar().isBlank()) {
            return false;
        }
        if (author.getSelf() == null || p.getSelf() == null) {
            return false;
        }
        return author.getSelf().equals(p.getSelf());
    }

    /**
     * 校验 discover 场景公开读帖子的匿名与归属安全字段。
     */
    public boolean isValidCurrentDiscoverPost(PostProjection p) {
        if (p == null || p.getAnonymousEnabled() == null || p.getSelf() == null) {
            return false;
        }
        if (p.getAuthor() != null
                && (p.getAuthor().getSelf() == null || !p.getAuthor().getSelf().equals(p.getSelf()))) {
            return false;
        }
        return isValidAnonymousPostAuthor(p);
    }

    /**
     * 判断帖子是否允许在 discover 主发现流展示。
     */
    public boolean visibleInDiscoverScene(PostProjection p) {
        return p != null && safeList(p.getTargetAudience()).contains(CommunityConstants.TARGET_AUDIENCE_DISCOVER);
    }

    /**
     * 判断帖子是否允许在 featured 精选频道展示。
     */
    public boolean visibleInFeaturedScene(PostProjection p) {
        if (p == null) {
            return false;
        }
        if (p.getContentSource() == CommunityConstants.CONTENT_SOURCE_MEMBER || p.getContentSource() == 0) {
            return true;
        }
        return safeList(p.getTargetAudience()).contains(CommunityConstants.TARGET_AUDIENCE_FEATURED);
    }

    /**
     * 判断帖子在指定场景下是否可见。
     */
    public boolean visibleInScene(PostProjection p, String scene) {
        return CommunityConstants.SCENE_FEATURED.equals(scene)
                ? visibleInFeaturedScene(p)
                : visibleInDiscoverScene(p);
    }

    /**
     * 校验帖子在批量详情中是否归属指定目标频道（空 target_audience 兼容放行）。
     */
    public boolean targetedAt(PostProjection p, int audience) {
        if (p == null) {
            return false;
        }
        List<Integer> ta = safeList(p.getTargetAudience());
        return ta.isEmpty() || ta.contains(audience);
    }

    /**
     * 将内部 {@link PostProjection} 装配为对外标准 {@link FeedCardVO}。
     */
    public FeedCardVO toFeedCard(PostProjection p, String scene, Instant now) {
        if (CommunityConstants.SCENE_DISCOVER.equals(scene) && !isValidAnonymousPostAuthor(p)) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "community: current post identity unavailable", "upstream_unavailable");
        }
        Instant effectiveNow = now != null ? now : Instant.now();

        FeedCardVO card = feedCardConverter.toBaseFeedCard(p);
        int postType = p.getPostType();
        if (postType == 0
                && (p.getCoverType() == CommunityConstants.COVER_TYPE_IMAGE
                || p.getCoverType() == CommunityConstants.COVER_TYPE_TEXT)) {
            postType = p.getCoverType();
        }
        card.setPostType(postType);
        card.setSummary(composeSummary(p.getCoverType(), safeStr(p.getTitle()), safeStr(p.getSummary())));

        String sourceSpaceName = safeStr(p.getSourceSpaceName());
        card.setSourceSpaceName(!sourceSpaceName.isEmpty() ? sourceSpaceName : safeStr(p.getSourceSpace()));
        card.setSourceName(composeSourceName(p));
        card.setDisplayLikeCount(p.getBaseLikeCount() + p.getRealLikeCount());
        card.setPinned(p.isPinnedAt(effectiveNow));
        card.setStatus(p.isOnline()
                ? CommunityConstants.FEED_CARD_STATUS_PUBLISHED
                : CommunityConstants.FEED_CARD_STATUS_OFFLINE);
        card.setTags(truncateTags(p.getTags(), CommunityConstants.MAX_FEED_CARD_TAGS));
        card.setImages(buildBodyImages(p, scene));

        if (CommunityConstants.SCENE_DISCOVER.equals(scene)) {
            card.setAnonymousEnabled(p.getAnonymousEnabled());
            card.setAuthor(p.getAuthor());
            card.setSelf(p.getSelf());
            if (p.getAuthor() != null) {
                card.setSourceName(p.getAuthor().getDisplayName());
                card.setSourceAuthor(safeStr(p.getAuthor().getDisplayName()));
                card.setSourceAvatar(p.getAuthor().getAvatar());
            }
            if (Boolean.TRUE.equals(p.getAnonymousEnabled())) {
                card.setSourceSpaceId(0L);
                card.setSourceSpaceName("");
                if (p.getAuthor() != null) {
                    card.setSourceName(p.getAuthor().getDisplayName());
                    card.setSourceAuthor(safeStr(p.getAuthor().getDisplayName()));
                    card.setSourceAvatar(p.getAuthor().getAvatar());
                }
            }
        }

        long createdUnix = 0L;
        if (p.getPublishedAt() > 0L) {
            createdUnix = p.getPublishedAt();
        } else if (p.getUpdatedAt() > 0L) {
            createdUnix = p.getUpdatedAt();
        } else if (p.getPublishTime() > 0L) {
            createdUnix = p.getPublishTime();
        }
        OffsetDateTime createdAt = OffsetDateTime.ofInstant(
                Instant.ofEpochSecond(createdUnix), CommunityConstants.DEFAULT_ZONE);
        card.setCreatedAt(createdAt);
        card.setPublishedAtDisplay(formatPublishedAt(createdAt, effectiveNow));
        return card;
    }

    /**
     * discover 场景卡片格式化：规范化实名作者名称并同步 source_author。
     */
    public FeedCardVO formatDiscoverCard(FeedCardVO card) {
        if (!Boolean.TRUE.equals(card.getAnonymousEnabled())) {
            card.setSourceName(composeAuthorName(card.getSourceName()));
        }
        card.setSourceAuthor(card.getSourceName() != null ? card.getSourceName() : "");
        return card;
    }

    /**
     * featured 场景卡片格式化：转换为强类型 {@link FeaturedFeedCardVO}，补齐 detail_url、前置封面与视频字段。
     */
    public FeaturedFeedCardVO formatFeaturedCard(FeedCardVO card, Instant now, String webBaseUrl) {
        FeaturedFeedCardVO vo = feedCardConverter.toFeaturedBaseCard(card);
        vo.setPublishedAtDisplay(formatPublishedAt(card.getCreatedAt(), now));

        if (webBaseUrl != null && !webBaseUrl.isBlank()) {
            vo.setDetailUrl(String.format("%s/posts/%d?post_type=%d", webBaseUrl, card.getId(), card.getPostType()));
        }

        List<String> images = card.getImages() != null ? new ArrayList<>(card.getImages()) : new ArrayList<>();
        if ((card.getCoverType() == CommunityConstants.COVER_TYPE_TEXT
                || card.getCoverType() == CommunityConstants.COVER_TYPE_VIDEO)
                && card.getCoverImageUrl() != null && !card.getCoverImageUrl().isEmpty()) {
            images.add(0, card.getCoverImageUrl());
        }
        if (!images.isEmpty()) {
            vo.setImages(images);
        }

        if (card.getVideoUrl() != null && !card.getVideoUrl().isEmpty()) {
            vo.setVideoUrl(card.getVideoUrl());
            vo.setVideoDuration(card.getVideoDuration() != null ? card.getVideoDuration() : 0);
        }
        return vo;
    }

    /**
     * discover 场景按批次扫描精排候选并校验权威详情可见性，保证补足目标页大小与精确 has_more。
     */
    public VisiblePageOutcome projectVisiblePage(
            String scene,
            int pageSize,
            int limit,
            List<ScoredPost> ranked,
            Long userId,
            Instant now
    ) {
        int defaultPageSize = dynamicConfig.getFeedPageSizeDefault(scene);
        int batchSize = Math.min(Math.max(pageSize + 1, defaultPageSize), MAX_DETAIL_BATCH_SIZE);
        int communityType = CommunityConstants.communityTypeFromScene(scene);

        List<FeedCardVO> cards = new ArrayList<>(limit + 1);
        List<ScoredPost> scored = new ArrayList<>(limit + 1);
        for (int offset = 0; offset < ranked.size(); offset += batchSize) {
            int end = Math.min(offset + batchSize, ranked.size());
            ProjectOutcome batch = projectCandidates(scene, ranked.subList(offset, end), communityType, userId, now);
            cards.addAll(batch.cards());
            scored.addAll(batch.scored());
            if (cards.size() > limit) {
                return new VisiblePageOutcome(
                        new ArrayList<>(cards.subList(0, limit)),
                        new ArrayList<>(scored.subList(0, limit)),
                        true
                );
            }
        }
        return new VisiblePageOutcome(cards, scored, false);
    }

    /**
     * 权威批量详情补齐、匿名与场景可见性安全校验及卡片投影。
     */
    public ProjectOutcome projectCandidates(
            String scene,
            List<ScoredPost> page,
            int communityType,
            Long userId,
            Instant now
    ) {
        if (page == null || page.isEmpty()) {
            return new ProjectOutcome(List.of(), List.of());
        }
        boolean requiresIdentity = CommunityConstants.SCENE_DISCOVER.equals(scene);
        List<Long> pageIds = new ArrayList<>(page.size());
        for (ScoredPost sp : page) {
            pageIds.add(sp.post().getId());
        }

        Map<Long, PostProjection> detailMap = null;
        if (postManager == null || !postManager.isPostClientAvailable()) {
            if (requiresIdentity) {
                throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                        "community: current post identity unavailable", "upstream_unavailable");
            }
        } else {
            try {
                List<PostProjection> projections = postManager.batchGetPostDetails(pageIds, communityType, userId);
                detailMap = new LinkedHashMap<>(projections.size());
                for (PostProjection p : projections) {
                    if (requiresIdentity && detailMap.containsKey(p.getId())) {
                        throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                                "community: duplicate post identity in batch detail", "upstream_unavailable");
                    }
                    if (requiresIdentity && p.isOnline() && visibleInScene(p, scene)) {
                        if (!isValidCurrentDiscoverPost(p)) {
                            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                                    "community: current post identity unavailable", "upstream_unavailable");
                        }
                    }
                    detailMap.put(p.getId(), p);
                }
            } catch (BusinessException ex) {
                if (requiresIdentity) {
                    throw ex;
                }
                log.warn("featured 批量详情拉取失败（回退正排投影）err={}", ex.getMessage());
            } catch (Exception ex) {
                if (requiresIdentity) {
                    throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                            "batch detail failed: " + ex.getMessage(), "upstream_unavailable", ex);
                }
                log.warn("featured 批量详情拉取异常（回退正排投影）err={}", ex.getMessage());
            }
        }

        List<FeedCardVO> cards = new ArrayList<>(page.size());
        List<ScoredPost> scored = new ArrayList<>(page.size());
        for (ScoredPost sp : page) {
            PostProjection post = sp.post();
            PostProjection detail = detailMap != null ? detailMap.get(post.getId()) : null;
            if (requiresIdentity) {
                if (detail == null || !detail.isOnline() || !visibleInScene(detail, scene)) {
                    continue;
                }
            }
            if (detailMap != null) {
                if (detail == null) {
                    continue;
                }
                PostProjection merged = feedCardConverter.copyProjection(detail);
                if (merged.getUpdatedAt() == 0L) {
                    merged.setUpdatedAt(post.getUpdatedAt());
                }
                if (post.isScenePinResolved() || (post.getPinType() != null && !post.getPinType().isEmpty())) {
                    merged.setPinned(post.isPinned());
                    merged.setPinType(post.getPinType());
                    merged.setPinExpireAt(post.getPinExpireAt());
                    merged.setScenePinResolved(post.isScenePinResolved());
                }
                post = merged;
            }
            if (post.getId() <= 0L || !post.isOnline()) {
                continue;
            }
            FeedCardVO card = toFeedCard(post, scene, now);
            if (CommunityConstants.SCENE_FEATURED.equals(scene)) {
                card.setDisplayLikeCount(post.getRealLikeCount());
            }
            cards.add(card);
            scored.add(sp);
        }
        return new ProjectOutcome(cards, scored);
    }

    /**
     * 解析强置顶帖子的权威可见投影（失败或不可见时静默回退普通分页）。
     */
    public PostProjection resolveStrongProjection(String scene, ActiveScenePin strongPin, Long userId) {
        if (postManager == null || !postManager.isPostClientAvailable()
                || strongPin == null || strongPin.getPostRecordId() <= 0L) {
            return null;
        }
        try {
            List<PostProjection> posts = postManager.batchGetPostDetails(
                    List.of(strongPin.getPostRecordId()),
                    CommunityConstants.communityTypeFromScene(scene),
                    userId
            );
            if (posts == null || posts.size() != 1) {
                return null;
            }
            PostProjection post = posts.get(0);
            if (post.getId() != strongPin.getPostRecordId()
                    || !post.isOnline()
                    || !visibleInScene(post, scene)) {
                return null;
            }
            if (CommunityConstants.SCENE_DISCOVER.equals(scene) && !isValidCurrentDiscoverPost(post)) {
                return null;
            }
            post.setPinned(true);
            post.setPinType(CommunityConstants.SCENE_PIN_TYPE_STRONG);
            post.setPinExpireAt(strongPin.getExpireAt());
            return post;
        } catch (Exception ex) {
            log.warn("强置顶权威详情拉取失败（回退普通页）scene={} post_id={} err={}",
                    scene, strongPin.getPostRecordId(), ex.getMessage());
            return null;
        }
    }

    /**
     * 为指定封面类型的卡片前置封面图（用于批量详情接口补充封面展示）。
     */
    public static void prependCoverImages(List<FeedCardVO> cards, int... coverTypes) {
        if (cards == null || cards.isEmpty() || coverTypes == null || coverTypes.length == 0) {
            return;
        }
        for (FeedCardVO card : cards) {
            boolean matches = false;
            for (int t : coverTypes) {
                if (card.getCoverType() == t) {
                    matches = true;
                    break;
                }
            }
            if (matches && card.getCoverImageUrl() != null && !card.getCoverImageUrl().isEmpty()) {
                List<String> existing = card.getImages();
                if (existing != null && !existing.isEmpty() && card.getCoverImageUrl().equals(existing.get(0))) {
                    continue;
                }
                List<String> merged = new ArrayList<>();
                merged.add(card.getCoverImageUrl());
                if (existing != null) {
                    merged.addAll(existing);
                }
                card.setImages(merged);
            }
        }
    }

    /**
     * 合并帖子级与频道级评论开关状态至卡片列表。
     */
    public static void applyChannelCommentsCapability(List<FeedCardVO> cards, boolean channelEnabled) {
        if (cards == null) {
            return;
        }
        for (FeedCardVO card : cards) {
            boolean postEnabled = card.getCommentsEnabled() == null || card.getCommentsEnabled();
            card.setCommentsEnabled(postEnabled && channelEnabled);
        }
    }

    /**
     * 相对发布时间展示格式化。
     */
    public static String formatPublishedAt(OffsetDateTime publishTime, Instant now) {
        if (publishTime == null) {
            return "刚刚";
        }
        long seconds = now.getEpochSecond() - publishTime.toEpochSecond();
        if (seconds < 60L) {
            return "刚刚";
        }
        if (seconds < 3600L) {
            return (seconds / 60L) + " 分钟前";
        }
        if (seconds < 86400L) {
            return (seconds / 3600L) + " 小时前";
        }
        if (seconds < 259200L) {
            return (seconds / 86400L) + " 天前";
        }
        return publishTime.atZoneSameInstant(CommunityConstants.DEFAULT_ZONE).format(DATE_FORMATTER);
    }

    /**
     * 精选频道点赞数格式化。
     */
    public static String formatLikeCount(int count) {
        if (count <= 0) {
            return "点赞";
        }
        if (count <= 10_000) {
            return Integer.toString(count);
        }
        if (count <= 99_999) {
            return (count / 10_000) + "w+";
        }
        return "10w+";
    }

    /**
     * 规范化作者名称（去除首尾空白）。
     */
    public static String composeAuthorName(String name) {
        return name != null ? name.trim() : "";
    }

    /**
     * 计算社区入口状态与 New 角标显示条件。
     */
    public static EntryVO computeEntryState(EntryNacosConfig cfg, long nowSec, long clickedAt, long spaceId) {
        boolean whitelisted = spaceId > 0L
                && cfg.spaceWhitelistIds() != null
                && cfg.spaceWhitelistIds().contains(spaceId);
        boolean showEntry = cfg.enabled() || whitelisted;
        boolean showNewTag = nowSec < cfg.newTagGlobalOfflineUnix() && clickedAt == 0L;
        return new EntryVO(
                showEntry,
                showNewTag,
                cfg.title() != null ? cfg.title() : "",
                cfg.newTagGlobalOfflineUnix()
        );
    }

    /**
     * 生成 30 分钟稳定会话桶 ID。
     */
    public static String generateSessionId(String scene, long uid, long serverTimestamp) {
        long floor = (serverTimestamp / 1800L) * 1800L;
        if (CommunityConstants.SCENE_FEATURED.equals(scene)) {
            if (uid <= 0L) {
                return "guest_featured_" + floor;
            }
            return "session_" + uid + "_" + floor;
        }
        // discover 场景：登录态要求前端显式传参，游客态按 30 分钟窗口自动兜底
        if (uid <= 0L) {
            return "guest_" + floor;
        }
        return "";
    }

    private static String composeSummary(int coverType, String title, String summary) {
        if (coverType == CommunityConstants.COVER_TYPE_IMAGE && title.equals(summary)) {
            return "";
        }
        return summary;
    }

    private static String composeSourceName(PostProjection p) {
        String authorName = safeStr(p.getSourceAuthorName());
        if (p.getContentSource() == CommunityConstants.CONTENT_SOURCE_MEMBER
                && !authorName.isBlank()) {
            return authorName.trim();
        }
        return composeAuthorName(p.getSourceAuthor());
    }

    private static List<PostTagVO> truncateTags(List<PostTagVO> tags, int maxLen) {
        if (tags == null || tags.isEmpty()) {
            return new ArrayList<>();
        }
        if (maxLen <= 0 || tags.size() <= maxLen) {
            return new ArrayList<>(tags);
        }
        return new ArrayList<>(tags.subList(0, maxLen));
    }

    private static List<String> buildBodyImages(PostProjection p, String scene) {
        List<String> raw = safeList(p.getImages());
        if (p.getCoverType() == CommunityConstants.COVER_TYPE_TEXT) {
            if (CommunityConstants.SCENE_DISCOVER.equals(scene)
                    && p.getCoverImageUrl() != null && !p.getCoverImageUrl().isEmpty()) {
                List<String> out = new ArrayList<>();
                out.add(p.getCoverImageUrl());
                int limit = Math.min(raw.size(), CommunityConstants.MAX_POST_IMAGES - 1);
                out.addAll(raw.subList(0, limit));
                return out;
            }
            return null;
        }
        if (raw.isEmpty()) {
            return null;
        }
        int limit = Math.min(raw.size(), CommunityConstants.MAX_POST_IMAGES);
        return new ArrayList<>(raw.subList(0, limit));
    }

    private static String safeStr(String raw) {
        return raw != null ? raw : "";
    }

    private static <T> List<T> safeList(List<T> raw) {
        return raw != null ? raw : List.of();
    }

    public record ProjectOutcome(List<FeedCardVO> cards, List<ScoredPost> scored) {
    }

    public record VisiblePageOutcome(List<FeedCardVO> cards, List<ScoredPost> scored, boolean hasMore) {
    }
}
