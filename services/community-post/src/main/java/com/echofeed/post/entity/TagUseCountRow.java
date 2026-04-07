package com.echofeed.post.entity;

/**
 * 标签引用计数投影。
 */
public record TagUseCountRow(Long tagId, Long useCount) {
}
