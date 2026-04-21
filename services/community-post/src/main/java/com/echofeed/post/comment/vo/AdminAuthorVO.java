package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 管理端实名作者信息 VO（用于精选频道后台展示真实发布人）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AdminAuthorVO {

    @JsonStringId
    private long userId;

    private String name = "";

    private String avatarUrl = "";

    @JsonStringId
    private long spaceId;

    private String spaceName = "";
}
