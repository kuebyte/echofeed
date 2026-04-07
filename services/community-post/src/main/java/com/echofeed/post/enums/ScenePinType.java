package com.echofeed.post.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 场景置顶类型枚举（对应 {@code tbl_community_scene_pins.pin_type}）。
 */
@Getter
@RequiredArgsConstructor
public enum ScenePinType {

    STRONG((short) 1, "strong"),
    QUALITY((short) 2, "quality");

    private final short code;
    private final String label;

    public static ScenePinType fromCode(Short code) {
        if (code == null) {
            return null;
        }
        return code == QUALITY.code ? QUALITY : STRONG;
    }

    public static String toLabel(Short code) {
        if (code == null) {
            return "";
        }
        return code == QUALITY.code ? QUALITY.label : STRONG.label;
    }

    public static ScenePinType parse(String raw) {
        if (raw == null || raw.isBlank() || "strong".equalsIgnoreCase(raw.trim()) || "1".equals(raw.trim())) {
            return STRONG;
        }
        if ("quality".equalsIgnoreCase(raw.trim()) || "2".equals(raw.trim())) {
            return QUALITY;
        }
        return null;
    }
}
