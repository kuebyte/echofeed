package com.echofeed.api.post.dto.clue;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 投稿线索提交回执响应体（对应 {@code POST /api/v1/clues}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClueSubmitResponse {

    /**
     * 是否提交成功
     */
    @JsonProperty("success")
    private boolean success;

    /**
     * 线索主键 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 线索 ID 字符串回执
     */
    @JsonProperty("clue_id")
    @JsonStringId
    private Long clueId;

    /**
     * 提交时间戳（Unix 秒）
     */
    @JsonProperty("submitted_at")
    private long submittedAt;

    /**
     * 实际生效的匿名投稿状态（网关需与入参核验一致性）
     */
    @JsonProperty("anonymousEnabled")
    private Boolean anonymousEnabled;
}
