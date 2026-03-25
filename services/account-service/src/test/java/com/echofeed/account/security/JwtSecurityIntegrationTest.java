package com.echofeed.account.security;

import io.github.kuebyte.base.security.jwt.JwtClaims;
import io.github.kuebyte.base.security.jwt.JwtTokenProvider;
import io.github.kuebyte.base.security.jwt.JwtTokenVerifier;
import io.github.kuebyte.base.security.jwt.JwtValidationException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证 account-service 接入 {@code base-security-starter} 后的 HS256 JWT 签发、验签、类型隔离与字符串 uid 载荷契约。
 */
class JwtSecurityIntegrationTest {

    private static final String SECRET = "unit-test-jwt-secret-32-chars-ok";
    private static final String ISSUER = "echofeed-account";
    private static final long BIG_UID = 9007199254740993L;

    @Test
    void shouldIssueAndVerifyAccessAndRefreshTokensWithStringUid() {
        JwtTokenProvider provider = new JwtTokenProvider(SECRET, ISSUER, Duration.ofHours(2), Duration.ofHours(24));
        JwtTokenVerifier verifier = new JwtTokenVerifier(SECRET, ISSUER, 5L);

        String accessToken = provider.signAccessToken(BIG_UID, "alice_dev", "creator");
        String refreshToken = provider.signRefreshToken(BIG_UID, "alice_dev", "creator");
        assertThat(accessToken).isNotBlank();
        assertThat(refreshToken).isNotBlank();

        // 验证 JWT 载荷中 uid 以 JSON 字符串形式写入，避免前端大整数精度截断
        String payloadPart = accessToken.split("\\.")[1];
        String payloadJson = new String(Base64.getUrlDecoder().decode(payloadPart), StandardCharsets.UTF_8);
        assertThat(payloadJson).contains("\"uid\":\"9007199254740993\"");
        assertThat(payloadJson).contains("\"token_type\":\"access\"");

        JwtClaims accessClaims = verifier.verifyAccessToken("Bearer " + accessToken);
        assertThat(accessClaims.userId()).isEqualTo(BIG_UID);
        assertThat(accessClaims.username()).isEqualTo("alice_dev");
        assertThat(accessClaims.role()).isEqualTo("creator");
        assertThat(accessClaims.tokenType()).isEqualTo(JwtClaims.TOKEN_TYPE_ACCESS);
        assertThat(accessClaims.jti()).isNotBlank();

        JwtClaims refreshClaims = verifier.verifyRefreshToken(refreshToken);
        assertThat(refreshClaims.userId()).isEqualTo(BIG_UID);
        assertThat(refreshClaims.tokenType()).isEqualTo(JwtClaims.TOKEN_TYPE_REFRESH);

        // 禁止跨类型混用
        assertThatThrownBy(() -> verifier.verifyAccessToken(refreshToken))
                .isInstanceOf(JwtValidationException.class)
                .satisfies(ex -> assertThat(((JwtValidationException) ex).isWrongTokenType()).isTrue());

        assertThatThrownBy(() -> verifier.verifyRefreshToken(accessToken))
                .isInstanceOf(JwtValidationException.class)
                .satisfies(ex -> assertThat(((JwtValidationException) ex).isWrongTokenType()).isTrue());
    }

    @Test
    void shouldRejectExpiredWrongIssuerAndShortSecret() {
        JwtTokenProvider provider = new JwtTokenProvider(SECRET, ISSUER, Duration.ofHours(1), Duration.ofHours(24));
        JwtTokenVerifier verifier = new JwtTokenVerifier(SECRET, ISSUER, 5L);
        Instant now = Instant.now();
        String expiredToken = provider.signToken(new JwtClaims(
                10001L, "alice", "user", JwtClaims.TOKEN_TYPE_ACCESS,
                "jti-expired", ISSUER, "10001", now.minusSeconds(120), now.minusSeconds(120), now.minusSeconds(10)
        ));

        assertThatThrownBy(() -> verifier.verifyAccessToken(expiredToken))
                .isInstanceOf(JwtValidationException.class)
                .satisfies(ex -> assertThat(((JwtValidationException) ex).isExpired()).isTrue());

        JwtTokenProvider otherIssuerProvider = new JwtTokenProvider(SECRET, "other-issuer");
        String foreignToken = otherIssuerProvider.signAccessToken(10001L, "alice", "user");
        assertThatThrownBy(() -> verifier.verifyAccessToken(foreignToken))
                .isInstanceOf(JwtValidationException.class);

        // HS256 密钥长度少于 32 字节必须被拒绝
        assertThatThrownBy(() -> new JwtTokenProvider("too-short-secret", ISSUER))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
