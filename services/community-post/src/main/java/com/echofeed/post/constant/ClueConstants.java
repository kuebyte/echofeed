package com.echofeed.post.constant;

/**
 * 投稿线索子域约束常量。
 */
public final class ClueConstants {

    private ClueConstants() {
    }

    /**
     * 投稿描述最大字符数（Unicode 码点）
     */
    public static final int DESCRIPTION_MAX_LEN = 20000;

    /**
     * 投稿附图最大张数
     */
    public static final int IMAGES_MAX_COUNT = 9;

    /**
     * 联系方式内容最大长度
     */
    public static final int CONTACT_VALUE_MAX_LEN = 64;

    /**
     * 作者名称最大字符数（Unicode 码点）
     */
    public static final int AUTHOR_NAME_MAX_LEN = 50;

    /**
     * 空间名称最大字符数（Unicode 码点）
     */
    public static final int SPACE_NAME_MAX_LEN = 100;
}
