package com.echofeed.account.config;

import com.echofeed.account.constant.AccountConstants;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * account-service 服务专属业务参数（绑定前缀：{@code echofeed.account}，对应 account-service.yaml）。
 * <p>
 * JWT 密钥、签发者、黑名单前缀及内部共享令牌已统一收口至 {@code base-security-starter} 的
 * {@code base.security.*} 配置段。
 */
@Data
@Validated
@ConfigurationProperties(prefix = "echofeed.account")
public class AccountProperties {

    /**
     * BCrypt 计算代价因子（合法范围 4-31，本地默认 10，生产默认 12）
     */
    @Min(4)
    @Max(31)
    private int bcryptCost = 10;

    /**
     * 用户资料 Redis 缓存过期时长（默认 5 分钟）
     */
    @NotNull
    private Duration profileCacheTtl = Duration.ofMinutes(5);

    /**
     * 用户资料 Redis 缓存键前缀
     */
    private String profileCacheKeyPrefix = AccountConstants.DEFAULT_PROFILE_KEY_PREFIX;

    /**
     * 新用户注册自动加入的默认公开空间 slug
     */
    private String defaultSpaceSlug = AccountConstants.DEFAULT_SPACE_SLUG;

    /**
     * 返回校验后的有效 BCrypt 代价因子（超出 [4, 31] 时回退为 10）。
     */
    public int resolveEffectiveBcryptCost() {
        if (bcryptCost < 4 || bcryptCost > 31) {
            return 10;
        }
        return bcryptCost;
    }

    /**
     * 返回校验后的有效资料缓存 TTL（非正数时回退为 5 分钟）。
     */
    public Duration resolveEffectiveProfileCacheTtl() {
        if (profileCacheTtl == null || profileCacheTtl.isZero() || profileCacheTtl.isNegative()) {
            return Duration.ofMinutes(5);
        }
        return profileCacheTtl;
    }
}
