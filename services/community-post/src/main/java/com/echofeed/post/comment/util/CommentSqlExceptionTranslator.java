package com.echofeed.post.comment.util;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.comment.enums.CommentErrorCode;

import java.sql.SQLException;

/**
 * PostgreSQL 并发锁/超时/唯一约束异常转换工具：
 * <ul>
 *     <li>将锁超时（{@code 55P03}）、语句取消/超时（{@code 57014}）与死锁（{@code 40P01}）统一映射为 {@code busy_retry_later}；</li>
 *     <li>准确识别唯一键冲突（{@code 23505}）以支撑管理操作幂等冲突判定与并发竞态回放。</li>
 * </ul>
 */
public final class CommentSqlExceptionTranslator {

    private CommentSqlExceptionTranslator() {
    }

    /**
     * 将事务或 Mapper 执行异常转换为受控的评论业务异常。
     */
    public static RuntimeException translate(Throwable ex) {
        if (ex instanceof BusinessException be) {
            return be;
        }
        String sqlState = extractSqlState(ex);
        if ("55P03".equals(sqlState) || "57014".equals(sqlState) || "40P01".equals(sqlState)) {
            return CommentErrorCode.BUSY_RETRY_LATER.toException(ex);
        }
        if (ex instanceof RuntimeException re) {
            return re;
        }
        return CommentErrorCode.INTERNAL_ERROR.toException(ex);
    }

    /**
     * 判断异常链中是否包含 PostgreSQL 唯一约束冲突（SQLState 23505）。
     */
    public static boolean isUniqueViolation(Throwable ex) {
        return "23505".equals(extractSqlState(ex));
    }

    /**
     * 沿异常根因链提取首个非空 SQLState。
     */
    public static String extractSqlState(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof SQLException sqlEx && sqlEx.getSQLState() != null) {
                return sqlEx.getSQLState();
            }
            cursor = cursor.getCause();
        }
        return "";
    }
}
