package com.echofeed.post.entity;

/**
 * 原子更新点赞计数后的回传投影行（映射 PostgreSQL {@code UPDATE ... RETURNING}）。
 */
public record PostLikeCountsRow(Integer realLikeCount, Integer displayLikeCount) {
}
