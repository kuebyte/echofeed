package com.echofeed.post.comment.util;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 评论排序会话快照（外部 HMAC 载荷字段名严格冻结，严禁增删或改名）：
 * 在整次浏览分页内冻结置顶、热门与已提交评论 ID 上界。
 */
public record CommentRanking(
        long actorId,
        long spaceId,
        String scene,
        long postId,
        String purpose,
        long cutoffId,
        long pinId,
        @JsonInclude(JsonInclude.Include.NON_DEFAULT) long pinRootId,
        long hotId,
        long hotRootId,
        long issuedAt,
        long expiresAt
) {

    /**
     * 提取当前排序快照对应的作用域。
     */
    public CommentScope scope() {
        return new CommentScope(actorId, spaceId, scene, postId, purpose);
    }

    /**
     * 计算指定评论在当前快照中的排序层级（0=置顶/置顶根，1=热门/热门根，2=普通；置顶优先且不重复）。
     */
    public int tier(long id, long root, long parent) {
        long effectivePinRoot = pinRootId > 0L ? pinRootId : pinId;
        if (id > 0L && (id == pinId || (parent == 0L && id == effectivePinRoot))) {
            return 0;
        }
        if (id > 0L && (id == hotId || (parent == 0L && root == hotRootId))) {
            return 1;
        }
        return 2;
    }
}
