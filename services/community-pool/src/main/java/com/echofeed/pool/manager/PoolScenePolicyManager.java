package com.echofeed.pool.manager;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.pool.config.PoolDynamicConfig;
import com.echofeed.pool.config.PoolDynamicConfigService;
import com.echofeed.pool.config.PoolProperties;
import com.echofeed.pool.constant.PoolConstants;
import com.echofeed.pool.constant.PoolRedisKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 内容池场景策略与动态配置统一解析管理器。
 * <p>
 * 集中收敛场景白名单、倒排索引键名映射、正排查询模式、浏览时长开关/静默窗、埋点点赞同步开关、
 * 精排动态权重与会话去重 TTL 解析，消除 {@code FeedQueryService}/{@code FeedRankService}/{@code ReportEventProcessor} 三处重复逻辑。
 */
@Component
@RequiredArgsConstructor
public class PoolScenePolicyManager {

    private static final long DEFAULT_SESSION_TTL_SECONDS = 1800L;

    private final PoolDynamicConfigService dynamicConfigService;
    private final PoolProperties poolProperties;

    /**
     * 返回当前生效的合法场景列表（优先级：Nacos 动态配置 > 静态配置 > 默认 [discover, featured]）。
     */
    public List<String> validScenes() {
        PoolDynamicConfig dynamic = currentDynamicConfig();
        if (dynamic != null) {
            List<String> dynamicScenes = dynamic.resolveValidScenes();
            if (!dynamicScenes.isEmpty()) {
                return dynamicScenes;
            }
        }
        if (poolProperties != null && poolProperties.getValidScenes() != null && !poolProperties.getValidScenes().isEmpty()) {
            Set<String> dedup = new LinkedHashSet<>();
            for (String scene : poolProperties.getValidScenes()) {
                if (scene != null && !scene.trim().isEmpty()) {
                    dedup.add(scene.trim());
                }
            }
            if (!dedup.isEmpty()) {
                return new ArrayList<>(dedup);
            }
        }
        return List.of(PoolConstants.SCENE_DISCOVER, PoolConstants.SCENE_FEATURED);
    }

    /**
     * 判断场景名是否属于当前生效的合法场景集合。
     */
    public boolean isValidScene(String scene) {
        if (scene == null || scene.isBlank()) {
            return false;
        }
        return validScenes().contains(scene.trim());
    }

    /**
     * 返回默认业务场景名（缺省回落 {@code discover}）。
     */
    public String defaultScene() {
        if (poolProperties != null && poolProperties.getDefaultScene() != null && !poolProperties.getDefaultScene().isBlank()) {
            return poolProperties.getDefaultScene().trim();
        }
        return PoolConstants.SCENE_DISCOVER;
    }

    /**
     * 解析并校验业务场景：入参为空时回退默认场景，非法场景直接抛出 400 {@link BusinessException}。
     */
    public String resolveSceneOrThrow(String rawScene) {
        if (rawScene == null || rawScene.isBlank()) {
            return defaultScene();
        }
        String trimmed = rawScene.trim();
        if (!validScenes().contains(trimmed)) {
            throw BusinessException.badRequest("invalid scene: " + trimmed);
        }
        return trimmed;
    }

    /**
     * 校验并规范化倒排查询入参（同时兼容完整 {@code index_name} 如 {@code community:feed:inverted:discover}
     * 与裸场景名如 {@code discover}）。非法时返回 {@code null}。
     */
    public String resolveInvertedIndexName(String indexName, String scene) {
        List<String> scenes = validScenes();
        String candidate = (indexName != null && !indexName.trim().isEmpty())
                ? indexName.trim()
                : (scene != null ? scene.trim() : "");
        if (candidate.isEmpty()) {
            return null;
        }
        // 1. 优先匹配自定义配置的 inverted_key
        if (poolProperties != null && poolProperties.getScenes() != null) {
            for (Map.Entry<String, PoolProperties.SceneSpec> entry : poolProperties.getScenes().entrySet()) {
                if (!scenes.contains(entry.getKey()) || entry.getValue() == null) {
                    continue;
                }
                String configuredKey = entry.getValue().getInvertedKey();
                if (configuredKey != null && !configuredKey.isBlank() && candidate.equals(configuredKey.trim())) {
                    return configuredKey.trim();
                }
            }
        }
        // 2. 匹配标准前缀 community:feed:inverted:{scene}
        if (candidate.startsWith(PoolRedisKeys.INVERTED_INDEX_PREFIX)) {
            String sc = candidate.substring(PoolRedisKeys.INVERTED_INDEX_PREFIX.length());
            return scenes.contains(sc) ? invertedKeyForScene(sc) : null;
        }
        // 3. 匹配裸场景名
        if (scenes.contains(candidate)) {
            return invertedKeyForScene(candidate);
        }
        return null;
    }

    /**
     * 返回指定场景对应的 Redis 倒排索引键名。
     */
    public String invertedKeyForScene(String scene) {
        if (poolProperties != null && poolProperties.getScenes() != null) {
            PoolProperties.SceneSpec spec = poolProperties.getScenes().get(scene);
            if (spec != null && spec.getInvertedKey() != null && !spec.getInvertedKey().isBlank()) {
                return spec.getInvertedKey().trim();
            }
        }
        return PoolRedisKeys.invertedIndexNameForScene(scene);
    }

