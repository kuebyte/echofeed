package com.echofeed.post.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.echofeed.post.entity.ClueEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 投稿线索持久化 Mapper（多条件分页与 JSONB 意向标签检索 SQL 外置至 {@code mapper/clue/ClueMapper.xml}）。
 */
@Mapper
public interface ClueMapper extends BaseMapper<ClueEntity> {

    IPage<ClueEntity> selectAdminPage(
            IPage<ClueEntity> page,
            @Param("status") Integer status,
            @Param("startTime") Long startTime,
            @Param("endTime") Long endTime,
            @Param("authorName") String authorName,
            @Param("spaceName") String spaceName,
            @Param("description") String description,
            @Param("contentDirection") List<Long> contentDirection
    );
}
