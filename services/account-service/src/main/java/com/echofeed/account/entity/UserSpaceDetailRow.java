package com.echofeed.account.entity;

import lombok.Data;

import java.time.Instant;

/**
 * {@code user_spaces} 与 {@code spaces} 联表查询的结果投影对象。
 */
@Data
public class UserSpaceDetailRow {

    private Long userId;
    private Long spaceId;
    private String name;
    private String slug;
    private String description;
    private String avatarUrl;
    private String visibility;
    private Short status;
    private String memberRole;
    private Instant joinedAt;
}
