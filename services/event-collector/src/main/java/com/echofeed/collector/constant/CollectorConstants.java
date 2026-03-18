package com.echofeed.collector.constant;

import java.util.List;

/**
 * event-collector 全局业务常量，涵盖默认 Kafka Topic、社区场景白名单、请求体体积上限及频控默认阈值。
 */
public final class CollectorConstants {

    private CollectorConstants() {
    }

    /**
     * 社区行为埋点 Kafka Topic（由 community-pool 消费驱动推荐闭环）
     */
    public static final String TOPIC_COMMUNITY = "community.track.events";

    /**
     * 页面停留时长埋点专用 Kafka Topic（不按 scene/type 分流）
     */
    public static final String TOPIC_DURATION = "track.page.duration";

    /**
     * 通用非社区埋点 Kafka Topic
     */
    public static final String TOPIC_GENERAL = "track.general.events";

    /**
     * 用户画像属性变更专用 Kafka Topic
     */
    public static final String TOPIC_USER_PROFILE = "track.user.profile";

    /**
     * 默认社区场景白名单
     */
    public static final String SCENE_DISCOVER = "discover";
    public static final String SCENE_FEATURED = "featured";
    public static final List<String> DEFAULT_COMMUNITY_SCENES = List.of(SCENE_DISCOVER, SCENE_FEATURED);

    /**
     * 默认用户画像事件类型白名单
     */
    public static final String TYPE_PROFILE_SET = "profile_set";
    public static final String TYPE_PROFILE_UNSET = "profile_unset";
    public static final List<String> DEFAULT_PROFILE_TYPES = List.of(TYPE_PROFILE_SET, TYPE_PROFILE_UNSET);

    /**
     * 兼容历史动态配置的默认重试尝试次数字段缺省值
     */
    public static final int DEFAULT_MAX_SEND_ATTEMPTS = 3;

    /**
     * 默认频控限流阈值（每分钟）
     */
    public static final long DEFAULT_MAX_EVENTS_PER_MINUTE = 300L;
    public static final long DEFAULT_MAX_DEVICE_EVENTS_PER_MINUTE = 600L;

    /**
     * 单次上报默认最大请求体字节数（10 MiB），观测与拦截全模式统一生效以防恶意超大请求触发 OOM
     */
    public static final int MAX_REQUEST_BODY_BYTES = 10 * 1024 * 1024;

    /**
     * 内部服务鉴权请求头名称
     */
    public static final String HEADER_INTERNAL_TOKEN = "X-Internal-Token";

    /**
     * 响应头：禁止代理与浏览器缓存包含用户/设备标识的频控榜单
     */
    public static final String CACHE_CONTROL_NO_STORE = "no-store";
}
