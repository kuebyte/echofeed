package com.echofeed.account.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 对应 account 库 {@code user_spaces} 表的持久化实体。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("user_spaces")
public class UserSpaceEntity {

    @TableId(value = "id", type = IdType.INPUT)
    private Long id;

    private Long userId;

    private Long spaceId;

    private String memberRole;

    private Instant joinedAt;
}
