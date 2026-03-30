package com.echofeed.pool.manager;

import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.FeaturedForwardIndexItemDTO;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.entity.MediaItem;
import com.echofeed.pool.entity.PostEntity;
import com.echofeed.pool.entity.PostScenePinEntity;
import com.echofeed.pool.entity.PostStatisticsEntity;
import com.echofeed.pool.entity.TagEntity;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 帖子实体、强类型正排 DTO 与 Redis 正排 Hash 字段双向映射管理器。
 * <p>
 * <ul>
 *     <li>统一注入 Spring 托管 {@link ObjectMapper}，替代脱离容器的静态默认序列化实例；</li>
 *     <li>支持由 PG 实体直接构造强类型 {@link DiscoverForwardIndexItemDTO} / {@link FeaturedForwardIndexItemDTO}，
 *     消除 {@code PostEntity -> Map<String, String> -> DTO} 双重序列化/解析开销；</li>
 *     <li>严格保持存量 26 个 Redis 正排 Hash 字段（含 {@code space_name}、{@code author_name} 等）100% 兼容。</li>
 * </ul>
 */
@Component
public class PostHashMapper {

    private static final TypeReference<List<Integer>> INT_LIST_TYPE = new TypeReference<>() {
    };

    /**
     * 由埋点或轻量事件直接写入且不推进 {@code hash.updated_at} 的字段集合：
     * 缓存修补 Lua 中标记为 {@code mode='c'}，仅在缺失或空串时补齐，永不回滚并发计数。
     */
    public static final Set<String> REPAIR_FILL_ONLY_FIELDS = Set.of(
            PoolRedisKeys.FIELD_VALID_VIEW_COUNT,
            PoolRedisKeys.FIELD_FINISH_READ_COUNT,
            PoolRedisKeys.FIELD_REAL_LIKE_COUNT,
            PoolRedisKeys.FIELD_EXPOSURE_COUNT,
            PoolRedisKeys.FIELD_IS_PINNED,
            PoolRedisKeys.FIELD_PIN_EXPIRE_AT
    );

    private final ObjectMapper objectMapper;

    @Autowired
    public PostHashMapper(ObjectProvider<ObjectMapper> objectMapperProvider) {
        this(objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null);
    }

    public PostHashMapper(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper != null ? objectMapper : createDefaultObjectMapper();
    }

    /**
     * 判断帖子是否归属主发现流（空数组兼容历史记录；显式仅面向 featured 时不进入 discover）。
     */
    public static boolean isDiscoverTargeted(PostEntity post) {
        if (post == null) {
            return false;
        }
        List<Integer> raw = post.getTargetAudience();
        if (raw == null || raw.isEmpty()) {
            return true;
        }
        return PoolConstants.expandTargetAudiences(raw).contains(PoolConstants.TARGET_AUDIENCE_DISCOVER);
    }

    /**
     * 判断帖子在主发现流是否可见（已发布 + 未软删 + 归属 discover）。
     */
    public static boolean isDiscoverVisible(PostEntity post) {
        return post != null
                && Integer.valueOf(PoolConstants.POST_STATUS_PUBLISHED).equals(post.getStatus())
                && !Boolean.TRUE.equals(post.getIsDeleted())
                && isDiscoverTargeted(post);
    }

