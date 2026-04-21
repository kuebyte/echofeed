package com.echofeed.post.comment.dto;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.util.CommentStrictIdDeserializer;
import com.echofeed.post.common.StrictBooleanDeserializer;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理后台评论列表筛选请求 DTO（主发现流与精选频道共用）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class AdminManageListReqDTO extends StrictCommentReqDTO {

    @JsonProperty("isFeatured")
    @JsonDeserialize(using = StrictBooleanDeserializer.class)
    private Boolean isFeatured;

    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String commentKeyword = "";

    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String postKeyword = "";

    @Positive(message = "userId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long userId;

    @Positive(message = "spaceId 必须为正整数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveLong.class)
    private Long spaceId;

    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String status = "all";

    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String createdFrom = "";

    @JsonDeserialize(using = CommentStrictIdDeserializer.StrictString.class)
    private String createdTo = "";

    @Min(value = 1, message = "page 必须大于等于 1")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveInt.class)
    private Integer page = 1;

    @Min(value = 1, message = "pageSize 必须大于等于 1")
    @Max(value = 100, message = "pageSize 不能超过 100")
    @JsonDeserialize(using = CommentStrictIdDeserializer.PositiveInt.class)
    private Integer pageSize = CommentConstants.DEFAULT_ADMIN_PAGE_SIZE;

    @PositiveOrZero(message = "snapshotId 不能为负数")
    @JsonDeserialize(using = CommentStrictIdDeserializer.NonNegativeLong.class)
    private Long snapshotId = 0L;

    public long userIdOrZero() {
        return userId != null ? userId : 0L;
    }

    public long spaceIdOrZero() {
        return spaceId != null ? spaceId : 0L;
    }

    public long snapshotIdOrZero() {
        return snapshotId != null ? snapshotId : 0L;
    }

    public int pageOrDefault() {
        return page != null ? page : 1;
    }

    public int pageSizeOrDefault() {
        return pageSize != null ? pageSize : CommentConstants.DEFAULT_ADMIN_PAGE_SIZE;
    }
}
