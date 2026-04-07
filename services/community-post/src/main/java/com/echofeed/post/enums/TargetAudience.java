package com.echofeed.post.enums;

import com.echofeed.post.constant.PostConstants;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 投放受众频道枚举（对应 PG {@code posts.target_audience}、{@code tags.target_audience} 及 {@code template_groups.target_audience}）。
 */
@Getter
@RequiredArgsConstructor
public enum TargetAudience {

    DISCOVER(1, "发现频道"),
    FEATURED(2, "精选频道"),
    GENERAL(3, "通用受众"),
    INSTITUTION(4, "机构");

    private final int code;
    private final String label;

    public short shortCode() {
        return (short) code;
    }

    public static boolean isValid(int code) {
        return code == DISCOVER.code || code == FEATURED.code || code == GENERAL.code || code == INSTITUTION.code;
    }

    public static boolean isValidList(List<Integer> values) {
        if (values == null || values.isEmpty()) {
            return false;
        }
        Set<Integer> seen = new HashSet<>(values.size());
        for (Integer value : values) {
            if (value == null || !isValid(value) || !seen.add(value)) {
                return false;
            }
        }
        return true;
    }

    public static boolean isValidForTag(int code) {
        return code == DISCOVER.code || code == FEATURED.code || code == GENERAL.code;
    }

    public static boolean isValidForTemplateGroup(int code) {
        return code == DISCOVER.code || code == FEATURED.code;
    }

    public static boolean isValidTagAudience(int code) {
        return isValidForTag(code);
    }

    public static boolean isValidTemplateGroupAudience(int code) {
        return isValidForTemplateGroup(code);
    }

    public static boolean isValidPostAudienceList(List<Integer> values) {
        return isValidList(values);
    }

    /**
     * 兼容解析模板组投放对象文本（支持 {@code "1"} / {@code "2"} / {@code "discover"} / {@code "featured"}）。
     * 空串返回 {@code null}，非法格式返回 {@code -1}。
     */
    public static Integer parseTemplateAudienceText(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (PostConstants.SCENE_DISCOVER.equals(normalized)) {
            return DISCOVER.code;
        }
        if (PostConstants.SCENE_FEATURED.equals(normalized)) {
            return FEATURED.code;
        }
        try {
            return Integer.parseInt(normalized);
        } catch (NumberFormatException ex) {
            return -1;
        }
    }
}
