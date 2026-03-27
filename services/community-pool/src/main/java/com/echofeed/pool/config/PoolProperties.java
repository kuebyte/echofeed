package com.echofeed.pool.config;

import com.echofeed.pool.constant.PoolConstants;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内容池服务静态配置属性，严格绑定 Nacos {@code SERVICE_GROUP/community-pool.yaml} 中的 {@code echofeed.pool.*}。
 */
@Data
@ConfigurationProperties(prefix = "echofeed.pool")
public class PoolProperties {

    /** 当前激活的运行模式（all / api / event-consumer / report-consumer） */
    private String activeProfile = "all";

    /** 是否在未配置共享内部令牌时也强制拦截 /internal/**（默认 false：仅当配置非空 internal-token 时自动强制校验） */
    private boolean requireInternalToken = false;

    /** 冷启动是否执行旧版倒排 ZSET 幂等迁移 */
    private boolean startupMigrationEnabled = true;

    /** Feed 会话分页去重 Hash 过期秒数（默认 30 分钟） */
    private long sessionTtlSeconds = 1800L;

    /** 默认场景名 */
    private String defaultScene = PoolConstants.SCENE_DISCOVER;

    /** 合法场景列表 */
    private List<String> validScenes = new ArrayList<>(List.of(
            PoolConstants.SCENE_DISCOVER,
            PoolConstants.SCENE_FEATURED
    ));

    /** 双 Kafka 消费者配置 */
    private KafkaSpec kafka = new KafkaSpec();

    /** 场景索引与统计策略映射 */
    private Map<String, SceneSpec> scenes = defaultScenes();

    private static Map<String, SceneSpec> defaultScenes() {
        Map<String, SceneSpec> map = new LinkedHashMap<>();
        SceneSpec discover = new SceneSpec();
        discover.setMode(PoolConstants.SCENE_MODE_FULL);
        discover.setInvertedKey("community:feed:inverted:discover");
        discover.setBrowseDurationEnabled(false);
        discover.setSyncLikeFromTrack(false);
        map.put(PoolConstants.SCENE_DISCOVER, discover);

        SceneSpec featured = new SceneSpec();
        featured.setMode(PoolConstants.SCENE_MODE_LITE);
        featured.setInvertedKey("community:feed:inverted:featured");
        featured.setBrowseDurationEnabled(true);
        featured.setSyncLikeFromTrack(false);
        map.put(PoolConstants.SCENE_FEATURED, featured);
        return map;
    }

    /** 双 Kafka 消费者组配置容器 */
    @Data
    public static class KafkaSpec {
        private ConsumerSpec postEventConsumer = defaultPostConsumer();
        private ConsumerSpec reportEventConsumer = defaultReportConsumer();

        private static ConsumerSpec defaultPostConsumer() {
            ConsumerSpec spec = new ConsumerSpec();
            spec.setGroupId(PoolConstants.DEFAULT_POST_EVENT_GROUP);
            spec.setTopics(new ArrayList<>(List.of(PoolConstants.DEFAULT_POST_EVENTS_TOPIC)));
            spec.setBatchSize(100);
            return spec;
        }

        private static ConsumerSpec defaultReportConsumer() {
            ConsumerSpec spec = new ConsumerSpec();
            spec.setGroupId(PoolConstants.DEFAULT_REPORT_EVENT_GROUP);
            spec.setTopics(new ArrayList<>(List.of(PoolConstants.DEFAULT_TRACK_EVENTS_TOPIC)));
            spec.setBatchSize(200);
            return spec;
        }
    }

    /** 单个 Kafka 消费者参数 */
    @Data
    public static class ConsumerSpec {
        private String groupId;
        private List<String> topics = new ArrayList<>();
        private String autoOffsetReset = "earliest";
        private int batchSize = 100;
        private int batchTimeMs = 200;
        private long retryIntervalMs = 1000L;
        private int sessionTimeoutMs = 30000;
        private int concurrency = 1;

        public String[] resolvedTopicsArray() {
            if (topics == null || topics.isEmpty()) {
                return new String[0];
            }
            return topics.stream()
                    .filter(t -> t != null && !t.isBlank())
                    .map(String::trim)
                    .toArray(String[]::new);
        }
    }

    /** 单场景索引与统计策略 */
    @Data
    public static class SceneSpec {
        private String mode = PoolConstants.SCENE_MODE_FULL;
        private String invertedKey;
        private boolean browseDurationEnabled;
        private boolean syncLikeFromTrack;
    }
}
