package com.echofeed.post.score.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 管理端月度贡献积分明细账本行 VO。
 */
@Data
public class SpaceRecordVO {

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("content_type")
    private short contentType;

    @JsonProperty("content_id")
    @JsonStringId
    private Long contentId;

    @JsonProperty("content_title")
    private String contentTitle = "";

    @JsonProperty("source")
    private String source;

    @JsonProperty("event")
    private String event;

    @JsonProperty("delta")
    private int delta;

    @JsonProperty("creator_id")
    @JsonStringId
    private Long creatorId;

    @JsonProperty("creator_name")
    private String creatorName = "";

    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    @JsonProperty("space_name")
    private String spaceName = "";

    @JsonProperty("content_deleted")
    private boolean contentDeleted;

    @JsonProperty("attributed_month")
    private String attributedMonth;

    @JsonProperty("occurred_at")
    private long occurredAt;

    @JsonProperty("origin_occurred_at")
    private long originOccurredAt;
}
