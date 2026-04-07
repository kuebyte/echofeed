package com.echofeed.post.vo.common;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 通用操作成功回执视图对象（替代裸 {@code Map.of("success", true)}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SuccessVO {

    @JsonProperty("success")
    private boolean success;

    public static SuccessVO ok() {
        return new SuccessVO(true);
    }
}
