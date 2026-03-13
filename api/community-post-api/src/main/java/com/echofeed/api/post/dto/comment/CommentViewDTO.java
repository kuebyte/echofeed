package com.echofeed.api.post.dto.comment;

import io.github.kuebyte.base.core.json.JsonStringId;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单条评论前端展示视图 DTO（覆盖发现流与精选流完整展示字段，并支持扩展字段无损透传）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommentViewDTO {

    /**
     * 匿名评论编号（非空时输出）
     */
    @JsonProperty("anonymousNo")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private String anonymousNo;

    /**
     * 评论主键 ID
     */
    @JsonProperty("id")
    @JsonStringId
    private Long id;

    /**
     * 所属帖子 ID
     */
    @JsonProperty("postId")
    @JsonStringId
    private Long postId;

    /**
     * 父评论 ID（根评论为 0）
     */
    @JsonProperty("parentId")
    @JsonStringId
    private Long parentId;

    /**
     * 根评论 ID
     */
    @JsonProperty("rootId")
    @JsonStringId
    private Long rootId;

    /**
     * 评论层级（1=一级评论，2=二级回复）
     */
    @JsonProperty("level")
    private int level;

    /**
     * 业务场景名称
     */
    @JsonProperty("scene")
    @Builder.Default
    private String scene = "";

    /**
     * 评论作者展示信息
     */
    @JsonProperty("author")
    private CommentAuthorDTO author;

    /**
     * 评论正文内容
     */
    @JsonProperty("content")
    @Builder.Default
    private String content = "";

    /**
     * 创建时间戳（Unix 秒）
     */
    @JsonProperty("createdAt")
    private long createdAt;

    /**
     * 发布生效时间戳（Unix 秒）
     */
    @JsonProperty("publishedAt")
    private long publishedAt;

    /**
     * 点赞数
     */
    @JsonProperty("likeCount")
    private long likeCount;

    /**
     * 当前查看用户是否已点赞
     */
    @JsonProperty("likedByMe")
    private boolean likedByMe;

    /**
     * 直接回复数
     */
    @JsonProperty("directReplyCount")
    private long directReplyCount;

    /**
     * 全部回复数
     */
    @JsonProperty("replyCount")
    private long replyCount;

    /**
     * 是否已置顶
     */
    @JsonProperty("isPinned")
    private boolean pinned;

    /**
     * 是否热评
     */
    @JsonProperty("isHot")
    private boolean hot;

    /**
     * 是否精选评论
     */
    @JsonProperty("isFeatured")
    private boolean featured;

    /**
     * 当前用户是否可删除
     */
    @JsonProperty("canDelete")
    private boolean canDelete;

    /**
     * 当前用户是否可回复
     */
    @JsonProperty("canReply")
    private boolean canReply;

    /**
     * 当前用户是否可置顶
     */
    @JsonProperty("canPin")
    private boolean canPin;

    /**
     * 被回复目标信息（二级回复存在）
     */
    @JsonProperty("replyTo")
    private CommentReplyToDTO replyTo;

    /**
     * 二级回复预览分页窗口
     */
    @JsonProperty("repliesPreview")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private CommentPageDTO repliesPreview;

    /**
     * 是否为当前用户本人发表
     */
    @JsonProperty("isMine")
    private boolean mine;

    /**
     * 是否匿名评论
     */
    @JsonProperty("isAnonymous")
    private boolean anonymous;

    /**
     * 评论状态（如 published / pending / deleted）
     */
    @JsonProperty("status")
    @Builder.Default
    private String status = "";

    /**
     * 评论可见性（如 public / author_only）
     */
    @JsonProperty("visibility")
    @Builder.Default
    private String visibility = "";

    /**
     * 当前用户是否允许点赞
     */
    @JsonProperty("canLike")
    private boolean canLike;

    /**
     * 扩展字段容器
     */
    @JsonIgnore
    @Builder.Default
    private Map<String, Object> extraFields = new LinkedHashMap<>();

    @JsonAnyGetter
    public Map<String, Object> any() {
        return extraFields == null ? Collections.emptyMap() : extraFields;
    }

    @JsonAnySetter
    public void putExtraField(String key, Object value) {
        if (this.extraFields == null) {
            this.extraFields = new LinkedHashMap<>();
        }
        this.extraFields.put(key, value);
    }
}
