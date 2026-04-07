package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 用户点赞帖子记录实体（映射 {@code post_like_records} 表）。
 */
@Data
@TableName("post_like_records")
public class PostLikeRecordEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("post_id")
    private Long postId;

    @TableField("user_id")
    private Long userId;

    @TableField("content_source")
    private Short contentSource;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;
}
