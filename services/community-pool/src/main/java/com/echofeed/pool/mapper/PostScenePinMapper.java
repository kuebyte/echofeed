package com.echofeed.pool.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.pool.entity.PostScenePinEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 多场景置顶策略表（{@code tbl_post_scene_pins}）Mapper，单表查询统一走 MyBatis-Plus {@code LambdaQueryWrapper}。
 */
@Mapper
public interface PostScenePinMapper extends BaseMapper<PostScenePinEntity> {
}
