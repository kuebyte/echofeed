package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.echofeed.post.common.StrictBooleanDeserializer;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 发布评论或回复请求 DTO（对应 {@code POST /internal/v1/community/comments}）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class CreateCommentReqDTO extends StrictCommentReqDTO {

    /**
     * 目标帖子主键 ID（兼容 Number 与 String 形态）
     */
    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long postId;

    /**
     * 直接父评论 ID（一级评论可省略或传 0）
     */
    @PositiveOrZero(message = "parentId 不能为负数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.NonNegativeLong.class)
    private Long parentId;

    /**
     * 评论正文纯文本
     */
    @NotNull(message = "content 不能为空")
    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String content;

    /**
     * 客户端幂等请求号（UUID；discover 场景必填，featured 场景可省略）
     */
    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String clientRequestId;

    /**
     * 是否匿名发布
     */
    @JsonProperty("isAnonymous")
    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean anonymous;

    public long parentIdOrZero() {
        return parentId != null ? parentId : 0L;
    }

    public String clientRequestIdOrEmpty() {
        return clientRequestId != null ? clientRequestId : "";
    }

    public boolean anonymousFlag() {
        return Boolean.TRUE.equals(anonymous);
    }
}
