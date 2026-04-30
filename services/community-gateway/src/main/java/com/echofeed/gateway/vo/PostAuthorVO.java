package com.echofeed.gateway.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 对外公开的作者白名单视图对象（严格按前端协议输出驼峰字段名，防止匿名帖泄露真实身份）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PostAuthorVO {

    @JsonProperty("displayName")
    private String displayName;

    @JsonProperty("avatar")
    private String avatar;

    @JsonProperty("isSelf")
    private Boolean self;
}
