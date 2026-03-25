package com.echofeed.account.manager;

import com.echofeed.api.account.dto.UserInfoDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.redis.RedisBatchHelper;
import io.github.kuebyte.base.security.autoconfigure.BaseSecurityAutoConfiguration;
import com.echofeed.account.config.AccountBeanConfig;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证 UserProfileCacheManager 严格使用 Redisson StringCodec、RBatch Pipeline 批写、Spring ObjectMapper 与 503 故障映射。
 */
class UserProfileCacheManagerTest {

    private static ObjectMapper testObjectMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @SuppressWarnings("unchecked")
    @Test
    void shouldUseStandardRedisKeysStringCodecAndPipelineBatchWrite() {
        RedissonClient redissonClient = mock(RedissonClient.class);
        RedisBatchHelper batchHelper = mock(RedisBatchHelper.class);
        RBucket<String> blacklistBucket = mock(RBucket.class);
        RBucket<String> profileBucket = mock(RBucket.class);

        when(redissonClient.<String>getBucket(eq("account:jwt:blacklist:jti-123"), eq(StringCodec.INSTANCE)))
                .thenReturn(blacklistBucket);
        when(redissonClient.<String>getBucket(eq("account:user:profile:9007199254740993"), eq(StringCodec.INSTANCE)))
                .thenReturn(profileBucket);

        UserProfileCacheManager manager = new UserProfileCacheManager(
                redissonClient,
                batchHelper,
                testObjectMapper(),
                "account:user:profile:",
                "account:jwt:blacklist:",
                Duration.ofMinutes(5)
        );

        // 1. 黑名单写入与存在性查询
        manager.blacklistToken("jti-123", Duration.ofMinutes(10));
        verify(blacklistBucket).set("1", Duration.ofMinutes(10));

        when(blacklistBucket.isExists()).thenReturn(true);
        assertThat(manager.isTokenBlacklisted("jti-123")).isTrue();

        // 2. 单条写入用户资料并校验 JSON 格式（64-bit ID 必须为 JSON 字符串，无 @class 头）
        UserInfoDTO profile1 = UserInfoDTO.builder()
                .userId(9007199254740993L)
                .username("alice")
                .nickname("Alice")
                .avatarUrl("")
                .bio("")
                .role("creator")
                .status((short) 1)
                .primarySpaceId(9007199254740997L)
                .createdAt(Instant.parse("2026-12-19T10:00:00Z"))
                .build();

        manager.setUserProfile(profile1);
        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(profileBucket).set(jsonCaptor.capture(), eq(Duration.ofMinutes(5)));
        String storedJson = jsonCaptor.getValue();
        assertThat(storedJson).contains("\"user_id\":\"9007199254740993\"");
        assertThat(storedJson).contains("\"primary_space_id\":\"9007199254740997\"");
        assertThat(storedJson).doesNotContain("@class");

        // 3. Pipeline 批量回填用户资料（单次 RBatch batchSetStrings）
        UserInfoDTO profile2 = UserInfoDTO.builder()
                .userId(10002L)
                .username("bob")
                .nickname("Bob")
                .avatarUrl("")
                .bio("")
                .role("user")
                .status((short) 1)
                .primarySpaceId(20002L)
                .build();
        manager.batchSetUserProfiles(List.of(profile1, profile2));
        ArgumentCaptor<Map<String, String>> batchCaptor = ArgumentCaptor.forClass(Map.class);
        verify(batchHelper).batchSetStrings(batchCaptor.capture(), eq(Duration.ofMinutes(5)));
        assertThat(batchCaptor.getValue()).containsOnlyKeys(
                "account:user:profile:9007199254740993",
                "account:user:profile:10002"
        );
        assertThat(batchCaptor.getValue().get("account:user:profile:9007199254740993"))
                .contains("\"user_id\":\"9007199254740993\"");

        // 4. 验证反序列化含 +08:00 RFC3339 时间戳的存量缓存 JSON
        String cachedProfileJson = """
                {"user_id":"9007199254740993","username":"alice","email":"alice@example.com","nickname":"Alice","avatar_url":"","bio":"hi","role":"creator","status":1,"primary_space_id":"9007199254740997","created_at":"2026-12-19T18:00:00+08:00","updated_at":"2026-12-19T18:00:00+08:00"}
                """;
        when(profileBucket.get()).thenReturn(cachedProfileJson);
        Optional<UserInfoDTO> loaded = manager.getUserProfile(9007199254740993L);
        assertThat(loaded).isPresent();
        assertThat(loaded.get().getUserId()).isEqualTo(9007199254740993L);
        assertThat(loaded.get().getPrimarySpaceId()).isEqualTo(9007199254740997L);
        assertThat(loaded.get().getCreatedAt()).isEqualTo(Instant.parse("2026-12-19T10:00:00Z"));

        // 5. 批量读取 MGET（跳过损坏 JSON）
        when(batchHelper.batchGetStrings(List.of("account:user:profile:9007199254740993", "account:user:profile:10002")))
                .thenReturn(Map.of(
                        "account:user:profile:9007199254740993", cachedProfileJson,
                        "account:user:profile:10002", "{corrupted"
                ));
        Map<Long, UserInfoDTO> multi = manager.multiGetUserProfiles(List.of(9007199254740993L, 10002L));
        assertThat(multi).containsOnlyKeys(9007199254740993L);

        // 6. 删除缓存
        manager.deleteUserProfile(9007199254740993L);
        verify(profileBucket).delete();
    }

