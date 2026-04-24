package com.echofeed.post.manager;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.BatchSpacesRequest;
import com.echofeed.api.account.dto.BatchSpacesResponse;
import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.enums.PostErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link AccountManager} 跨空间实时验签、5xx 本地 JWT 降级、空间名 Caffeine 短缓存与空间目录分页防死循环测试。
 */
@ExtendWith(MockitoExtension.class)
class AccountManagerTest {

    private static final String JWT_SECRET = "account-service-manager-test-secret-32chars!!";
    private static final String JWT_ISSUER = "echofeed-account";

    @Mock
    private AccountFeignClient feignClient;

    private JwtTokenProvider tokenProvider;
    private AccountManager manager;

    @BeforeEach
    void setUp() {
        tokenProvider = new JwtTokenProvider(JWT_SECRET, JWT_ISSUER);
        JwtTokenVerifier tokenVerifier = new JwtTokenVerifier(JWT_SECRET, JWT_ISSUER);
        InternalTokenValidator validator = new InternalTokenValidator(
                "shared-secret", Map.of("community-gateway", "gw-secret"));
        manager = new AccountManager(feignClient, tokenVerifier, validator, new CommunityPostProperties());
    }

    @Test
    void requireVerifiedUserPrioritizesPrimarySpaceNeverReturns403AndFallsBackOn5xx() {
        String bearer = "Bearer " + tokenProvider.signAccessToken(1001L, "alice", "creator", Duration.ofMinutes(10));

        // 1. primary_space_id=100 优先，即使请求头 X-Space-Id=200 不同也绝不返 403
        VerifyTokenResultDTO dto = VerifyTokenResultDTO.builder()
                .userId(1001L)
                .username("alice")
                .nickname("爱丽丝")
                .role("creator")
                .primarySpaceId(100L)
                .build();
        when(feignClient.verifyToken(bearer)).thenReturn(ApiResponse.ok(dto));
        AccountManager.VerifiedUser crossSpace = manager.requireVerifiedUser(bearer, 200L);
        assertEquals(1001L, crossSpace.userId());
        assertEquals(100L, crossSpace.spaceId());

        // 2. primary_space_id <= 0 时回退请求头 X-Space-Id
        VerifyTokenResultDTO noPrimary = VerifyTokenResultDTO.builder()
                .userId(1001L)
                .username("alice")
                .role("user")
                .primarySpaceId(0L)
                .build();
        when(feignClient.verifyToken(bearer)).thenReturn(ApiResponse.ok(noPrimary));
        AccountManager.VerifiedUser fallbackHeader = manager.requireVerifiedUser(bearer, 300L);
        assertEquals(300L, fallbackHeader.spaceId());

        // 3. account-service 返回 401 -> 严格抛 401 UN_LOGIN，不得降级放行
        doThrow(new FeignDownstreamException("AccountFeignClient#verifyToken", 401, 401, 101, "token revoked", "unauthorized"))
                .when(feignClient).verifyToken(bearer);
        BusinessException unauth = assertThrows(BusinessException.class,
                () -> manager.requireVerifiedUser(bearer, 300L));
        assertEquals(PostErrorCode.UN_LOGIN.getCode(), unauth.getCode());

        // 4. account-service 返回 503 -> 自动降级本地 JWT 验签并回退请求头空间 ID
        doThrow(new FeignDownstreamException("AccountFeignClient#verifyToken", 503, 503, 503, "downstream unavailable", "downstream_unavailable"))
                .when(feignClient).verifyToken(bearer);
        AccountManager.VerifiedUser degraded = manager.requireVerifiedUser(bearer, 400L);
        assertEquals(1001L, degraded.userId());
        assertEquals(400L, degraded.spaceId());
        assertTrue(degraded.authenticated());
    }

    @Test
    void spaceNameCaffeineCacheAvoidsDuplicateRpcCalls() {
        SpaceInfoDTO s1 = SpaceInfoDTO.builder().spaceId(10L).name("架构空间").build();
        SpaceInfoDTO s2 = SpaceInfoDTO.builder().spaceId(20L).name("前端空间").build();
        when(feignClient.getSpaceById(10L)).thenReturn(ApiResponse.ok(s1));
        when(feignClient.batchGetSpaces(any(BatchSpacesRequest.class)))
                .thenReturn(ApiResponse.ok(BatchSpacesResponse.builder().spaces(List.of(s2)).build()));

        assertEquals("架构空间", manager.getSpaceName(10L));
        assertEquals("架构空间", manager.getSpaceName(10L));
        verify(feignClient, times(1)).getSpaceById(10L);

        // 批量查询时 10 命中缓存，仅对未命中的 20 发起一次批量 RPC
        Map<Long, String> names = manager.batchGetSpaceNames(List.of(10L, 20L));
        assertEquals(Map.of(10L, "架构空间", 20L, "前端空间"), names);
        verify(feignClient, times(1)).batchGetSpaces(any(BatchSpacesRequest.class));
    }

    @Test
    void listAllValidSpacesPaginatesAndFailsClosedOnInvalidOrInfinitePages() {
        SpaceInfoDTO p1Item = SpaceInfoDTO.builder().spaceId(1L).name(" 空间1 ").build();
        SpaceInfoDTO p2Item = SpaceInfoDTO.builder().spaceId(2L).name("空间2").build();
        when(feignClient.listSpaces(1, 100, null, null))
                .thenReturn(ApiResponse.ok(SpacePageResponse.builder().items(List.of(p1Item)).total(2L).build()));
        when(feignClient.listSpaces(2, 100, null, null))
                .thenReturn(ApiResponse.ok(SpacePageResponse.builder().items(List.of(p2Item)).total(2L).build()));

        List<SpaceInfoDTO> spaces = manager.listAllValidSpaces();
        assertEquals(2, spaces.size());
        assertEquals("空间1", spaces.get(0).getName());
        assertEquals("空间2", spaces.get(1).getName());

        // 非法 space_id -> fail-closed 抛异常
        SpaceInfoDTO invalidItem = SpaceInfoDTO.builder().spaceId(0L).name("坏数据").build();
        when(feignClient.listSpaces(1, 100, null, null))
                .thenReturn(ApiResponse.ok(SpacePageResponse.builder().items(List.of(invalidItem)).total(1L).build()));
        assertThrows(IllegalStateException.class, () -> manager.listAllValidSpaces());

        // 上游 total 异常虚高导致无新增数据 -> fail-closed 防止死循环
        when(feignClient.listSpaces(anyInt(), anyInt(), isNull(), isNull()))
                .thenReturn(ApiResponse.ok(SpacePageResponse.builder().items(List.of(p1Item)).total(999999L).build()));
        assertThrows(IllegalStateException.class, () -> manager.listAllValidSpaces());
    }
}
