package com.echofeed.api.post.dto.common;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 帖子、标签、模板组、线索与月度贡献榜统一响应信封（对齐 {@code community-post} 的 {@code code/message/data/reason} 协议）。
 *
 * @param <T> 响应业务载荷类型
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PostApiResponse<T> {

    /**
     * 业务状态码（0 表示成功，非 0 表示业务错误）
     */
    @JsonProperty("code")
    private int code;

    /**
     * 人类可读提示文案
     */
    @JsonProperty("message")
    private String message;

    /**
     * 响应业务数据（为空时省略）
     */
    @JsonProperty("data")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private T data;

    /**
     * 机器可读错误原因（如 {@code space_detail_forbidden}、{@code description_too_long}，成功时省略）
     */
    @JsonProperty("reason")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String reason;

    /**
     * 判断当前响应是否为业务成功。
     */
    @JsonIgnore
    public boolean isSuccess() {
        return this.code == 0;
    }
}
