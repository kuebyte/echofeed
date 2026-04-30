package com.echofeed.gateway.manager;

import com.echofeed.api.pool.client.CommunityPoolFeignClient;
import com.echofeed.api.pool.dto.BatchForwardIndexRequest;
import com.echofeed.api.pool.dto.ClickedPostsResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.DiscoverForwardIndexItemDTO;
import com.echofeed.api.pool.dto.ExposureItemDTO;
import com.echofeed.api.pool.dto.ExposureQueryRequest;
import com.echofeed.api.pool.dto.ExposureQueryResponse;
import com.echofeed.api.pool.dto.FeaturedForwardIndexBatchResponse;
import com.echofeed.api.pool.dto.FeaturedForwardIndexItemDTO;
import com.echofeed.api.pool.dto.InvertedIndexResponse;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.constant.GatewayRedisKeyConstants;
import com.echofeed.gateway.converter.FeedCardConverter;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.model.PostProjection;
import com.echofeed.gateway.vo.PostTagVO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内容池服务下游管理器（基于声明式 OpenFeign {@link CommunityPoolFeignClient}）：
 * 统一封装倒排索引召回、发现流/精选流强类型正排批查、用户累计曝光与已点击集合查询。
 */
@Slf4j
@Component
public class PoolDownstreamManager {

    private final CommunityPoolFeignClient poolFeignClient;
    private final FeedCardConverter feedCardConverter;
    private final ObjectMapper objectMapper;

    @Autowired
    public PoolDownstreamManager(
            @Lazy ObjectProvider<CommunityPoolFeignClient> poolFeignClientProvider,
            FeedCardConverter feedCardConverter,
            ObjectMapper objectMapper
    ) {
        this(
                poolFeignClientProvider != null ? poolFeignClientProvider.getIfAvailable() : null,
                feedCardConverter,
                objectMapper
        );
    }

    public PoolDownstreamManager(
            CommunityPoolFeignClient poolFeignClient,
            FeedCardConverter feedCardConverter,
            ObjectMapper objectMapper
    ) {
        this.poolFeignClient = poolFeignClient;
        this.feedCardConverter = feedCardConverter;
        this.objectMapper = objectMapper;
    }

    /**
     * 判断内容池 Feign 客户端是否已就绪。
     */
    public boolean isAvailable() {
        return poolFeignClient != null;
    }