    /**
     * 将场景名解析为对应的正排查询模式（1=discover/full，2=featured/lite）；非法场景返回 0。
     */
    public int resolveCommunityTypeFromScene(String scene) {
        String sc = scene != null ? scene.trim() : "";
        if (sc.isEmpty() || !validScenes().contains(sc)) {
            return 0;
        }
        if (poolProperties != null && poolProperties.getScenes() != null) {
            PoolProperties.SceneSpec spec = poolProperties.getScenes().get(sc);
            if (spec != null && spec.getMode() != null) {
                String mode = spec.getMode().trim().toLowerCase(Locale.ROOT);
                if (PoolConstants.SCENE_MODE_FULL.equals(mode)) {
                    return PoolConstants.COMMUNITY_TYPE_DISCOVER;
                }
                if (PoolConstants.SCENE_MODE_LITE.equals(mode)) {
                    return PoolConstants.COMMUNITY_TYPE_FEATURED;
                }
            }
        }
        return PoolConstants.SCENE_FEATURED.equals(sc)
                ? PoolConstants.COMMUNITY_TYPE_FEATURED
                : PoolConstants.COMMUNITY_TYPE_DISCOVER;
    }

    /**
     * 判断指定场景是否开启当日浏览时长累计控制。
     */
    public boolean isBrowseDurationEnabled(String scene) {
        if (scene == null || scene.isBlank()) {
            return false;
        }
        String trimmed = scene.trim();
        PoolDynamicConfig dynamic = currentDynamicConfig();
        if (dynamic != null) {
            Boolean override = dynamic.isBrowseDurationSceneEnabledOverride(trimmed);
            if (override != null) {
                return override;
            }
        }
        if (poolProperties != null && poolProperties.getScenes() != null) {
            PoolProperties.SceneSpec spec = poolProperties.getScenes().get(trimmed);
            if (spec != null) {
                return spec.isBrowseDurationEnabled();
            }
        }
        return PoolConstants.SCENE_FEATURED.equals(trimmed);
    }

    /**
     * 判断指定场景是否允许从埋点事件同步修正正排点赞数。
     */
    public boolean isSyncLikeFromTrackEnabled(String scene) {
        if (scene == null || scene.isBlank()) {
            return false;
        }
        String trimmed = scene.trim();
        PoolDynamicConfig dynamic = currentDynamicConfig();
        if (dynamic != null) {
            Boolean override = dynamic.isSyncLikeFromTrackOverride(trimmed);
            if (override != null) {
                return override;
            }
        }
        if (poolProperties != null && poolProperties.getScenes() != null) {
            PoolProperties.SceneSpec spec = poolProperties.getScenes().get(trimmed);
            if (spec != null) {
                return spec.isSyncLikeFromTrack();
            }
        }
        return false;
    }

    /**
     * 判断指定场景在 CST 当日第 {@code minutesFromMidnight} 分钟是否命中浏览时长静默丢弃窗口。
     */
    public boolean isSceneBrowseInControlWindow(String scene, int minutesFromMidnight) {
        PoolDynamicConfig dynamic = currentDynamicConfig();
        return dynamic != null && dynamic.isSceneBrowseInControlWindow(scene, minutesFromMidnight);
    }

    /**
     * 解析当前生效的当日浏览时长上限阈值（秒）。
     */
    public long resolveDurationLockThreshold() {
        PoolDynamicConfig dynamic = currentDynamicConfig();
        if (dynamic != null) {
            return dynamic.resolveDurationLockThreshold();
        }
        return PoolConstants.DEFAULT_DURATION_LOCK_THRESHOLD;
    }

    /**
     * 解析当前生效的多因子精排权重配置。
     */
    public PoolDynamicConfig.RankingDynamicConfig resolveRankingWeights() {
        PoolDynamicConfig dynamic = currentDynamicConfig();
        if (dynamic != null) {
            return dynamic.resolveRanking();
        }
        return new PoolDynamicConfig.RankingDynamicConfig();
    }

    /**
     * 返回 Feed 会话分页去重 TTL。
     */
    public Duration resolveSessionTtl() {
        long ttlSec = (poolProperties != null && poolProperties.getSessionTtlSeconds() > 0)
                ? poolProperties.getSessionTtlSeconds()
                : DEFAULT_SESSION_TTL_SECONDS;
        return Duration.ofSeconds(ttlSec);
    }

    /**
     * 从倒排索引键名中提取场景标识，空值回退 {@code discover}。
     */
    public static String sceneFromIndex(String indexName) {
        String sc = PoolRedisKeys.sceneFromInvertedIndex(indexName);
        return sc.isEmpty() ? PoolConstants.SCENE_DISCOVER : sc;
    }

    private PoolDynamicConfig currentDynamicConfig() {
        return dynamicConfigService != null ? dynamicConfigService.current() : null;
    }
}
