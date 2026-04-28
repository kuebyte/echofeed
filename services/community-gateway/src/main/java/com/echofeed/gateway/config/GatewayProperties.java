package com.echofeed.gateway.config;

import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * community-gateway 静态配置属性，严格绑定 Nacos {@code SERVICE_GROUP/community-gateway.yaml}。
 * <p>
 * 下游微服务发现、连接池与差异化超时统一交由 Spring Cloud OpenFeign + Nacos Discovery 治理，
 * 本类仅保留网关自身业务参数（鉴权策略、L1 本地缓存、Feed 召回通道、CORS 白名单及评论请求体积上限）。
 */
@Data
@ConfigurationProperties(prefix = "echofeed.gateway")
public class GatewayProperties {

    /**
     * 网关实例数（本地降级限流分摊单 Pod 配额时使用）
     */
    private int clusterSize = 1;

    /**
     * 前端详情页根地址（用于拼装 featured 卡片 detail_url）
     */
    private String webBaseUrl = "http://127.0.0.1:3000";

    /**
     * 鉴权策略配置
     */
    private Auth auth = new Auth();

    /**
     * 进程内 L1 本地缓存参数
     */
    private LocalCache localCache = new LocalCache();

    /**
     * 下游协议约束参数（对齐 Nacos community-gateway.yaml，不再承载手写 HTTP 客户端地址与凭据）
     */
    private Downstream downstream = new Downstream();

    /**
     * Feed 多场景召回策略配置
     */
    private Map<String, FeedStrategyRule> feedStrategy = defaultFeedStrategies();

    /**
     * 跨域访问白名单配置
     */
    private Cors cors = new Cors();

    private static Map<String, FeedStrategyRule> defaultFeedStrategies() {
        Map<String, FeedStrategyRule> map = new LinkedHashMap<>();
        FeedStrategyRule discover = new FeedStrategyRule();
        discover.setRecallChannels(new ArrayList<>(List.of("discover_recall")));
        map.put("discover", discover);

        FeedStrategyRule featured = new FeedStrategyRule();
        featured.setRecallChannels(new ArrayList<>(List.of("featured_recall")));
        map.put("featured", featured);
        return map;
    }

    public String normalizedWebBaseUrl() {
        if (webBaseUrl == null) {
            return "";
        }
        String trimmed = webBaseUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    /**
     * 返回有效的评论/互动提醒单次请求体与查询串最大字节上限（默认 64 KiB）。
     */
    public int effectiveCommentMaxBodyBytes() {
        if (downstream != null && downstream.getCommunityPost() != null
                && downstream.getCommunityPost().getRequestBodyMaxBytes() > 0) {
            return downstream.getCommunityPost().getRequestBodyMaxBytes();
        }
        return 65536;
    }

    /**
     * 鉴权开关与远端验签策略。
     */
    @Data
    public static class Auth {

        /**
         * 是否允许未登录游客免登浏览公开 Feed 与帖子详情（默认开启）
         */
        private boolean allowGuestFeed = true;

        /**
         * 是否强制远端校验（false 时远端不可达可降级为本地 HS256 验签）
         */
        private boolean verifyRemote = false;
    }

    /**
     * 进程内 L1 Caffeine 本地缓存参数。
     */
    @Data
    public static class LocalCache {

        private long maximumSize = 10_000L;
        private Duration expireAfterWrite = Duration.ofSeconds(60);
    }

    /**
     * 下游协议元信息（与 Nacos YAML 保持字段兼容，实际路由与超时由 OpenFeign 配置治理）。
     */
    @Data
    public static class Downstream {

        private boolean useDiscovery = true;
        private PostServiceEndpoint communityPost = new PostServiceEndpoint();
        private ServiceEndpoint communityPool = new ServiceEndpoint();
    }

    /**
     * 单个下游服务元信息。
     */
    @Data
    public static class ServiceEndpoint {

        private String serviceName = "";
        private long timeoutMs = 3000L;
    }

    /**
     * community-post 下游专属协议约束（评论请求体积上限等）。
     */
    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class PostServiceEndpoint extends ServiceEndpoint {

        private String commentServiceName = "community-gateway";

        /**
         * 评论透传请求体与查询串最大字节数（默认 64 KiB）
         */
        private int requestBodyMaxBytes = 65536;
    }

    /**
     * 单场景 Feed 召回策略声明。
     */
    @Data
    public static class FeedStrategyRule {

        private List<String> recallChannels = new ArrayList<>();
    }

    /**
     * 跨域访问白名单模式配置（配合 allowCredentials=true 按请求 Origin 精确回显）。
     */
    @Data
    public static class Cors {

        private List<String> allowedOriginPatterns = new ArrayList<>(List.of("*"));

        public List<String> effectiveAllowedOriginPatterns() {
            if (allowedOriginPatterns == null || allowedOriginPatterns.isEmpty()) {
                return List.of("*");
            }
            List<String> valid = allowedOriginPatterns.stream()
                    .filter(p -> p != null && !p.isBlank())
                    .map(String::trim)
                    .toList();
            return valid.isEmpty() ? List.of("*") : valid;
        }
    }
}
