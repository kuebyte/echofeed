package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/**
 * 匿名被回复目标展示 VO（严格省略 {@code userId}，仅输出安全匿名字段与定位 {@code commentId}）。
 */
@Getter
@EqualsAndHashCode
@ToString
public final class AnonymousReplyToVO implements CommentReplyToVO {

    @JsonProperty("isAnonymous")
    private final boolean anonymous = true;

    private final String anonymousNo;

    @JsonStringId
    private final long commentId;

    private final String displayName;

    private final String avatar;

    @JsonProperty("isSelf")
    private final boolean self;

    private AnonymousReplyToVO(String anonymousNo, long commentId, String displayName, String avatar, boolean self) {
        this.anonymousNo = anonymousNo;
        this.commentId = commentId;
        this.displayName = displayName;
        this.avatar = avatar;
        this.self = self;
    }

    /**
     * 按持久匿名编号构造匿名被回复目标 VO；缺失或非正匿名编号立即拒绝。
     */
    public static AnonymousReplyToVO of(long commentId, Long anonymousNo, boolean self) {
        if (anonymousNo == null || anonymousNo <= 0L) {
            throw CommentErrorCode.INTERNAL_ERROR.toException();
        }
        return new AnonymousReplyToVO(
                Long.toString(anonymousNo),
                commentId,
                CommentConstants.ANONYMOUS_NAME_PREFIX + anonymousNo,
                CommentConstants.ANONYMOUS_AVATAR,
                self
        );
    }
}
