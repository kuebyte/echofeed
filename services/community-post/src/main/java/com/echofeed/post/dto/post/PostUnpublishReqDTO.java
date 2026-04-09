package com.echofeed.post.dto.post;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/**
 * 管理端帖子下架请求 DTO（{@code reasonNote} 将随下架操作写入运营审计日志）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostUnpublishReqDTO {

    @NotNull(message = "id 不能为空")
    @Positive(message = "id 必须为正整数")
    @JsonProperty("id")
    @JsonAlias({"post_id"})
    @JsonStringId
    private Long id;

    private String reason;

    @JsonProperty("reason_note")
    @JsonAlias({"reasonNote"})
    private String reasonNote;
}
