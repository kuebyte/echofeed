package com.echofeed.post.comment.manager;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.config.DynamicPostConfig;
import com.echofeed.post.config.DynamicPostConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 精选频道匿名身份与场景策略管理器：
 * <ul>
 *     <li>通过无锁 {@link AtomicReference} 持有精选场景最近一次有效配置快照（彻底消除原 {@code synchronized} 锁争用）；</li>
 *     <li>严格按汉字词库四元组（氛围词 + 动作词 + "的" + 天象词 + 中性角色词）与违禁组合黑名单随机生成精选匿名昵称与头像键。</li>
 * </ul>
 */
@Slf4j
@Component
public class FeaturedAnonymousIdentityManager {

    private static final long MAX_COMBINATIONS = 1_000_000L;
    private static final int MAX_GENERATION_ATTEMPTS = 64;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CommunityPostProperties properties;
    private final DynamicPostConfigService dynamicConfigService;
    private final AtomicReference<SceneRuntime> lastValidFeaturedRef = new AtomicReference<>();

    @Autowired
    public FeaturedAnonymousIdentityManager(
            CommunityPostProperties properties,
            DynamicPostConfigService dynamicConfigService
    ) {
        this.properties = properties != null ? properties : new CommunityPostProperties();
        this.dynamicConfigService = dynamicConfigService;
    }

    /**
     * 解析指定场景当前生效的策略快照；精选场景支持在动态配置临时损坏时无锁回落到上一合法快照。
     */
    public SceneRuntime resolveSceneRuntime(String scene) {
        String normalizedScene = (scene == null || scene.isBlank()) ? CommentConstants.SCENE_DISCOVER : scene.trim();
        DynamicPostConfig.SceneCommentConfig cfg = dynamicConfigService != null
                ? dynamicConfigService.getSceneCommentConfig(normalizedScene)
                : DynamicPostConfig.SceneCommentConfig.defaultScene();
        SceneRuntime candidate = buildRuntime(normalizedScene, cfg);
        if (!CommentConstants.SCENE_FEATURED.equals(normalizedScene)) {
            return candidate;
        }
        if (isStructurallyValidFeatured(candidate)) {
            lastValidFeaturedRef.set(candidate);
            return candidate;
        }
        SceneRuntime fallback = lastValidFeaturedRef.get();
        if (fallback != null) {
            log.warn("精选评论场景动态配置存在非法项，已无锁回落至上一有效快照");
            return fallback;
        }
        return candidate;
    }

