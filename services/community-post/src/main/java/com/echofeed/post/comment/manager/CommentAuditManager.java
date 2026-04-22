package com.echofeed.post.comment.manager;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.config.CommunityPostProperties;
import com.echofeed.post.config.DynamicPostConfigService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 评论内容同步审核管理器：
 * <ul>
 *     <li>通过 JDK 21 原生 {@link Semaphore} 限制单实例在途审核并发度，满载立即返回 {@code busy_retry_later}；</li>
 *     <li>所有审核异步任务均提交至 Spring 托管的虚拟线程 {@link AsyncTaskExecutor}（自动透传 MDC 与用户上下文），
 *         绝不自建未托管虚拟线程池；</li>
 *     <li>严格捕获受控 {@link Exception}，严禁吞噬 JVM {@link Error}；所有派生任务退出后才归还并发槽位。</li>
 * </ul>
 */
@Slf4j
@Component
public class CommentAuditManager {

    private final DynamicPostConfigService dynamicConfigService;
    private final LocalCommentAuditProvider localProvider;
    private final HttpCommentAuditProvider httpProvider;
    private final List<NamedProvider> customProviders;
    private final Semaphore slots;
    private final AsyncTaskExecutor taskExecutor;

    @Autowired
    public CommentAuditManager(
            CommunityPostProperties properties,
            DynamicPostConfigService dynamicConfigService,
            LocalCommentAuditProvider localProvider,
            HttpCommentAuditProvider httpProvider,
            @Qualifier("commentVirtualTaskExecutor") AsyncTaskExecutor taskExecutor
    ) {
        int maxInflight = (properties != null && properties.getComments() != null
                && properties.getComments().getAudit() != null)
                ? properties.getComments().getAudit().getMaxInflightPerInstance()
                : 32;
        if (maxInflight <= 0) {
            maxInflight = 32;
        }
        this.dynamicConfigService = dynamicConfigService;
        this.localProvider = localProvider;
        this.httpProvider = httpProvider;
        this.customProviders = null;
        this.slots = new Semaphore(maxInflight);
        this.taskExecutor = taskExecutor != null ? taskExecutor : createManagedVirtualExecutor();
    }

    /**
     * 供单元测试构造固定提供方列表与自定义并发上限的审核管理器。
     */
    public CommentAuditManager(List<NamedProvider> providers, int maxInflight) {
        this.dynamicConfigService = null;
        this.localProvider = null;
        this.httpProvider = null;
        this.customProviders = providers != null ? List.copyOf(providers) : List.of();
        this.slots = new Semaphore(Math.max(maxInflight, 1));
        this.taskExecutor = createManagedVirtualExecutor();
    }

    /**
     * 执行同步审核并返回全部提供方的观测结果及失败原因码（通过时 {@code failureReason == null}）。
     */
    public AuditOutcome check(String content, Duration totalTimeout, Duration finalizeReserve, Instant requestDeadline) {
        if (totalTimeout == null || totalTimeout.isNegative() || totalTimeout.isZero()) {
            return new AuditOutcome(List.of(), CommentConstants.REASON_AUDIT_TIMEOUT);
        }
        Duration effectiveTotal = totalTimeout;
        if (requestDeadline != null) {
            Duration reserve = finalizeReserve != null && !finalizeReserve.isNegative() ? finalizeReserve : Duration.ZERO;
            Duration left = Duration.between(Instant.now(), requestDeadline).minus(reserve);
            if (left.isNegative() || left.isZero()) {
                return new AuditOutcome(List.of(), CommentConstants.REASON_AUDIT_TIMEOUT);
            }
            if (left.compareTo(effectiveTotal) < 0) {
                effectiveTotal = left;
            }
        }
        if (Thread.currentThread().isInterrupted()) {
            return new AuditOutcome(List.of(), CommentConstants.REASON_RESULT_UNKNOWN);
        }

        List<NamedProvider> activeProviders = resolveProviders();
        if (activeProviders.isEmpty()) {
            return new AuditOutcome(List.of(), CommentConstants.REASON_AUDIT_UNAVAILABLE);
        }

        if (!slots.tryAcquire()) {
            return new AuditOutcome(List.of(), CommentConstants.REASON_BUSY_RETRY_LATER);
        }

        if (activeProviders.size() == 1) {
            return executeSingleProvider(activeProviders.getFirst(), content, effectiveTotal);
        }
        return executeMultipleProviders(activeProviders, content, effectiveTotal);
    }

