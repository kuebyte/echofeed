package com.echofeed.pool.entity;

import lombok.Data;

/**
 * {@code post_tag_relations JOIN tags} 批量联查投影行。
 */
@Data
public class PostTagJoinRow {

    private Long postId;
    private Long tagId;
    private String name;
    private Long categoryId;
    private Integer status;
    private Boolean isDeleted;
    private Integer contentSource;

    public TagEntity toTagEntity() {
        TagEntity tag = new TagEntity();
        tag.setId(tagId);
        tag.setName(name);
        tag.setCategoryId(categoryId);
        tag.setStatus(status);
        tag.setIsDeleted(isDeleted);
        tag.setContentSource(contentSource);
        return tag;
    }
}