    /**
     * 校验精选场景当前是否允许发布评论（包含匿名词库完整性检查）。
     */
    public void validateFeaturedSubmit(SceneRuntime runtime, boolean anonymous) {
        if (runtime == null || !runtime.enabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        if (!runtime.submitEnabled()) {
            throw CommentErrorCode.COMMENTS_DISABLED.toException();
        }
        if (anonymous && !isAnonymousPoolUsable(runtime.anonymousPool())) {
            throw CommentErrorCode.CONFIGURATION_UNAVAILABLE.toException();
        }
    }

    /**
     * 在当前精选场景词库内生成合法匿名身份（昵称 + 头像对象键）。
     */
    public AnonymousIdentity generateIdentity(SceneRuntime runtime) {
        if (runtime == null || !isAnonymousPoolUsable(runtime.anonymousPool())) {
            throw CommentErrorCode.CONFIGURATION_UNAVAILABLE.toException();
        }
        AnonymousPool pool = runtime.anonymousPool();
        String nickname = pickNickname(pool);
        String avatarKey = pickAvatarKey(pool);
        return new AnonymousIdentity(nickname, avatarKey);
    }

    private SceneRuntime buildRuntime(String scene, DynamicPostConfig.SceneCommentConfig cfg) {
        boolean enabled = cfg == null || cfg.getEnabled() == null || cfg.getEnabled();
        boolean submitEnabled = cfg == null || cfg.getSubmitEnabled() == null || cfg.getSubmitEnabled();
        String policyVersion = (cfg != null && cfg.getPolicyVersion() != null && !cfg.getPolicyVersion().isBlank())
                ? cfg.getPolicyVersion().trim()
                : defaultPolicyVersion();

        DynamicPostConfig.AnonymousIdentityPool rawPool = (cfg != null && cfg.getAnonymousIdentity() != null)
                ? cfg.getAnonymousIdentity()
                : DynamicPostConfig.AnonymousIdentityPool.defaults();

        List<String> atmosphere = cleanNonBlank(rawPool.getAtmosphereWords());
        List<String> action = cleanNonBlank(rawPool.getActionWords());
        List<String> celestial = cleanNonBlank(rawPool.getCelestialWords());
        List<String> roles = cleanNonBlank(rawPool.getNeutralRoles());
        Set<String> prohibited = new HashSet<>(cleanNonBlank(rawPool.getProhibitedCombinations()));
        List<String> avatars = cleanNonBlank(rawPool.getAvatarPool());

        AnonymousPool pool = new AnonymousPool(atmosphere, action, celestial, roles, Set.copyOf(prohibited), avatars);
        return new SceneRuntime(scene, enabled, submitEnabled, policyVersion, pool);
    }

    private String defaultPolicyVersion() {
        if (properties.getComments() != null
                && properties.getComments().getAudit() != null
                && properties.getComments().getAudit().getPolicyVersion() != null
                && !properties.getComments().getAudit().getPolicyVersion().isBlank()) {
            return properties.getComments().getAudit().getPolicyVersion().trim();
        }
        return "v1";
    }

    private static boolean isStructurallyValidFeatured(SceneRuntime runtime) {
        if (runtime == null || runtime.policyVersion() == null || runtime.policyVersion().isBlank()) {
            return false;
        }
        return isAnonymousPoolUsable(runtime.anonymousPool());
    }

    private static boolean isAnonymousPoolUsable(AnonymousPool pool) {
        if (pool == null) {
            return false;
        }
        if (pool.atmosphereWords().isEmpty()
                || pool.actionWords().isEmpty()
                || pool.celestialWords().isEmpty()
                || pool.neutralRoles().isEmpty()) {
            return false;
        }
        if (!allHanWords(pool.atmosphereWords())
                || !allHanWords(pool.actionWords())
                || !allHanWords(pool.celestialWords())
                || !allHanWords(pool.neutralRoles())) {
            return false;
        }
        long total = multiplyCapped(
                pool.atmosphereWords().size(),
                pool.actionWords().size(),
                pool.celestialWords().size(),
                pool.neutralRoles().size()
        );
        if (total <= 0L || total > MAX_COMBINATIONS) {
            return false;
        }
        return hasAtLeastOneAllowedCombination(pool);
    }

    private static boolean hasAtLeastOneAllowedCombination(AnonymousPool pool) {
        if (pool.prohibitedCombinations().isEmpty()) {
            return true;
        }
        for (String a : pool.atmosphereWords()) {
            for (String b : pool.actionWords()) {
                for (String c : pool.celestialWords()) {
                    for (String d : pool.neutralRoles()) {
                        String candidate = a + b + "的" + c + d;
                        if (!pool.prohibitedCombinations().contains(candidate)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static String pickNickname(AnonymousPool pool) {
        for (int i = 0; i < MAX_GENERATION_ATTEMPTS; i++) {
            String a = pool.atmosphereWords().get(RANDOM.nextInt(pool.atmosphereWords().size()));
            String b = pool.actionWords().get(RANDOM.nextInt(pool.actionWords().size()));
            String c = pool.celestialWords().get(RANDOM.nextInt(pool.celestialWords().size()));
            String d = pool.neutralRoles().get(RANDOM.nextInt(pool.neutralRoles().size()));
            String candidate = a + b + "的" + c + d;
            if (!pool.prohibitedCombinations().contains(candidate)) {
                return candidate;
            }
        }
        // 随机采样多次命中违禁词时回退确定性扫描，确保只要存在合法组合就必能生成
        for (String a : pool.atmosphereWords()) {
            for (String b : pool.actionWords()) {
                for (String c : pool.celestialWords()) {
                    for (String d : pool.neutralRoles()) {
                        String candidate = a + b + "的" + c + d;
                        if (!pool.prohibitedCombinations().contains(candidate)) {
                            return candidate;
                        }
                    }
                }
            }
        }
        throw CommentErrorCode.CONFIGURATION_UNAVAILABLE.toException();
    }

    private static String pickAvatarKey(AnonymousPool pool) {
        if (pool.avatarPool().isEmpty()) {
            return "";
        }
        return pool.avatarPool().get(RANDOM.nextInt(pool.avatarPool().size()));
    }

    private static boolean allHanWords(List<String> words) {
        for (String w : words) {
            if (w == null || w.isEmpty()) {
                return false;
            }
            for (int i = 0; i < w.length(); ) {
                int cp = w.codePointAt(i);
                i += Character.charCount(cp);
                if (Character.UnicodeScript.of(cp) != Character.UnicodeScript.HAN) {
                    return false;
                }
            }
        }
        return true;
    }

    private static long multiplyCapped(long a, long b, long c, long d) {
        long res = a;
        if (res > MAX_COMBINATIONS / b) {
            return MAX_COMBINATIONS + 1L;
        }
        res *= b;
        if (res > MAX_COMBINATIONS / c) {
            return MAX_COMBINATIONS + 1L;
        }
        res *= c;
        if (res > MAX_COMBINATIONS / d) {
            return MAX_COMBINATIONS + 1L;
        }
        return res * d;
    }

    private static List<String> cleanNonBlank(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>(raw.size());
        for (String s : raw) {
            if (s != null) {
                String trimmed = s.trim();
                if (!trimmed.isEmpty()) {
                    out.add(trimmed);
                }
            }
        }
        return List.copyOf(out);
    }

    /**
     * 场景运行策略快照（不可变）。
     */
    public record SceneRuntime(
            String scene,
            boolean enabled,
            boolean submitEnabled,
            String policyVersion,
            AnonymousPool anonymousPool
    ) {
    }

    /**
     * 精选匿名身份词库快照（不可变）。
     */
    public record AnonymousPool(
            List<String> atmosphereWords,
            List<String> actionWords,
            List<String> celestialWords,
            List<String> neutralRoles,
            Set<String> prohibitedCombinations,
            List<String> avatarPool
    ) {
    }

    /**
     * 精选匿名身份生成结果。
     */
    public record AnonymousIdentity(String nickname, String avatarKey) {
    }
}
