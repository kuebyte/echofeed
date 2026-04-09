package com.echofeed.post.vo.clue;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 投稿线索详情视图对象。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ClueDetailVO extends ClueSummaryVO {

    @JsonProperty("images")
    private List<String> images;

    @JsonProperty("operator_note")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String operatorNote;

    @JsonProperty("updated_at")
    private long updatedAt;
}
