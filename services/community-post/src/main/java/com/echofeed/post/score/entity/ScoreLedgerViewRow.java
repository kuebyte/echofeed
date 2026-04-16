package com.echofeed.post.score.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 账本流水联查投影：在 {@link ScoreLedgerEntity} 基础上附带当前内容摘要标题与已删除标记。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ScoreLedgerViewRow extends ScoreLedgerEntity {

    private String contentTitle;
    private Boolean contentDeleted;

    public boolean isContentDeleted() {
        return Boolean.TRUE.equals(contentDeleted);
    }
}