    /**
     * 由 PG 四表数据直接拼装主发现流强类型 DTO（消除先拼 Hash 再反向解析的双重转换开销）。
     */
    public DiscoverForwardIndexItemDTO toDiscoverForwardItem(
            PostEntity post,
            List<TagEntity> tags,
            PostStatisticsEntity stats,
            PostScenePinEntity activePin,
            long nowUnix
    ) {
        ResolvedPin pinState = resolvePinState(post, activePin, nowUnix);
        ResolvedMedia mediaState = resolveMediaState(post);
        String statusVal = resolveHashStatus(post);
        String tagNamesJson = serializeTagNames(tags);
        List<Integer> audiences = PoolConstants.expandTargetAudiences(post.getTargetAudience());
        long resolvedPostId = resolvePostId(post);

        return DiscoverForwardIndexItemDTO.builder()
                .postId(resolvedPostId)
                .updatedAt(post.getUpdatedAt() != null ? post.getUpdatedAt() : 0L)
                .status(statusVal)
                .publishTime(post.effectivePublishTimeUnix())
                .isPinned(boolToStr(pinState.effectivePinned()))
                .pinExpireAt(pinState.expireAt())
                .realLikeCount(post.getRealLikeCount() != null ? post.getRealLikeCount() : 0L)
                .baseLikeCount(post.getBaseLikeCount() != null ? post.getBaseLikeCount() : 0L)
                .cover(mediaState.cover())
                .coverUrl(mediaState.cover())
                .coverType(mediaState.coverType())
                .title(nonNull(post.getTitle()))
                .summary(nonNull(post.getSummary()))
                .tags(tagNamesJson)
                .authorName(nonNull(post.getSourceAuthor()))
                .spaceName(nonNull(post.getSourceSpace()))
                .validViewUv(stats != null && stats.getValidViewCount() != null ? stats.getValidViewCount() : 0L)
                .completeReadUv(stats != null && stats.getFinishReadCount() != null ? stats.getFinishReadCount() : 0L)
                .exposureCount(stats != null && stats.getExposureCount() != null ? stats.getExposureCount() : 0L)
                .postType(mediaState.postType())
                .videoUrl(mediaState.videoUrl())
                .videoDuration(mediaState.duration())
                .contentSource(post.getContentSource() != null ? post.getContentSource() : 0)
                .targetAudience(audiences)
                .build();
    }

    /**
     * 构造主发现流（full 模式）26 字段正排 Hash（字段名与存量 Redis 契约 100% 一致，含 {@code space_name} 等）。
     */
    public Map<String, String> buildDiscoverHashFields(
            PostEntity post,
            List<TagEntity> tags,
            PostStatisticsEntity stats,
            PostScenePinEntity activePin,
            long nowUnix
    ) {
        ResolvedPin pinState = resolvePinState(post, activePin, nowUnix);
        ResolvedMedia mediaState = resolveMediaState(post);
        String statusVal = resolveHashStatus(post);
        String tagNamesJson = serializeTagNames(tags);
        List<Integer> audiences = PoolConstants.expandTargetAudiences(post.getTargetAudience());
        String audienceJson = writeJson(audiences, "[]");
        long resolvedPostId = resolvePostId(post);

        Map<String, String> fields = new LinkedHashMap<>(32);
        fields.put(PoolRedisKeys.FIELD_VIDEO_DURATION, Integer.toString(mediaState.duration()));
        fields.put(PoolRedisKeys.FIELD_COVER_TYPE, Integer.toString(mediaState.coverType()));
        fields.put(PoolRedisKeys.FIELD_COVER_URL, mediaState.cover());
        fields.put(PoolRedisKeys.FIELD_CONTENT_SOURCE, Integer.toString(post.getContentSource() != null ? post.getContentSource() : 0));
        fields.put(PoolRedisKeys.FIELD_TARGET_AUDIENCE, audienceJson);
        fields.put(PoolRedisKeys.FIELD_POST_TYPE, Integer.toString(mediaState.postType()));
        fields.put(PoolRedisKeys.FIELD_VIDEO_URL, mediaState.videoUrl());
        fields.put(PoolRedisKeys.FIELD_POST_ID, Long.toString(resolvedPostId));
        fields.put(PoolRedisKeys.FIELD_STATUS, statusVal);
        fields.put(PoolRedisKeys.FIELD_PUBLISH_TIME, Long.toString(post.effectivePublishTimeUnix()));
        fields.put(PoolRedisKeys.FIELD_UPDATED_AT, Long.toString(post.getUpdatedAt() != null ? post.getUpdatedAt() : 0L));
        fields.put(PoolRedisKeys.FIELD_IS_PINNED, boolToStr(pinState.effectivePinned()));
        fields.put(PoolRedisKeys.FIELD_IS_FEATURED, boolToStr(Boolean.TRUE.equals(post.getIsFeatured())));
        fields.put(PoolRedisKeys.FIELD_PIN_EXPIRE_AT, Long.toString(pinState.expireAt()));
        fields.put(PoolRedisKeys.FIELD_REAL_LIKE_COUNT, Integer.toString(post.getRealLikeCount() != null ? post.getRealLikeCount() : 0));
        fields.put(PoolRedisKeys.FIELD_BASE_LIKE_COUNT, Integer.toString(post.getBaseLikeCount() != null ? post.getBaseLikeCount() : 0));
        fields.put(PoolRedisKeys.FIELD_COVER, mediaState.cover());
        fields.put(PoolRedisKeys.FIELD_TITLE, nonNull(post.getTitle()));
        fields.put(PoolRedisKeys.FIELD_SUMMARY, nonNull(post.getSummary()));
        fields.put(PoolRedisKeys.FIELD_TAGS, tagNamesJson);
        fields.put(PoolRedisKeys.FIELD_AUTHOR_NAME, nonNull(post.getSourceAuthor()));
        fields.put(PoolRedisKeys.FIELD_SPACE_NAME, nonNull(post.getSourceSpace()));
        fields.put(PoolRedisKeys.FIELD_VALID_VIEW_COUNT, Long.toString(stats != null && stats.getValidViewCount() != null ? stats.getValidViewCount() : 0L));
        fields.put(PoolRedisKeys.FIELD_FINISH_READ_COUNT, Long.toString(stats != null && stats.getFinishReadCount() != null ? stats.getFinishReadCount() : 0L));
        fields.put(PoolRedisKeys.FIELD_EXPOSURE_COUNT, Long.toString(stats != null && stats.getExposureCount() != null ? stats.getExposureCount() : 0L));
        fields.put(PoolRedisKeys.FIELD_PAGE_VIEW_COUNT, Long.toString(stats != null && stats.getPageViewCount() != null ? stats.getPageViewCount() : 0L));
        return fields;
    }

