package com.echofeed.post.vo.common;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 通用列表包装视图对象（输出 {@code {"list": [...]}}，替代裸 {@code Map.of("list", ...)}）。
 *
 * @param <T> 列表元素类型
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ListVO<T> {

    @JsonProperty("list")
    private List<T> list;

    public static <T> ListVO<T> of(List<T> list) {
        return new ListVO<>(list != null ? list : List.of());
    }
}
