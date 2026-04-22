package com.echofeed.post.comment.manager;

import com.echofeed.post.config.DynamicPostConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * 本地评论敏感词审核提供方：实时读取 Nacos 原生动态热配置（敏感词列表与默认放行开关），无需外部网络即可开箱运行。
 */
@Component
@RequiredArgsConstructor
public class LocalCommentAuditProvider implements CommentAuditProvider {

    public static final String PROVIDER_NAME = "local";
    public static final String MODEL_VERSION = "local-v1";

    private final DynamicPostConfigService dynamicConfigService;

    @Override
    public CommentAuditResult check(String content, Instant deadline) {
        if (Thread.currentThread().isInterrupted()) {
            return new CommentAuditResult(PROVIDER_NAME, "error", "", "", "request_cancelled", 0, false);
        }
        if (deadline != null && Instant.now().isAfter(deadline)) {
            return new CommentAuditResult(PROVIDER_NAME, "error", "", "", "audit_timeout", 0, true);
        }

        boolean defaultAllow = dynamicConfigService == null || dynamicConfigService.isLocalAuditDefaultAllow();
        List<String> blockedWords = dynamicConfigService != null
                ? dynamicConfigService.getLocalAuditBlockedWords()
                : List.of();

        String normalized = content != null ? content.toLowerCase(Locale.ROOT) : "";
        if (blockedWords != null) {
            for (String raw : blockedWords) {
                if (raw == null) {
                    continue;
                }
                String word = raw.trim().toLowerCase(Locale.ROOT);
                if (word.isEmpty()) {
                    continue;
                }
                if (normalized.contains(word)) {
                    return new CommentAuditResult(
                            PROVIDER_NAME,
                            "reject",
                            "",
                            MODEL_VERSION,
                            "blocked_word",
                            0,
                            false
                    );
                }
            }
        }

        if (!defaultAllow) {
            return new CommentAuditResult(
                    PROVIDER_NAME,
                    "reject",
                    "",
                    MODEL_VERSION,
                    "default_deny",
                    0,
                    false
            );
        }

        return new CommentAuditResult(PROVIDER_NAME, "pass", "", MODEL_VERSION, "", 0, false);
    }
}
