package com.echofeed.post.comment.vo;

/**
 * 评论作者展示视图联合类型（以编译期强类型彻底替代手写 {@code JsonSerializer}）：
 * <ul>
 *     <li>{@link DiscoverRealAuthorVO}：主发现流实名作者（含 {@code isSelf/userId/spaceId/spaceName}）；</li>
 *     <li>{@link DiscoverAnonymousAuthorVO}：主发现流匿名作者（严格 3 字段白名单：{@code displayName/avatar/isSelf}）；</li>
 *     <li>{@link FeaturedAuthorVO}：精选频道作者（省略 {@code isSelf} 字段）。</li>
 * </ul>
 */
public sealed interface CommentAuthorVO
        permits DiscoverRealAuthorVO, DiscoverAnonymousAuthorVO, FeaturedAuthorVO {

    String getDisplayName();
}
