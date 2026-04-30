package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 社区入口配置聚合视图（对应 {@code GET /api/v1/community/entry}）。
 */
public record EntryVO(
        @JsonProperty("show_entry") boolean showEntry,
        @JsonProperty("show_new_tag") boolean showNewTag,
        @JsonProperty("entry_title") String entryTitle,
        @JsonProperty("new_tag_expires_at") long newTagExpiresAt
) {
}
