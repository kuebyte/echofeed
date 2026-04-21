package com.echofeed.post.comment.converter;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.entity.CommentAdminLogEntity;
import com.echofeed.post.comment.entity.CommentAuditRecordEntity;
import com.echofeed.post.comment.entity.CommentEntity;
import com.echofeed.post.comment.entity.CommentSceneSettingEntity;
import com.echofeed.post.comment.entity.projection.AdminCommentProjection;
import com.echofeed.post.comment.vo.AdminAuditItemVO;
import com.echofeed.post.comment.vo.AdminCommentDetailVO;
import com.echofeed.post.comment.vo.AdminCommentItemVO;
import com.echofeed.post.comment.vo.AdminOperationItemVO;
import com.echofeed.post.comment.vo.CommentAdminPageVO;
import com.echofeed.post.comment.vo.CommentPageVO;
import com.echofeed.post.comment.vo.SceneSettingMutationVO;
import com.echofeed.post.comment.vo.SceneSettingVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;
import org.mapstruct.factory.Mappers;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * 评论子域 MapStruct 编译期零反射对象转换器。
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface CommentConverter {

    CommentConverter INSTANCE = Mappers.getMapper(CommentConverter.class);

    /**
     * 将评论分页视图拷贝为管理端单帖分页响应 VO 基础字段。
     */
    @Mapping(target = "postId", ignore = true)
    @Mapping(target = "pinnedCommentId", ignore = true)
    @Mapping(target = "publicCommentCount", ignore = true)
    @Mapping(target = "publicRootCount", ignore = true)
    CommentAdminPageVO toAdminPageBase(CommentPageVO source);

    /**
     * 将管理端评论列表项 VO 拷贝为评论详情 VO（免除 25 行手工 setter 拷贝）。
     */
    @Mapping(target = "auditRecords", ignore = true)
    @Mapping(target = "recentOperations", ignore = true)
    AdminCommentDetailVO toAdminDetailBase(AdminCommentItemVO source);

    /**
     * 将审核记录实体转换为管理端审核记录展示项 VO。
     */
    @Mapping(target = "provider", expression = "java(nonNull(entity.getProvider()))")
    @Mapping(target = "result", expression = "java(nonNull(entity.getResult()))")
    @Mapping(target = "reasonCode", expression = "java(nonNull(entity.getReasonCode()))")
    @Mapping(target = "policyVersion", expression = "java(nonNull(entity.getPolicyVersion()))")
    @Mapping(target = "createdAt", expression = "java(toUtcInstant(entity.getCreatedAt()))")
    AdminAuditItemVO toAdminAuditItemVO(CommentAuditRecordEntity entity);

    /**
     * 将管理操作日志实体转换为基础操作项 VO（JSONB 状态由服务层通过注入的 ObjectMapper 解析）。
     */
    @Mapping(target = "id", expression = "java(unboxLong(entity.getId()))")
    @Mapping(target = "action", expression = "java(normalizeLogAction(entity))")
    @Mapping(target = "operatorId", expression = "java(unboxLong(entity.getOperatorId()))")
    @Mapping(target = "operatorName", expression = "java(nonNull(entity.getOperatorName()))")
    @Mapping(target = "oldPinnedCommentId", expression = "java(unboxLong(entity.getOldPinnedId()))")
    @Mapping(target = "newPinnedCommentId", expression = "java(unboxLong(entity.getNewPinnedId()))")
    @Mapping(target = "createdAt", expression = "java(toUtcInstant(entity.getCreatedAt()))")
    @Mapping(target = "beforeState", ignore = true)
    @Mapping(target = "afterState", ignore = true)
    AdminOperationItemVO toAdminOperationItemBase(CommentAdminLogEntity entity);

    /**
     * 将场景配置实体转换为查询响应 VO。
     */
    @Mapping(target = "scene", expression = "java(nonNull(entity.getScene()))")
    @Mapping(target = "enabled", expression = "java(Boolean.TRUE.equals(entity.getEnabled()))")
    @Mapping(target = "newAnonymousEnabled", expression = "java(Boolean.TRUE.equals(entity.getNewAnonymousEnabled()))")
    @Mapping(target = "anonymousFirstEnabledAt", expression = "java(toInstant(entity.getAnonymousFirstEnabledAt()))")
    @Mapping(target = "version", expression = "java(unboxLong(entity.getVersion()))")
    @Mapping(target = "updatedAt", expression = "java(toUtcInstant(entity.getUpdatedAt()))")
    @Mapping(target = "operatorName", ignore = true)
    SceneSettingVO toSceneSettingVO(CommentSceneSettingEntity entity);

    /**
     * 将场景配置实体转换为变更响应 VO。
     */
    @Mapping(target = "scene", expression = "java(nonNull(entity.getScene()))")
    @Mapping(target = "enabled", expression = "java(Boolean.TRUE.equals(entity.getEnabled()))")
    @Mapping(target = "newAnonymousEnabled", expression = "java(Boolean.TRUE.equals(entity.getNewAnonymousEnabled()))")
    @Mapping(target = "anonymousFirstEnabledAt", expression = "java(toInstant(entity.getAnonymousFirstEnabledAt()))")
    @Mapping(target = "version", expression = "java(unboxLong(entity.getVersion()))")
    @Mapping(target = "updatedAt", expression = "java(toUtcInstant(entity.getUpdatedAt()))")
    @Mapping(target = "operationId", ignore = true)
    SceneSettingMutationVO toSceneSettingMutationVO(CommentSceneSettingEntity entity);

    /**
     * 将管理端评论联查投影映射为基础评论项 VO（场景状态与可执行动作列表由服务层填充）。
     */
    @Mapping(target = "id", expression = "java(unboxLong(c(row).getId()))")
    @Mapping(target = "parentId", expression = "java(unboxLong(c(row).getParentId()))")
    @Mapping(target = "rootId", expression = "java(unboxLong(c(row).getRootId()))")
    @Mapping(target = "level", expression = "java(unboxInt(c(row).getLevel()))")
    @Mapping(target = "content", expression = "java(nonNull(c(row).getContent()))")
    @Mapping(target = "authorName", expression = "java(nonNull(c(row).getAuthorName()))")
    @Mapping(target = "userId", expression = "java(unboxLong(c(row).getAuthorId()))")
    @Mapping(target = "spaceId", expression = "java(unboxLong(c(row).getAuthorSpaceId()))")
    @Mapping(target = "spaceName", expression = "java(nonNull(c(row).getAuthorSpaceName()))")
    @Mapping(target = "postId", expression = "java(unboxLong(c(row).getPostId()))")
    @Mapping(target = "postTitle", expression = "java(nonNull(row.getPostTitle()))")
    @Mapping(target = "likeCount", source = "likeCount")
    @Mapping(target = "pinnedCommentId", source = "pinnedId")
    @Mapping(target = "pinned", expression = "java(unboxLong(c(row).getId()) > 0L && unboxLong(c(row).getId()) == row.getPinnedId())")
    @Mapping(target = "hot", expression = "java(unboxLong(c(row).getId()) > 0L && unboxLong(c(row).getId()) == row.getHotId())")
    @Mapping(target = "createdAt", expression = "java(toUtcInstant(c(row).getCreatedAt()))")
    @Mapping(target = "latestOperatorName", expression = "java(nonNull(row.getLatestOperatorName()))")
    @Mapping(target = "latestOperatedAt", expression = "java(toUtcInstant(row.getLatestOperatedAt()))")
    @Mapping(target = "manageVersion", expression = "java(unboxLong(c(row).getManageVersion()))")
    @Mapping(target = "anonymous", expression = "java(Boolean.TRUE.equals(c(row).getAnonymous()))")
    @Mapping(target = "anonymousNo", expression = "java(c(row).getAnonymousNo() != null ? Long.toString(c(row).getAnonymousNo()) : \"\")")
    @Mapping(target = "featured", expression = "java(Boolean.TRUE.equals(c(row).getFeatured()))")
    @Mapping(target = "firstFeaturedAt", expression = "java(c(row).getFirstFeaturedAt() != null ? c(row).getFirstFeaturedAt().toEpochSecond() : null)")
    @Mapping(target = "totalPoints", source = "totalPoints")
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "allowedActions", ignore = true)
    @Mapping(target = "realAuthor", ignore = true)
    AdminCommentItemVO toAdminCommentItemBase(AdminCommentProjection row);

    default CommentEntity c(AdminCommentProjection row) {
        return (row != null && row.getComment() != null) ? row.getComment() : new CommentEntity();
    }

    default String nonNull(String s) {
        return s != null ? s : "";
    }

    default long unboxLong(Long v) {
        return v != null ? v : 0L;
    }

    default int unboxInt(Integer v) {
        return v != null ? v : 0;
    }

    default Instant toUtcInstant(LocalDateTime ldt) {
        return ldt != null ? ldt.toInstant(ZoneOffset.UTC) : null;
    }

    default Instant toInstant(OffsetDateTime odt) {
        return odt != null ? odt.toInstant() : null;
    }

    default String normalizeLogAction(CommentAdminLogEntity entity) {
        if (entity == null || entity.getAction() == null) {
            return "";
        }
        String action = entity.getAction();
        if (CommentConstants.LOG_ACTION_LEGACY_PIN.equals(action)) {
            long newId = unboxLong(entity.getNewPinnedId());
            return newId == 0L ? "unpin" : "pin";
        }
        return action;
    }
}
