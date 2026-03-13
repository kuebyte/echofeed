package com.echofeed.api.account;

import com.echofeed.api.account.client.AccountFeignClient;
import com.echofeed.api.account.dto.BatchSpacesRequest;
import com.echofeed.api.account.dto.BatchSpacesResponse;
import com.echofeed.api.account.dto.BatchUserSpacesResponse;
import com.echofeed.api.account.dto.BatchUsersRequest;
import com.echofeed.api.account.dto.BatchUsersResponse;
import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.UserSpaceMembershipDTO;
import com.echofeed.api.account.dto.UserSpacesResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.response.ApiResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code account-api} Feign 契约元数据与 DTO JSON 序列化/反序列化单元测试。
 */
class AccountApiContractTest {

    private static final long LARGE_ID_1 = 9_007_199_254_740_993L;
    private static final long LARGE_ID_2 = 9_007_199_254_740_997L;

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void feignClientMetadataAndRoutesShouldMatchAccountService() throws Exception {
        FeignClient ann = AccountFeignClient.class.getAnnotation(FeignClient.class);
        assertThat(ann).isNotNull();
        assertThat(ann.name()).isEqualTo("account-service");
        assertThat(ann.contextId()).isEqualTo("accountClient");

        Method verifyToken = AccountFeignClient.class.getMethod("verifyToken", String.class);
        assertThat(verifyToken.getAnnotation(GetMapping.class).value()).containsExactly("/api/v1/user/verifyToken");
        RequestHeader authHeader = verifyToken.getParameters()[0].getAnnotation(RequestHeader.class);
        assertThat(authHeader).isNotNull();
        assertThat(authHeader.value()).isEqualTo(HttpHeaders.AUTHORIZATION);

        assertThat(AccountFeignClient.class.getMethod("getUserById", Long.class)
                .getAnnotation(GetMapping.class).value()).containsExactly("/internal/api/v1/user/getById");
        assertThat(AccountFeignClient.class.getMethod("batchGetUsers", BatchUsersRequest.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/internal/api/v1/user/batchGetByIds");
        assertThat(AccountFeignClient.class.getMethod("getUserSpaces", Long.class)
                .getAnnotation(GetMapping.class).value()).containsExactly("/internal/api/v1/user/spaces");
        assertThat(AccountFeignClient.class.getMethod("batchGetUserSpaces", BatchUsersRequest.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/internal/api/v1/user/getSpacesByUserIds");
        assertThat(AccountFeignClient.class.getMethod("getSpaceById", Long.class)
                .getAnnotation(GetMapping.class).value()).containsExactly("/internal/api/v1/space/getById");
        assertThat(AccountFeignClient.class.getMethod("batchGetSpaces", BatchSpacesRequest.class)
                .getAnnotation(PostMapping.class).value()).containsExactly("/internal/api/v1/space/batchGetByIds");
        assertThat(AccountFeignClient.class.getMethod("listSpaces", Integer.class, Integer.class, String.class, String.class)
                .getAnnotation(GetMapping.class).value()).containsExactly("/api/v1/spaces");
    }

    @Test
    void userAndVerifyTokenDtosShouldSerialize64BitIdsAsStringsAndAcceptBothFormats() throws Exception {
        Instant now = Instant.parse("2026-01-02T03:04:05Z");
        UserInfoDTO user = UserInfoDTO.builder()
                .userId(LARGE_ID_1)
                .username("alice")
                .email("")
                .nickname("Alice")
                .avatarUrl("https://cdn.example.com/a.png")
                .bio("hello")
                .role("admin")
                .status((short) 1)
                .primarySpaceId(LARGE_ID_2)
                .createdAt(now)
                .updatedAt(now)
                .build();

        String json = objectMapper.writeValueAsString(user);
        JsonNode root = objectMapper.readTree(json);
        assertThat(root.get("user_id").isTextual()).isTrue();
        assertThat(root.get("user_id").asText()).isEqualTo(Long.toString(LARGE_ID_1));
        assertThat(root.get("primary_space_id").isTextual()).isTrue();
        assertThat(root.get("primary_space_id").asText()).isEqualTo(Long.toString(LARGE_ID_2));
        assertThat(root.get("avatar_url").asText()).isEqualTo("https://cdn.example.com/a.png");
        // 空邮箱按 NON_EMPTY 规则省略
        assertThat(root.has("email")).isFalse();

        // 兼容数字与字符串混合输入
        String mixedInput = """
                {
                  "user_id": 9007199254740993,
                  "username": "alice",
                  "nickname": "Alice",
                  "avatar_url": "https://cdn.example.com/a.png",
                  "role": "user",
                  "primary_space_id": "9007199254740997",
                  "unknown_future_field": "ignored"
                }
                """;
        VerifyTokenResultDTO verify = objectMapper.readValue(mixedInput, VerifyTokenResultDTO.class);
        assertThat(verify.getUserId()).isEqualTo(LARGE_ID_1);
        assertThat(verify.getPrimarySpaceId()).isEqualTo(LARGE_ID_2);
        assertThat(verify.getAvatarUrl()).isEqualTo("https://cdn.example.com/a.png");
    }

    @Test
    void batchRequestsAndResponsesShouldRoundTripStringIdListsAndEnvelopes() throws Exception {
        BatchUsersRequest usersReq = BatchUsersRequest.builder()
                .userIds(List.of(LARGE_ID_1, LARGE_ID_2))
                .build();
        JsonNode usersReqNode = objectMapper.readTree(objectMapper.writeValueAsString(usersReq));
        assertThat(usersReqNode.get("user_ids").get(0).isTextual()).isTrue();
        assertThat(usersReqNode.get("user_ids").get(0).asText()).isEqualTo(Long.toString(LARGE_ID_1));

        BatchSpacesRequest spacesReq = objectMapper.readValue(
                "{\"space_ids\":[9007199254740993,\"9007199254740997\"]}",
                BatchSpacesRequest.class
        );
        assertThat(spacesReq.getSpaceIds()).containsExactly(LARGE_ID_1, LARGE_ID_2);

        String pageEnvelopeJson = """
                {
                  "code": 0,
                  "message": "ok",
                  "data": {
                    "items": [
                      {
                        "space_id": "9007199254740993",
                        "name": "后端架构",
                        "slug": "backend-arch",
                        "visibility": "public",
                        "status": 1
                      }
                    ],
                    "total": 42,
                    "page": 1,
                    "page_size": 100
                  }
                }
                """;
        ApiResponse<SpacePageResponse> pageResp = objectMapper.readValue(
                pageEnvelopeJson, new TypeReference<>() {
                });
        assertThat(pageResp.isSuccess()).isTrue();
        assertThat(pageResp.getData().getTotal()).isEqualTo(42L);
        assertThat(pageResp.getData().getPageSize()).isEqualTo(100);
        assertThat(pageResp.getData().getItems()).hasSize(1);
        SpaceInfoDTO space = pageResp.getData().getItems().get(0);
        assertThat(space.getSpaceId()).isEqualTo(LARGE_ID_1);
        assertThat(space.getSlug()).isEqualTo("backend-arch");

        UserSpacesResponse userSpaces = UserSpacesResponse.builder()
                .userId(LARGE_ID_1)
                .spaces(List.of(UserSpaceMembershipDTO.builder()
                        .spaceId(LARGE_ID_2)
                        .name("架构组")
                        .memberRole("owner")
                        .build()))
                .build();
        BatchUserSpacesResponse batchUserSpaces = BatchUserSpacesResponse.builder()
                .userSpaces(Map.of(Long.toString(LARGE_ID_1), userSpaces.getSpaces()))
                .build();
        JsonNode batchSpacesNode = objectMapper.readTree(objectMapper.writeValueAsString(batchUserSpaces));
        assertThat(batchSpacesNode.get("user_spaces").get(Long.toString(LARGE_ID_1)).get(0).get("member_role").asText())
                .isEqualTo("owner");

        BatchUsersResponse batchUsers = BatchUsersResponse.builder().users(List.of()).build();
        BatchSpacesResponse batchSpaces = BatchSpacesResponse.builder().spaces(List.of(space)).build();
        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(batchUsers)).get("users").isArray()).isTrue();
        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(batchSpaces)).get("spaces").get(0).get("space_id").asText())
                .isEqualTo(Long.toString(LARGE_ID_1));
    }

    @Test
    void batchRequestDtosShouldEnforceBeanValidationConstraints() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            assertThat(validator.validate(BatchUsersRequest.builder().userIds(List.of()).build())).isNotEmpty();
            assertThat(validator.validate(BatchUsersRequest.builder().userIds(List.of(-1L)).build())).isNotEmpty();
            assertThat(validator.validate(BatchUsersRequest.builder().userIds(List.of(LARGE_ID_1)).build())).isEmpty();

            assertThat(validator.validate(BatchSpacesRequest.builder().spaceIds(List.of()).build())).isNotEmpty();
            assertThat(validator.validate(BatchSpacesRequest.builder().spaceIds(List.of(0L)).build())).isNotEmpty();
            assertThat(validator.validate(BatchSpacesRequest.builder().spaceIds(List.of(LARGE_ID_2)).build())).isEmpty();
        }
    }
}
