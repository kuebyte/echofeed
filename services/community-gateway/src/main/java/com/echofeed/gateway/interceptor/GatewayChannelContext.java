package com.echofeed.gateway.interceptor;

/**
 * 基于 {@link ThreadLocal} 的单次请求频道准入上下文持有器，
 * 替代原 {@code HttpServletRequest.setAttribute} 透传，在拦截器 {@code afterCompletion} 自动清理。
 */
public final class GatewayChannelContext {

    private static final ThreadLocal<ChannelState> HOLDER = new ThreadLocal<>();

    private GatewayChannelContext() {
    }

    /**
     * 频道准入评估结果不可变快照。
     */
    public record ChannelState(
            int durationLockThresholdSeconds,
            boolean controlExempt,
            boolean commentsEnabled
    ) {
    }

    public static void set(int durationLockThresholdSeconds, boolean controlExempt, boolean commentsEnabled) {
        HOLDER.set(new ChannelState(durationLockThresholdSeconds, controlExempt, commentsEnabled));
    }

    public static ChannelState get() {
        return HOLDER.get();
    }

    public static boolean isCommentsEnabled() {
        ChannelState state = HOLDER.get();
        return state == null || state.commentsEnabled();
    }

    public static boolean isControlExempt() {
        ChannelState state = HOLDER.get();
        return state != null && state.controlExempt();
    }

    public static int getDurationLockThresholdSeconds() {
        ChannelState state = HOLDER.get();
        return state != null ? state.durationLockThresholdSeconds() : 0;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