    /**
     * 构造精选频道（lite 模式）正排 Hash 基线字段。
     */
    public Map<String, String> buildFeaturedHashFields(PostEntity post, long nowUnix) {
        String statusVal = resolveHashStatus(post);
        ResolvedPin pinState = resolvePinState(post, null, nowUnix);

        Map<String, String> fields = new LinkedHashMap<>(8);
        fields.put(PoolRedisKeys.FIELD_PUBLISH_TIME, Long.toString(post.effectivePublishTimeUnix()));
        fields.put(PoolRedisKeys.FIELD_STATUS, statusVal);
        fields.put(PoolRedisKeys.FIELD_REAL_LIKE_COUNT, Integer.toString(post.getRealLikeCount() != null ? post.getRealLikeCount() : 0));
        fields.put(PoolRedisKeys.FIELD_UPDATED_AT, Long.toString(post.getUpdatedAt() != null ? post.getUpdatedAt() : 0L));
        fields.put(PoolRedisKeys.FIELD_IS_PINNED, boolToStr(pinState.effectivePinned()));
        fields.put(PoolRedisKeys.FIELD_PIN_EXPIRE_AT, Long.toString(pinState.expireAt()));
        return fields;
    }

    /**
     * 校验主发现流正排 Redis Hash 是否包含全部 24 个必备字段且媒体类型一致。
     */
    public static boolean isDiscoverSnapshotComplete(Map<String, String> fields) {
        if (fields == null || fields.size() < PoolRedisKeys.DISCOVER_FORWARD_HASH_FIELDS.size()) {
            return false;
        }
        for (String required : PoolRedisKeys.DISCOVER_FORWARD_HASH_FIELDS) {
            if (!fields.containsKey(required) || fields.get(required) == null) {
                return false;
            }
        }
        long postType = parseLong(fields.get(PoolRedisKeys.FIELD_POST_TYPE), 0L);
        String videoUrl = nonNull(fields.get(PoolRedisKeys.FIELD_VIDEO_URL));
        return postType >= 1 && postType <= 3
                && ((postType == PoolConstants.POST_TYPE_VIDEO && !videoUrl.isEmpty())
                || (postType != PoolConstants.POST_TYPE_VIDEO && videoUrl.isEmpty()));
    }

