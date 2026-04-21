package com.echofeed.post.comment.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 空对象请求 DTO（用于全部已读与场景配置查询等仅允许空 JSON 对象的接口）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class EmptyCommentReqDTO extends StrictCommentReqDTO {
}
