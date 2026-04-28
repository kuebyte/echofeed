package com.echofeed.gateway.model;

import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.vo.PostAuthorVO;
import com.echofeed.gateway.vo.PostTagVO;
import lombok.Data;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 帖子正排投影内部模型（承载 community-pool 正排索引与 community-post 批量详情聚合字段）。
 */
@Data
public class PostProjection {

    private Boolean canDelete;
    private Boolean canReply;
    private Boolean canPin;
    private Boolean anonymousEnabled;
    private Boolean commentsEnabled;
    private PostAuthorVO author;
    private Boolean self;
    private long id;
    private long postId;
    private String title = "";
    private int coverType;
    private String coverImageUrl;
    private int coverRatio;
    private String coverTemplateId;
    private String coverBackgroundColor;
    private String summary = "";
    private String content = "";
    private int contentSource;
    private List<Integer> targetAudience = new ArrayList<>();
    private String sourceSpace = "";
    private long sourceSpaceId;
    private String sourceSpaceName = "";
    private String sourceAuthor = "";
    private String sourceAuthorAvatar = "";
    private String sourceAuthorName = "";
    private List<PostTagVO> tags = new ArrayList<>();
    private int postType;
    private List<String> images = new ArrayList<>();
    private String videoUrl = "";
    private int videoDuration;
    private Boolean liked;

    private long publishTime;
    private long publishedAt;
    private long updatedAt;
    private String status = CommunityConstants.POST_STATUS_OFFLINE;
    private int baseLikeCount;
    private int realLikeCount;
    private int uv;
    private int exposureCount;
    private boolean pinned;
    private boolean featured;
    private String pinType = "";
    private long pinExpireAt;
    private int validView;
    private int finishReadCount;

    /**
     * 标记当前投影的置顶状态已由多场景置顶 v2 权威结果覆盖。
     */
    private boolean scenePinResolved;

    /**
     * 判断帖子在指定时刻是否处于有效置顶期。
     */
    public boolean isPinnedAt(Instant now) {
        if (!pinned) {
            return false;
        }
        return pinExpireAt == 0L || now.getEpochSecond() < pinExpireAt;
    }

    /**
     * 判断帖子是否处于在线在架状态。
     */
    public boolean isOnline() {
        return CommunityConstants.POST_STATUS_ONLINE.equals(status);
    }

    /**
     * 用于排序决胜的有效时间戳（优先 updatedAt，回退 publishTime）。
     */
    public long sortTime() {
        return updatedAt > 0L ? updatedAt : publishTime;
    }
}
