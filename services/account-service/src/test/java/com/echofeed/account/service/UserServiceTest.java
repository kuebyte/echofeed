package com.echofeed.account.service;

import com.echofeed.api.account.dto.UserInfoDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.account.dto.RegisterRequest;
import com.echofeed.account.dto.UpdateProfileRequest;
import com.echofeed.account.entity.SpaceEntity;
import com.echofeed.account.enums.SpaceStatus;
import com.echofeed.account.enums.SpaceVisibility;
import com.echofeed.account.enums.UserRole;
import com.echofeed.account.mapper.SpaceMapper;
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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * UserService 个人资料更新、事务提交后缓存失效回填、公开脱敏与 Pipeline 批量查询测试。
 */
@SpringBootTest(properties = {
        "spring.cloud.nacos.config.enabled=false",
        "spring.cloud.nacos.discovery.enabled=false",
        "spring.config.import="
})
@ActiveProfiles("test")
@Import(AccountTestConfig.class)
class UserServiceTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private UserService userService;

    @Autowired
    private SpaceMapper spaceMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InMemoryUserProfileCacheManager cacheManager;

    @Autowired
    private SequenceIdGenerator idGenerator;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DELETE FROM user_spaces");
        jdbcTemplate.execute("DELETE FROM users");
        jdbcTemplate.execute("DELETE FROM spaces");
        cacheManager.clear();
        idGenerator.reset(200000L);

        SpaceEntity defaultSpace = SpaceEntity.builder()
                .id(20002L)
                .name("公共广场")
                .slug("public-square")
                .description("默认空间")
                .avatarUrl("")
                .visibility(SpaceVisibility.PUBLIC.getCode())
                .status(SpaceStatus.ACTIVE.getCode())
                .build();
        spaceMapper.insert(defaultSpace);
    }

    @Test
    void shouldUpdateProfileRefreshCacheAfterCommitAndSupportPipelineBatchQuery() {
        RegisterRequest r1 = RegisterRequest.builder()
                .username("bob_writer")
                .email("bob@example.com")
                .password("Password123")
                .nickname("OldNick")
                .build();
        AuthVO bob = authService.register(r1);
        long bobId = bob.getUser().getUserId();

        // 先将数据库中的 updated_at 拨回历史时间，强验证 updateMe 时 AuditMetaObjectHandler 自动刷新 updated_at
        Instant oldTime = Instant.parse("2020-01-01T00:00:00Z");
        jdbcTemplate.update("UPDATE users SET updated_at = ? WHERE id = ?", java.sql.Timestamp.from(oldTime), bobId);

        // 更新资料并验证事务提交后先删后回填缓存，且 AuditMetaObjectHandler 自动更新 updatedAt
        UpdateProfileRequest upd = UpdateProfileRequest.builder()
                .nickname("NewNick")
                .avatarUrl("https://cdn.example.com/avatar.png")
                .bio("热爱社区创作")
                .build();
        UserInfoDTO updated = userService.updateMe(bobId, upd);
        assertThat(updated.getNickname()).isEqualTo("NewNick");
        assertThat(updated.getAvatarUrl()).isEqualTo("https://cdn.example.com/avatar.png");
        assertThat(updated.getBio()).isEqualTo("热爱社区创作");
        assertThat(updated.getUpdatedAt()).isAfter(Instant.parse("2025-01-01T00:00:00Z"));
        assertThat(cacheManager.deleteCount(bobId)).isGreaterThanOrEqualTo(1);
        assertThat(cacheManager.getUserProfile(bobId)).isPresent()
                .get().extracting(UserInfoDTO::getNickname).isEqualTo("NewNick");

        // 对外查询：本人与管理员可见邮箱，游客/他人自动脱敏邮箱
        assertThat(userService.getPublicUserById(bobId, null, "").getEmail()).isNull();
        assertThat(userService.getPublicUserById(bobId, bobId, UserRole.USER.getCode()).getEmail())
                .isEqualTo("bob@example.com");
        assertThat(userService.getPublicUserById(bobId, 999L, UserRole.ADMIN.getCode()).getEmail())
                .isEqualTo("bob@example.com");

        // 批量查询：混合缓存命中（bob）与多个缓存未命中回源 PG（carol、dave），通过单次 Pipeline 批量回填
        AuthVO carol = authService.register(RegisterRequest.builder()
                .username("carol_user")
                .password("Password123")
                .build());
        AuthVO dave = authService.register(RegisterRequest.builder()
                .username("dave_user")
                .password("Password123")
                .build());
        long carolId = carol.getUser().getUserId();
        long daveId = dave.getUser().getUserId();
        cacheManager.deleteUserProfile(carolId);
        cacheManager.deleteUserProfile(daveId);

        int batchCallsBefore = cacheManager.batchSetCallCount();
        List<UserInfoDTO> batch = userService.batchGetUsersByIds(List.of(bobId, carolId, 999999L, daveId, bobId, -1L));
        assertThat(batch).hasSize(3);
        assertThat(batch.get(0).getNickname()).isEqualTo("NewNick");
        assertThat(batch.get(1).getUsername()).isEqualTo("carol_user");
        assertThat(batch.get(2).getUsername()).isEqualTo("dave_user");
        assertThat(cacheManager.hasCachedProfile(carolId)).isTrue();
        assertThat(cacheManager.hasCachedProfile(daveId)).isTrue();
        assertThat(cacheManager.batchSetCallCount()).isEqualTo(batchCallsBefore + 1);

        // 超过 200 个 ID 返回 400
        List<Long> tooMany = new ArrayList<>();
        for (long i = 1; i <= 201; i++) {
            tooMany.add(i);
        }
        assertThatThrownBy(() -> userService.batchGetUsersByIds(tooMany))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(400));
    }

    @Test
    void shouldRejectBlankNicknameOnUpdateMeViaBeanValidation() {
        long uid = authService.register(RegisterRequest.builder()
                .username("nick_tester")
                .password("Password123")
                .build()).getUser().getUserId();

        UpdateProfileRequest bad = UpdateProfileRequest.builder().nickname("   ").build();
        assertThatThrownBy(() -> userService.updateMe(uid, bad))
                .isInstanceOf(ConstraintViolationException.class);
    }
}
