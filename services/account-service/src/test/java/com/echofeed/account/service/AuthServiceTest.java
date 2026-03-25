package com.echofeed.account.service;

import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.account.dto.LoginRequest;
import com.echofeed.account.dto.RegisterRequest;
import com.echofeed.account.entity.SpaceEntity;
import com.echofeed.account.entity.UserEntity;
import com.echofeed.account.enums.SpaceStatus;
import com.echofeed.account.enums.SpaceVisibility;
import com.echofeed.account.enums.UserRole;
import com.echofeed.account.enums.UserStatus;
import com.echofeed.account.mapper.SpaceMapper;
import com.echofeed.account.mapper.UserMapper;
import com.echofeed.account.support.InMemoryUserProfileCacheManager;
import com.echofeed.account.support.SequenceIdGenerator;
import com.echofeed.account.support.AccountTestConfig;
import com.echofeed.account.vo.AuthVO;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * AuthService 核心业务全生命周期测试（注册、BCrypt 登录、Refresh 轮换防重放、登出黑名单、封禁 403、Redis 故障 503）。
 */
@SpringBootTest(properties = {
        "spring.cloud.nacos.config.enabled=false",
        "spring.cloud.nacos.discovery.enabled=false",
        "spring.config.import="
})
@ActiveProfiles("test")
@Import(AccountTestConfig.class)
class AuthServiceTest {

    private static final long DEFAULT_SPACE_ID = 20002L;
    private static final String SEED_ADMIN_HASH = "$2a$10$4wQSfhOg0p3nT8cFT0VDQev0gJyBKinJlJPTtZ8dO/ZGR.vYot6Wi";

    @Autowired
    private AuthService authService;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private SpaceMapper spaceMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InMemoryUserProfileCacheManager cacheManager;

    @Autowired
    private SequenceIdGenerator idGenerator;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM user_spaces");
        jdbcTemplate.execute("DELETE FROM users");
        jdbcTemplate.execute("DELETE FROM spaces");
        cacheManager.clear();
        idGenerator.reset(100000L);

