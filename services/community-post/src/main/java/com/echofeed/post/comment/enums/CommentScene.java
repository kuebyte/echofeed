package com.echofeed.post.comment.enums;

import com.echofeed.post.comment.constant.CommentConstants;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 评论业务场景强类型枚举（主发现流 / 精选频道）。
 */
@Getter
@RequiredArgsConstructor
public enum CommentScene {

    /**
     * 主发现流评论场景。
     */
    DISCOVER(CommentConstants.SCENE_DISCOVER, 1),

    /**
     * 精选频道评论场景。
     */
    FEATURED(CommentConstants.SCENE_FEATURED, 2);

    private final String value;
    private final int audience;

    /**
     * 判断场景字符串是否为精选频道。
     */
    public static boolean isFeatured(String scene) {
        return FEATURED.value.equals(scene);
    }

    /**
     * 判断场景字符串是否为主发现流。
     */
    public static boolean isDiscover(String scene) {
        return DISCOVER.value.equals(scene);
    }

    /**
     * 按场景字符串返回投放受众编码（featured=2，discover=1）。
     */
    public static int audienceFor(String scene) {
        return isFeatured(scene) ? FEATURED.audience : DISCOVER.audience;
    }

    /**
     * 将场景字符串归一化为监控指标标签值。
     */
    public static String metricTag(String scene) {
        if (isDiscover(scene)) {
            return DISCOVER.value;
        }
        if (isFeatured(scene)) {
            return FEATURED.value;
        }
        return "unknown";
    }
}
