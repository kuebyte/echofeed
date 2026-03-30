package com.echofeed.pool.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 社区帖子倒排索引 PG 持久化兜底表实体（对齐 {@code community_post_inverted_index}）。
 */
@Data
@TableName("community_post_inverted_index")
public class CommunityInvertedIndexEntity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String indexType;
    private String indexName;
    private Long postId;
    private LocalDateTime publishTime;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
