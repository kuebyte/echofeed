package com.echofeed.api.post;

import com.echofeed.api.post.client.CommunityCommentFeignClient;
import com.echofeed.api.post.client.CommunityPinFeignClient;
import com.echofeed.api.post.client.CommunityPostFeignClient;
import com.echofeed.api.post.client.CommunityPostProxyFeignClient;
import com.echofeed.api.post.client.ContributionRankFeignClient;
import com.echofeed.api.post.dto.comment.CreateCommentRequest;
import com.echofeed.api.post.dto.post.CreateOwnPostRequest;
import com.echofeed.api.post.dto.post.PostActionRequest;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 校验 {@code community-post-api} 5 个 FeignClient 的显式 {@code contextId} 隔离、真实端点与请求头规范。
 */
class CommunityPostFeignContractMetadataTest {

    @Test
    void fiveFeignClientsShouldShareServiceNameWithDistinctContextIds() {
        List<Class<?>> clients = List.of(
                CommunityPostFeignClient.class,
                CommunityPinFeignClient.class,
                CommunityPostProxyFeignClient.class,
                CommunityCommentFeignClient.class,
                ContributionRankFeignClient.class
        );

        Set<String> serviceNames = clients.stream()
                .map(c -> c.getAnnotation(FeignClient.class).name())
                .collect(Collectors.toSet());
        assertThat(serviceNames).containsExactly("community-post");

        Set<String> contextIds = clients.stream()
                .map(c -> c.getAnnotation(FeignClient.class).contextId())
                .collect(Collectors.toSet());
        assertThat(contextIds).containsExactlyInAnyOrder(
                "communityPostClient",
                "communityPinClient",
                "communityPostProxyClient",
                "communityCommentClient",
                "contributionRankClient"
        );
    }

    @Test
    void commentFeignClientShouldExposeAllElevenRoutesWithSceneAndWithoutIdempotencyHeader() throws Exception {
        Method[] methods = CommunityCommentFeignClient.class.getDeclaredMethods();
        assertThat(methods).hasSize(11);

        // 核验全部方法不声明不存在的 X-Idempotency-Key 头
        for (Method method : methods) {
            for (Parameter param : method.getParameters()) {
                RequestHeader header = param.getAnnotation(RequestHeader.class);
                if (header != null) {
                    assertThat(header.value()).isNotEqualToIgnoringCase("X-Idempotency-Key");
                    assertThat(header.name()).isNotEqualToIgnoringCase("X-Idempotency-Key");
                }
            }
        }

        // 核验 createComment 带 scene 参数且映射 POST /internal/v1/community/comments
        Method createComment = CommunityCommentFeignClient.class.getMethod(
                "createComment", String.class, CreateCommentRequest.class);
        assertThat(createComment.getAnnotation(PostMapping.class).value())
                .containsExactly("/internal/v1/community/comments");
        RequestParam sceneParam = createComment.getParameters()[0].getAnnotation(RequestParam.class);
        assertThat(sceneParam).isNotNull();
        assertThat(sceneParam.value()).isEqualTo("scene");
        assertThat(sceneParam.required()).isFalse();
    }

    @Test
    void postPinProxyAndRankClientsShouldAlignExactEndpoints() throws Exception {
        assertThat(CommunityPinFeignClient.class.getMethod("listActivePins", String.class)
                .getAnnotation(GetMapping.class).value())
                .containsExactly("/internal/v1/community/pins/active");

        assertThat(CommunityPostProxyFeignClient.class.getMethod("createOwnPost", String.class, CreateOwnPostRequest.class)
                .getAnnotation(PostMapping.class).value())
                .containsExactly("/api/v1/posts/create");
        assertThat(CommunityPostProxyFeignClient.class.getMethod("deleteOwnPost", PostActionRequest.class)
                .getAnnotation(PostMapping.class).value())
                .containsExactly("/api/v1/posts/delete-own");

        // 确认不再声明错配的 getPostStatus 方法
        assertThat(Arrays.stream(CommunityPostFeignClient.class.getDeclaredMethods())
                .map(Method::getName)
                .toList()).doesNotContain("getPostStatus");

        // 确认贡献榜 4 个只读端点路径精确对齐
        assertThat(ContributionRankFeignClient.class.getDeclaredMethods()).hasSize(4);
        assertThat(ContributionRankFeignClient.class.getMethod("getContributionRank", String.class)
                .getAnnotation(GetMapping.class).value())
                .containsExactly("/api/v1/community/contribution-rank");
        assertThat(ContributionRankFeignClient.class.getMethod("getSpaceDetail", String.class, Long.class, String.class, Integer.class)
                .getAnnotation(GetMapping.class).value())
                .containsExactly("/api/v1/community/contribution-rank/space-detail");
        assertThat(ContributionRankFeignClient.class.getMethod("getFeaturedPosts", String.class, Long.class, String.class, Integer.class)
                .getAnnotation(GetMapping.class).value())
                .containsExactly("/api/v1/community/contribution-rank/featured-posts");
        assertThat(ContributionRankFeignClient.class.getMethod("getRules")
                .getAnnotation(GetMapping.class).value())
                .containsExactly("/api/v1/community/contribution-rank/rules");
    }
}
