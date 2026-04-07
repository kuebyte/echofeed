package com.echofeed.post.common;

/**
 * SQL LIKE / ILIKE 通配符转义工具（统一配合 {@code ESCAPE '\'} 防止用户输入 {@code %} / {@code _} / {@code \} 导致通配符注入）。
 */
public final class SqlLikeUtils {

    private SqlLikeUtils() {
    }

    /**
     * 对用户输入关键词进行反斜杠转义，返回可用于 {@code ILIKE CONCAT('%', #{keyword}, '%') ESCAPE '\'} 的安全字符串。
     */
    public static String escapeLike(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
