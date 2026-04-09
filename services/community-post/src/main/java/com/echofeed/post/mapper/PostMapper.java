package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.echofeed.post.entity.PostDashboardRow;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostIdRow;
import com.echofeed.post.entity.PostLikeCountsRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 社区帖子主表持久化 Mapper（复杂动态/锁定/联合分页 SQL 统一外置至 {@code mapper/post/PostMapper.xml}）。
 */
@Mapper
public interface PostMapper extends BaseMapper<PostEntity> {

    PostEntity findByIdOrPostId(@Param("idOrPostId") long idOrPostId);

    PostEntity lockById(@Param("id") long id);

    List<PostEntity> findByIds(@Param("ids") Collection<Long> ids);

    List<PostEntity> lockActivePinnedPosts(@Param("nowSec") long nowSec);

    IPage<PostEntity> selectAdminPage(
            IPage<PostEntity> page,
            @Param("scene") String scene,
            @Param("keyword") String keyword,
            @Param("status") Integer status,
            @Param("contentSource") Integer contentSource,
            @Param("postType") Integer postType,
            @Param("targetAudience") List<Integer> targetAudience,
            @Param("commentsEnabled") Boolean commentsEnabled,
            @Param("tagId") Long tagId,
            @Param("isPinned") Boolean isPinned,
            @Param("isFeatured") Boolean isFeatured,
            @Param("startTime") Long startTime,
            @Param("endTime") Long endTime,
            @Param("nowSec") long nowSec
    );

    IPage<PostDashboardRow> selectDashboardPage(
            IPage<PostDashboardRow> page,
            @Param("keyword") String keyword,
            @Param("tagId") Long tagId,
            @Param("tagCategoryId") Long tagCategoryId,
            @Param("targetAudience") Integer targetAudience,
            @Param("contentSource") Integer contentSource,
            @Param("sortBy") String sortBy,
            @Param("sortAsc") boolean sortAsc
    );

    List<PostIdRow> listAllPublishedIds(@Param("limit") int limit);

    List<PostEntity> listPublishedBatchByAudience(
            @Param("audienceValue") short audienceValue,
            @Param("lastId") long lastId,
            @Param("batchSize") int batchSize
    );

    PostLikeCountsRow incLikeCountReturning(@Param("id") long id, @Param("nowSec") long nowSec);

    PostLikeCountsRow decLikeCountReturning(@Param("id") long id, @Param("nowSec") long nowSec);

    int softDelete(@Param("id") long id, @Param("operatorId") long operatorId, @Param("nowSec") long nowSec);

    int updateFeaturedStatus(
            @Param("id") long id,
            @Param("featured") boolean featured,
            @Param("firstFeaturedAt") OffsetDateTime firstFeaturedAt,
            @Param("firstFeaturedMonth") LocalDate firstFeaturedMonth,
            @Param("nowSec") long nowSec
    );

    int updateCurrentPublishTaskId(
            @Param("postId") long postId,
            @Param("taskId") Long taskId,
            @Param("nowSec") long nowSec
    );

    int markScheduledPostPublished(
            @Param("postId") long postId,
            @Param("expectedTaskId") long expectedTaskId,
            @Param("publishedAt") long publishedAt,
            @Param("nowSec") long nowSec
    );

    int markScheduledPostFailed(
            @Param("postId") long postId,
            @Param("expectedTaskId") long expectedTaskId,
            @Param("nowSec") long nowSec
    );

    long selectDbUnixNow();
}
