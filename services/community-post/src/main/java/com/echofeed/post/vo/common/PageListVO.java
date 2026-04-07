package com.echofeed.post.vo.common;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 通用分页列表视图对象（输出 {@code {"list": [...], "total": N}}，替代裸 {@code Map<String, Object>}）。
 *
 * @param <T> 列表元素类型
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PageListVO<T> {

    @JsonProperty("list")
    private List<T> list;

    @JsonProperty("total")
    private long total;

    public static <T> PageListVO<T> of(List<T> list, long total) {
        return new PageListVO<>(list != null ? list : List.of(), total);
    }

    public static <T> PageListVO<T> empty() {
        return new PageListVO<>(List.of(), 0L);
    }
}
