package com.echofeed.post.vo.post;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 内部多场景有效置顶列表响应视图对象（{@code GET /internal/v1/community/pins/active}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ActivePinsVO {

    @JsonProperty("scene")
    private String scene;

    @JsonProperty("list")
    private List<ActiveScenePinVO> list;
}
