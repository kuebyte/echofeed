package com.echofeed.api.post.dto.comment;

import com.echofeed.api.post.dto.common.JsonNullableStringId;
import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.openapitools.jackson.nullable.JsonNullable;

/**
 * 帖子级评论置顶/取消置顶请求体（对应 {@code PUT /api/admin/v1/community/posts/comment-pin}）。
 * <p>
 * 使用 {@link JsonNullable} 与 {@link JsonNullableStringId} 精确保留三态契约：
 * <ul>
 *     <li>键缺失：{@code !isPresent()}（服务端报 400 参数缺失）；</li>
 *     <li>显式 {@code null}：{@code isPresent() && get() == null}（表示取消置顶或期望当前无置顶）；</li>
 *     <li>正整数/字符串 ID：{@code isPresent() && get() > 0}（表示置顶指定评论或校验期望置顶评论 ID）。</li>
 * </ul>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PinCommentRequest {

    /**
     * 目标帖子主键 ID
     */
    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须为正整数")
    @JsonProperty("postId")
    @JsonStringId
    private Long postId;

    /**
     * 目标置顶评论 ID（显式 null 表示取消置顶，键缺失视为非法请求）
     */
    @Builder.Default
    @JsonProperty("commentId")
    @JsonNullableStringId
    private JsonNullable<Long> commentId = JsonNullable.undefined();

    /**
     * 并发乐观锁：期望的当前已置顶评论 ID（显式 null 表示期望当前无置顶，键缺失视为非法请求）
     */
    @Builder.Default
    @JsonProperty("expectedPinnedId")
    @JsonNullableStringId
    private JsonNullable<Long> expectedPinnedId = JsonNullable.undefined();

    /**
     * 客户端幂等请求号
     */
    @NotBlank(message = "clientRequestId 不能为空")
    @JsonProperty("clientRequestId")
    private String clientRequestId;
}
