package com.echofeed.collector.constant;

import com.echofeed.collector.enums.FrequencyDimension;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;

/**
 * 频控分钟窗口与 Redis ZSET 键命名规范工具（固定使用北京时间 UTC+8 自然分钟桶）。
 */
public final class FrequencyTimeWindow {

    /**
     * 北京时间固定偏移（UTC+8），不依赖宿主容器本地时区数据库
     */
    public static final ZoneOffset BEIJING_OFFSET = ZoneOffset.ofHours(8);

    /**
     * 分钟格式字符串长度（yyyyMMddHHmm）
     */
    public static final int MINUTE_LENGTH = 12;

    /**
     * 严格日历校验的分钟格式化器（拒绝如 202613010900 或 202602300900 等非法日期）
     */
    public static final DateTimeFormatter MINUTE_FORMATTER =
            DateTimeFormatter.ofPattern("uuuuMMddHHmm").withResolverStyle(ResolverStyle.STRICT);

    /**
     * 默认排行榜最大返回条数
     */
    public static final int DEFAULT_TOP_LIMIT = 500;

    /**
     * 分钟级 Redis Key 默认保留时长（24 小时）
     */
    public static final Duration RETENTION = Duration.ofHours(24);

    /**
     * UID 维度默认 Redis ZSET Key 前缀
     */
    public static final String DEFAULT_UID_KEY_PREFIX = "collector:freq:uid:";

    /**
     * Device 维度默认 Redis ZSET Key 前缀
     */
    public static final String DEFAULT_DEVICE_KEY_PREFIX = "collector:freq:device:";

    private FrequencyTimeWindow() {
    }

    /**
     * 将任意时刻对齐至北京时间自然分钟起点。
     */
    public static Instant beijingMinuteStart(Instant instant) {
        Instant target = instant != null ? instant : Instant.now();
        return target.truncatedTo(ChronoUnit.MINUTES);
    }

    /**
     * 按北京时间输出分钟字符串（yyyyMMddHHmm），例如 UTC 07:16 对应 15:16。
     */
    public static String formatMinute(Instant instant) {
        Instant target = instant != null ? instant : Instant.now();
        return target.atOffset(BEIJING_OFFSET).format(MINUTE_FORMATTER);
    }

    /**
     * 按北京时间严格解析 12 位分钟字符串，返回该自然分钟起点 Instant；格式非法时抛出 {@link IllegalArgumentException}。
     */
    public static Instant parseMinute(String minute) {
        if (minute == null || minute.length() != MINUTE_LENGTH) {
            throw new IllegalArgumentException("无效的分钟格式: " + minute);
        }
        try {
            LocalDateTime localDateTime = LocalDateTime.parse(minute, MINUTE_FORMATTER);
            return localDateTime.toInstant(BEIJING_OFFSET);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("无效的分钟格式: " + minute, ex);
        }
    }

    /**
     * 校验显式传入的分钟参数是否合法且位于近 24 小时保留窗口内（含当前自然分钟，不含未来分钟与超期分钟）。
     */
    public static boolean isWithinRetentionWindow(String minute, Instant now) {
        if (minute == null || minute.length() != MINUTE_LENGTH) {
            return false;
        }
        try {
            Instant minuteAt = parseMinute(minute);
            Instant current = beijingMinuteStart(now);
            Instant earliest = current.minus(RETENTION).plus(Duration.ofMinutes(1));
            return !minuteAt.isAfter(current) && !minuteAt.isBefore(earliest);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    /**
     * 使用默认前缀构造分钟级 Redis ZSET Key。
     */
    public static String minuteKey(String minute, FrequencyDimension dimension) {
        return minuteKeyWithPrefix("", minute, dimension);
    }

    /**
     * 使用指定前缀（留空回退默认前缀）构造分钟级 Redis ZSET Key。
     */
    public static String minuteKeyWithPrefix(String prefix, String minute, FrequencyDimension dimension) {
        String resolvedPrefix = (prefix != null && !prefix.isBlank())
                ? prefix.trim()
                : defaultPrefixFor(dimension);
        return resolvedPrefix + minute;
    }

    /**
     * 返回指定维度对应的默认 Redis Key 前缀。
     */
    public static String defaultPrefixFor(FrequencyDimension dimension) {
        if (dimension == FrequencyDimension.UID) {
            return DEFAULT_UID_KEY_PREFIX;
        }
        if (dimension == FrequencyDimension.DEVICE_ID) {
            return DEFAULT_DEVICE_KEY_PREFIX;
        }
        return DEFAULT_UID_KEY_PREFIX;
    }
}
