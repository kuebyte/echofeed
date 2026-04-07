package com.echofeed.post.entity;

/**
 * 帖子标签关联投影。
 */
public record PostTagRow(Long postId, Long tagId, String tagName, Long categoryId) {
}
