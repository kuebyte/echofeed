package com.echofeed.post.entity;

import io.github.kuebyte.base.mybatis.typehandler.GenericJsonbTypeHandler;
import com.fasterxml.jackson.core.type.TypeReference;

import java.util.List;

/**
 * MyBatis-Plus PostgreSQL {@code jsonb} 类型处理器，专用于 {@code List<MediaItem>}。
 */
public class MediaListJsonbTypeHandler extends GenericJsonbTypeHandler<List<MediaItem>> {

    public MediaListJsonbTypeHandler() {
        super(new TypeReference<List<MediaItem>>() {
        });
    }
}
