package com.echofeed.post.comment.vo;

import lombok.Data;

import java.time.Instant;

/**
 * 管理后台场景评论配置查询响应 VO。
 */
@Data
public class SceneSettingVO {

    private boolean newAnonymousEnabled;
    private Instant anonymousFirstEnabledAt;
    private String scene = "";
    private boolean enabled;
    private long version;
    private Instant updatedAt;
    private String operatorName = "";
}
