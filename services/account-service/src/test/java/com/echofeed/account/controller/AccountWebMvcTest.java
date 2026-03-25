package com.echofeed.account.controller;

import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.exception.ErrorCode;
import io.github.kuebyte.base.core.exception.GlobalExceptionHandler;
import io.github.kuebyte.base.security.autoconfigure.BaseSecurityAutoConfiguration;
import io.github.kuebyte.base.security.internal.SecurityHeaders;
import com.echofeed.account.config.AccountWebConfig;
import com.echofeed.account.interceptor.AuthInterceptor;
import com.echofeed.account.service.AuthService;
import com.echofeed.account.service.SpaceService;
import com.echofeed.account.service.UserService;
import com.echofeed.account.vo.AuthVO;
import com.echofeed.account.vo.SpaceMembershipVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WebMvc 切片测试：验证全量路由、ApiResponse 信封、snake_case、64 位字符串 ID、@CurrentUser、@Valid 与 X-Internal-Token 拦截行为。
 */
@WebMvcTest(
        controllers = {
                HealthController.class,
                AuthController.class,
                UserController.class,
                SpaceController.class,
                InternalController.class
        },
        properties = {
                "spring.cloud.nacos.config.enabled=false",
                "spring.cloud.nacos.discovery.enabled=false",
                "spring.config.import=",
                "base.security.internal-token=" + AccountWebMvcTest.INTERNAL_TOKEN
        }
)
@Import({
        AccountWebConfig.class,
        AuthInterceptor.class,
        GlobalExceptionHandler.class,
        BaseSecurityAutoConfiguration.class
})
class AccountWebMvcTest {

    static final String INTERNAL_TOKEN = "webmvc-internal-secret";
    private static final long BIG_UID = 9007199254740993L;
    private static final long BIG_SPACE_ID = 9007199254740997L;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private SpaceService spaceService;

