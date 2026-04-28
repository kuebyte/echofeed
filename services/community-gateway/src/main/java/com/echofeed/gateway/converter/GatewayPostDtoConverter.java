package com.echofeed.gateway.converter;

import com.echofeed.api.post.dto.comment.CommentSummaryRequest;
import com.echofeed.api.post.dto.comment.CreateCommentRequest;
import com.echofeed.api.post.dto.comment.DeleteCommentRequest;
import com.echofeed.api.post.dto.comment.LikeCommentRequest;
import com.echofeed.api.post.dto.comment.MarkRemindersReadRequest;
import com.echofeed.api.post.dto.post.CreateOwnPostRequest;
import com.echofeed.api.post.dto.post.UpdateOwnPostRequest;
import com.echofeed.gateway.dto.CommentSummaryReqDTO;
import com.echofeed.gateway.dto.CreateCommentReqDTO;
import com.echofeed.gateway.dto.CreatePostReqDTO;
import com.echofeed.gateway.dto.DeleteCommentReqDTO;
import com.echofeed.gateway.dto.LikeCommentReqDTO;
import com.echofeed.gateway.dto.MarkRemindersReadReqDTO;
import com.echofeed.gateway.dto.UpdatePostReqDTO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 网关外部入参 DTO 到 {@code community-post-api} 声明式 Feign 请求 DTO 的 MapStruct 转换器。
 */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface GatewayPostDtoConverter {

    @Mapping(target = "extraFields", expression = "java(copyMap(dto.getExtraFields()))")
    CreateOwnPostRequest toCreateOwnPostRequest(CreatePostReqDTO dto);

    @Mapping(target = "id", source = "postId")
    @Mapping(target = "extraFields", expression = "java(copyMap(dto != null ? dto.getExtraFields() : null))")
    UpdateOwnPostRequest toUpdateOwnPostRequest(UpdatePostReqDTO dto, Long postId);

    @Mapping(target = "extraFields", expression = "java(copyMap(dto.getExtraFields()))")
    CreateCommentRequest toCreateCommentRequest(CreateCommentReqDTO dto);

    LikeCommentRequest toLikeCommentRequest(LikeCommentReqDTO dto);

    DeleteCommentRequest toDeleteCommentRequest(DeleteCommentReqDTO dto);

    CommentSummaryRequest toCommentSummaryRequest(CommentSummaryReqDTO dto);

    MarkRemindersReadRequest toMarkRemindersReadRequest(MarkRemindersReadReqDTO dto);

    @Named("copyMap")
    default Map<String, Object> copyMap(Map<String, Object> source) {
        return source != null ? new LinkedHashMap<>(source) : new LinkedHashMap<>();
    }
}
