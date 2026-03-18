package com.echofeed.collector.manager;

import com.echofeed.collector.enums.FrequencyDimension;
import com.echofeed.collector.vo.FrequencyRankEntryVO;

import java.util.List;

/**
 * 分钟级频控 Top500 排行榜读取抽象。
 */
public interface FrequencyRankingReader {

    /**
     * 查询指定北京时间自然分钟与维度的上报频次 TopN 榜单。
     *
     * @param minute    北京时间分钟字符串（yyyyMMddHHmm）
     * @param dimension 统计维度（UID 或 DEVICE_ID）
     * @return 按上报次数降序排列的榜单列表（空榜返回空列表）
     */
    List<FrequencyRankEntryVO> top500(String minute, FrequencyDimension dimension);
}
