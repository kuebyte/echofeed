package com.echofeed.post.comment.vo;

/**
 * 站内互动提醒行为者视图联合类型（实名返回 {@link RealReminderActorVO}，匿名返回严格白名单 {@link AnonymousReminderActorVO}）。
 */
public sealed interface CommentReminderActorVO permits RealReminderActorVO, AnonymousReminderActorVO {

    String getDisplayName();
}