    /**
     * 将 Redis Hash 字典解析为主发现流强类型 DTO。
     */
    public DiscoverForwardIndexItemDTO parseDiscoverForwardItem(Map<String, String> fields) {
        return DiscoverForwardIndexItemDTO.builder()
                .videoDuration((int) parseLong(fields.get(PoolRedisKeys.FIELD_VIDEO_DURATION), 0L))
                .coverType((int) parseLong(fields.get(PoolRedisKeys.FIELD_COVER_TYPE), 0L))
                .coverUrl(nonNull(fields.get(PoolRedisKeys.FIELD_COVER_URL)))
                .contentSource((int) parseLong(fields.get(PoolRedisKeys.FIELD_CONTENT_SOURCE), 0L))
                .targetAudience(parseAudienceJson(fields.get(PoolRedisKeys.FIELD_TARGET_AUDIENCE)))
                .updatedAt(parseLong(fields.get(PoolRedisKeys.FIELD_UPDATED_AT), 0L))
                .postType(parseLong(fields.get(PoolRedisKeys.FIELD_POST_TYPE), 0L))
                .videoUrl(nonNull(fields.get(PoolRedisKeys.FIELD_VIDEO_URL)))
                .postId(parseLong(fields.get(PoolRedisKeys.FIELD_POST_ID), 0L))
                .status(nonNull(fields.get(PoolRedisKeys.FIELD_STATUS)))
                .publishTime(parseLong(fields.get(PoolRedisKeys.FIELD_PUBLISH_TIME), 0L))
                .isPinned(nonNull(fields.get(PoolRedisKeys.FIELD_IS_PINNED)))
                .pinExpireAt(parseLong(fields.get(PoolRedisKeys.FIELD_PIN_EXPIRE_AT), 0L))
                .realLikeCount(parseLong(fields.get(PoolRedisKeys.FIELD_REAL_LIKE_COUNT), 0L))
                .baseLikeCount(parseLong(fields.get(PoolRedisKeys.FIELD_BASE_LIKE_COUNT), 0L))
                .cover(nonNull(fields.get(PoolRedisKeys.FIELD_COVER)))
                .title(nonNull(fields.get(PoolRedisKeys.FIELD_TITLE)))
                .summary(nonNull(fields.get(PoolRedisKeys.FIELD_SUMMARY)))
                .tags(nonNull(fields.get(PoolRedisKeys.FIELD_TAGS)))
                .authorName(nonNull(fields.get(PoolRedisKeys.FIELD_AUTHOR_NAME)))
                .spaceName(nonNull(fields.get(PoolRedisKeys.FIELD_SPACE_NAME)))
                .validViewUv(parseLong(fields.get(PoolRedisKeys.FIELD_VALID_VIEW_COUNT), 0L))
                .completeReadUv(parseLong(fields.get(PoolRedisKeys.FIELD_FINISH_READ_COUNT), 0L))
                .exposureCount(parseLong(fields.get(PoolRedisKeys.FIELD_EXPOSURE_COUNT), 0L))
                .build();
    }

    /**
     * 将 Redis Hash 字典解析为精选频道轻量正排 DTO（缺失 status 时默认 1=online）。
     */
    public FeaturedForwardIndexItemDTO parseFeaturedForwardItem(long postId, Map<String, String> fields) {
        int postStatus = PoolConstants.POST_STATUS_PUBLISHED;
        long publishedAt = 0L;
        long likeCount = 0L;
        long updatedAt = 0L;
        if (fields != null && !fields.isEmpty()) {
            publishedAt = parseLong(fields.get(PoolRedisKeys.FIELD_PUBLISH_TIME), 0L);
            likeCount = parseLong(fields.get(PoolRedisKeys.FIELD_REAL_LIKE_COUNT), 0L);
            String statusStr = fields.get(PoolRedisKeys.FIELD_STATUS);
            if (statusStr != null && !statusStr.isBlank()) {
                if (PoolRedisKeys.HASH_STATUS_ONLINE.equals(statusStr)) {
                    postStatus = PoolConstants.POST_STATUS_PUBLISHED;
                } else if (PoolRedisKeys.HASH_STATUS_OFFLINE.equals(statusStr)) {
                    postStatus = PoolConstants.POST_STATUS_UNPUBLISHED;
                } else {
                    postStatus = (int) parseLong(statusStr, PoolConstants.POST_STATUS_PUBLISHED);
                }
            }
            updatedAt = parseLong(fields.get(PoolRedisKeys.FIELD_UPDATED_AT), 0L);
        }
        return FeaturedForwardIndexItemDTO.builder()
                .postId(postId)
                .publishedAt(publishedAt)
                .likeCount(likeCount)
                .postStatus(postStatus)
                .updatedAt(updatedAt)
                .build();
    }

