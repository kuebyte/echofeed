package com.echofeed.pool.entity;

import io.github.kuebyte.base.mybatis.typehandler.GenericJsonbTypeHandler;
import com.echofeed.pool.constant.PoolConstants;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.postgresql.util.PGobject;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * {@code posts.media} PostgreSQL JSONB 列类型处理器（不标注类级 {@code @MappedTypes(List.class)}，
 * 避免与全局集合类型处理器发生冲突，由实体字段与 XML ResultMap 显式绑定）。
 * <p>
 * 优先解析标准对象数组 {@code [{"url":...,"type":...}]}，
 * 若遇到历史纯字符串 URL 数组 {@code ["url1","url2"]} 则自动映射为图片媒体项（type=1）。
 */
public class MediaItemListJsonbTypeHandler extends BaseTypeHandler<List<MediaItem>> {

    private static final TypeReference<List<MediaItem>> MEDIA_LIST_TYPE = new TypeReference<>() {
    };

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, List<MediaItem> parameter, JdbcType jdbcType)
            throws SQLException {
        try {
            PGobject pgObject = new PGobject();
            pgObject.setType("jsonb");
            pgObject.setValue(objectMapper().writeValueAsString(parameter));
            ps.setObject(i, pgObject);
        } catch (Exception ex) {
            throw new SQLException("序列化 posts.media JSONB 失败", ex);
        }
    }

    @Override
    public List<MediaItem> getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return parseObject(rs.getObject(columnName));
    }

    @Override
    public List<MediaItem> getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return parseObject(rs.getObject(columnIndex));
    }

    @Override
    public List<MediaItem> getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return parseObject(cs.getObject(columnIndex));
    }

    private static List<MediaItem> parseObject(Object raw) throws SQLException {
        if (raw == null) {
            return Collections.emptyList();
        }
        String json = (raw instanceof PGobject pgObject) ? pgObject.getValue() : raw.toString();
        return parseJson(json);
    }

    public static List<MediaItem> parseJson(String raw) throws SQLException {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        try {
            ObjectMapper mapper = objectMapper();
            JsonNode root = mapper.readTree(raw);
            if (root == null || !root.isArray() || root.isEmpty()) {
                return Collections.emptyList();
            }
            if (root.get(0).isTextual()) {
                List<MediaItem> legacy = new ArrayList<>(root.size());
                for (JsonNode node : root) {
                    if (node.isTextual()) {
                        legacy.add(new MediaItem(node.asText(), PoolConstants.MEDIA_TYPE_IMAGE));
                    }
                }
                return legacy;
            }
            return mapper.readValue(raw, MEDIA_LIST_TYPE);
        } catch (Exception ex) {
            throw new SQLException("反序列化 posts.media JSONB 失败: " + raw, ex);
        }
    }

    private static ObjectMapper objectMapper() {
        return GenericJsonbTypeHandler.getGlobalObjectMapper();
    }
}
