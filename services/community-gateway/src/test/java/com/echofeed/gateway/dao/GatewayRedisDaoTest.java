package com.echofeed.gateway.dao;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.enums.GatewayErrorCode;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.redisson.api.RBucket;
import org.redisson.api.RMap;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * 网关 Redis DAO 单元测试：校验纯 Redisson {@link StringCodec#INSTANCE} Key 契约、{@code Set<Long>} 去重语义与异常封装。
 */
class GatewayRedisDaoTest {

    @Test
    @SuppressWarnings("unchecked")
    void readsSessionExposedClickAndBrowseDurationUsingStringCodec() {
        RedissonClient redisson = Mockito.mock(RedissonClient.class);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-04-15T02:00:00Z"), CommunityConstants.DEFAULT_ZONE);
        GatewayRedisDao dao = new GatewayRedisDao(redisson, fixedClock);

        RMap<String, String> sessionMap = Mockito.mock(RMap.class);
        when(redisson.<String, String>getMap("community:feed:session:s-1", StringCodec.INSTANCE)).thenReturn(sessionMap);
        when(sessionMap.readAllKeySet()).thenReturn(Set.of("_session_start", "9007199254740993", "bad"));

        Set<Long> exposed = dao.readSessionExposed("s-1");
        assertThat(exposed).containsExactly(9007199254740993L);

        RMap<String, String> clickMap = Mockito.mock(RMap.class);
        when(redisson.<String, String>getMap("community:user:42:community_clicked", StringCodec.INSTANCE)).thenReturn(clickMap);
        when(clickMap.get("community_menu")).thenReturn("1700000123");
        assertThat(dao.getCommunityClicked(42L, "community_menu")).isEqualTo(1700000123L);

        RBucket<String> durationBucket = Mockito.mock(RBucket.class);
        when(redisson.<String>getBucket("community:browse_duration:featured:42:20260415", StringCodec.INSTANCE))
                .thenReturn(durationBucket);
        when(durationBucket.get()).thenReturn("650");
        assertThat(dao.getUserBrowseDurationForScene("featured", 42L)).isEqualTo(650);

        RBucket<String> tsBucket = Mockito.mock(RBucket.class);
        when(redisson.<String>getBucket("community:browse_duration_ts:featured:42:20260415", StringCodec.INSTANCE))
                .thenReturn(tsBucket);
        when(tsBucket.get()).thenReturn("1700000999");
        assertThat(dao.getUserBrowseDurationUpdatedAtForScene("featured", 42L)).isEqualTo(1700000999L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void wrapsRedisFailureIntoBusinessException() {
        RedissonClient redisson = Mockito.mock(RedissonClient.class);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-04-15T02:00:00Z"), CommunityConstants.DEFAULT_ZONE);
        GatewayRedisDao dao = new GatewayRedisDao(redisson, fixedClock);

        RMap<String, String> sessionMap = Mockito.mock(RMap.class);
        when(redisson.<String, String>getMap("community:feed:session:s-err", StringCodec.INSTANCE)).thenReturn(sessionMap);
        when(sessionMap.readAllKeySet()).thenThrow(new RuntimeException("connection reset"));

        assertThatThrownBy(() -> dao.readSessionExposed("s-err"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException be = (BusinessException) ex;
                    assertThat(be.getErrorCode()).isEqualTo(GatewayErrorCode.REDIS_UNAVAILABLE);
                    assertThat(be.getReason()).isEqualTo("redis_unavailable");
                });
    }
}
