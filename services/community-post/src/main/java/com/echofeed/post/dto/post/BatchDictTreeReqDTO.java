package com.echofeed.post.dto.post;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 管理端批量查询字典枚举树请求 DTO（对应 {@code POST /api/admin/v1/post/batch_dict_tree}）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchDictTreeReqDTO {

    @JsonProperty("meta_dict_types")
    @JsonAlias({"metaDictTypes"})
    private List<String> metaDictTypes;
}
