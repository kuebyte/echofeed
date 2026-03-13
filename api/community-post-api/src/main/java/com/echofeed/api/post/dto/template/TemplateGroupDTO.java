package com.echofeed.api.post.dto.template;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 发帖封面模板组详情 DTO。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class TemplateGroupDTO {

    /**
     * 模板组主键 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 模板组名称
     */
    @JsonProperty("name")
    private String name;

    /**
     * 累计使用次数
     */
    @JsonProperty("usage_count")
    private long usageCount;

    /**
     * 目标投放频道编码
     */
    @JsonProperty("target_audience")
    private long targetAudience;

    /**
     * 启用状态（1=启用，2=停用）
     */
    @JsonProperty("status")
    private long status;

    /**
     * 创建人用户 ID
     */
    @JsonProperty("created_by")
    @JsonStringId
    private Long createdBy;

    /**
     * 更新人用户 ID
     */
    @JsonProperty("updated_by")
    @JsonStringId
    private Long updatedBy;

    /**
     * 模板组内图片项列表
     */
    @JsonProperty("items")
    private List<TemplateItemDTO> items;

    /**
     * 创建时间戳（Unix 秒）
     */
    @JsonProperty("created_at")
    private long createdAt;

    /**
     * 更新时间戳（Unix 秒）
     */
    @JsonProperty("updated_at")
    private long updatedAt;
}
