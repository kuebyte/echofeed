package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import io.github.kuebyte.base.core.json.JsonStringIdList;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 批量帖子详情与批量点赞状态请求 DTO。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostBatchDetailReqDTO {

    @JsonProperty("post_ids")
    @JsonAlias({"postIds", "ids"})
    @JsonStringIdList
    private List<Long> postIds;

    @JsonProperty("user_id")
    @JsonAlias({"userId"})
    @JsonStringId
    private Long userId;
}
