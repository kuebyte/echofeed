package com.echofeed.collector.manager;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import com.echofeed.collector.config.EventCollectorProperties;
import io.github.kuebyte.base.core.response.ApiResponse;
import io.github.kuebyte.base.security.context.UserContext;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.security.jwt.JwtValidationException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link CollectorAuthManager} 单元测试：验证本地 HS256 验签与基于 OpenFeign 的远端 {@link AccountFeignClient} 实时核验。
 */
class CollectorAuthManagerTest {

    private static final String JWT_SECRET = "dev-only-change-me-jwt-secret-32chars";
    private static final String JWT_ISSUER = "echofeed-account";

    private final JwtTokenProvider tokenProvider = new JwtTokenProvider(JWT_SECRET, JWT_ISSUER);
    private final JwtTokenVerifier localVerifier = new JwtTokenVerifier(JWT_SECRET, JWT_ISSUER);

    @Test
    void shouldPreferLocalJwtVerifierWhenVerifyRemoteDisabled() {
        AccountFeignClient feignClient = mock(AccountFeignClient.class);
        EventCollectorProperties props = new EventCollectorProperties();
        props.getAuth().setVerifyRemote(false);

        CollectorAuthManager authManager = new CollectorAuthManager(localVerifier, feignClient, props);
        String token = tokenProvider.signAccessToken(100001L, "demo_user", "user", Duration.ofHours(1));

        UserContext ctx = authManager.verify("Bearer " + token);
        assertThat(ctx.isAuthenticated()).isTrue();
        assertThat(ctx.getUserId()).isEqualTo(100001L);
        assertThat(ctx.getRole()).isEqualTo("user");
        assertThat(ctx.getUsername()).isEqualTo("demo_user");
        verifyNoInteractions(feignClient);
    }

    @Test
    void shouldUseAccountFeignClientWhenVerifyRemoteEnabledOrLocalMissing() {
        AccountFeignClient feignClient = mock(AccountFeignClient.class);
        VerifyTokenResultDTO dto = VerifyTokenResultDTO.builder()
                .userId(777888L)
                .username("creator_demo")
                .role("creator")
                .primarySpaceId(3001L)
                .build();
        when(feignClient.verifyToken("Bearer remote-jwt-token")).thenReturn(ApiResponse.ok(dto));

        // 1. 显式开启 verifyRemote=true 时强制走 OpenFeign 远端核验
        EventCollectorProperties remoteProps = new EventCollectorProperties();
        remoteProps.getAuth().setVerifyRemote(true);
        CollectorAuthManager remoteManager = new CollectorAuthManager(localVerifier, feignClient, remoteProps);

        UserContext ctx = remoteManager.verify("remote-jwt-token");
        assertThat(ctx.isAuthenticated()).isTrue();
        assertThat(ctx.getUserId()).isEqualTo(777888L);
        assertThat(ctx.getRole()).isEqualTo("creator");
        assertThat(ctx.getSpaceId()).isEqualTo(3001L);
        assertThat(ctx.getRawAuthorization()).isEqualTo("Bearer remote-jwt-token");
        verify(feignClient).verifyToken("Bearer remote-jwt-token");

        // 2. 未配置本地验签器时自动回退 OpenFeign 远端核验
        EventCollectorProperties fallbackProps = new EventCollectorProperties();
        fallbackProps.getAuth().setVerifyRemote(false);
        CollectorAuthManager fallbackManager = new CollectorAuthManager(null, feignClient, fallbackProps);
        UserContext fallbackCtx = fallbackManager.verify("Bearer remote-jwt-token");
        assertThat(fallbackCtx.getUserId()).isEqualTo(777888L);
    }

    @Test
    void shouldRejectInvalidRemoteEnvelopeAndNonBearerScheme() {
        AccountFeignClient feignClient = mock(AccountFeignClient.class);
        when(feignClient.verifyToken("Bearer expired-token"))
                .thenReturn(ApiResponse.error(401, "令牌已失效"));

        EventCollectorProperties props = new EventCollectorProperties();
        props.getAuth().setVerifyRemote(true);
        CollectorAuthManager manager = new CollectorAuthManager(null, feignClient, props);

        assertThatThrownBy(() -> manager.verify("Bearer expired-token"))
                .isInstanceOf(JwtValidationException.class);
        assertThatThrownBy(() -> manager.verify("Basic dXNlcjpwYXNz"))
                .isInstanceOf(JwtValidationException.class);
    }
}
