package com.echofeed.post.comment;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.manager.CommentAuditManager;
import com.echofeed.post.comment.manager.CommentAuditResult;
import com.echofeed.post.comment.manager.HttpCommentAuditProvider;
import com.echofeed.post.comment.manager.LocalCommentAuditProvider;
import com.echofeed.post.comment.util.CommentContentRules;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.config.DynamicPostConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本地动态敏感词审核、Spring 6 RestClient 外部 HTTP 审核、并发/超时控制、
 * 正文规范化与冻结幂等请求哈希（含 HTML 特殊字符转义）单元测试。
 */
class CommentAuditAndRulesTest {

    @Test
    void shouldReloadDynamicBlockedWordsAndDefaultAllowInLocalProvider() {
        CommunityPostProperties props = new CommunityPostProperties();
        StandardEnvironment env = new StandardEnvironment();
        DynamicPostConfigService dynamicConfig = new DynamicPostConfigService(props, env);
        LocalCommentAuditProvider provider = new LocalCommentAuditProvider(dynamicConfig);

        // 1. 默认放行
        CommentAuditResult pass = provider.check("这是一条正常的社区评论", Instant.now().plusSeconds(5));
        assertEquals("pass", pass.decision());
        assertEquals("local", pass.provider());
        assertEquals("local-v1", pass.modelVersion());

        // 2. 通过原生 EnvironmentChangeEvent 动态下发敏感词后立即拦截（忽略大小写）
        env.getPropertySources().addFirst(new MapPropertySource("dcc-community-post.yaml", Map.of(
                "echofeed.dcc.post.comment-audit.provider", "local",
                "echofeed.dcc.post.comment-audit.default-allow", "true",
                "echofeed.dcc.post.comment-audit.blocked-words[0]", "BadWord",
                "echofeed.dcc.post.comment-audit.blocked-words[1]", "违禁测试词"
        )));
        dynamicConfig.onEnvironmentChange(new EnvironmentChangeEvent(Set.of(
                "echofeed.dcc.post.comment-audit.provider",
                "echofeed.dcc.post.comment-audit.default-allow",
                "echofeed.dcc.post.comment-audit.blocked-words[0]",
                "echofeed.dcc.post.comment-audit.blocked-words[1]"
        )));
        assertEquals(1L, dynamicConfig.getVersion());

        CommentAuditResult blockedEn = provider.check("hello BADWORD world", Instant.now().plusSeconds(5));
        assertEquals("reject", blockedEn.decision());
        assertEquals("blocked_word", blockedEn.reason());

        CommentAuditResult blockedZh = provider.check("包含违禁测试词的内容", Instant.now().plusSeconds(5));
        assertEquals("reject", blockedZh.decision());
        assertEquals("blocked_word", blockedZh.reason());

        // 3. 动态关闭 default_allow 并清空敏感词后拒绝未命中敏感词的内容
        env.getPropertySources().replace("dcc-community-post.yaml", new MapPropertySource("dcc-community-post.yaml", Map.of(
                "echofeed.dcc.post.comment-audit.provider", "local",
                "echofeed.dcc.post.comment-audit.default-allow", "false",
                "echofeed.dcc.post.comment-audit.blocked-words", ""
        )));
        dynamicConfig.onEnvironmentChange(new EnvironmentChangeEvent(Set.of(
                "echofeed.dcc.post.comment-audit.default-allow",
                "echofeed.dcc.post.comment-audit.blocked-words"
        )));
        assertEquals(2L, dynamicConfig.getVersion());
        CommentAuditResult denied = provider.check("普通内容", Instant.now().plusSeconds(5));
        assertEquals("reject", denied.decision());
        assertEquals("default_deny", denied.reason());
    }

