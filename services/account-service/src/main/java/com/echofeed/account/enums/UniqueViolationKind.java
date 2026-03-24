package com.echofeed.account.enums;

import io.github.kuebyte.base.core.exception.BusinessException;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.util.Locale;

/**
 * 数据库唯一约束冲突分类枚举，将 PostgreSQL（SQLState 23505）与 H2 唯一索引异常映射为精确业务冲突类型。
 */
public enum UniqueViolationKind {

    /**
     * 非唯一约束冲突
     */
    NONE,

    /**
     * 用户名唯一索引冲突
     */
    DUPLICATE_USERNAME,

    /**
     * 邮箱唯一索引冲突
     */
    DUPLICATE_EMAIL,

    /**
     * 空间 slug 唯一索引冲突
     */
    DUPLICATE_SLUG,

    /**
     * 用户空间成员关系唯一索引冲突
     */
    DUPLICATE_MEMBERSHIP,

    /**
     * 其他未具名唯一约束冲突
     */
    OTHER_UNIQUE;

    /**
     * 遍历异常链识别唯一约束冲突类别（仅依赖标准 JDBC SQLException，与具体驱动解耦）。
     */
    public static UniqueViolationKind classify(Throwable throwable) {
        if (throwable == null) {
            return NONE;
        }
        StringBuilder hintBuilder = new StringBuilder();
        boolean isUniqueViolation = false;

        Throwable cursor = throwable;
        int depth = 0;
        while (cursor != null && depth < 16) {
            if (cursor instanceof SQLException sqlEx) {
                if ("23505".equals(sqlEx.getSQLState())) {
                    isUniqueViolation = true;
                }
            } else if (cursor instanceof DataIntegrityViolationException) {
                String msg = cursor.getMessage();
                if (msg != null) {
                    String lower = msg.toLowerCase(Locale.ROOT);
                    if (lower.contains("unique") || lower.contains("duplicate key") || lower.contains("23505")) {
                        isUniqueViolation = true;
                    }
                }
            }

            if (cursor.getMessage() != null) {
                hintBuilder.append(' ').append(cursor.getMessage());
            }
            cursor = cursor.getCause();
            depth++;
        }

        if (!isUniqueViolation) {
            return NONE;
        }

        String hint = hintBuilder.toString().toLowerCase(Locale.ROOT);
        if (hint.contains("username")) {
            return DUPLICATE_USERNAME;
        }
        if (hint.contains("email")) {
            return DUPLICATE_EMAIL;
        }
        if (hint.contains("slug")) {
            return DUPLICATE_SLUG;
        }
        if (hint.contains("uk_user_spaces_user_space")
                || hint.contains("user_spaces")
                || (hint.contains("user_id") && hint.contains("space_id"))) {
            return DUPLICATE_MEMBERSHIP;
        }
        return OTHER_UNIQUE;
    }

    /**
     * 将用户表唯一冲突转换为 409 BusinessException；非唯一冲突则原样抛出。
     */
    public static RuntimeException translateUserViolation(RuntimeException ex) {
        return switch (classify(ex)) {
            case DUPLICATE_USERNAME -> BusinessException.conflict("用户名已被占用");
            case DUPLICATE_EMAIL -> BusinessException.conflict("邮箱已被注册");
            default -> ex;
        };
    }

    /**
     * 将空间表 slug 唯一冲突转换为 409 BusinessException；非唯一冲突则原样抛出。
     */
    public static RuntimeException translateSpaceViolation(RuntimeException ex) {
        if (classify(ex) == DUPLICATE_SLUG) {
            return BusinessException.conflict("空间 slug 已存在");
        }
        return ex;
    }
}