    @SuppressWarnings("unchecked")
    @Test
    void shouldMapBlacklistRedisOutageTo503AndDegradeProfileCacheGracefully() {
        RedissonClient redissonClient = mock(RedissonClient.class);
        RedisBatchHelper batchHelper = mock(RedisBatchHelper.class);
        RBucket<String> blacklistBucket = mock(RBucket.class);
        RBucket<String> profileBucket = mock(RBucket.class);

        when(redissonClient.<String>getBucket(eq("account:jwt:blacklist:jti-down"), eq(StringCodec.INSTANCE)))
                .thenReturn(blacklistBucket);
        when(redissonClient.<String>getBucket(eq("account:user:profile:10001"), eq(StringCodec.INSTANCE)))
                .thenReturn(profileBucket);
        when(blacklistBucket.isExists()).thenThrow(new RuntimeException("redis down"));
        when(profileBucket.get()).thenThrow(new RuntimeException("redis down"));

        UserProfileCacheManager manager = new UserProfileCacheManager(
                redissonClient,
                batchHelper,
                testObjectMapper(),
                "account:user:profile:",
                "account:jwt:blacklist:",
                Duration.ofMinutes(5)
        );

        // JWT 黑名单查询遇 Redis 故障必须快速失败为 503（安全闭环）
        assertThatThrownBy(() -> manager.isTokenBlacklisted("jti-down"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(503));

        // 资料缓存遇 Redis 故障降级返回 empty，不影响回源 PG
        assertThat(manager.getUserProfileQuietly(10001L)).isEmpty();
    }

    @Test
    void shouldRegisterCacheManagerComponentWhenRedissonProvidedByAutoConfiguration() {
        new ApplicationContextRunner()
                .withUserConfiguration(AccountBeanConfig.class, UserProfileCacheManager.class)
                .withConfiguration(AutoConfigurations.of(
                        JacksonAutoConfiguration.class,
                        BaseSecurityAutoConfiguration.class,
                        MockRedissonAutoConfig.class
                ))
                .withPropertyValues(
                        "base.security.jwt.secret=unit-test-jwt-secret-32-chars-ok",
                        "base.security.jwt.blacklist-key-prefix=account:jwt:blacklist:"
                )
                .run(context -> {
                    assertThat(context).hasSingleBean(UserProfileCacheManager.class);
                    assertThat(context.getBean(UserProfileCacheManager.class).blacklistKey("abc"))
                            .isEqualTo("account:jwt:blacklist:abc");
                });
    }

    @Configuration(proxyBeanMethods = false)
    static class MockRedissonAutoConfig {
        @Bean
        RedissonClient redissonClient() {
            return mock(RedissonClient.class);
        }
    }
}
