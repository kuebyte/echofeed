package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.id.IdGenerator;
import com.echofeed.post.common.FlexibleTimeParser;
import com.echofeed.post.common.SqlLikeUtils;
import com.echofeed.post.constant.ClueConstants;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.converter.ClueConverter;
import com.echofeed.post.dto.clue.ListCluesReqDTO;
import com.echofeed.post.dto.clue.SubmitClueReqDTO;
import com.echofeed.post.entity.ClueEntity;
import com.echofeed.post.enums.ClueContactType;
import com.echofeed.post.enums.ClueStatus;
import com.echofeed.post.enums.ContentSource;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.manager.PostTransactionHelper;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.mapper.ClueMapper;
import com.echofeed.post.vo.clue.ClueDetailVO;
import com.echofeed.post.vo.clue.ClueSummaryVO;
import com.echofeed.post.vo.common.PageListVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 社区投稿与选题线索服务：严守事务边界，{@link AccountManager#getSpaceName(long)} 远程 RPC 全部前置到事务外执行。
 */
@Service
public class ClueService {

    private final ClueMapper clueMapper;
    private final IdGenerator idGenerator;
    private final AccountManager accountManager;
    private final PostTransactionHelper txHelper;
    private final ClueConverter clueConverter;

    @Autowired
    public ClueService(
            ClueMapper clueMapper,
            IdGenerator idGenerator,
            AccountManager accountManager,
            PostTransactionHelper txHelper,
            ClueConverter clueConverter
    ) {
        this.clueMapper = clueMapper;
        this.idGenerator = idGenerator;
        this.accountManager = accountManager;
        this.txHelper = txHelper;
        this.clueConverter = clueConverter;
    }

    /**
     * 供单元测试简化构造。
     */
    public ClueService(
            ClueMapper clueMapper,
            IdGenerator idGenerator,
            AccountManager accountManager
    ) {
        this(clueMapper, idGenerator, accountManager, PostTransactionHelper.noOp(), ClueConverter.INSTANCE);
    }

    /**
     * C 端提交投稿线索：空间名称补全（Feign RPC）严格置于数据库事务之外，缩短数据库连接占用时长。
     */
    public long submitClue(SubmitClueReqDTO req, long sourceUserId, long primarySpaceId) {
        if (sourceUserId <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "缺少有效的 user_id");
        }
        if (req == null || req.getIntentTags() == null || req.getIntentTags().isEmpty()) {
            throw new BusinessException(PostErrorCode.CLUE_INTENT_TAGS_REQUIRED);
        }
        String description = req.getDescription() != null ? req.getDescription().trim() : "";
        if (description.isEmpty() || PostConstants.codePointCount(description) > ClueConstants.DESCRIPTION_MAX_LEN) {
            throw new BusinessException(PostErrorCode.CLUE_DESCRIPTION_INVALID);
        }
        List<String> images = req.getImages() != null ? req.getImages() : List.of();
        if (images.size() > ClueConstants.IMAGES_MAX_COUNT) {
            throw new BusinessException(PostErrorCode.CLUE_IMAGES_TOO_MANY);
        }
        if (!ClueContactType.isValid(req.getContactType())) {
            throw new BusinessException(PostErrorCode.CLUE_CONTACT_TYPE_INVALID);
        }
        String contactVal = req.getContactValue() != null ? req.getContactValue().trim() : "";
        if (contactVal.isEmpty() || contactVal.length() > ClueConstants.CONTACT_VALUE_MAX_LEN) {
            throw new BusinessException(PostErrorCode.CLUE_CONTACT_VALUE_EMPTY);
        }
        int contentSource = req.getContentSource() == 0 ? ContentSource.CREATOR.getCode() : req.getContentSource();
        if (!ContentSource.isValid(contentSource)) {
            throw new BusinessException(PostErrorCode.CLUE_CONTENT_SOURCE);
        }
        String authorName = req.getAuthorName() != null ? req.getAuthorName().trim() : "";
        if (PostConstants.codePointCount(authorName) > ClueConstants.AUTHOR_NAME_MAX_LEN) {
            throw new BusinessException(PostErrorCode.CLUE_AUTHOR_NAME_TOO_LONG);
        }

        // 在开启数据库事务前完成外部空间名 RPC 补全，避免事务内持锁等待远程网络 I/O
        String spaceName = req.getSpaceName() != null ? req.getSpaceName().trim() : "";
        if (spaceName.isEmpty() && primarySpaceId > 0L) {
            spaceName = accountManager.getSpaceName(primarySpaceId);
        }
        if (PostConstants.codePointCount(spaceName) > ClueConstants.SPACE_NAME_MAX_LEN) {
            throw new BusinessException(PostErrorCode.CLUE_SPACE_NAME_TOO_LONG);
        }

        final String resolvedSpaceName = spaceName;
        return txHelper.execute(() -> {
            long now = Instant.now().getEpochSecond();
            long clueId = idGenerator.nextId(PostConstants.BIZ_TAG_CLUE);

            ClueEntity entity = new ClueEntity();
            entity.setId(clueId);
            entity.setIntentTags(req.getIntentTags());
            entity.setDescription(description);
            entity.setImages(images);
            entity.setContactType((short) req.getContactType());
            entity.setContactValue(contactVal);
            entity.setStatus((short) ClueStatus.PENDING.getCode());
            entity.setOperator(req.getOperator() != null ? req.getOperator().trim() : "");
            entity.setContentSource((short) contentSource);
            entity.setSourceUserId(sourceUserId);
            entity.setAuthorName(authorName);
            entity.setSpaceName(resolvedSpaceName);
            entity.setAnonymousEnabled(Boolean.TRUE.equals(req.getAnonymousEnabled()));
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);

            clueMapper.insert(entity);
            return clueId;
        });
    }

    public PageListVO<ClueSummaryVO> listClues(ListCluesReqDTO req) {
        int page = (req != null && req.getPage() > 0) ? req.getPage() : 1;
        int pageSize = (req != null && req.getPageSize() > 0) ? Math.min(req.getPageSize(), 100) : 20;
        Integer status = req != null ? req.getStatus() : null;
        if (status != null && !ClueStatus.isValid(status)) {
            throw new BusinessException(PostErrorCode.CLUE_STATUS_INVALID);
        }
        Long startSec = parseTimeOrNull(req != null ? req.getStartTime() : null, false);
        Long endSec = parseTimeOrNull(req != null ? req.getEndTime() : null, true);
        String authorName = req != null ? SqlLikeUtils.escapeLike(req.getAuthorName()) : null;
        String spaceName = req != null ? SqlLikeUtils.escapeLike(req.getSpaceName()) : null;
        String description = req != null ? SqlLikeUtils.escapeLike(req.getDescription()) : null;
        List<Long> directions = req != null ? req.getContentDirection() : null;

        IPage<ClueEntity> pageResult = clueMapper.selectAdminPage(
                new Page<>(page, pageSize), status, startSec, endSec, authorName, spaceName, description, directions);
        if (pageResult == null || pageResult.getTotal() == 0L) {
            return PageListVO.empty();
        }
        List<ClueEntity> records = pageResult.getRecords();
        if (records == null || records.isEmpty()) {
            return PageListVO.of(List.of(), pageResult.getTotal());
        }
        List<ClueSummaryVO> list = records.stream().map(clueConverter::toSummaryVO).toList();
        return PageListVO.of(list, pageResult.getTotal());
    }

    public ClueDetailVO getDetail(long clueId) {
        if (clueId <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "线索 ID 必须为正整数");
        }
        ClueEntity entity = clueMapper.selectById(clueId);
        if (entity == null) {
            throw new BusinessException(PostErrorCode.CLUE_NOT_FOUND);
        }
        return clueConverter.toDetailVO(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(long clueId, int newStatus, long operatorId, String operatorName, String note) {
        if (clueId <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "线索 ID 必须为正整数");
        }
        if (!ClueStatus.isValid(newStatus)) {
            throw new BusinessException(PostErrorCode.CLUE_STATUS_INVALID);
        }
        ClueEntity entity = clueMapper.selectById(clueId);
        if (entity == null) {
            throw new BusinessException(PostErrorCode.CLUE_NOT_FOUND);
        }
        int current = entity.getStatus() != null ? entity.getStatus() : ClueStatus.PENDING.getCode();
        if (!ClueStatus.canTransition(current, newStatus)) {
            throw new BusinessException(PostErrorCode.CLUE_STATUS_TRANSITION);
        }
        entity.setStatus((short) newStatus);
        if (operatorId > 0L) {
            entity.setOperatorId(operatorId);
        }
        if (operatorName != null && !operatorName.isBlank()) {
            entity.setOperator(operatorName.trim());
        }
        if (note != null) {
            entity.setOperatorNote(note);
        }
        entity.setUpdatedAt(Instant.now().getEpochSecond());
        clueMapper.updateById(entity);
    }

    /**
     * 查询线索已关联的帖子 ID（供线索转帖幂等重放使用）。
     */
    public Long findLinkedPostId(long clueId) {
        ClueEntity entity = clueMapper.selectById(clueId);
        return entity != null ? entity.getLinkedPostId() : null;
    }

    /**
     * 线索转帖成功后持久化关联帖子 ID（仅当未绑定时生效）。
     */
    public boolean bindLinkedPostIfAbsent(long clueId, long postId) {
        long now = Instant.now().getEpochSecond();
        return clueMapper.update(null, new LambdaUpdateWrapper<ClueEntity>()
                .eq(ClueEntity::getId, clueId)
                .isNull(ClueEntity::getLinkedPostId)
                .set(ClueEntity::getLinkedPostId, postId)
                .set(ClueEntity::getUpdatedAt, now)) > 0;
    }

    private static Long parseTimeOrNull(String raw, boolean endOfDay) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        OffsetDateTime parsed = endOfDay ? FlexibleTimeParser.parseEndTime(raw) : FlexibleTimeParser.parseFlexible(raw);
        if (parsed == null) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "时间格式非法: " + raw);
        }
        return parsed.toEpochSecond();
    }
}
