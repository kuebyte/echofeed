package com.echofeed.account.service;

import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.account.dto.CreateSpaceRequest;
import com.echofeed.account.dto.RegisterRequest;
import com.echofeed.account.dto.UpdateSpaceRequest;
import com.echofeed.account.entity.SpaceEntity;
import com.echofeed.account.enums.SpaceMemberRole;
import com.echofeed.account.enums.SpaceStatus;
import com.echofeed.account.enums.SpaceVisibility;
import com.echofeed.account.enums.UserRole;
import com.echofeed.account.mapper.SpaceMapper;
import com.echofeed.account.mapper.UserSpaceMapper;
import com.echofeed.account.support.InMemoryUserProfileCacheManager;
import com.echofeed.account.support.SequenceIdGenerator;
import com.echofeed.account.support.AccountTestConfig;
import com.echofeed.account.vo.AuthVO;
import com.echofeed.account.vo.SpaceMembershipVO;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SpaceService 空间 CRUD、MyBatis-Plus 分页与 XML 联查、可见性隔离、成员幂等加入/退出与批量查询全量测试。
 */
@SpringBootTest(properties = {
        "spring.cloud.nacos.config.enabled=false",
        "spring.cloud.nacos.discovery.enabled=false",
        "spring.config.import="
})
@ActiveProfiles("test")
@Import(AccountTestConfig.class)
class SpaceServiceTest {

    @Autowired
    private AuthService authService;

    @Autowired
    private SpaceService spaceService;

    @Autowired
    private SpaceMapper spaceMapper;

    @Autowired
    private UserSpaceMapper userSpaceMapper;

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
        idGenerator.reset(300000L);

        SpaceEntity defaultSpace = SpaceEntity.builder()
                .id(20002L)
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
    void shouldHandleSpaceCrudPermissionsPaginationXmlJoinAndLeave() {
        AuthVO owner = authService.register(RegisterRequest.builder()
                .username("space_owner")
                .password("Password123")
                .build());
        AuthVO member = authService.register(RegisterRequest.builder()
                .username("space_member")
                .password("Password123")
                .build());

        long ownerId = owner.getUser().getUserId();
        long memberId = member.getUser().getUserId();

        // 1. 创建公开空间与私密空间，校验自动填充时间与重复 slug 409
        CreateSpaceRequest pubReq = CreateSpaceRequest.builder()
                .name("后端架构圈")
                .slug("backend-club")
                .description("后端高并发讨论")
                .visibility(SpaceVisibility.PUBLIC.getCode())
                .build();
        SpaceInfoDTO pubSpace = spaceService.createSpace(ownerId, pubReq);
        assertThat(pubSpace.getSlug()).isEqualTo("backend-club");
        assertThat(pubSpace.getCreatedAt()).isNotNull();
        assertThat(pubSpace.getUpdatedAt()).isNotNull();
        assertThat(cacheManager.deleteCount(ownerId)).isGreaterThanOrEqualTo(1);

        assertThatThrownBy(() -> spaceService.createSpace(ownerId, pubReq))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(409));

        CreateSpaceRequest privReq = CreateSpaceRequest.builder()
                .name("核心评审私密圈")
                .slug("private-review")
                .visibility(SpaceVisibility.PRIVATE.getCode())
                .build();
        SpaceInfoDTO privSpace = spaceService.createSpace(ownerId, privReq);

        // 2. 分页与过滤：验证 base-mybatis-starter PaginationInnerInterceptor、角色过滤、关键词与通配符转义
        SpacePageResponse pubList = spaceService.listSpaces(UserRole.USER.getCode(), 1, 20, null, null);
        assertThat(pubList.getTotal()).isEqualTo(2L);

        SpacePageResponse paged = spaceService.listSpaces(UserRole.USER.getCode(), 1, 1, null, null);
        assertThat(paged.getTotal()).isEqualTo(2L);
        assertThat(paged.getItems()).hasSize(1);

        SpacePageResponse adminList = spaceService.listSpaces(UserRole.ADMIN.getCode(), 1, 20, null, null);
        assertThat(adminList.getTotal()).isEqualTo(3L);

        SpacePageResponse adminPrivList = spaceService.listSpaces(UserRole.ADMIN.getCode(), 1, 20, "private", null);
        assertThat(adminPrivList.getTotal()).isEqualTo(1L);

        SpacePageResponse keywordList = spaceService.listSpaces(UserRole.USER.getCode(), 1, 20, null, "BACKEND");
        assertThat(keywordList.getTotal()).isEqualTo(1L);
        assertThat(keywordList.getItems().getFirst().getSlug()).isEqualTo("backend-club");

        // 通配符 % 不得退化为全量匹配
        SpacePageResponse wildcardList = spaceService.listSpaces(UserRole.USER.getCode(), 1, 20, null, "%");
        assertThat(wildcardList.getTotal()).isEqualTo(0L);

