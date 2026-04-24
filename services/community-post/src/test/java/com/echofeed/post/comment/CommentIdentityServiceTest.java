package com.echofeed.post.comment;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.api.account.dto.UserSpacesResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.feign.exception.FeignDownstreamException;
import io.github.kuebyte.base.security.internal.InternalTokenValidator;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.enums.CommentOperationType;
import com.echofeed.post.comment.manager.CommentIdentityManager;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.manager.AccountManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 多空间跨圈子实时验签（VerifyUser）、服务间凭证（含 gateway 别名）、管理端鉴权及资料并发补全单元测试。
 */
class CommentIdentityServiceTest {

    private static final String JWT_SECRET = "test-jwt-secret-key-for-comment-identity-32chars";
    private static final String SERVICE_TOKEN = "dev-only-change-me-internal-token";

    private JwtTokenProvider jwtProvider;
    private AccountFeignClient accountFeignClient;
    private CommentIdentityManager identityManager;

    @BeforeEach
    void setUp() {
        CommunityPostProperties props = new CommunityPostProperties();
        props.getComments().getAuth().setServiceCredentials(Map.of("community-gateway", SERVICE_TOKEN));
        jwtProvider = new JwtTokenProvider(JWT_SECRET, "echofeed-account");
        JwtTokenVerifier jwtVerifier = new JwtTokenVerifier(JWT_SECRET, "echofeed-account");
        accountFeignClient = mock(AccountFeignClient.class);
        InternalTokenValidator tokenValidator = new InternalTokenValidator(
                "", Map.of("community-gateway", SERVICE_TOKEN));
        AccountManager accountManager = new AccountManager(
                accountFeignClient, jwtVerifier, tokenValidator, props);
        identityManager = new CommentIdentityManager(accountManager);
    }

    @Test
    void shouldAllowCrossSpaceUserAndPreservePrimarySpaceId() {
        String token = "Bearer " + jwtProvider.signAccessToken(1001L, "alice", "user", Duration.ofMinutes(10));
        VerifyTokenResultDTO res = VerifyTokenResultDTO.builder()
                .userId(1001L)
                .username("alice")
                .nickname("爱丽丝")
                .role("user")
                .primarySpaceId(100L)
                .build();
        when(accountFeignClient.verifyToken(token)).thenReturn(ApiResponse.ok(res));

        // X-Space-Id=200 与 primary_space_id=100 不同：绝不拒返 403，且严格保留 primary_space_id=100
        CommentIdentityManager.VerifiedIdentity verified = identityManager.verifyUser(token, 0, 200L);
        assertEquals(1001L, verified.userId());
        assertEquals(100L, verified.spaceId());
        assertEquals(1, verified.roleLevel());
        assertEquals("爱丽丝", verified.userName());
    }

    @Test
    void shouldFallbackToHeaderSpaceIdOnlyWhenPrimarySpaceIdMissing() {
        String token = "Bearer " + jwtProvider.signAccessToken(1002L, "bob", "creator", Duration.ofMinutes(10));
        VerifyTokenResultDTO res = VerifyTokenResultDTO.builder()
                .userId(1002L)
                .username("bob")
                .role("creator")
                .primarySpaceId(0L)
                .build();
        when(accountFeignClient.verifyToken(token)).thenReturn(ApiResponse.ok(res));

        CommentIdentityManager.VerifiedIdentity verified = identityManager.verifyUser(token, 0, 300L);
        assertEquals(1002L, verified.userId());
        assertEquals(300L, verified.spaceId());
        assertEquals(2, verified.roleLevel());
    }

    @Test
    void shouldFallbackToLocalJwtWhenAccountTemporarilyUnavailable() {
        String token = "Bearer " + jwtProvider.signAccessToken(1003L, "charlie", "user", Duration.ofMinutes(10));
        when(accountFeignClient.verifyToken(token)).thenThrow(
                new FeignDownstreamException("AccountFeignClient#verifyToken", 503, 503, 503, "unavailable", "downstream_unavailable"));

        CommentIdentityManager.VerifiedIdentity verified = identityManager.verifyUser(token, 0, 400L);
        assertEquals(1003L, verified.userId());
        assertEquals(400L, verified.spaceId());
    }

