package com.echofeed.post.comment.vo;

import io.github.kuebyte.base.core.json.JsonStringId;
import lombok.Data;

import java.time.Instant;

/**
 * 管理后台场景评论配置变更响应 VO。
 */
@Data
public class SceneSettingMutationVO {

    private boolean newAnonymousEnabled;
    private Instant anonymousFirstEnabledAt;

    @JsonStringId
    private long operationId;

    private String scene = "";
    private boolean enabled;
    private long version;
    private Instant updatedAt;
}
