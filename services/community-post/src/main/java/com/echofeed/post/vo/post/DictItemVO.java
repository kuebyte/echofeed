package com.echofeed.post.vo.post;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * 管理端字典树条目视图对象（对应 {@code POST /api/admin/v1/post/batch_dict_tree}）。
 */
public record DictItemVO(
        @JsonProperty("key") int key,
        @JsonProperty("label") String label,
        @JsonProperty("children") List<DictItemVO> children
) {
}
