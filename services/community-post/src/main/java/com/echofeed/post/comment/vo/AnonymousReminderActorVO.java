package com.echofeed.post.comment.vo;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.enums.CommentErrorCode;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/**
 * 匿名互动提醒行为者 VO（仅输出 {@code displayName} 与 {@code avatar}，禁止回退实名与文字头像）。
 */
@Getter
@EqualsAndHashCode
@ToString
public final class AnonymousReminderActorVO implements CommentReminderActorVO {

    private final String displayName;
    private final String avatar;

    private AnonymousReminderActorVO(String displayName, String avatar) {
        this.displayName = displayName;
        this.avatar = avatar;
    }

    /**
     * 按持久匿名编号构造匿名提醒行为者 VO；缺失或非正匿名编号立即拒绝。
     */
    public static AnonymousReminderActorVO of(Long anonymousNo, String displayName) {
        if (anonymousNo == null || anonymousNo <= 0L) {
            throw CommentErrorCode.INTERNAL_ERROR.toException();
        }
        String resolvedName = (displayName != null && !displayName.isEmpty())
                ? displayName
                : (CommentConstants.ANONYMOUS_NAME_PREFIX + anonymousNo);
        return new AnonymousReminderActorVO(resolvedName, CommentConstants.ANONYMOUS_AVATAR);
    }
}
