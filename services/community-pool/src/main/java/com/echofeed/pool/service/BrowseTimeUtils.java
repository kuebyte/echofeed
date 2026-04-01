package com.echofeed.pool.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 社区浏览时长与时区时间工具（固定 Asia/Shanghai UTC+8 自然日边界）。
 */
public final class BrowseTimeUtils {

    public static final ZoneId SHANGHAI_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter YYYY_MM_DD = DateTimeFormatter.ofPattern("yyyyMMdd");

    private BrowseTimeUtils() {
    }

    /**
     * 按 Asia/Shanghai 时区格式化 {@code yyyyMMdd} 自然日日期键。
     */
    public static String browseDurationDateKey(Instant instant) {
        return instant.atZone(SHANGHAI_ZONE).format(YYYY_MM_DD);
    }

    /**
     * 返回下一个 Asia/Shanghai 自然日 00:00:00 的 {@link Instant}，用于当日浏览时长次日零点过期。
     */
    public static Instant nextMidnightCst(Instant now) {
        ZonedDateTime zdt = now.atZone(SHANGHAI_ZONE);
        LocalDate nextDay = zdt.toLocalDate().plusDays(1);
        return nextDay.atStartOfDay(SHANGHAI_ZONE).toInstant();
    }

    /**
     * 返回当前时刻距当日 CST 零点经过的分钟数（用于匹配静默时间窗控制）。
     */
    public static int minutesFromMidnightCst(Instant now) {
        ZonedDateTime zdt = now.atZone(SHANGHAI_ZONE);
        return zdt.getHour() * 60 + zdt.getMinute();
    }

    /**
     * 将 Unix 秒转换为 Asia/Shanghai 本地时间（对应 PostgreSQL TIMESTAMP 无时区列）。
     */
    public static LocalDateTime toShanghaiLocalDateTime(long unixSeconds) {
        return LocalDateTime.ofInstant(Instant.ofEpochSecond(unixSeconds), SHANGHAI_ZONE);
    }

    /**
     * 将 Asia/Shanghai 本地时间转回 Unix 秒。
     */
    public static long toUnixSeconds(LocalDateTime localDateTime) {
        if (localDateTime == null) {
            return 0L;
        }
        return localDateTime.atZone(SHANGHAI_ZONE).toEpochSecond();
    }
}
