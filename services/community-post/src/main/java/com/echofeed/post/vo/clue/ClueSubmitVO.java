package com.echofeed.post.vo.clue;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * C 端提交投稿线索响应视图对象（{@code POST /api/v1/clues}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ClueSubmitVO {

    @JsonProperty("success")
    private boolean success;

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("clue_id")
    @JsonStringId
    private Long clueId;

    @JsonProperty("submitted_at")
    private long submittedAt;

    @JsonProperty("anonymousEnabled")
    private boolean anonymousEnabled;
}