    @Test
    void shouldEnforceInflightLimitTimeoutAndFastRejectInAuditManager() throws Exception {
        // 1. 并发槽位满载返回 busy_retry_later
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CommentAuditManager busyManager = new CommentAuditManager(
                List.of(new CommentAuditManager.NamedProvider("local", (content, deadline) -> {
                    entered.countDown();
                    try {
                        release.await(2, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    return new CommentAuditResult("local", "pass", "", "local-v1", "", 0, false);
                })),
                1
        );

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<CommentAuditManager.AuditOutcome> first = pool.submit(() ->
                    busyManager.check("first", Duration.ofSeconds(2), Duration.ofMillis(100), null));
            assertTrue(entered.await(1, TimeUnit.SECONDS));

            CommentAuditManager.AuditOutcome second = busyManager.check(
                    "second", Duration.ofSeconds(1), Duration.ofMillis(100), null);
            assertFalse(second.isPassed());
            assertEquals(CommentConstants.REASON_BUSY_RETRY_LATER, second.failureReason());

            release.countDown();
            assertTrue(first.get(2, TimeUnit.SECONDS).isPassed());
        }

        // 2. 超时返回 audit_timeout
        CommentAuditManager timeoutManager = new CommentAuditManager(
                List.of(new CommentAuditManager.NamedProvider("http", (content, deadline) -> {
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        return new CommentAuditResult("http", "error", "", "", "request_cancelled", 0, true);
                    }
                    return new CommentAuditResult("http", "pass", "", "", "", 0, false);
                })),
                4
        );
        CommentAuditManager.AuditOutcome timedOut = timeoutManager.check(
                "slow", Duration.ofMillis(60), Duration.ZERO, null);
        assertEquals(CommentConstants.REASON_AUDIT_TIMEOUT, timedOut.failureReason());

        // 3. 多路审核任一拒绝立即返回 content_rejected
        CommentAuditManager rejectManager = new CommentAuditManager(
                List.of(
                        new CommentAuditManager.NamedProvider("local", (content, deadline) ->
                                new CommentAuditResult("local", "reject", "r1", "", "blocked", 1, false)),
                        new CommentAuditManager.NamedProvider("http", (content, deadline) -> {
                            try {
                                Thread.sleep(500);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                            }
                            return new CommentAuditResult("http", "error", "", "", "request_cancelled", 0, false);
                        })
                ),
                4
        );
        CommentAuditManager.AuditOutcome rejected = rejectManager.check(
                "bad", Duration.ofSeconds(2), Duration.ZERO, null);
        assertEquals(CommentConstants.REASON_CONTENT_REJECTED, rejected.failureReason());
        assertEquals(2, rejected.results().size());
    }

    @Test
    void shouldInvokeExternalHttpAuditViaRestClientAndMapTimeout() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audit/pass", exchange -> {
            byte[] resp = "{\"decision\":\"pass\",\"request_id\":\"req-1\",\"model_version\":\"v2\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.createContext("/audit/slow", exchange -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] resp = "{\"decision\":\"pass\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            CommunityPostProperties props = new CommunityPostProperties();
            props.getComments().getAudit().getHttp().setEndpoint("http://127.0.0.1:" + port + "/audit/pass");
            props.getComments().getAudit().getHttp().setApiKey("secret-key");
            props.getComments().getAudit().getHttp().setTimeoutMs(1000);

            HttpCommentAuditProvider provider = new HttpCommentAuditProvider(props, new ObjectMapper());
            CommentAuditResult passed = provider.check("合规正文", Instant.now().plusSeconds(2));
            assertEquals("pass", passed.decision());
            assertEquals("req-1", passed.requestId());
            assertEquals("v2", passed.modelVersion());

            // 超时场景必须准确标记 timedOut=true 且 reason=audit_timeout
            props.getComments().getAudit().getHttp().setEndpoint("http://127.0.0.1:" + port + "/audit/slow");
            props.getComments().getAudit().getHttp().setTimeoutMs(80);
            CommentAuditResult timedOut = provider.check("慢审核", Instant.now().plusMillis(80));
            assertEquals("error", timedOut.decision());
            assertTrue(timedOut.timedOut());
            assertEquals("audit_timeout", timedOut.reason());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void shouldNormalizeContentAndComputeFrozenHtmlEscapedRequestHashes() {
        assertEquals("你好\n世界", CommentContentRules.normalizeContent("  你好\r\n世界 \t ", 100));
        assertEquals(CommentConstants.REASON_INVALID_CONTENT,
                assertThrows(BusinessException.class, () -> CommentContentRules.normalizeContent("   \n\t  ", 100)).getReason());
        assertEquals(CommentConstants.REASON_INVALID_CONTENT,
                assertThrows(BusinessException.class, () -> CommentContentRules.normalizeContent("abc\u0000def", 100)).getReason());
        assertEquals(CommentConstants.REASON_INVALID_CONTENT,
                assertThrows(BusinessException.class, () -> CommentContentRules.normalizeContent("123456", 5)).getReason());

        String h1 = CommentContentRules.anonymousRequestHash(10L, 0L, "hello", false);
        String h1Same = CommentContentRules.requestHashV1(10L, 0L, "hello");
        String h1Anon = CommentContentRules.anonymousRequestHash(10L, 0L, "hello", true);
        String h1DiffContent = CommentContentRules.anonymousRequestHash(10L, 0L, "hello!", false);

        assertEquals(h1, h1Same);
        assertEquals(64, h1.length());
        assertNotEquals(h1, h1Anon);
        assertNotEquals(h1, h1DiffContent);

        // 冻结契约：校验 < > & 经 \u003c / \u003e / \u0026 HTML 转义后的确定性 SHA-256 摘要
        String htmlHash = CommentContentRules.requestHashV1(42L, 0L, "a<b&c>d");
        assertEquals(64, htmlHash.length());
        assertEquals(htmlHash, CommentContentRules.anonymousRequestHash(42L, 0L, "a<b&c>d", false));
    }
}
