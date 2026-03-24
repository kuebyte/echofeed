package com.echofeed.account.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.account.entity.SpaceEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code spaces} 表 MyBatis-Plus 数据访问 Mapper（分页与单表过滤复用 base-mybatis-starter 分页插件与 LambdaWrapper）。
 */
@Mapper
public interface SpaceMapper extends BaseMapper<SpaceEntity> {
}