    @Test
    void shouldNormalizeGatewayAliasAndSupportAdminDirectOrSignedCallsAndResolveProfile() {
        // 1. 历史别名 "gateway" -> "community-gateway" 正常通过
        identityManager.authenticateService("gateway", SERVICE_TOKEN);
        identityManager.authenticateService("community-gateway", SERVICE_TOKEN);
        assertEquals(CommentConstants.REASON_UNAUTHENTICATED,
                assertThrows(BusinessException.class, () ->
                        identityManager.authenticateService("gateway", "wrong-token")).getReason());

        // 2. 管理端不携带服务凭证头时允许直接管理员 JWT 调用
        String adminBearer = "Bearer " + jwtProvider.signAccessToken(9001L, "ops", "admin", Duration.ofMinutes(10));
        CommentActor adminActor = identityManager.authenticateAdmin(
                "", "", false, adminBearer, 0L, CommentOperationType.ADMIN_MANAGE_LIST);
        assertEquals(9001L, adminActor.getId());
        assertTrue(adminActor.isCanView());

        CommentActor pinActor = identityManager.authenticateAdmin(
                "", "", false, adminBearer, 0L, CommentOperationType.ADMIN_PIN);
        assertTrue(pinActor.isCanPin());

        CommentActor settingActor = identityManager.authenticateAdmin(
                "", "", false, adminBearer, 0L, CommentOperationType.ADMIN_SCENE_SETTING_UPDATE);
        assertTrue(settingActor.isCanManageSetting());

        assertEquals(CommentConstants.REASON_PERMISSION_DENIED,
                assertThrows(BusinessException.class, () ->
                        identityManager.authenticateAdmin("", "", false, adminBearer, 0L, CommentOperationType.CREATE))
                        .getReason());

        // 3. 管理端若携带非法服务凭证头，必须同步严格拦截
        assertEquals(CommentConstants.REASON_UNAUTHENTICATED,
                assertThrows(BusinessException.class, () ->
                        identityManager.authenticateAdmin(
                                "community-gateway", "tampered-token", true, adminBearer, 0L, CommentOperationType.ADMIN_MANAGE_LIST))
                        .getReason());

        // 4. 普通用户 JWT 调用管理端返回 permission_denied (403)
        String userBearer = "Bearer " + jwtProvider.signAccessToken(9002L, "norm", "user", Duration.ofMinutes(10));
        assertEquals(CommentConstants.REASON_PERMISSION_DENIED,
                assertThrows(BusinessException.class, () ->
                        identityManager.authenticateAdmin(
                                "", "", false, userBearer, 0L, CommentOperationType.ADMIN_MANAGE_LIST))
                        .getReason());

        // 5. 并发拉取用户资料与空间归属
        when(accountFeignClient.getUserById(1001L)).thenReturn(ApiResponse.ok(
                UserInfoDTO.builder().userId(1001L).username("alice").nickname("爱丽丝").avatarUrl("https://cdn/a.png").build()));
        when(accountFeignClient.getUserSpaces(1001L)).thenReturn(ApiResponse.ok(
                UserSpacesResponse.builder().spaces(List.of(
                        UserSpaceMembershipDTO.builder().spaceId(100L).name("核心研发圈").build()
                )).build()));

        CommentActor rawActor = new CommentActor(1001L, 100L, 1, "alice", "", "", false, false, false);
        CommentActor resolved = identityManager.resolveProfile(rawActor);
        assertEquals("爱丽丝", resolved.getName());
        assertEquals("核心研发圈", resolved.getSpaceName());
        assertEquals("https://cdn/a.png", resolved.getAvatarUrl());
    }
}
