package com.echofeed.gateway.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一键全部已读互动提醒网关请求体（对应 {@code POST /api/v1/community/interaction-reminders/read-all}，兼容空对象 {@code {}}）。
 */
@Data
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ReadAllRemindersReqDTO {
}
