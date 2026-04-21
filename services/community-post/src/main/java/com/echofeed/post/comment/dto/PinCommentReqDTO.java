package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.openapitools.jackson.nullable.JsonNullable;

/**
 * 帖子级置顶/取消置顶请求 DTO（对应 {@code PUT /api/admin/v1/community/posts/comment-pin}）。
 * <p>
 * <b>【冻结三态契约】</b>
 * 使用 {@link JsonNullable} 严格区分“JSON 键缺失报 400（{@code !isPresent()}）”与“显式传 {@code null} 取消置顶（{@code isPresent() && get() == null}）”。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class PinCommentReqDTO extends StrictCommentReqDTO {

    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long postId;

    /**
     * 目标置顶评论 ID（必填键；显式传 {@code null} 表示取消置顶）
     */
    @JsonDeserialize(using = CommentStrictIdDeserializer.NullablePositiveLong.class)
    private JsonNullable<Long> commentId = JsonNullable.undefined();

    /**
     * 期望当前置顶评论 ID（必填键；显式传 {@code null} 表示当前无置顶）
     */
    @JsonDeserialize(using = CommentStrictIdDeserializer.NullablePositiveLong.class)
    private JsonNullable<Long> expectedPinnedId = JsonNullable.undefined();

    @NotNull(message = "clientRequestId 不能为空")
    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String clientRequestId;

    @AssertTrue(message = "commentId 键必须显式传入（取消置顶传 null）")
    public boolean isCommentIdKeyPresent() {
        return commentId != null && commentId.isPresent();
    }

    @AssertTrue(message = "expectedPinnedId 键必须显式传入（无置顶传 null）")
    public boolean isExpectedPinnedIdKeyPresent() {
        return expectedPinnedId != null && expectedPinnedId.isPresent();
    }
}
