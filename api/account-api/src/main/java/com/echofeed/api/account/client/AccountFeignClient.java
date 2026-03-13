package com.echofeed.api.account.client;

import com.echofeed.api.account.dto.BatchSpacesRequest;
import com.echofeed.api.account.dto.BatchSpacesResponse;
import com.echofeed.api.account.dto.BatchUserSpacesResponse;
import com.echofeed.api.account.dto.BatchUsersRequest;
import com.echofeed.api.account.dto.BatchUsersResponse;
import com.echofeed.api.account.dto.SpaceInfoDTO;
import com.echofeed.api.account.dto.SpacePageResponse;
import com.echofeed.api.account.dto.UserInfoDTO;
import com.echofeed.api.account.dto.UserSpacesResponse;
import com.echofeed.api.account.dto.VerifyTokenResultDTO;
import io.github.kuebyte.base.core.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 用户中心服务声明式 OpenFeign 契约接口（服务名 {@code account-service}，独立 {@code contextId = "accountClient"}）。
 * <p>
 * 覆盖实时令牌核验、用户/空间内部单查与批查，以及空间分页目录拉取接口。
 */
@FeignClient(name = "account-service", contextId = "accountClient")
public interface AccountFeignClient {

    /**
     * 实时校验访问令牌签名、Redis 黑名单与最新账号状态（支持显式透传 Authorization 头）。
     *
     * @param authorization 完整 Bearer 令牌请求头（例如 {@code "Bearer <jwt>"}）
     * @return 当前认证用户主体信息
     */
    @GetMapping("/api/v1/user/verifyToken")
    ApiResponse<VerifyTokenResultDTO> verifyToken(
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization
    );

    /**
     * 按用户 ID 内部查询单个用户资料。
     *
     * @param userId 用户主键 ID
     * @return 用户资料
     */
    @GetMapping("/internal/api/v1/user/getById")
    ApiResponse<UserInfoDTO> getUserById(@RequestParam("uid") Long userId);

    /**
     * 批量查询多个用户资料。
     *
     * @param request 批量用户 ID 请求体
     * @return 命中的用户列表
     */
    @PostMapping("/internal/api/v1/user/batchGetByIds")
    ApiResponse<BatchUsersResponse> batchGetUsers(@RequestBody @Valid BatchUsersRequest request);

    /**
     * 查询单个用户所属空间及成员角色列表。
     *
     * @param userId 用户主键 ID
     * @return 用户所属空间列表
     */
    @GetMapping("/internal/api/v1/user/spaces")
    ApiResponse<UserSpacesResponse> getUserSpaces(@RequestParam("userId") Long userId);

    /**
     * 批量查询多个用户所属空间成员关系。
     *
     * @param request 批量用户 ID 请求体
     * @return 按用户 ID 字符串键分组的空间列表
     */
    @PostMapping("/internal/api/v1/user/getSpacesByUserIds")
    ApiResponse<BatchUserSpacesResponse> batchGetUserSpaces(@RequestBody @Valid BatchUsersRequest request);

    /**
     * 按空间 ID 内部查询单个空间详情（含私密或停用空间）。
     *
     * @param spaceId 空间主键 ID
     * @return 空间详情
     */
    @GetMapping("/internal/api/v1/space/getById")
    ApiResponse<SpaceInfoDTO> getSpaceById(@RequestParam("spaceId") Long spaceId);

    /**
     * 批量查询多个空间详情。
     *
     * @param request 批量空间 ID 请求体
     * @return 命中的空间列表
     */
    @PostMapping("/internal/api/v1/space/batchGetByIds")
    ApiResponse<BatchSpacesResponse> batchGetSpaces(@RequestBody @Valid BatchSpacesRequest request);

    /**
     * 分页查询空间目录列表（供积分对账批量拉取有效空间目录，替代手写 RestClient 轮询）。
     *
     * @param page       页码（从 1 开始，可选）
     * @param pageSize   每页数量（可选，最大 100）
     * @param visibility 可见性过滤（public / private，可选）
     * @param keyword    名称/slug 搜索关键字（可选）
     * @return 分页空间目录结果
     */
    @GetMapping("/api/v1/spaces")
    ApiResponse<SpacePageResponse> listSpaces(
            @RequestParam(value = "page", required = false) Integer page,
            @RequestParam(value = "page_size", required = false) Integer pageSize,
            @RequestParam(value = "visibility", required = false) String visibility,
            @RequestParam(value = "keyword", required = false) String keyword
    );
}
