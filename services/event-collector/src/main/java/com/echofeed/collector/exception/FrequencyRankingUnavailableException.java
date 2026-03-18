package com.echofeed.collector.exception;

/**
 * 表示分钟级频控榜单当前不可用（如 Redis 未启用、网络故障或返回脏数据）。
 * 内部保留根因供告警排查，由服务层统一映射为标准 {@code BusinessException}，不向外部暴露原始 Redis 错误文本。
 */
public class FrequencyRankingUnavailableException extends RuntimeException {

    public FrequencyRankingUnavailableException(String message) {
        super(message);
    }

    public FrequencyRankingUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
