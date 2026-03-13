package com.echofeed.api.post.dto.post;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 指定场景活跃置顶列表响应体（对应 {@code GET /internal/v1/community/pins/active}）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ActivePinsResponse {

    /**
     * 查询的场景名称
     */
    @JsonProperty("scene")
    private String scene;

    /**
     * 当前生效中的置顶帖子列表
     */
    @JsonProperty("list")
    private List<ActiveScenePinDTO> list;
}
