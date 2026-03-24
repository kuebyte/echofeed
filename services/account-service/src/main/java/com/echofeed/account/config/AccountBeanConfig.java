package com.echofeed.account.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * account-service 业务基础设施 Bean 装配配置（JWT 签发/验签与内部令牌校验器由 {@code base-security-starter} 自动装配）。
 */
@Configuration
@EnableConfigurationProperties(AccountProperties.class)
public class AccountBeanConfig {

    /**
     * 构造采用标准 {@code $2a$} 格式的 BCrypt 密码编码器。
     */
    @Bean
    public BCryptPasswordEncoder passwordEncoder(AccountProperties accountProperties) {
        int cost = accountProperties.resolveEffectiveBcryptCost();
        return new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, cost);
    }
}
