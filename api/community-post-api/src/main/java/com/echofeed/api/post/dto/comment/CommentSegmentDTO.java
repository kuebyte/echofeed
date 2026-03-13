package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 评论精准定位响应中的单个分段窗口 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommentSegmentDTO {

    /**
     * 当前窗口归属的父评论 ID（一级评论窗口为 0）
     */
    @JsonProperty("parentId")
    @JsonStringId
    private Long parentId;

    /**
     * 当前窗口聚焦的评论 ID
     */
    @JsonProperty("focusId")
    @JsonStringId
    private Long focusId;

    /**
     * 窗口内的评论条目列表
     */
    @JsonProperty("items")
    @Builder.Default
    private List<CommentViewDTO> items = new ArrayList<>();

    /**
     * 窗口向前是否还有数据
     */
    @JsonProperty("hasBefore")
    private boolean hasBefore;

    /**
     * 向前翻页游标
     */
    @JsonProperty("beforeCursor")
    private String beforeCursor;

    /**
     * 窗口向后是否还有数据
     */
    @JsonProperty("hasAfter")
    private boolean hasAfter;

    /**
     * 向后翻页游标
     */
    @JsonProperty("afterCursor")
    private String afterCursor;
}
