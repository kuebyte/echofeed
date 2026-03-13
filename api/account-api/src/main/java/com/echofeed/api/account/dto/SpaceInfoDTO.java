package com.echofeed.api.account.dto;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 空间/圈子详情传输对象（用于单查、批量查询与分页目录接口）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class SpaceInfoDTO {

    /**
     * 空间主键 ID
     */
    @JsonProperty("space_id")
    @JsonStringId
    private Long spaceId;

    /**
     * 空间名称
     */
    @JsonProperty("name")
    private String name;

    /**
     * 空间唯一短标识（slug）
     */
    @JsonProperty("slug")
    private String slug;

    /**
     * 空间简介描述
     */
    @JsonProperty("description")
    private String description;

    /**
     * 空间图标地址
     */
    @JsonProperty("avatar_url")
    private String avatarUrl;

    /**
     * 可见性（public / private）
     */
    @JsonProperty("visibility")
    private String visibility;

    /**
     * 空间状态（1=启用，2=停用）
     */
    @JsonProperty("status")
    private Short status;

    /**
     * 创建时间（UTC ISO-8601）
     */
    @JsonProperty("created_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant createdAt;

    /**
     * 更新时间（UTC ISO-8601）
     */
    @JsonProperty("updated_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant updatedAt;
}
