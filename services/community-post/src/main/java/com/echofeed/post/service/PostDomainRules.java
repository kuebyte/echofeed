package com.echofeed.post.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.entity.MediaItem;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.PostType;
import com.echofeed.post.enums.PublishMode;
import com.echofeed.post.enums.ScenePinType;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.vo.post.PostDetailVO;
import com.echofeed.post.vo.post.PostPublicAuthorVO;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 帖子领域纯规则引擎：字段长度校验、图文/文字/视频帖校验、封面色校验、定时发布时间与哈希、归属权及匿名脱敏投影。
 */
public final class PostDomainRules {

    private static final Pattern HEX_COLOR_PATTERN = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    private PostDomainRules() {
    }

    /**
     * 校验标题（≤50 字）、正文（≤1000 字）与摘要（≤255 字）。
     */
    public static void validateFieldLengths(String title, String content, String summary) {
        if (PostConstants.codePointCount(title) > PostConstants.TITLE_MAX_LEN) {
            throw new BusinessException(PostErrorCode.POST_TITLE_TOO_LONG);
        }
        if (PostConstants.codePointCount(content) > PostConstants.CONTENT_MAX_LEN) {
            throw new BusinessException(PostErrorCode.POST_CONTENT_TOO_LONG);
        }
        if (PostConstants.codePointCount(summary) > PostConstants.SUMMARY_MAX_LEN) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "摘要超长（≤255 字）");
        }
    }

    /**
     * 校验基础点赞数处于 0~99 范围。
     */
    public static void validateBaseLikeCount(int baseLikeCount) {
        if (baseLikeCount < PostConstants.BASE_LIKE_MIN || baseLikeCount > PostConstants.BASE_LIKE_MAX) {
            throw new BusinessException(PostErrorCode.POST_BASE_LIKE_OUT_OF_RANGE);
        }
    }

    /**
     * 校验文字封面背景色格式（#RRGGBB）。
     */
    public static void validateCoverBackgroundColor(String color) {
        if (color == null || color.isBlank()) {
            return;
        }
        if (!HEX_COLOR_PATTERN.matcher(color.trim()).matches()) {
            throw new BusinessException(PostErrorCode.POST_COVER_BG_COLOR_FORMAT);
        }
    }

    /**
     * 校验媒体数量上限（≤9）以及视频时长上限（≤600s）。
     */
    public static void validateMedia(List<MediaItem> media) {
        if (media == null || media.isEmpty()) {
            return;
        }
        if (media.size() > PostConstants.MEDIA_MAX_COUNT) {
            throw new BusinessException(PostErrorCode.POST_IMAGES_TOO_MANY);
        }
        for (MediaItem item : media) {
            if (item == null) {
                continue;
            }
            if (item.getDuration() != null
                    && (item.getDuration() < 0 || item.getDuration() > PostConstants.VIDEO_MAX_DURATION_SEC)) {
                throw new BusinessException(PostErrorCode.PARAM_INVALID, "视频时长须在 0~600 秒内");
            }
        }
    }

    /**
     * 按帖子类型（1=图文 2=文字 3=视频）校验必填资源与封面。
     */
    public static void validatePostTypeFields(
            int postType,
            List<MediaItem> media,
            String videoUrl,
            String coverUrl,
            String coverImageUrl
    ) {
        if (postType == 0) {
            return;
        }
        PostType type = PostType.fromCode(postType);
        if (type == null) {
            throw new BusinessException(PostErrorCode.POST_TYPE_INVALID);
        }
        String effectiveCover = firstNonBlank(coverUrl, coverImageUrl);
        switch (type) {
            case IMAGE -> {
                if (media == null || media.isEmpty()) {
                    throw new BusinessException(PostErrorCode.POST_IMAGE_MEDIA_REQUIRED);
                }
            }
            case TEXT -> {
                if (effectiveCover.isEmpty()) {
                    throw new BusinessException(PostErrorCode.POST_TEXT_COVER_URL_REQUIRED);
                }
            }
            case VIDEO -> {
                boolean hasVideo = (videoUrl != null && !videoUrl.isBlank())
                        || (media != null && media.stream().anyMatch(m -> m != null
                        && Integer.valueOf(PostConstants.MEDIA_TYPE_VIDEO).equals(m.getType())
                        && m.getUrl() != null && !m.getUrl().isBlank()));
                if (!hasVideo) {
                    throw new BusinessException(PostErrorCode.POST_VIDEO_URL_REQUIRED);
                }
                if (effectiveCover.isEmpty()) {
                    throw new BusinessException(PostErrorCode.POST_VIDEO_COVER_URL_REQUIRED);
                }
            }
        }
    }

    /**
     * 规范化发布模式：空串视为 immediate。
     */
    public static PublishMode normalizePublishMode(String rawMode, boolean isDraftFlag) {
        if (isDraftFlag) {
            return PublishMode.DRAFT;
        }
        if (rawMode == null || rawMode.isBlank()) {
            return PublishMode.IMMEDIATE;
        }
        PublishMode parsed = PublishMode.fromCode(rawMode);
        if (parsed == null) {
            throw new BusinessException(PostErrorCode.POST_PUBLISH_MODE_INVALID);
        }
        return parsed;
    }

    /**
     * 校验发布模式与定时发布时间（管理端严格晚于当前时间 10 分钟，C 端允许晚于当前时间 30 秒）。
     */
    public static void validatePublishSchedule(PublishMode publishMode, long scheduledAt, long nowSec, long minDelaySec) {
        if (publishMode != PublishMode.SCHEDULED) {
            return;
        }
        if (scheduledAt <= 0L) {
            throw new BusinessException(PostErrorCode.POST_SCHEDULED_AT_REQUIRED);
        }
        if (scheduledAt > PostConstants.MAX_SCHEDULED_UNIX_SEC) {
            throw new BusinessException(PostErrorCode.POST_SCHEDULED_AT_INVALID);
        }
        if (scheduledAt <= nowSec + minDelaySec) {
            throw new BusinessException(PostErrorCode.POST_SCHEDULED_AT_TOO_SOON);
        }
    }

    /**
     * 合并 media 与历史兼容字段 image_urls。
     */
    public static List<MediaItem> mergeMedia(List<MediaItem> media, List<String> imageUrls) {
        List<MediaItem> merged = new ArrayList<>();
        if (media != null) {
            for (MediaItem m : media) {
                if (m != null && m.getUrl() != null && !m.getUrl().isBlank()) {
                    if (m.getType() == null || m.getType() <= 0) {
                        m.setType(PostConstants.MEDIA_TYPE_IMAGE);
                    }
                    merged.add(m);
                }
            }
        }
        if (imageUrls != null) {
            for (String url : imageUrls) {
                if (url != null && !url.isBlank()) {
                    merged.add(new MediaItem(url.trim(), PostConstants.MEDIA_TYPE_IMAGE));
                }
            }
        }
        return merged;
    }

    /**
     * 计算定时发帖幂等请求的 SHA-256 规范摘要，防止同幂等键不同参数重放。
     */
    public static String computeScheduledRequestHash(
            long operatorId,
            String title,
            String content,
            int postType,
            List<Integer> targetAudience,
            long scheduledAt
    ) {
        String canonical = operatorId + "|"
                + nonNull(title) + "|"
                + nonNull(content) + "|"
                + postType + "|"
                + (targetAudience != null ? targetAudience.toString() : "[]") + "|"
                + scheduledAt;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("计算定时请求哈希失败", ex);
        }
    }

    /**
     * 校验 C 端作者编辑/删除归属权：管理员或帖子创建者/投稿创作者方可操作，否则抛出 HTTP 403（业务码 102）。
     */
    public static void assertPostOwnership(PostEntity post, long actorUserId, String actorRole) {
        if (PostConstants.ROLE_ADMIN.equalsIgnoreCase(actorRole)) {
            return;
        }
        boolean isCreator = post.getCreatedBy() != null && post.getCreatedBy() == actorUserId;
        boolean isContributor = post.getContributorUserId() != null && post.getContributorUserId() == actorUserId;
        if (!isCreator && !isContributor) {
            throw new BusinessException(PostErrorCode.UNAUTHORIZED);
        }
    }

    /**
     * 对 C 端帖子详情执行匿名脱敏投影与本人标记计算：
     * 匿名帖隐藏真实作者与空间归属，{@code isSelf} 仅在真实核验的 {@code verifiedViewerUserId > 0} 匹配作者时为 true。
     */
    public static void applyPublicAuthorAndAnonymousProjection(
            PostDetailVO vo,
            PostEntity entity,
            long verifiedViewerUserId
    ) {
        long ownerId = resolveOwnerUserId(entity);
        boolean isSelf = verifiedViewerUserId > 0L && ownerId > 0L && ownerId == verifiedViewerUserId;
        vo.setSelf(isSelf);

        PostPublicAuthorVO author = new PostPublicAuthorVO();
        author.setSelf(isSelf);
        if (Boolean.TRUE.equals(entity.getAnonymousEnabled())) {
            author.setDisplayName(PostConstants.ANON_AUTHOR_NAME);
            author.setAvatar(PostConstants.ANON_AVATAR_URL);
            author.setSpaceId(null);
            author.setSpaceName(null);
            vo.setSourceAuthor(PostConstants.ANON_AUTHOR_NAME);
            vo.setSourceAuthorUserId(null);
            vo.setSourceSpace("");
            vo.setSourceSpaceName("");
            vo.setSourceSpaceId(0L);
        } else {
            author.setDisplayName(nonNull(vo.getSourceAuthor()));
            author.setAvatar("");
            author.setSpaceId(vo.getSourceSpaceId() != null && vo.getSourceSpaceId() > 0L ? vo.getSourceSpaceId() : null);
            author.setSpaceName(nonNull(vo.getSourceSpaceName()));
        }
        vo.setAuthor(author);
    }

    public static long resolveOwnerUserId(PostEntity entity) {
        if (entity.getContributorUserId() != null && entity.getContributorUserId() > 0L) {
            return entity.getContributorUserId();
        }
        return entity.getCreatedBy() != null ? entity.getCreatedBy() : 0L;
    }

    public static short sceneToAudience(String scene) {
        if (PostConstants.SCENE_FEATURED.equalsIgnoreCase(scene)) {
            return (short) TargetAudience.FEATURED.getCode();
        }
        return (short) TargetAudience.DISCOVER.getCode();
    }

    public static String normalizeScene(String scene) {
        if (scene == null || scene.isBlank()) {
            return "";
        }
        String trimmed = scene.trim().toLowerCase(Locale.ROOT);
        if (PostConstants.SCENE_DISCOVER.equals(trimmed) || PostConstants.SCENE_FEATURED.equals(trimmed)) {
            return trimmed;
        }
        return "";
    }

    public static short parsePinType(String pinType) {
        ScenePinType parsed = ScenePinType.parse(pinType);
        if (parsed == null) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "无效的 pin_type: " + pinType);
        }
        return parsed.getCode();
    }

    public static String pinTypeToString(Short pinType) {
        return ScenePinType.toLabel(pinType);
    }

    public static List<Integer> normalizeTargetAudience(List<Integer> values) {
        if (values == null || values.isEmpty()) {
            return List.of(TargetAudience.DISCOVER.getCode());
        }
        return List.copyOf(values);
    }

    public static String firstNonBlank(String... candidates) {
        if (candidates == null) {
            return "";
        }
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return "";
    }

    private static String nonNull(String s) {
        return s != null ? s : "";
    }
}
