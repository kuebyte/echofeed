package com.echofeed.post.vo.clue;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 投稿线索列表摘要视图对象。
 */
@Data
public class ClueSummaryVO {

    @JsonProperty("anonymousEnabled")
    private boolean anonymousEnabled;

    @JsonProperty("linked_post_id")
    @JsonStringId
    private Long linkedPostId;

    @JsonProperty("id")
    @JsonStringId
    private Long id;

    @JsonProperty("description")
    private String description;

    @JsonProperty("contact_type")
    private int contactType;

    @JsonProperty("contact_value")
    private String contactValue;

    @JsonProperty("status")
    private int status;

    @JsonProperty("content_source")
    private int contentSource;

    @JsonProperty("source_user_id")
    @JsonStringId
    private Long sourceUserId;

    @JsonProperty("intent_tags")
    @JsonStringIdList
    private List<Long> intentTags;

    @JsonProperty("author_name")
    private String authorName;

    @JsonProperty("space_name")
    private String spaceName;

    @JsonProperty("operator_id")
    @JsonStringId
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long operatorId;

    @JsonProperty("operator_name")
    private String operatorName;

    @JsonProperty("created_at")
    private long createdAt;
}