    /**
     * 按场景从 community-pool 倒排索引召回最多 {@code limit} 条帖子 ID。
     */
    public List<Long> recallInverted(String scene, int limit) {
        requireClient();
        String effectiveScene = (scene != null && !scene.isBlank()) ? scene.trim() : CommunityConstants.SCENE_DISCOVER;
        String indexName = GatewayRedisKeyConstants.KEY_PREFIX_INVERTED + effectiveScene;
        try {
            ApiResponse<InvertedIndexResponse> resp = poolFeignClient.queryInvertedIndex(indexName, effectiveScene, limit);
            InvertedIndexResponse data = unwrapSuccess(resp, "queryInvertedIndex");
            if (data == null || data.getPostIds() == null) {
                return Collections.emptyList();
            }
            List<Long> out = new ArrayList<>(data.getPostIds().size());
            for (Long id : data.getPostIds()) {
                if (id != null && id > 0L) {
                    out.add(id);
                }
            }
            return out;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("community-pool 倒排召回异常 scene={} err={}", effectiveScene, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "pool inverted recall failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    /**
     * 批量查询正排快照（{@code communityType=1} 走发现流强类型端点，{@code communityType=2} 走精选流强类型端点）。
     */
    public List<PostProjection> batchGetForwardIndex(List<Long> postIds, int communityType) {
        if (postIds == null || postIds.isEmpty()) {
            return Collections.emptyList();
        }
        requireClient();
        if (communityType == CommunityConstants.COMMUNITY_TYPE_DISCOVER) {
            return batchGetDiscoverForwardIndex(postIds);
        }
        return batchGetFeaturedForwardIndex(postIds);
    }

    private List<PostProjection> batchGetDiscoverForwardIndex(List<Long> postIds) {
        BatchForwardIndexRequest request = BatchForwardIndexRequest.builder()
                .postIds(postIds)
                .communityType(CommunityConstants.COMMUNITY_TYPE_DISCOVER)
                .scene(CommunityConstants.SCENE_DISCOVER)
                .build();
        try {
            ApiResponse<DiscoverForwardIndexBatchResponse> resp = poolFeignClient.batchGetDiscoverForwardIndex(request);
            DiscoverForwardIndexBatchResponse data = unwrapSuccess(resp, "batchGetDiscoverForwardIndex");
            if (data == null || data.getItems() == null) {
                return Collections.emptyList();
            }
            List<DiscoverForwardIndexItemDTO> items = data.getItems();
            List<PostProjection> out = new ArrayList<>(items.size());
            for (int i = 0; i < items.size(); i++) {
                DiscoverForwardIndexItemDTO item = items.get(i);
                if (item == null) {
                    continue;
                }
                // 倒排召回的 postIds 为数据库记录主键 posts.id，community-pool 按下标 1:1 对齐返回；
                // item.getPostId() 为 Redis Hash 中的 Leaf-Segment 业务 post_id，projection.id 必须优先保留记录主键以匹配 batch-detail。
                Long recordId = i < postIds.size() ? postIds.get(i) : null;
                long resolvedId = (recordId != null && recordId > 0L)
                        ? recordId
                        : (item.getPostId() != null && item.getPostId() > 0L ? item.getPostId() : 0L);
                if (resolvedId <= 0L) {
                    continue;
                }
                PostProjection projection = feedCardConverter.fromDiscoverForwardItem(item);
                projection.setId(resolvedId);
                projection.setPostId(item.getPostId() != null && item.getPostId() > 0L ? item.getPostId() : resolvedId);

                // 封面回退优先级：cover_image_url -> cover；视频帖优先 cover_url
                String cover = item.getCoverImageUrl();
                if (cover == null || cover.isEmpty()) {
                    cover = item.getCover();
                }
                if (item.getPostType() == CommunityConstants.POST_TYPE_VIDEO
                        && item.getCoverUrl() != null && !item.getCoverUrl().isEmpty()) {
                    cover = item.getCoverUrl();
                }
                if (cover != null && !cover.isEmpty()) {
                    projection.setCoverImageUrl(cover);
                }
                if (item.getTags() != null && !item.getTags().isBlank()) {
                    projection.setTags(parsePostTags(item.getTags()));
                }
                out.add(projection);
            }
            return out;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("community-pool 发现流正排批查异常 count={} err={}", postIds.size(), ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "pool discover forward index failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    private List<PostProjection> batchGetFeaturedForwardIndex(List<Long> postIds) {
        BatchForwardIndexRequest request = BatchForwardIndexRequest.builder()
                .postIds(postIds)
                .communityType(CommunityConstants.COMMUNITY_TYPE_FEATURED)
                .scene(CommunityConstants.SCENE_FEATURED)
                .build();
        try {
            ApiResponse<FeaturedForwardIndexBatchResponse> resp = poolFeignClient.batchGetFeaturedForwardIndex(request);
            FeaturedForwardIndexBatchResponse data = unwrapSuccess(resp, "batchGetFeaturedForwardIndex");
            if (data == null || data.getItems() == null) {
                return Collections.emptyList();
            }
            List<PostProjection> out = new ArrayList<>(data.getItems().size());
            for (FeaturedForwardIndexItemDTO item : data.getItems()) {
                if (item == null || item.getPostId() == null || item.getPostId() <= 0L) {
                    continue;
                }
                out.add(feedCardConverter.fromFeaturedForwardItem(item));
            }
            return out;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("community-pool 精选流正排批查异常 count={} err={}", postIds.size(), ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "pool featured forward index failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    /**
     * 批量查询指定用户对给定帖子列表的累计曝光次数。
     */
    public Map<Long, Integer> getUserPostExposure(long uid, List<Long> postIds) {
        if (uid <= 0L || postIds == null || postIds.isEmpty()) {
            return Collections.emptyMap();
        }
        requireClient();
        ExposureQueryRequest request = ExposureQueryRequest.builder()
                .userId(uid)
                .postIds(postIds)
                .build();
        try {
            ApiResponse<ExposureQueryResponse> resp = poolFeignClient.queryUserPostExposure(request);
            ExposureQueryResponse data = unwrapSuccess(resp, "queryUserPostExposure");
            if (data == null || data.getItems() == null) {
                return Collections.emptyMap();
            }
            Map<Long, Integer> out = new HashMap<>(data.getItems().size());
            for (ExposureItemDTO item : data.getItems()) {
                if (item != null && item.getPostId() != null) {
                    out.put(item.getPostId(), (int) item.getExposureCount());
                }
            }
            return out;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("community-pool 曝光计数查询异常 uid={} err={}", uid, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "pool exposure query failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    /**
     * 查询指定用户已点击过的帖子 ID 集合（标准 {@link Set} 语义）。
     */
    public Set<Long> getUserClicked(long uid) {
        if (uid <= 0L) {
            return Collections.emptySet();
        }
        requireClient();
        try {
            ApiResponse<ClickedPostsResponse> resp = poolFeignClient.queryUserClickedPosts(uid);
            ClickedPostsResponse data = unwrapSuccess(resp, "queryUserClickedPosts");
            if (data == null || data.getPostIds() == null || data.getPostIds().isEmpty()) {
                return Collections.emptySet();
            }
            Set<Long> out = new HashSet<>(data.getPostIds().size());
            for (Long id : data.getPostIds()) {
                if (id != null && id > 0L) {
                    out.add(id);
                }
            }
            return out;
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("community-pool 已点击集合查询异常 uid={} err={}", uid, ex.getMessage());
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "pool clicked query failed: " + ex.getMessage(), "upstream_unavailable", ex);
        }
    }

    private void requireClient() {
        if (poolFeignClient == null) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "community-pool client unavailable", "upstream_unavailable");
        }
    }

    private static <T> T unwrapSuccess(ApiResponse<T> resp, String opName) {
        if (resp == null) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "pool " + opName + " returned empty response", "upstream_unavailable");
        }
        if (!resp.isSuccess()) {
            throw new BusinessException(GatewayErrorCode.UPSTREAM_UNAVAILABLE,
                    "pool " + opName + " code=" + resp.getCode() + " message=" + resp.getMessage(),
                    "upstream_unavailable");
        }
        return resp.getData();
    }

    private List<PostTagVO> parsePostTags(String raw) {
        if (objectMapper == null || raw == null || raw.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<PostTagVO> tags = objectMapper.readValue(raw, new TypeReference<List<PostTagVO>>() {
            });
            return tags != null ? tags : new ArrayList<>();
        } catch (Exception ignored) {
            try {
                List<String> names = objectMapper.readValue(raw, new TypeReference<List<String>>() {
                });
                List<PostTagVO> out = new ArrayList<>();
                if (names != null) {
                    for (String name : names) {
                        out.add(new PostTagVO(0L, name, 0L));
                    }
                }
                return out;
            } catch (Exception ignoredAgain) {
                return new ArrayList<>();
            }
        }
    }
}
