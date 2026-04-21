package com.echofeed.post.comment.vo;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

/**
 * 主发现流匿名评论作者展示 VO（严格冻结 3 字段白名单：{@code displayName} / {@code avatar} / {@code isSelf}，
 * 物理杜绝任何真实身份、空间 ID 或头像 URL 字段序列化泄露）。
 */
@Getter
@EqualsAndHashCode
@ToString
public final class DiscoverAnonymousAuthorVO implements CommentAuthorVO {

    private final String displayName;
    private final String avatar;

    @JsonProperty("isSelf")
    private final boolean self;

    private DiscoverAnonymousAuthorVO(String displayName, String avatar, boolean self) {
        this.displayName = displayName;
        this.avatar = avatar;
        this.self = self;
    }

    /**
     * 按持久匿名编号构造匿名作者 VO；缺失或非正匿名编号立即拒绝，严禁回退实名。
     */
    public static DiscoverAnonymousAuthorVO of(Long anonymousNo, boolean self) {
        if (anonymousNo == null || anonymousNo <= 0L) {
            throw CommentErrorCode.INTERNAL_ERROR.toException();
        }
        return new DiscoverAnonymousAuthorVO(
                CommentConstants.ANONYMOUS_NAME_PREFIX + anonymousNo,
                CommentConstants.ANONYMOUS_AVATAR,
                self
        );
    }
}
