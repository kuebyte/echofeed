package com.echofeed.post.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.kuebyte.base.mybatis.typehandler.RawJsonbStringTypeHandler;
import lombok.Data;

/**
 * Kafka 生产失败补偿事件表实体（映射 {@code event_outbox} 表）。
 */
@Data
@TableName(value = "event_outbox", autoResultMap = true)
public class EventOutboxEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String topic;

    @TableField(value = "payload", typeHandler = RawJsonbStringTypeHandler.class)
    private String payload;

    @TableField("retry_count")
    private Integer retryCount;

    private Short status;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private Long createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private Long updatedAt;
}
