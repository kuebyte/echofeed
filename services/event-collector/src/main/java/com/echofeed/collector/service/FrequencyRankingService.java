package com.echofeed.collector.service;

import com.echofeed.collector.constant.FrequencyTimeWindow;
import com.echofeed.collector.enums.FrequencyDimension;
import com.echofeed.collector.exception.FrequencyRankingUnavailableException;
import com.echofeed.collector.manager.FrequencyRankingReader;
import com.echofeed.collector.vo.FrequencyRankEntryVO;
import com.echofeed.collector.vo.FrequencyRankingVO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.core.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * 分钟级频控 Top500 排行榜查询服务：
 * <ul>
 *     <li>显式传入 {@code minute}（{@code yyyyMMddHHmm}）时，严格校验其落在近 24 小时北京时间保留窗口内，非法/未来/超期抛出 400 {@link BusinessException}；</li>
 *     <li>省略 {@code minute} 时，优先查询当前自然分钟；若当前分钟暂无数据则自动回退上一自然分钟；均为空则返回当前分钟与空数组 {@code []}；</li>
 *     <li>Redis 不可用或返回脏数据时统一抛出 503 {@link BusinessException}，由全局异常处理器输出标准 {@code ApiResponse}。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FrequencyRankingService {

    private final FrequencyRankingReader reader;
    private final Clock clock;

    /**
     * 查询指定北京时间自然分钟与维度的 Top500 频控榜单。
     */
    public FrequencyRankingVO top500(String minuteParam, FrequencyDimension dimension) {
        Instant now = clock.instant();
        Instant currentMinuteStart = FrequencyTimeWindow.beijingMinuteStart(now);
        String trimmed = minuteParam != null ? minuteParam.trim() : "";

        if (trimmed.isEmpty()) {
            String currentMinute = FrequencyTimeWindow.formatMinute(currentMinuteStart);
            List<FrequencyRankEntryVO> items = queryOrThrow(currentMinute, dimension, false);
            if (!items.isEmpty()) {
                return new FrequencyRankingVO(currentMinute, items);
            }
            String prevMinute = FrequencyTimeWindow.formatMinute(currentMinuteStart.minus(Duration.ofMinutes(1)));
            List<FrequencyRankEntryVO> prevItems = queryOrThrow(prevMinute, dimension, true);
            if (!prevItems.isEmpty()) {
                return new FrequencyRankingVO(prevMinute, prevItems);
            }
            return new FrequencyRankingVO(currentMinute, Collections.emptyList());
        }

        // 显式 minute 须为合法北京时间 12 位分钟且落在近 24 小时保留窗口内（含当前分钟、不含未来分钟）
        if (!FrequencyTimeWindow.isWithinRetentionWindow(trimmed, now)) {
            throw BusinessException.badRequest("minute 参数无效，须为近 24 小时内的北京时间 yyyyMMddHHmm");
        }

        List<FrequencyRankEntryVO> items = queryOrThrow(trimmed, dimension, false);
        return new FrequencyRankingVO(trimmed, items);
    }

    private List<FrequencyRankEntryVO> queryOrThrow(String minute, FrequencyDimension dimension, boolean previousFallback) {
        try {
            if (reader == null) {
                throw new FrequencyRankingUnavailableException("频控榜单读取器未配置");
            }
            List<FrequencyRankEntryVO> result = reader.top500(minute, dimension);
            return result != null ? result : Collections.emptyList();
        } catch (FrequencyRankingUnavailableException ex) {
            log.warn("读取分钟级频控榜单失败: fallbackPrevious={}, minute={}, dimension={}",
                    previousFallback, minute, dimension);
            throw new BusinessException(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "分钟级频控榜单暂不可用",
                    "frequency_ranking_unavailable",
                    ex
            );
        } catch (Exception ex) {
            log.warn("读取分钟级频控榜单发生异常: fallbackPrevious={}, minute={}, dimension={}, err={}",
                    previousFallback, minute, dimension, ex.getMessage());
            throw new BusinessException(
                    ErrorCode.SERVICE_UNAVAILABLE,
                    "分钟级频控榜单暂不可用",
                    "frequency_ranking_unavailable",
                    ex
            );
        }
    }
}
