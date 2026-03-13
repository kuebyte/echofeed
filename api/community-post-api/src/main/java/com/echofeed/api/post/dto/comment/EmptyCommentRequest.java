package com.echofeed.api.post.dto.comment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 评论接口空 JSON 对象请求体（用于全部已读 {@code /interaction-reminders/read-all} 等接口）。
 */
@Data
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class EmptyCommentRequest {
}