        SpaceEntity defaultSpace = SpaceEntity.builder()
                .id(DEFAULT_SPACE_ID)
                .name("公共广场")
                .slug("public-square")
                .description("默认公共讨论空间")
                .avatarUrl("")
                .visibility(SpaceVisibility.PUBLIC.getCode())
                .status(SpaceStatus.ACTIVE.getCode())
                .build();
        spaceMapper.insert(defaultSpace);
    }

    @Test
    void shouldCompleteRegisterLoginRefreshLogoutAndBanLifecycle() {
        // 1. 注册：自动加入 public-square、邮箱小写归一化、BCrypt $2a$10$ 哈希、事务提交后回填资料缓存
        RegisterRequest reg = RegisterRequest.builder()
                .username("alice_dev")
                .email("Alice@Example.com")
                .password("StrongPassword123")
                .nickname("爱丽丝")
                .build();

        AuthVO regRes = authService.register(reg);
        assertThat(regRes.getUser().getPrimarySpaceId()).isEqualTo(DEFAULT_SPACE_ID);
        assertThat(regRes.getUser().getEmail()).isEqualTo("alice@example.com");
        assertThat(regRes.getUser().getCreatedAt()).isNotNull();
        assertThat(regRes.getTokenType()).isEqualTo("Bearer");
        assertThat(regRes.getAccessToken()).isNotBlank();
        assertThat(regRes.getRefreshToken()).isNotBlank();
        assertThat(cacheManager.hasCachedProfile(regRes.getUser().getUserId())).isTrue();

        UserEntity dbUser = userMapper.selectById(regRes.getUser().getUserId());
        assertThat(dbUser.getPasswordHash()).startsWith("$2a$10$");
        assertThat(dbUser.getCreatedAt()).isNotNull();
        assertThat(dbUser.getUpdatedAt()).isNotNull();

        // 重复用户名 / 邮箱被拒（409）
        RegisterRequest dupUsername = RegisterRequest.builder()
                .username("alice_dev")
                .password("Password123")
                .build();
        assertThatThrownBy(() -> authService.register(dupUsername))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(409));

        RegisterRequest dupEmail = RegisterRequest.builder()
                .username("alice_2")
                .email("ALICE@example.com")
                .password("Password123")
                .build();
        assertThatThrownBy(() -> authService.register(dupEmail))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(409));

        // 2. 支持 account（含大小写邮箱）、username、email 三种登录方式
        LoginRequest loginByAccountEmail = LoginRequest.builder()
                .account("ALICE@example.com")
                .password("StrongPassword123")
                .build();
        AuthVO loginRes = authService.login(loginByAccountEmail);
        assertThat(loginRes.getUser().getUserId()).isEqualTo(regRes.getUser().getUserId());

        LoginRequest loginByUsername = LoginRequest.builder()
                .username("alice_dev")
                .password("StrongPassword123")
                .build();
        assertThat(authService.login(loginByUsername).getUser().getUsername()).isEqualTo("alice_dev");

        LoginRequest wrongPwd = LoginRequest.builder()
                .account("alice_dev")
                .password("wrong-password")
                .build();
        assertThatThrownBy(() -> authService.login(wrongPwd))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(401));

        // 3. VerifyToken 实时校验
        VerifyTokenResultDTO verified = authService.verifyToken("Bearer " + loginRes.getAccessToken());
        assertThat(verified.getUserId()).isEqualTo(regRes.getUser().getUserId());
        assertThat(verified.getPrimarySpaceId()).isEqualTo(DEFAULT_SPACE_ID);

        // 4. Refresh 轮换：旧 refresh token 重放返回 401，拿 access token 刷新返回 401
        AuthVO refreshed = authService.refresh(loginRes.getRefreshToken());
        assertThat(refreshed.getAccessToken()).isNotBlank().isNotEqualTo(loginRes.getAccessToken());
        assertThat(refreshed.getRefreshToken()).isNotBlank().isNotEqualTo(loginRes.getRefreshToken());

        assertThatThrownBy(() -> authService.refresh(loginRes.getRefreshToken()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(401));

        assertThatThrownBy(() -> authService.refresh(refreshed.getAccessToken()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(401));

        // 5. Logout 同时拉黑 access + refresh token
        authService.logout("Bearer " + refreshed.getAccessToken(), refreshed.getRefreshToken());
        assertThatThrownBy(() -> authService.verifyToken(refreshed.getAccessToken()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(401));
        assertThatThrownBy(() -> authService.refresh(refreshed.getRefreshToken()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(401));

        // 6. 封禁用户（status=2）：登录、VerifyToken、Refresh 全部返回 403
        AuthVO beforeBan = authService.login(loginByUsername);
        jdbcTemplate.update("UPDATE users SET status = ? WHERE id = ?",
                UserStatus.BANNED.getCode(), regRes.getUser().getUserId());
        cacheManager.deleteUserProfile(regRes.getUser().getUserId());

        assertThatThrownBy(() -> authService.login(loginByUsername))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(403));
        assertThatThrownBy(() -> authService.verifyToken(beforeBan.getAccessToken()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(403));
        assertThatThrownBy(() -> authService.refresh(beforeBan.getRefreshToken()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(403));
    }

    @Test
    void shouldMapBlacklistRedisOutageTo503() {
        RegisterRequest reg = RegisterRequest.builder()
                .username("redis_outage_user")
                .password("Password123")
                .build();
        AuthVO auth = authService.register(reg);

        cacheManager.setSimulateBlacklistOutage(true);
        assertThatThrownBy(() -> authService.verifyToken(auth.getAccessToken()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(503));
        assertThatThrownBy(() -> authService.refresh(auth.getRefreshToken()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(503));
        assertThatThrownBy(() -> authService.logout(auth.getAccessToken(), auth.getRefreshToken()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(503));
    }

    @Test
    void shouldLoginWithSeedBcryptHashAndAllowMultipleNullEmailUsers() {
        UserEntity seedAdmin = UserEntity.builder()
                .id(10001L)
                .username("admin")
                .email("admin@example.local")
                .passwordHash(SEED_ADMIN_HASH)
                .nickname("社区管理员")
                .avatarUrl("")
                .bio("")
                .role(UserRole.ADMIN.getCode())
                .status(UserStatus.ACTIVE.getCode())
                .build();
        userMapper.insert(seedAdmin);

        LoginRequest login = LoginRequest.builder()
                .email("admin@example.local")
                .password("DevOnly@2026")
                .build();
        AuthVO res = authService.login(login);
        assertThat(res.getUser().getUserId()).isEqualTo(10001L);
        assertThat(res.getUser().getRole()).isEqualTo(UserRole.ADMIN.getCode());

        // 验证多个不填邮箱的用户均可正常注册（NULL 不触发唯一索引冲突）
        RegisterRequest u1 = RegisterRequest.builder().username("no_email_1").password("Password123").build();
        RegisterRequest u2 = RegisterRequest.builder().username("no_email_2").password("Password123").build();
        assertThat(authService.register(u1).getUser().getEmail()).isNull();
        assertThat(authService.register(u2).getUser().getEmail()).isNull();
    }

    @Test
    void shouldValidateRegisterInputParametersViaBeanValidation() {
        RegisterRequest badUser = RegisterRequest.builder().username("ab").password("Password123").build();
        assertThatThrownBy(() -> authService.register(badUser))
                .isInstanceOf(ConstraintViolationException.class);

        RegisterRequest shortPwd = RegisterRequest.builder().username("valid_user").password("12345").build();
        assertThatThrownBy(() -> authService.register(shortPwd))
                .isInstanceOf(ConstraintViolationException.class);

        RegisterRequest badEmail = RegisterRequest.builder()
                .username("valid_user")
                .email("not-an-email")
                .password("Password123")
                .build();
        assertThatThrownBy(() -> authService.register(badEmail))
                .isInstanceOf(ConstraintViolationException.class);

        // 超过 72 UTF-8 字节的多字节密码仍被 400 拒绝
        RegisterRequest longUtf8Pwd = RegisterRequest.builder()
                .username("valid_user_utf8")
                .password("密".repeat(25))
                .build();
        assertThatThrownBy(() -> authService.register(longUtf8Pwd))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(400));
    }

    @Test
    void shouldRunCacheCallbackOnlyAfterTransactionCommitAndSkipOnRollback() {
        AtomicBoolean ranOnRollback = new AtomicBoolean(false);
        transactionTemplate.executeWithoutResult(status -> {
            cacheManager.runAfterCommit(() -> ranOnRollback.set(true));
            status.setRollbackOnly();
        });
        assertThat(ranOnRollback.get()).isFalse();

        AtomicBoolean ranOnCommit = new AtomicBoolean(false);
        transactionTemplate.executeWithoutResult(status -> {
            cacheManager.runAfterCommit(() -> ranOnCommit.set(true));
            // 事务尚未提交时不得提前触发缓存副作用
            assertThat(ranOnCommit.get()).isFalse();
        });
        assertThat(ranOnCommit.get()).isTrue();
    }
}
