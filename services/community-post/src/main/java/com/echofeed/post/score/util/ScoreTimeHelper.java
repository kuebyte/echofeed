package com.echofeed.post.score.util;

import com.echofeed.post.constant.PostConstants;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 积分模块时间、月份、分页游标与 PostgreSQL 日期数组字面量工具类。
 * 统一按 Asia/Shanghai 时区执行月初归属与 12:00 批次截止计算。
 */
public final class ScoreTimeHelper {

    /**
     * 所有月份与 12:00 批次截止计算统一使用的时区（Asia/Shanghai）。
     */
    public static final ZoneId ZONE = PostConstants.SHANGHAI_ZONE;

    /**
     * 每月首批 12:00 截止之后的「本月统计中」宽限期（30 分钟）。
     */
    public static final Duration FIRST_BATCH_GRACE = Duration.ofMinutes(30);

    /**
     * 默认每页条数与单页上限。
     */
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final Pattern STRICT_MONTH_PATTERN = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");

    private ScoreTimeHelper() {
    }

    /**
     * 计算指定时刻在 Asia/Shanghai 时区下的归属月份（返回该月 1 日 LocalDate）。
     */
    public static LocalDate monthOf(Instant instant) {
        ZonedDateTime zdt = instant.atZone(ZONE);
        return LocalDate.of(zdt.getYear(), zdt.getMonth(), 1);
    }

    /**
     * 计算指定 OffsetDateTime 在 Asia/Shanghai 时区下的归属月份（返回该月 1 日 LocalDate）。
     */
    public static LocalDate monthOf(OffsetDateTime dt) {
        return monthOf(dt.toInstant());
    }

    /**
     * 严格解析 {@code YYYY-MM} 月份字符串为当月 1 日；格式非法时抛出 {@link IllegalArgumentException}。
     */
    public static LocalDate parseMonth(String raw) {
        if (raw == null || !STRICT_MONTH_PATTERN.matcher(raw).matches()) {
            throw new IllegalArgumentException("无效月份格式，期望 YYYY-MM: " + raw);
        }
        try {
            return YearMonth.parse(raw, MONTH_FORMATTER).atDay(1);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("无效月份格式，期望 YYYY-MM: " + raw, ex);
        }
    }

    /**
     * 格式化月初日期为 {@code YYYY-MM}。
     */
    public static String formatMonth(LocalDate month) {
        if (month == null) {
            return "";
        }
        return String.format("%04d-%02d", month.getYear(), month.getMonthValue());
    }

    /**
     * 返回指定时刻所在自然日（Asia/Shanghai）的 12:00:00 截止时刻。
     */
    public static Instant cutoffFor(Instant day) {
        ZonedDateTime zdt = day.atZone(ZONE);
        return ZonedDateTime.of(zdt.toLocalDate(), LocalTime.NOON, ZONE).toInstant();
    }

    /**
     * 返回指定月份 1 日 12:00:00（Asia/Shanghai）作为该月首批快照截止点。
     */
    public static Instant firstCutoffOfMonth(LocalDate month) {
        return ZonedDateTime.of(month.withDayOfMonth(1), LocalTime.NOON, ZONE).toInstant();
    }

    /**
     * 无已发布快照时判断是否属于「本月统计中」：仅当月且尚未超过首批 12:00 截止 + 30 分钟宽限。
     * 其余（历史月或已过首批宽限仍无快照）均视为无成功快照（NO_SNAPSHOT）。
     */
    public static boolean pendingFirstBatch(LocalDate month, Instant now) {
        LocalDate normalized = month.withDayOfMonth(1);
        return monthOf(now).equals(normalized)
                && now.isBefore(firstCutoffOfMonth(normalized).plus(FIRST_BATCH_GRACE));
    }

    /**
     * 返回 {@code now} 之前（含）最近一次 12:00 Asia/Shanghai 截止点。
     */
    public static Instant latestCutoff(Instant now) {
        ZonedDateTime zdt = now.atZone(ZONE);
        ZonedDateTime noon = ZonedDateTime.of(zdt.toLocalDate(), LocalTime.NOON, ZONE);
        if (now.isBefore(noon.toInstant())) {
            noon = noon.minusDays(1);
        }
        return noon.toInstant();
    }

    /**
     * 返回从 {@code start} 所在月到 {@code end} 所在月（含首尾）的升序月份列表。
     */
    public static List<LocalDate> monthsBetween(Instant start, Instant end) {
        List<LocalDate> out = new ArrayList<>();
        LocalDate cursor = monthOf(start);
        LocalDate last = monthOf(end);
        while (!cursor.isAfter(last)) {
            out.add(cursor);
            cursor = cursor.plusMonths(1);
        }
        return out;
    }

    /**
     * 格式化 Instant 为 Asia/Shanghai 时区的秒精度 RFC3339 字符串。
     */
    public static String formatRfc3339(Instant instant) {
        if (instant == null) {
            return "";
        }
        return instant.truncatedTo(ChronoUnit.SECONDS)
                .atZone(ZONE)
                .toOffsetDateTime()
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    /**
     * 规范化任意 LocalDate 为当月 1 日。
     */
    public static LocalDate normalizeMonth(LocalDate date) {
        return date == null ? null : date.withDayOfMonth(1);
    }

    /**
     * 将月份列表编码为 PostgreSQL {@code date[]} 字面量（如 {@code {2026-11-01,2026-12-01}}）。
     */
    public static String formatDateArrayLiteral(List<LocalDate> months) {
        if (months == null || months.isEmpty()) {
            return "{}";
        }
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < months.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(normalizeMonth(months.get(i)));
        }
        sb.append('}');
        return sb.toString();
    }

    /**
     * 解析整数查询参数，非法或空白时静默回退为 0（严格保留 C 端贡献榜 {@code size} 兼容语义）。
     */
    public static int parseIntOrZero(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /**
     * 解析偏移游标与页大小（非法或负数偏移归零，页大小默认 20、上限 100）。
     */
    public static int[] parseCursorPage(String cursor, int rawSize) {
        int offset = 0;
        if (cursor != null && !cursor.isBlank()) {
            try {
                offset = Integer.parseInt(cursor.trim());
            } catch (NumberFormatException ignored) {
                offset = 0;
            }
        }
        if (offset < 0) {
            offset = 0;
        }
        int size = rawSize <= 0 ? DEFAULT_PAGE_SIZE : Math.min(rawSize, MAX_PAGE_SIZE);
        return new int[]{offset, size};
    }

    /**
     * 计算下一页偏移游标（无更多数据时返回 null）。
     */
    public static String nextCursor(int offset, int got, int size, long total) {
        if (got < size || (total >= 0L && (long) (offset + got) >= total)) {
            return null;
        }
        return Integer.toString(offset + got);
    }

    /**
     * 计算页码偏移量与页大小。
     */
    public static int[] pageOffset(int rawPage, int rawSize) {
        int page = Math.max(rawPage, 1);
        int size = rawSize <= 0 ? DEFAULT_PAGE_SIZE : Math.min(rawSize, MAX_PAGE_SIZE);
        return new int[]{(page - 1) * size, size};
    }
}
