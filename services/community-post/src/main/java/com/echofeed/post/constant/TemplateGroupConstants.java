package com.echofeed.post.constant;

/**
 * 模板组子域约束常量。
 */
public final class TemplateGroupConstants {

    private TemplateGroupConstants() {
    }

    /**
     * 模板组名称最大字符数（Unicode 码点）
     */
    public static final int NAME_MAX_LEN = 20;

    /**
     * 模板素材图片 URL 最大长度
     */
    public static final int ITEM_URL_MAX_LEN = 2048;

    /**
     * 系统允许创建的有效模板组数量上限
     */
    public static final int MAX_GROUP_COUNT = 20;
}