    /**
     * 将 PG 实体直接转换为精选频道轻量正排 DTO（用于 Redis 故障降级）。
     */
    public FeaturedForwardIndexItemDTO toFeaturedForwardItem(PostEntity post) {
        int postStatus = (Integer.valueOf(PoolConstants.POST_STATUS_PUBLISHED).equals(post.getStatus())
                && !Boolean.TRUE.equals(post.getIsDeleted()))
                ? PoolConstants.POST_STATUS_PUBLISHED
                : PoolConstants.POST_STATUS_UNPUBLISHED;
        return FeaturedForwardIndexItemDTO.builder()
                .postId(post.getId() != null ? post.getId() : 0L)
                .publishedAt(post.effectivePublishTimeUnix())
                .likeCount(post.getRealLikeCount() != null ? post.getRealLikeCount() : 0L)
                .postStatus(postStatus)
                .updatedAt(post.getUpdatedAt() != null ? post.getUpdatedAt() : 0L)
                .build();
    }

    /**
     * 构造主发现流正排缓存原子修补 Lua 脚本的 ARGV 参数数组。
     */
    public List<String> buildRepairLuaArgs(DiscoverForwardIndexItemDTO item) {
        Map<String, String> map = toDiscoverFieldMap(item);
        List<String> args = new ArrayList<>(1 + 3 * PoolRedisKeys.DISCOVER_FORWARD_HASH_FIELDS.size());
        args.add(Long.toString(item.getUpdatedAt()));
        for (String field : PoolRedisKeys.DISCOVER_FORWARD_HASH_FIELDS) {
            String mode = REPAIR_FILL_ONLY_FIELDS.contains(field) ? "c" : "v";
            args.add(field);
            args.add(nonNull(map.get(field)));
            args.add(mode);
        }
        return args;
    }

    /**
     * 将主发现流正排 DTO 转换为 24 字段 Redis Hash 字典。
     */
    public Map<String, String> toDiscoverFieldMap(DiscoverForwardIndexItemDTO item) {
        List<Integer> audiences = item.getTargetAudience() != null ? item.getTargetAudience() : Collections.emptyList();
        long postIdVal = item.getPostId() != null ? item.getPostId() : 0L;
        Map<String, String> map = new LinkedHashMap<>(32);
        map.put(PoolRedisKeys.FIELD_VIDEO_DURATION, Integer.toString(item.getVideoDuration()));
        map.put(PoolRedisKeys.FIELD_COVER_TYPE, Integer.toString(item.getCoverType()));
        map.put(PoolRedisKeys.FIELD_COVER_URL, nonNull(item.getCoverUrl()));
        map.put(PoolRedisKeys.FIELD_CONTENT_SOURCE, Integer.toString(item.getContentSource()));
        map.put(PoolRedisKeys.FIELD_TARGET_AUDIENCE, writeJson(audiences, "[]"));
        map.put(PoolRedisKeys.FIELD_UPDATED_AT, Long.toString(item.getUpdatedAt()));
        map.put(PoolRedisKeys.FIELD_POST_TYPE, Long.toString(item.getPostType()));
        map.put(PoolRedisKeys.FIELD_VIDEO_URL, nonNull(item.getVideoUrl()));
        map.put(PoolRedisKeys.FIELD_POST_ID, Long.toString(postIdVal));
        map.put(PoolRedisKeys.FIELD_STATUS, nonNull(item.getStatus()));
        map.put(PoolRedisKeys.FIELD_PUBLISH_TIME, Long.toString(item.getPublishTime()));
        map.put(PoolRedisKeys.FIELD_IS_PINNED, nonNull(item.getIsPinned()));
        map.put(PoolRedisKeys.FIELD_PIN_EXPIRE_AT, Long.toString(item.getPinExpireAt()));
        map.put(PoolRedisKeys.FIELD_REAL_LIKE_COUNT, Long.toString(item.getRealLikeCount()));
        map.put(PoolRedisKeys.FIELD_BASE_LIKE_COUNT, Long.toString(item.getBaseLikeCount()));
        map.put(PoolRedisKeys.FIELD_COVER, nonNull(item.getCover()));
        map.put(PoolRedisKeys.FIELD_TITLE, nonNull(item.getTitle()));
        map.put(PoolRedisKeys.FIELD_SUMMARY, nonNull(item.getSummary()));
        map.put(PoolRedisKeys.FIELD_TAGS, nonNull(item.getTags()));
        map.put(PoolRedisKeys.FIELD_AUTHOR_NAME, nonNull(item.getAuthorName()));
        map.put(PoolRedisKeys.FIELD_SPACE_NAME, nonNull(item.getSpaceName()));
        map.put(PoolRedisKeys.FIELD_VALID_VIEW_COUNT, Long.toString(item.getValidViewUv()));
        map.put(PoolRedisKeys.FIELD_FINISH_READ_COUNT, Long.toString(item.getCompleteReadUv()));
        map.put(PoolRedisKeys.FIELD_EXPOSURE_COUNT, Long.toString(item.getExposureCount()));
        return map;
    }

