package com.echofeed.pool.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.pool.entity.PostEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 社区帖子主表 Mapper（SQL 全部收敛至 {@code mapper/pool/PostMapper.xml}，显式列清单排除大字段 {@code content}）。
 */
@Mapper
public interface PostMapper extends BaseMapper<PostEntity> {

    /**
     * 按主键 ID 精准查询单帖（不含大文本 {@code content} 字段）。
     */
    PostEntity findByIdDirect(@Param("id") long id);

    /**
     * 按主键 ID 集合批量查询帖子（不含大文本 {@code content} 字段，空集合自动短路）。
     */
    List<PostEntity> findByIdsDirect(@Param("ids") Collection<Long> ids);

    /**
     * 按 {@code id > afterId} 游标分页扫描未删除且已发布的帖子，供数据恢复任务使用（消除深分页 OFFSET 扫描开销）。
     */
    List<PostEntity> listForRecoveryAfterId(
            @Param("targetAudience") int targetAudience,
            @Param("afterId") long afterId,
            @Param("limit") int limit
    );

    /**
     * Redis 故障降级时按频道直查 PG 在架帖子（按发布时间倒序）。
     */
    List<PostEntity> findOnlineByAudience(
            @Param("targetAudience") int targetAudience,
            @Param("limit") int limit
    );
}
