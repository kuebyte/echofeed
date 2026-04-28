package com.echofeed.gateway.model;

/**
 * 单路召回候选条目（含帖子主键 ID 与 1-based 位次）。
 */
public record RecalledPost(long postId, int rank) {
}
