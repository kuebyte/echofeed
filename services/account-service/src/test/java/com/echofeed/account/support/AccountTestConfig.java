package com.echofeed.account.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 集成测试共享替身 Bean 配置（提供内存缓存黑名单与超过 2^53-1 的发号器）。
 */
@TestConfiguration
public class AccountTestConfig {

    @Bean
    @Primary
    public InMemoryUserProfileCacheManager inMemoryUserProfileCacheManager() {
        return new InMemoryUserProfileCacheManager();
    }

    @Bean
    @Primary
    public SequenceIdGenerator sequenceIdGenerator() {
        return new SequenceIdGenerator(9007199254741000L);
    }
}