    @Test
    void shouldReturnHealthzOk() throws Exception {
        mockMvc.perform(get("/healthz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("ok"))
                .andExpect(jsonPath("$.data.status").value("ok"));
    }

    @Test
    void shouldHandleAuthRoutesIncludingEmptyBodyLogoutValidationAndBanned403() throws Exception {
        UserInfoDTO user = sampleUser();
        AuthVO authResp = AuthVO.builder()
                .user(user)
                .accessToken("acc-1")
                .refreshToken("ref-1")
                .tokenType("Bearer")
                .expiresIn(86400L)
                .build();
        when(authService.register(any())).thenReturn(authResp);
        when(authService.login(any())).thenReturn(authResp);
        when(authService.refresh("ref-1")).thenReturn(authResp);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.user.user_id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.user.primary_space_id").value("9007199254740997"))
                .andExpect(jsonPath("$.data.access_token").value("acc-1"))
                .andExpect(jsonPath("$.data.token_type").value("Bearer"));

        // Bean Validation 拒绝非法注册入参（过短用户名、过短密码、非法邮箱）与缺失账号的登录请求
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ab\",\"password\":\"123\",\"email\":\"not-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"Password123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refresh_token\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // 无请求体的退出登录返回 200
        doNothing().when(authService).logout("Bearer acc-1", null);
        mockMvc.perform(post("/api/v1/auth/logout")
                        .header(SecurityHeaders.HEADER_AUTHORIZATION, "Bearer acc-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 缺少 Authorization 头退出返回 401
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        // VerifyToken 遇到封禁账号返回 403
        when(authService.verifyToken("Bearer banned-token"))
                .thenThrow(new BusinessException(ErrorCode.FORBIDDEN, "账号已被封禁", "account_banned"));
        mockMvc.perform(get("/api/v1/user/verifyToken")
                        .header(SecurityHeaders.HEADER_AUTHORIZATION, "Bearer banned-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.message").value("账号已被封禁"));
    }

    @Test
    void shouldDistinguishUsersMeAndUsersByIdAndProtectWriteRoutes() throws Exception {
        VerifyTokenResultDTO verified = sampleVerified();
        when(authService.verifyToken("Bearer ok-token")).thenReturn(verified);
        when(userService.getUserById(BIG_UID)).thenReturn(sampleUser());
        when(userService.getPublicUserById(eq(BIG_UID), any(), anyString())).thenReturn(sampleUser());
        when(userService.updateMe(eq(BIG_UID), any())).thenReturn(sampleUser());

        // 未携带 Token 访问 /api/v1/users/me 返回 401
        mockMvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        // 合法 Token 访问 /api/v1/users/me（@CurrentUser 自动注入）
        mockMvc.perform(get("/api/v1/users/me").header(SecurityHeaders.HEADER_AUTHORIZATION, "Bearer ok-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user_id").value("9007199254740993"));

        // 游客访问 /api/v1/users/{id} 放行，非数字或非正 ID 返回 400
        mockMvc.perform(get("/api/v1/users/" + BIG_UID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("alice"));
        mockMvc.perform(get("/api/v1/users/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(get("/api/v1/users/0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // PUT /api/v1/users/me：合法昵称放行，纯空白昵称由 @Valid 拦截返回 400
        mockMvc.perform(put("/api/v1/users/me")
                        .header(SecurityHeaders.HEADER_AUTHORIZATION, "Bearer ok-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"Alice2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(put("/api/v1/users/me")
                        .header(SecurityHeaders.HEADER_AUTHORIZATION, "Bearer ok-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void shouldSupportSpaceRoutesValidationAndProtectInternalEndpointsWithToken() throws Exception {
        VerifyTokenResultDTO verified = sampleVerified();
        when(authService.verifyToken("Bearer ok-token")).thenReturn(verified);
        when(spaceService.listSpaces(anyString(), anyInt(), anyInt(), any(), any()))
                .thenReturn(new SpacePageResponse(List.of(sampleSpace()), 1L, 1, 20));
        when(spaceService.getSpace(eq(BIG_SPACE_ID), anyLong(), anyString(), nullable(String.class)))
                .thenReturn(sampleSpace());
        when(spaceService.createSpace(eq(BIG_UID), any())).thenReturn(sampleSpace());
        when(spaceService.joinSpace(BIG_UID, BIG_SPACE_ID, "creator"))
                .thenReturn(new SpaceMembershipVO(BIG_UID, BIG_SPACE_ID, "member", Instant.now(), false));

        // GET /api/v1/spaces 游客可见
        mockMvc.perform(get("/api/v1/spaces"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].space_id").value("9007199254740997"));

        // POST /api/v1/spaces：1 字符 slug 被 @Valid 严格拒绝（400），合法 2+ 字符 slug 通过
        mockMvc.perform(post("/api/v1/spaces")
                        .header(SecurityHeaders.HEADER_AUTHORIZATION, "Bearer ok-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"单字符测试\",\"slug\":\"a\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(post("/api/v1/spaces")
                        .header(SecurityHeaders.HEADER_AUTHORIZATION, "Bearer ok-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"正常空间\",\"slug\":\"A1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.space_id").value("9007199254740997"));

        // POST /api/v1/spaces/{id}/join 需登录
        mockMvc.perform(post("/api/v1/spaces/" + BIG_SPACE_ID + "/join"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/spaces/" + BIG_SPACE_ID + "/join")
                        .header(SecurityHeaders.HEADER_AUTHORIZATION, "Bearer ok-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.space_id").value("9007199254740997"))
                .andExpect(jsonPath("$.data.already_joined").doesNotExist());

        // 内部接口：缺失或错误 X-Internal-Token 必须返回 401
        mockMvc.perform(get("/internal/api/v1/user/getById?uid=" + BIG_UID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(post("/internal/v1/users/batch")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, "wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_ids\":[\"9007199254740993\"]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        // 内部接口空批量集合与非法 ID 返回 400（由 @Valid 与 @Positive 拦截）
        mockMvc.perform(post("/internal/api/v1/user/batchGetByIds")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_ids\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(get("/internal/api/v1/user/getById?uid=-5")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // 合法 X-Internal-Token 访问主路径（/internal/api/v1/*）与过渡别名路径（/internal/v1/*）均返回 200
        when(userService.getUserById(BIG_UID)).thenReturn(sampleUser());
        when(userService.batchGetUsersByIds(List.of(BIG_UID))).thenReturn(List.of(sampleUser()));
        when(spaceService.getUserSpaces(BIG_UID)).thenReturn(List.of(sampleMembership()));
        when(spaceService.getSpacesByUserIds(List.of(BIG_UID))).thenReturn(Map.of(BIG_UID, List.of(sampleMembership())));
        when(spaceService.getSpaceInternal(BIG_SPACE_ID)).thenReturn(sampleSpace());
        when(spaceService.batchGetSpacesByIds(List.of(BIG_SPACE_ID))).thenReturn(List.of(sampleSpace()));

        mockMvc.perform(get("/internal/api/v1/user/getById?uid=" + BIG_UID)
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user_id").value("9007199254740993"));

        mockMvc.perform(get("/internal/v1/users/" + BIG_UID)
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user_id").value("9007199254740993"));

        mockMvc.perform(post("/internal/api/v1/user/batchGetByIds")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_ids\":[\"9007199254740993\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.users[0].user_id").value("9007199254740993"));

        mockMvc.perform(post("/internal/v1/users/batch")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_ids\":[\"9007199254740993\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.users[0].user_id").value("9007199254740993"));

        mockMvc.perform(get("/internal/api/v1/user/spaces?userId=" + BIG_UID)
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user_id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.spaces[0].space_id").value("9007199254740997"));

        mockMvc.perform(get("/internal/v1/users/" + BIG_UID + "/spaces")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user_id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.spaces[0].space_id").value("9007199254740997"));

        mockMvc.perform(post("/internal/v1/users/spaces/batch")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"user_ids\":[\"9007199254740993\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user_spaces['9007199254740993'][0].space_id").value("9007199254740997"));

        mockMvc.perform(get("/internal/api/v1/space/getById?spaceId=" + BIG_SPACE_ID)
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.space_id").value("9007199254740997"));

        mockMvc.perform(get("/internal/v1/spaces/" + BIG_SPACE_ID)
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.space_id").value("9007199254740997"));

        mockMvc.perform(post("/internal/v1/spaces/batch")
                        .header(SecurityHeaders.HEADER_INTERNAL_TOKEN, INTERNAL_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"space_ids\":[\"9007199254740997\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.spaces[0].space_id").value("9007199254740997"));

        verify(spaceService).batchGetSpacesByIds(List.of(BIG_SPACE_ID));
    }

    private static UserInfoDTO sampleUser() {
        return UserInfoDTO.builder()
                .userId(BIG_UID)
                .username("alice")
                .email("alice@example.com")
                .nickname("Alice")
                .avatarUrl("")
                .bio("")
                .role("creator")
                .status((short) 1)
                .primarySpaceId(BIG_SPACE_ID)
                .createdAt(Instant.parse("2026-12-19T10:00:00Z"))
                .build();
    }

    private static VerifyTokenResultDTO sampleVerified() {
        return VerifyTokenResultDTO.builder()
                .userId(BIG_UID)
                .username("alice")
                .nickname("Alice")
                .avatarUrl("")
                .role("creator")
                .primarySpaceId(BIG_SPACE_ID)
                .build();
    }

    private static SpaceInfoDTO sampleSpace() {
        return SpaceInfoDTO.builder()
                .spaceId(BIG_SPACE_ID)
                .name("公共广场")
                .slug("public-square")
                .description("默认空间")
                .avatarUrl("")
                .visibility("public")
                .status((short) 1)
                .build();
    }

    private static UserSpaceMembershipDTO sampleMembership() {
        return UserSpaceMembershipDTO.builder()
                .spaceId(BIG_SPACE_ID)
                .name("公共广场")
                .slug("public-square")
                .description("")
                .avatarUrl("")
                .visibility("public")
                .status((short) 1)
                .memberRole("owner")
                .build();
    }
}
