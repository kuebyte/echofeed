package com.echofeed.gateway.model;

/**
 * 携带精排得分明细的候选帖子投影。
 */
public record ScoredPost(PostProjection post, ScoreComponents components) {
}
