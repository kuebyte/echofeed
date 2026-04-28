package com.echofeed.gateway.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 指定场景下生效中的多场景置顶内部模型。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ActiveScenePin {

    /**
     * 帖子主键记录 ID
     */
    private Long postRecordId;

    /**
     * 置顶类型（strong / quality）
     */
    private String pinType;

    /**
     * 置顶生效时间戳（Unix 秒）
     */
    private long pinnedAt;

    /**
     * 置顶过期时间戳（Unix 秒）
     */
    private long expireAt;

    public Long getPostRecordId() {
        return postRecordId != null ? postRecordId : 0L;
    }
}
