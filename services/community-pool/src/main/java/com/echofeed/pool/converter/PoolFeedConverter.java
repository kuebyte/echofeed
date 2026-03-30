package com.echofeed.pool.converter;

import com.echofeed.api.pool.dto.RankedPostItemDTO;
import com.echofeed.pool.service.FeedRankingEngine.RankCandidate;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * 内容池 Feed 排序投影到 OpenFeign 强类型 DTO 的 MapStruct 编译期转换器。
 */
@Mapper(componentModel = "spring")
public interface PoolFeedConverter {

    /**
     * 将精排候选投影与最终得分转换为对外强类型 {@link RankedPostItemDTO}。
     */
    @Mapping(target = "title", expression = "java(nonNull(candidate.title()))")
    @Mapping(target = "summary", expression = "java(nonNull(candidate.summary()))")
    @Mapping(target = "cover", expression = "java(nonNull(candidate.cover()))")
    @Mapping(target = "coverUrl", expression = "java(nonNull(candidate.coverUrl()))")
    @Mapping(target = "videoUrl", expression = "java(nonNull(candidate.videoUrl()))")
    @Mapping(target = "authorName", expression = "java(nonNull(candidate.authorName()))")
    @Mapping(target = "spaceName", expression = "java(nonNull(candidate.spaceName()))")
    @Mapping(target = "tags", expression = "java(candidate.tags() != null ? candidate.tags() : \"[]\")")
    @Mapping(target = "pinned", expression = "java(candidate.isEffectivelyPinned(nowUnix))")
    @Mapping(target = "score", source = "finalScore")
    RankedPostItemDTO toRankedPostItem(RankCandidate candidate, double finalScore, long nowUnix);

    default String nonNull(String value) {
        return value != null ? value : "";
    }
}