        // 3. 私密空间访问控制：非成员 403，创建者/管理员/合法内部令牌放行
        assertThatThrownBy(() -> spaceService.getSpace(privSpace.getSpaceId(), memberId, UserRole.USER.getCode(), false))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(403));
        assertThat(spaceService.getSpace(privSpace.getSpaceId(), ownerId, UserRole.USER.getCode(), false).getSlug())
                .isEqualTo("private-review");
        assertThat(spaceService.getSpaceInternal(privSpace.getSpaceId()).getSlug())
                .isEqualTo("private-review");
        assertThat(spaceService.getSpace(privSpace.getSpaceId(), 0L, "", "test-internal-service-token").getSlug())
                .isEqualTo("private-review");

        // 4. 加入公开空间与幂等重入，私密空间拒绝自助加入（403）
        SpaceMembershipVO join1 = spaceService.joinSpace(memberId, pubSpace.getSpaceId(), UserRole.USER.getCode());
        assertThat(join1.isAlreadyJoined()).isFalse();
        assertThat(join1.getMemberRole()).isEqualTo(SpaceMemberRole.MEMBER.getCode());

        SpaceMembershipVO join2 = spaceService.joinSpace(memberId, pubSpace.getSpaceId(), UserRole.USER.getCode());
        assertThat(join2.isAlreadyJoined()).isTrue();

        assertThatThrownBy(() -> spaceService.joinSpace(memberId, privSpace.getSpaceId(), UserRole.USER.getCode()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(403));

        // 5. 更新空间权限：普通成员 403，owner 允许
        UpdateSpaceRequest renameReq = UpdateSpaceRequest.builder().name("云原生技术圈").build();
        assertThatThrownBy(() -> spaceService.updateSpace(pubSpace.getSpaceId(), memberId, UserRole.USER.getCode(), renameReq))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(403));

        SpaceInfoDTO updated = spaceService.updateSpace(pubSpace.getSpaceId(), ownerId, UserRole.USER.getCode(), renameReq);
        assertThat(updated.getName()).isEqualTo("云原生技术圈");

        // 6. XML 联查用户归属空间（含空集合安全防护）、批量查询空间与退出空间
        assertThat(userSpaceMapper.listSpacesByUserIds(Collections.emptyList())).isEmpty();

        List<UserSpaceMembershipDTO> memberSpaces = spaceService.getUserSpaces(memberId);
        assertThat(memberSpaces).hasSize(2);

        Map<Long, List<UserSpaceMembershipDTO>> batchMap = spaceService.getSpacesByUserIds(List.of(ownerId, memberId));
        assertThat(batchMap.get(ownerId)).hasSize(3);
        assertThat(batchMap.get(memberId)).hasSize(2);

        List<SpaceInfoDTO> batchSpaces = spaceService.batchGetSpacesByIds(
                List.of(pubSpace.getSpaceId(), privSpace.getSpaceId(), 999999L));
        assertThat(batchSpaces).hasSize(2);

        spaceService.leaveSpace(memberId, pubSpace.getSpaceId());
        assertThat(spaceService.getUserSpaces(memberId)).hasSize(1);

        // 重复退出未加入空间返回 404
        assertThatThrownBy(() -> spaceService.leaveSpace(memberId, pubSpace.getSpaceId()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getHttpStatus()).isEqualTo(404));
    }

    @Test
    void shouldValidateSpaceSlugLengthAndFormatStrictly() {
        long creatorId = authService.register(RegisterRequest.builder()
                .username("slug_tester")
                .password("Password123")
                .build()).getUser().getUserId();

        // 1 字符、65 字符、空白、首尾连字符、非法字符均应被 Bean Validation 严格拒绝
        String slug65 = "a" + "b".repeat(63) + "c";
        for (String invalidSlug : List.of("", "   ", "a", "9", "-a", "a-", "--", "-ab", "ab-", "a_b", slug65)) {
            CreateSpaceRequest invalidReq = CreateSpaceRequest.builder()
                    .name("非法 Slug 空间")
                    .slug(invalidSlug)
                    .build();
            assertThatThrownBy(() -> spaceService.createSpace(creatorId, invalidReq))
                    .as("slug='%s' 应被拒绝", invalidSlug)
                    .isInstanceOf(ConstraintViolationException.class);
        }

        // 2 字符最小边界、大写归一化、含中间连字符、64 字符最大边界均应通过
        SpaceInfoDTO minSpace = spaceService.createSpace(creatorId, CreateSpaceRequest.builder()
                .name("最小合法空间")
                .slug("ab")
                .build());
        assertThat(minSpace.getSlug()).isEqualTo("ab");

        SpaceInfoDTO upperSpace = spaceService.createSpace(creatorId, CreateSpaceRequest.builder()
                .name("大写归一化空间")
                .slug("A1")
                .build());
        assertThat(upperSpace.getSlug()).isEqualTo("a1");

        SpaceInfoDTO hyphenSpace = spaceService.createSpace(creatorId, CreateSpaceRequest.builder()
                .name("连字符空间")
                .slug("a-b")
                .build());
        assertThat(hyphenSpace.getSlug()).isEqualTo("a-b");

        String slug64 = "a" + "b".repeat(61) + "-z";
        assertThat(slug64).hasSize(64);
        SpaceInfoDTO maxSpace = spaceService.createSpace(creatorId, CreateSpaceRequest.builder()
                .name("最大合法空间")
                .slug(slug64)
                .build());
        assertThat(maxSpace.getSlug()).isEqualTo(slug64);
    }
}
