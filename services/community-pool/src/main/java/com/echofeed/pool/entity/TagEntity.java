package com.echofeed.pool.entity;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子标签实体（对应 {@code tags} 表）。
 */
@Data
@NoArgsConstructor
public class TagEntity {

    private Long id;
    private Long categoryId;
    private String name;
    private Integer status;
    private Boolean isDeleted;
    private Integer contentSource;

    public TagEntity(Long id, String name) {
        this.id = id;
        this.name = name;
    }
}
