package com.echofeed.account.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.echofeed.account.entity.UserSpaceDetailRow;
import com.echofeed.account.entity.UserSpaceEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * {@code user_spaces} 成员关系表 MyBatis-Plus 数据访问 Mapper；多表联查 SQL 统一维护于
 * {@code classpath:/mapper/UserSpaceMapper.xml}。
 */
@Mapper
public interface UserSpaceMapper extends BaseMapper<UserSpaceEntity> {

    /**
     * 查询单个用户所属的全部有效（status=1）空间列表（按加入时间与空间 ID 稳定排序）。
     */
    List<UserSpaceDetailRow> listUserSpaces(@Param("userId") long userId);

    /**
     * 批量查询多个用户所属的全部有效（status=1）空间列表，避免 N+1 查询。
     */
    List<UserSpaceDetailRow> listSpacesByUserIds(@Param("userIds") List<Long> userIds);

    /**
     * 查询单个用户的主空间 ID（按加入时间升序取首个有效空间，无空间时返回 null）。
     */
    Long selectPrimarySpaceId(@Param("userId") long userId);
}