    /**
     * 单路提供方快速直调路径：使用 Spring 托管虚拟线程执行器 + {@link CompletableFuture#orTimeout} 超时控制。
     */
    private AuditOutcome executeSingleProvider(NamedProvider named, String content, Duration effectiveTotal) {
        Instant started = Instant.now();
        Instant deadline = started.plus(effectiveTotal);
        Future<CommentAuditResult> submitted = taskExecutor.submit(() -> {
            try {
                CommentAuditResult raw = invokeSafely(named.provider(), content, deadline);
                int latencyMs = (int) Math.max(0L, Duration.between(started, Instant.now()).toMillis());
                return raw.withProviderAndLatency(named.name(), latencyMs);
            } finally {
                slots.release();
            }
        });

        CompletableFuture<CommentAuditResult> waitFuture = CompletableFuture.supplyAsync(() -> {
            try {
                return submitted.get();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new CompletionException(ex);
            } catch (ExecutionException ex) {
                throw new CompletionException(ex.getCause());
            }
        }, taskExecutor).orTimeout(Math.max(1L, effectiveTotal.toMillis()), TimeUnit.MILLISECONDS);

        try {
            CommentAuditResult result = waitFuture.join();
            return evaluateSingleResult(named, result);
        } catch (CompletionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof TimeoutException) {
                submitted.cancel(true);
                CommentAuditResult timedOut = new CommentAuditResult(
                        named.name(), "error", "", "", "audit_timeout", 0, true);
                return new AuditOutcome(List.of(timedOut), CommentConstants.REASON_AUDIT_TIMEOUT);
            }
            if (cause instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                submitted.cancel(true);
                CommentAuditResult cancelled = new CommentAuditResult(
                        named.name(), "error", "", "", "request_cancelled", 0, false);
                return new AuditOutcome(List.of(cancelled), CommentConstants.REASON_RESULT_UNKNOWN);
            }
            submitted.cancel(true);
            CommentAuditResult failed = new CommentAuditResult(
                    named.name(), "error", "", "", "provider_unavailable", 0, false);
            return new AuditOutcome(List.of(failed), CommentConstants.REASON_AUDIT_UNAVAILABLE);
        }
    }

    private AuditOutcome evaluateSingleResult(NamedProvider named, CommentAuditResult result) {
        if (result == null) {
            return new AuditOutcome(
                    List.of(new CommentAuditResult(named.name(), "error", "", "", "provider_unavailable", 0, false)),
                    CommentConstants.REASON_AUDIT_UNAVAILABLE
            );
        }
        if ("pass".equals(result.decision())) {
            return new AuditOutcome(List.of(result), null);
        }
        if ("reject".equals(result.decision())) {
            return new AuditOutcome(List.of(result), CommentConstants.REASON_CONTENT_REJECTED);
        }
        if (result.timedOut()) {
            return new AuditOutcome(List.of(result), CommentConstants.REASON_AUDIT_TIMEOUT);
        }
        return new AuditOutcome(List.of(result), CommentConstants.REASON_AUDIT_UNAVAILABLE);
    }

    /**
     * 多路提供方并发审核路径：任一拒绝立即取消其余在途任务，全部退出后归还并发槽位。
     */
    private AuditOutcome executeMultipleProviders(List<NamedProvider> activeProviders, String content, Duration effectiveTotal) {
        int count = activeProviders.size();
        Instant started = Instant.now();
        Instant deadline = started.plus(effectiveTotal);
        LinkedBlockingQueue<Completion> doneQueue = new LinkedBlockingQueue<>(count);
        AtomicInteger activeTasks = new AtomicInteger(count);
        List<Future<?>> futures = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            int index = i;
            NamedProvider named = activeProviders.get(i);
            futures.add(taskExecutor.submit(() -> {
                try {
                    CommentAuditResult r = invokeSafely(named.provider(), content, deadline);
                    int latencyMs = (int) Math.max(0L, Duration.between(started, Instant.now()).toMillis());
                    doneQueue.offer(new Completion(index, r.withProviderAndLatency(named.name(), latencyMs)));
                } finally {
                    if (activeTasks.decrementAndGet() == 0) {
                        slots.release();
                    }
                }
            }));
        }

        CommentAuditResult[] results = new CommentAuditResult[count];
        boolean[] observed = new boolean[count];
        int received = 0;
        boolean timedOut = false;

        while (received < count) {
            long remainMs = Duration.between(Instant.now(), deadline).toMillis();
            if (remainMs <= 0L) {
                cancelAll(futures);
                String earlyReject = drainAndCheckReject(doneQueue, results, observed);
                if (earlyReject != null) {
                    return new AuditOutcome(
                            completeResults(activeProviders, results, observed, "cancelled_after_reject", false),
                            earlyReject
                    );
                }
                return new AuditOutcome(
                        completeResults(activeProviders, results, observed, "audit_timeout", true),
                        CommentConstants.REASON_AUDIT_TIMEOUT
                );
            }
            try {
                Completion comp = doneQueue.poll(remainMs, TimeUnit.MILLISECONDS);
                if (comp == null) {
                    cancelAll(futures);
                    String earlyReject = drainAndCheckReject(doneQueue, results, observed);
                    if (earlyReject != null) {
                        return new AuditOutcome(
                                completeResults(activeProviders, results, observed, "cancelled_after_reject", false),
                                earlyReject
                        );
                    }
                    return new AuditOutcome(
                            completeResults(activeProviders, results, observed, "audit_timeout", true),
                            CommentConstants.REASON_AUDIT_TIMEOUT
                    );
                }
                results[comp.index()] = comp.result();
                observed[comp.index()] = true;
                received++;
                if ("reject".equals(comp.result().decision())) {
                    cancelAll(futures);
                    drainObserved(doneQueue, results, observed);
                    return new AuditOutcome(
                            completeResults(activeProviders, results, observed, "cancelled_after_reject", false),
                            CommentConstants.REASON_CONTENT_REJECTED
                    );
                }
                if (comp.result().timedOut()) {
                    timedOut = true;
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                cancelAll(futures);
                drainObserved(doneQueue, results, observed);
                return new AuditOutcome(
                        completeResults(activeProviders, results, observed, "request_cancelled", false),
                        CommentConstants.REASON_RESULT_UNKNOWN
                );
            }
        }

        boolean allPassed = true;
        for (CommentAuditResult r : results) {
            if (r == null || !"pass".equals(r.decision())) {
                allPassed = false;
                break;
            }
        }
        if (allPassed) {
            return new AuditOutcome(completeResults(activeProviders, results, observed, "", false), null);
        }
        if (timedOut) {
            return new AuditOutcome(
                    completeResults(activeProviders, results, observed, "audit_timeout", true),
                    CommentConstants.REASON_AUDIT_TIMEOUT
            );
        }
        return new AuditOutcome(
                completeResults(activeProviders, results, observed, "provider_unavailable", false),
                CommentConstants.REASON_AUDIT_UNAVAILABLE
        );
    }

    private List<NamedProvider> resolveProviders() {
        if (customProviders != null) {
            return customProviders;
        }
        String mode = dynamicConfigService != null ? dynamicConfigService.getCommentAuditProvider() : "local";
        if ("http".equalsIgnoreCase(mode) && httpProvider != null) {
            return List.of(new NamedProvider(HttpCommentAuditProvider.PROVIDER_NAME, httpProvider));
        }
        if (localProvider != null) {
            return List.of(new NamedProvider(LocalCommentAuditProvider.PROVIDER_NAME, localProvider));
        }
        return List.of();
    }

    private static CommentAuditResult invokeSafely(CommentAuditProvider provider, String content, Instant deadline) {
        if (provider == null) {
            return new CommentAuditResult("", "error", "", "", "provider_unavailable", 0, false);
        }
        try {
            CommentAuditResult res = provider.check(content, deadline);
            return res != null ? res : new CommentAuditResult("", "error", "", "", "provider_unavailable", 0, false);
        } catch (Exception ex) {
            log.warn("评论审核提供方执行异常: {}", ex.getMessage());
            return new CommentAuditResult("", "error", "", "", "provider_unavailable", 0, false);
        }
    }

    private static AsyncTaskExecutor createManagedVirtualExecutor() {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("comment-audit-vt-");
        executor.setVirtualThreads(true);
        executor.setTaskTerminationTimeout(15_000L);
        return executor;
    }

    private static void cancelAll(List<Future<?>> futures) {
        for (Future<?> f : futures) {
            f.cancel(true);
        }
    }

    private static void drainObserved(
            LinkedBlockingQueue<Completion> doneQueue,
            CommentAuditResult[] results,
            boolean[] observed
    ) {
        Completion c;
        while ((c = doneQueue.poll()) != null) {
            results[c.index()] = c.result();
            observed[c.index()] = true;
        }
    }

    private static String drainAndCheckReject(
            LinkedBlockingQueue<Completion> doneQueue,
            CommentAuditResult[] results,
            boolean[] observed
    ) {
        Completion c;
        String rejectReason = null;
        while ((c = doneQueue.poll()) != null) {
            results[c.index()] = c.result();
            observed[c.index()] = true;
            if ("reject".equals(c.result().decision())) {
                rejectReason = CommentConstants.REASON_CONTENT_REJECTED;
            }
        }
        return rejectReason;
    }

    private static List<CommentAuditResult> completeResults(
            List<NamedProvider> providers,
            CommentAuditResult[] results,
            boolean[] observed,
            String missingReason,
            boolean timedOut
    ) {
        List<CommentAuditResult> out = new ArrayList<>(providers.size());
        for (int i = 0; i < providers.size(); i++) {
            if (!observed[i] || results[i] == null) {
                out.add(new CommentAuditResult(
                        providers.get(i).name(),
                        "error",
                        "",
                        "",
                        missingReason,
                        0,
                        timedOut
                ));
            } else if ("cancelled_after_reject".equals(missingReason)
                    && "error".equals(results[i].decision())
                    && "request_cancelled".equals(results[i].reason())) {
                out.add(results[i].withReason(missingReason));
            } else {
                out.add(results[i]);
            }
        }
        return out;
    }

    /**
     * 命名审核提供方配置项。
     */
    public record NamedProvider(String name, CommentAuditProvider provider) {
    }

    /**
     * 单次审核聚合结论。
     */
    public record AuditOutcome(List<CommentAuditResult> results, String failureReason) {
        public boolean isPassed() {
            return failureReason == null || failureReason.isEmpty();
        }
    }

    private record Completion(int index, CommentAuditResult result) {
    }
}
