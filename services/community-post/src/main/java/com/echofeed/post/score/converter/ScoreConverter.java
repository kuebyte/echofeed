package com.echofeed.post.score.converter;

import com.echofeed.post.score.entity.ScoreContentFeatureRow;
import com.echofeed.post.score.entity.ScoreCreatorMonthSnapshotEntity;
import com.echofeed.post.score.entity.ScoreLedgerViewRow;
import com.echofeed.post.score.entity.ScoreSpaceMonthSnapshotEntity;
import com.echofeed.post.score.vo.CreatorScoreItemVO;
import com.echofeed.post.score.vo.RankedSpaceVO;
import com.echofeed.post.score.vo.ScoreContentFeatureVO;
import com.echofeed.post.score.vo.SpaceMonthlyItemVO;
import com.echofeed.post.score.vo.SpaceRecordVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

/**
 * 贡献积分与月度榜单 MapStruct 转换器（编译期生成零反射代码，严格隔离 Entity/Row 与对外 VO）。
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface ScoreConverter {

    ScoreConverter INSTANCE = Mappers.getMapper(ScoreConverter.class);

    /**
     * 将空间月度快照实体转换为 C 端贡献榜 Top 3 视图。
     */
    @Mapping(target = "rank", expression = "java(entity.getRank() != null ? entity.getRank() : 0)")
    @Mapping(target = "spaceId", expression = "java(entity.getSpaceId() != null ? entity.getSpaceId() : 0L)")
    @Mapping(target = "spaceName", expression = "java(entity.getSpaceName() != null ? entity.getSpaceName() : \"\")")
    @Mapping(target = "score", expression = "java(entity.getTotalPoints() != null ? entity.getTotalPoints() : 0)")
    @Mapping(target = "creatorCount", expression = "java(entity.getContributorCount() != null ? entity.getContributorCount() : 0)")
    RankedSpaceVO toRankedSpaceVO(ScoreSpaceMonthSnapshotEntity entity);

    /**
     * 将创作者月度快照实体与页内位次转换为 C 端空间明细创作者条目视图。
     */
    @Mapping(target = "rank", source = "rank")
    @Mapping(target = "creatorId", expression = "java(entity != null && entity.getUserId() != null ? entity.getUserId() : 0L)")
    @Mapping(target = "creatorName", expression = "java(entity != null && entity.getUserName() != null ? entity.getUserName() : \"\")")
    @Mapping(target = "score", expression = "java(entity != null && entity.getPoints() != null ? entity.getPoints() : 0)")
    CreatorScoreItemVO toCreatorScoreItemVO(ScoreCreatorMonthSnapshotEntity entity, int rank);

    /**
     * 将空间月度快照实体转换为管理端月度汇总行视图。
     */
    @Mapping(target = "rank", source = "rank")
    @Mapping(target = "spaceId", expression = "java(entity.getSpaceId() != null ? entity.getSpaceId() : 0L)")
    @Mapping(target = "spaceName", expression = "java(entity.getSpaceName() != null ? entity.getSpaceName() : \"\")")
    @Mapping(target = "totalPoints", expression = "java(entity.getTotalPoints() != null ? entity.getTotalPoints() : 0)")
    @Mapping(target = "postBase", expression = "java(entity.getPostBase() != null ? entity.getPostBase() : 0)")
    @Mapping(target = "postFeatured", expression = "java(entity.getPostFeatured() != null ? entity.getPostFeatured() : 0)")
    @Mapping(target = "commentBase", expression = "java(entity.getCommentBase() != null ? entity.getCommentBase() : 0)")
    @Mapping(target = "commentFeatured", expression = "java(entity.getCommentFeatured() != null ? entity.getCommentFeatured() : 0)")
    @Mapping(target = "contributorCount", expression = "java(entity.getContributorCount() != null ? entity.getContributorCount() : 0)")
    @Mapping(target = "featuredPostCount", expression = "java(entity.getFeaturedPostCount() != null ? entity.getFeaturedPostCount() : 0)")
    SpaceMonthlyItemVO toSpaceMonthlyItemVO(ScoreSpaceMonthSnapshotEntity entity);

    /**
     * 将月度账本联查投影行转换为管理端流水明细视图。
     */
    @Mapping(target = "id", expression = "java(row.getId() != null ? row.getId() : 0L)")
    @Mapping(target = "contentType", expression = "java(row.getContentType() != null ? row.getContentType() : (short) 0)")
    @Mapping(target = "contentId", expression = "java(row.getContentId() != null ? row.getContentId() : 0L)")
    @Mapping(target = "contentTitle", expression = "java(row.getContentTitle() != null ? row.getContentTitle() : \"\")")
    @Mapping(target = "source", expression = "java(com.echofeed.post.score.enums.ScoreSource.sourceCode(row.getSource() != null ? row.getSource() : 0))")
    @Mapping(target = "event", expression = "java(com.echofeed.post.score.enums.ScoreEvent.eventCode(row.getEvent() != null ? row.getEvent() : 0))")
    @Mapping(target = "delta", expression = "java(row.getDelta() != null ? row.getDelta() : 0)")
    @Mapping(target = "creatorId", expression = "java(row.getUserId() != null ? row.getUserId() : 0L)")
    @Mapping(target = "creatorName", expression = "java(row.getUserName() != null ? row.getUserName() : \"\")")
    @Mapping(target = "spaceId", expression = "java(row.getSpaceId() != null ? row.getSpaceId() : 0L)")
    @Mapping(target = "spaceName", expression = "java(row.getSpaceName() != null ? row.getSpaceName() : \"\")")
    @Mapping(target = "contentDeleted", expression = "java(row.isContentDeleted())")
    @Mapping(target = "attributedMonth", expression = "java(com.echofeed.post.score.util.ScoreTimeHelper.formatMonth(row.getAttributedMonth()))")
    @Mapping(target = "occurredAt", expression = "java(row.getOccurredAt() != null ? row.getOccurredAt().getEpochSecond() : 0L)")
    @Mapping(target = "originOccurredAt", expression = "java(row.getOriginOccurredAt() != null ? row.getOriginOccurredAt().getEpochSecond() : 0L)")
    SpaceRecordVO toSpaceRecordVO(ScoreLedgerViewRow row);

    /**
     * 将内容精选元数据只读投影转换为对外 VO。
     */
    @Mapping(target = "id", expression = "java(row.getId() != null ? row.getId() : 0L)")
    @Mapping(target = "featured", expression = "java(row.isFeatured())")
    @Mapping(target = "firstFeaturedAt", source = "firstFeaturedAt")
    @Mapping(target = "totalPoints", expression = "java(row.getTotalPoints() != null ? row.getTotalPoints() : 0)")
    ScoreContentFeatureVO toContentFeatureVO(ScoreContentFeatureRow row);
}
