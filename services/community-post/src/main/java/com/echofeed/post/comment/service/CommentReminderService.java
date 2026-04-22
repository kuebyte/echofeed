package com.echofeed.post.comment.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.dto.CommentActor;
import com.echofeed.post.comment.dto.CommentSettingsSnapshot;
import com.echofeed.post.comment.entity.projection.InteractionReminderProjection;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.echofeed.post.comment.manager.CommentSettingsManager;
import com.echofeed.post.comment.manager.CommentTransactionManager;
import com.echofeed.post.comment.mapper.InteractionReminderMapper;
import com.echofeed.post.comment.util.CommentAuthorPresenter;
import com.echofeed.post.comment.util.CommentContentRules;
import com.echofeed.post.comment.util.CommentCursorPayload;
import com.echofeed.post.comment.util.CommentCursorSigner;
import com.echofeed.post.comment.util.CommentRanking;
import com.echofeed.post.comment.util.CommentScope;
import com.echofeed.post.comment.util.CommentSortKey;
import com.echofeed.post.comment.vo.CommentReadAllVO;
import com.echofeed.post.comment.vo.CommentReadVO;
import com.echofeed.post.comment.vo.CommentReminderItemVO;
import com.echofeed.post.comment.vo.CommentReminderPageVO;
import com.echofeed.post.comment.vo.CommentUnreadVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 站内互动提醒服务：负责互动提醒游标分页、未读统计、按 ID 批标记已读与全部已读。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommentReminderService {

    private final InteractionReminderMapper reminderMapper;
    private final CommentCursorSigner cursorSigner;
    private final CommentSettingsManager settingsManager;
    private final CommentTransactionManager txManager;

    /**
     * 在 {@code REPEATABLE_READ} 快照事务内分页拉取当前用户的站内互动提醒及未读数。
     */
    public CommentReminderPageVO listReminders(CommentActor actor, String scene, String rawCursor) {
        int audience = CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        CommentSettingsSnapshot settings = settingsManager.settingsFor(scene);
        if (settings.sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        if (rawCursor != null && rawCursor.length() > CommentConstants.MAX_CURSOR_LEN) {
            throw CommentErrorCode.INVALID_CURSOR.toException();
        }

        Instant now = Instant.now();
        CommentScope scope = new CommentScope(actor.getId(), actor.getSpaceId(), scene, 0L, "reminders");
        long beforeId = 0L;
        CommentRanking ranking;
        if (rawCursor != null && !rawCursor.isEmpty()) {
            CommentCursorPayload decoded = cursorSigner.decodeCursor(rawCursor, scope, "reminders", 0L, now);
            if (!"after".equals(decoded.direction())) {
                throw CommentErrorCode.INVALID_CURSOR.toException();
            }
            beforeId = decoded.anchor().id();
            ranking = decoded.ranking();
        } else {
            long issued = now.getEpochSecond();
            long expires = now.plus(settings.cursorTtl()).getEpochSecond();
            ranking = new CommentRanking(
                    scope.actorId(), scope.spaceId(), scope.scene(), 0L, scope.purpose(),
                    0L, 0L, 0L, 0L, 0L, issued, expires
            );
        }

        long queryBeforeId = beforeId;
        ReminderSnapshot snapshot = txManager.executeRead(() -> {
            List<InteractionReminderProjection> rows = reminderMapper.selectReminderPage(
                    scene, actor.getId(), queryBeforeId, CommentConstants.REMINDER_PAGE_SIZE + 1, audience);
            long unread = reminderMapper.countUnread(scene, actor.getId());
            return new ReminderSnapshot(rows != null ? rows : List.of(), unread);
        });

        List<InteractionReminderProjection> rows = snapshot.rows();
        boolean hasMore = rows.size() > CommentConstants.REMINDER_PAGE_SIZE;
        List<InteractionReminderProjection> pageRows = hasMore
                ? rows.subList(0, CommentConstants.REMINDER_PAGE_SIZE)
                : rows;

        List<CommentReminderItemVO> items = new ArrayList<>(pageRows.size());
        for (InteractionReminderProjection row : pageRows) {
            items.add(toReminderItemVO(row));
        }

        CommentReminderPageVO page = new CommentReminderPageVO();
        page.setScene(scene);
        page.setUnreadCount(snapshot.unreadCount());
        page.setItems(items);
        page.setHasMore(hasMore);
        if (hasMore && !pageRows.isEmpty()) {
            InteractionReminderProjection last = pageRows.getLast();
            long createdAtSec = last.getCreatedAt() != null
                    ? last.getCreatedAt().toInstant(ZoneOffset.UTC).getEpochSecond()
                    : 0L;
            CommentSortKey anchor = new CommentSortKey(2, 0L, createdAtSec, last.getId());
            CommentCursorPayload nextPayload = new CommentCursorPayload(ranking, "reminders", 0L, "after", "", anchor);
            page.setNextCursor(cursorSigner.encodeCursor(nextPayload));
        }
        return page;
    }

    /**
     * 查询当前用户未读互动提醒数。
     */
    public CommentUnreadVO getUnreadCount(CommentActor actor, String scene) {
        CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        if (settingsManager.settingsFor(scene).sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        long unread = txManager.executeRead(() -> reminderMapper.countUnread(scene, actor.getId()));
        return new CommentUnreadVO(scene, unread);
    }

    /**
     * 批量标记指定互动提醒为已读，并返回变更条数与最新未读数。
     */
    public CommentReadVO markRemindersRead(CommentActor actor, String scene, List<Long> reminderIds) {
        CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        if (settingsManager.settingsFor(scene).sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        if (reminderIds == null || reminderIds.isEmpty() || reminderIds.size() > CommentConstants.MAX_READ_REMINDER_IDS) {
            throw CommentErrorCode.INVALID_ARGUMENT.toException();
        }
        List<Long> uniqueIds = new ArrayList<>(new LinkedHashSet<>(reminderIds));
        for (Long id : uniqueIds) {
            if (id == null || id <= 0L) {
                throw CommentErrorCode.INVALID_ARGUMENT.toException();
            }
        }

        Instant now = Instant.now();
        long readAtSec = now.getEpochSecond();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        long changed = txManager.executeWrite(() ->
                (long) reminderMapper.markReadByIds(scene, actor.getId(), uniqueIds, readAtSec, nowUtc));

        // 已读提交成功后再查未读数，若此刻查询失败返回 result_unknown 提醒前端刷新
        long unread;
        try {
            unread = txManager.executeRead(() -> reminderMapper.countUnread(scene, actor.getId()));
        } catch (BusinessException ex) {
            throw CommentErrorCode.RESULT_UNKNOWN.toException(ex);
        } catch (RuntimeException ex) {
            log.warn("互动提醒已读提交后刷新未读数失败 recipientId={}: {}", actor.getId(), ex.getMessage());
            throw CommentErrorCode.RESULT_UNKNOWN.toException(ex);
        }
        return new CommentReadVO(scene, changed, unread);
    }

    /**
     * 标记当前用户某场景下全部未读互动提醒为已读。
     */
    public CommentReadAllVO markAllRemindersRead(CommentActor actor, String scene) {
        CommentContentRules.resolveAudienceForScene(scene, actor.getRole());
        if (settingsManager.settingsFor(scene).sceneDisabled()) {
            throw CommentErrorCode.SCENE_DISABLED.toException();
        }
        Instant now = Instant.now();
        long readAtSec = now.getEpochSecond();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        long changed = txManager.executeWrite(() ->
                (long) reminderMapper.markReadAll(scene, actor.getId(), readAtSec, nowUtc));
        return new CommentReadAllVO(scene, changed, readAtSec);
    }

    private static CommentReminderItemVO toReminderItemVO(InteractionReminderProjection row) {
        CommentReminderItemVO vo = new CommentReminderItemVO();
        vo.setId(row.getId());
        vo.setScene(row.getScene() != null ? row.getScene() : "");
        vo.setType(row.getType() != null ? row.getType() : "");
        vo.setPostId(row.getPostId());
        vo.setRootCommentId(row.getRootCommentId());
        vo.setParentCommentId(row.getParentCommentId());
        vo.setTargetCommentId(row.getSourceCommentId());
        String actorName = row.getActorName() != null ? row.getActorName() : "";
        vo.setActor(CommentAuthorPresenter.presentReminderActor(
                row.isActorAnonymous(),
                row.getActorAnonymousNo(),
                actorName,
                CommentContentRules.avatarTextFromName(actorName)
        ));
        vo.setTargetExcerpt(row.getTargetExcerpt() != null ? row.getTargetExcerpt() : "");
        vo.setParentExcerpt(row.getParentExcerpt() != null ? row.getParentExcerpt() : "");
        vo.setCreatedAt(row.getCreatedAt() != null
                ? row.getCreatedAt().toInstant(ZoneOffset.UTC).getEpochSecond()
                : 0L);
        vo.setRead(row.getReadAt() != null && row.getReadAt() > 0L);
        vo.setTargetStatus(row.getTargetStatus() != null && !row.getTargetStatus().isEmpty()
                ? row.getTargetStatus()
                : CommentConstants.TARGET_UNAVAILABLE);
        return vo;
    }

    private record ReminderSnapshot(List<InteractionReminderProjection> rows, long unreadCount) {
    }
}