    public static String boolToStr(boolean val) {
        return val ? "1" : "0";
    }

    private ResolvedPin resolvePinState(PostEntity post, PostScenePinEntity activePin, long nowUnix) {
        boolean effectivePinned = Boolean.TRUE.equals(post.getIsPinned());
        long expireAt = post.getPinnedExpireAt() != null ? post.getPinnedExpireAt() : 0L;
        if (expireAt > 0L && expireAt <= nowUnix) {
            effectivePinned = false;
            expireAt = 0L;
        }
        if (activePin != null && activePin.getExpireAt() != null && activePin.getExpireAt() > nowUnix) {
            effectivePinned = true;
            expireAt = activePin.getExpireAt();
        }
        return new ResolvedPin(effectivePinned, Math.max(expireAt, 0L));
    }

    private ResolvedMedia resolveMediaState(PostEntity post) {
        int postType = post.getPostType() != null ? post.getPostType() : 0;
        int coverType = post.getCoverType() != null ? post.getCoverType() : 0;
        if (postType == 0) {
            postType = (coverType == PoolConstants.COVER_TYPE_TEXT)
                    ? PoolConstants.POST_TYPE_TEXT
                    : PoolConstants.POST_TYPE_IMAGE_TEXT;
        }

        String videoUrl = "";
        String cover = nonNull(post.getCoverImageUrl());
        int duration = 0;
        if (postType == PoolConstants.POST_TYPE_VIDEO) {
            videoUrl = nonNull(post.getVideoUrl());
            if (!nonNull(post.getCoverUrl()).isEmpty()) {
                cover = post.getCoverUrl();
            } else if (post.getMedia() != null && !videoUrl.isEmpty()) {
                for (MediaItem media : post.getMedia()) {
                    if (media != null
                            && media.getType() == PoolConstants.MEDIA_TYPE_VIDEO
                            && videoUrl.equals(media.getUrl())
                            && media.getCoverUrl() != null
                            && !media.getCoverUrl().isEmpty()) {
                        cover = media.getCoverUrl();
                        break;
                    }
                }
            }
            if (post.getMedia() != null && !videoUrl.isEmpty()) {
                for (MediaItem media : post.getMedia()) {
                    if (media != null
                            && media.getType() == PoolConstants.MEDIA_TYPE_VIDEO
                            && videoUrl.equals(media.getUrl())) {
                        duration = media.getDuration();
                        break;
                    }
                }
            }
        }
        return new ResolvedMedia(postType, coverType, cover, videoUrl, duration);
    }

    private String resolveHashStatus(PostEntity post) {
        return (Integer.valueOf(PoolConstants.POST_STATUS_PUBLISHED).equals(post.getStatus())
                && !Boolean.TRUE.equals(post.getIsDeleted()))
                ? PoolRedisKeys.HASH_STATUS_ONLINE
                : PoolRedisKeys.HASH_STATUS_OFFLINE;
    }

    private String serializeTagNames(List<TagEntity> tags) {
        if (tags == null || tags.isEmpty()) {
            return "[]";
        }
        List<String> names = new ArrayList<>(tags.size());
        for (TagEntity t : tags) {
            if (t != null && t.getName() != null) {
                names.add(t.getName());
            }
        }
        return writeJson(names, "[]");
    }

    private static long resolvePostId(PostEntity post) {
        if (post.getPostId() != null) {
            return post.getPostId();
        }
        return post.getId() != null ? post.getId() : 0L;
    }

    private List<Integer> parseAudienceJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, INT_LIST_TYPE);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String writeJson(Object value, String fallback) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            return fallback;
        }
    }

    private static long parseLong(String raw, long defaultVal) {
        if (raw == null || raw.isBlank()) {
            return defaultVal;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ignored) {
            return defaultVal;
        }
    }

    private static String nonNull(String s) {
        return s != null ? s : "";
    }

    private static ObjectMapper createDefaultObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        return mapper;
    }

    private record ResolvedPin(boolean effectivePinned, long expireAt) {
    }

    private record ResolvedMedia(int postType, int coverType, String cover, String videoUrl, int duration) {
    }
}
