package com.echofeed.account.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.account.entity.UserEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * {@code users} 表 MyBatis-Plus 数据访问 Mapper（单表查询统一使用 BaseMapper + LambdaWrapper）。
 */
@Mapper
public interface UserMapper extends BaseMapper<UserEntity> {
}
