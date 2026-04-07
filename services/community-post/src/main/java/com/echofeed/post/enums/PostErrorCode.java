package com.echofeed.post.enums;

import io.github.kuebyte.base.core.exception.IErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * community-post 统一业务错误码枚举（实现 {@link IErrorCode}，严格保持既有业务码与 HTTP 状态码契约）。
 */
@Getter
@RequiredArgsConstructor
public enum PostErrorCode implements IErrorCode {

    // -------- 通用（1xx 段） --------
    SUCCESS(0, HttpStatus.OK.value(), "请求成功", ""),
    PARAM_INVALID(100, HttpStatus.BAD_REQUEST.value(), "参数错误", "invalid_params"),
    UN_LOGIN(101, HttpStatus.UNAUTHORIZED.value(), "未登录", "unauthorized"),
    UNAUTHORIZED(102, HttpStatus.FORBIDDEN.value(), "未授权", "forbidden"),
    SYSTEM_ERROR(103, HttpStatus.INTERNAL_SERVER_ERROR.value(), "系统错误", "internal_error"),
    DATABASE_ERROR(104, HttpStatus.INTERNAL_SERVER_ERROR.value(), "数据库错误", "database_error"),
    RATE_LIMITED(429, HttpStatus.TOO_MANY_REQUESTS.value(), "操作过于频繁，请稍后再试", "rate_limited"),

    // -------- Post 模块（20010xxx 段） --------
    POST_NOT_FOUND(20010001, HttpStatus.NOT_FOUND.value(), "帖子不存在或已被删除", ""),
    POST_TITLE_TOO_LONG(20010002, HttpStatus.BAD_REQUEST.value(), "标题超长", ""),
    POST_CONTENT_TOO_LONG(20010003, HttpStatus.BAD_REQUEST.value(), "正文超长", ""),
    POST_IMAGES_TOO_MANY(20010004, HttpStatus.BAD_REQUEST.value(), "图片数量超出 9 张上限", ""),
    POST_TAGS_TOO_MANY(20010005, HttpStatus.BAD_REQUEST.value(), "标签数量超过 3 个", ""),
    POST_TAGS_SAME_CATEGORY(20010006, HttpStatus.BAD_REQUEST.value(), "同一分类下只能选择 1 个标签", ""),
    POST_TAG_DISABLED(20010007, HttpStatus.BAD_REQUEST.value(), "包含已停用或已删除的标签", ""),
    POST_COVER_INVALID(20010008, HttpStatus.BAD_REQUEST.value(), "封面字段组合非法", ""),
    POST_BASE_LIKE_OUT_OF_RANGE(20010009, HttpStatus.BAD_REQUEST.value(), "基础点赞数须在 0~99", ""),
    POST_ALREADY_DELETED(20010010, HttpStatus.OK.value(), "帖子已被删除，不可再操作", ""),
    POST_CANNOT_PIN(20010011, HttpStatus.OK.value(), "帖子不可置顶（下架/已删）", ""),
    POST_INVALID_STATUS(20010012, HttpStatus.OK.value(), "帖子状态不允许此操作", ""),
    POST_UNPUBLISH_REASON_INVALID(20010013, HttpStatus.BAD_REQUEST.value(), "下架原因不在允许范围内", ""),
    POST_CONTENT_SOURCE_INVALID(20010014, HttpStatus.BAD_REQUEST.value(), "内容来源不在允许范围内", ""),
    POST_BASE_LIKE_IMMUTABLE(20010021, HttpStatus.BAD_REQUEST.value(), "编辑时不可修改基础点赞数", ""),
    POST_TARGET_AUDIENCE_INVALID(20010022, HttpStatus.BAD_REQUEST.value(), "投放对象不在允许范围内", ""),
    POST_TYPE_INVALID(20010023, HttpStatus.BAD_REQUEST.value(), "帖子类型不在允许范围内", ""),
    POST_IMAGE_MEDIA_REQUIRED(20010024, HttpStatus.BAD_REQUEST.value(), "图片帖需要上传图片（image_urls 或 media）", ""),
    POST_TEXT_COVER_URL_REQUIRED(20010025, HttpStatus.BAD_REQUEST.value(), "文字帖需要提供封面（cover_url）", ""),
    POST_VIDEO_URL_REQUIRED(20010026, HttpStatus.BAD_REQUEST.value(), "视频帖需要提供视频地址（video_url）", ""),
    POST_VIDEO_COVER_URL_REQUIRED(20010027, HttpStatus.BAD_REQUEST.value(), "视频帖需要提供封面（cover_url）", ""),
    POST_COVER_BG_COLOR_FORMAT(20010028, HttpStatus.BAD_REQUEST.value(), "封面背景色格式错误，须为 #RRGGBB（如 #FF5733）", ""),
    POST_PUBLISH_MODE_INVALID(20010029, HttpStatus.BAD_REQUEST.value(), "发布方式不正确", ""),
    POST_SCHEDULED_AT_REQUIRED(20010030, HttpStatus.BAD_REQUEST.value(), "定时发布时间不能为空", ""),
    POST_SCHEDULED_AT_INVALID(20010031, HttpStatus.BAD_REQUEST.value(), "定时发布时间格式不正确，请传入 Unix 秒", ""),
    POST_SCHEDULED_AT_TOO_SOON(20010032, HttpStatus.BAD_REQUEST.value(), "发布时间必须晚于当前时间 10 分钟", ""),
    POST_SCHEDULE_NOT_ALLOWED(20010033, HttpStatus.OK.value(), "当前帖子状态不支持定时发布", ""),
    POST_SCHEDULE_CONFLICT(20010034, HttpStatus.OK.value(), "帖子预约状态已变化，请刷新后重试", ""),
    POST_SCHEDULED_NOT_EDITABLE(20010035, HttpStatus.OK.value(), "定时发布失败的帖子不可编辑", ""),
    SCENE_PIN_CONFLICT(20010036, HttpStatus.OK.value(), "请先取消原置顶，再更换类型或结束时间", ""),

    // -------- Tag 模块（20020xxx 段） --------
    TAG_CATEGORY_NOT_FOUND(20020001, HttpStatus.NOT_FOUND.value(), "标签分类不存在", ""),
    TAG_CATEGORY_NAME_EXISTS(20020002, HttpStatus.BAD_REQUEST.value(), "分类名称已存在", ""),
    TAG_CATEGORY_NAME_TOO_LONG(20020003, HttpStatus.BAD_REQUEST.value(), "分类名称超长（≤20 字）", ""),
    TAG_NOT_FOUND(20020005, HttpStatus.NOT_FOUND.value(), "标签不存在", ""),
    TAG_NAME_EXISTS(20020006, HttpStatus.BAD_REQUEST.value(), "同分类下标签名称已存在", ""),
    TAG_NAME_TOO_LONG(20020007, HttpStatus.BAD_REQUEST.value(), "标签名称超长（>6 字）", ""),
    TAG_NAME_REQUIRED(20020008, HttpStatus.BAD_REQUEST.value(), "标签名称必填", ""),
    TAG_ACTION_INVALID(20020010, HttpStatus.BAD_REQUEST.value(), "操作类型非法", ""),
    TAG_CANNOT_DELETE(20020011, HttpStatus.BAD_REQUEST.value(), "标签已被帖子使用，不可删除", ""),
    TAG_CATEGORY_TARGET_AUDIENCE(20020012, HttpStatus.BAD_REQUEST.value(), "分类投放对象不在允许范围内", ""),
    TAG_TARGET_AUDIENCE(20020013, HttpStatus.BAD_REQUEST.value(), "标签投放对象不在允许范围内", ""),
    TAG_IN_USE_CANNOT_EDIT(20020014, HttpStatus.BAD_REQUEST.value(), "标签已被帖子使用，不可编辑", ""),

    // -------- Like 模块（20030xxx 段） --------
    LIKE_POST_NOT_FOUND(20030001, HttpStatus.NOT_FOUND.value(), "帖子不存在或已删除", ""),
    LIKE_POST_NOT_PUBLISHED(20030002, HttpStatus.BAD_REQUEST.value(), "帖子未发布，不可点赞", ""),
    LIKE_BATCH_IDS_REQUIRED(20030003, HttpStatus.BAD_REQUEST.value(), "post_ids 必填且不超过 50 个", ""),
    LIKE_USER_ID_REQUIRED(20030004, HttpStatus.BAD_REQUEST.value(), "缺少用户标识", ""),

    // -------- Clue 模块（20040xxx 段） --------
    CLUE_INTENT_TAGS_REQUIRED(20040001, HttpStatus.BAD_REQUEST.value(), "意向标签必填", ""),
    CLUE_DESCRIPTION_INVALID(20040002, HttpStatus.BAD_REQUEST.value(), "描述非法（空或超过长度上限）", ""),
    CLUE_IMAGES_TOO_MANY(20040003, HttpStatus.BAD_REQUEST.value(), "图片数量超出上限", ""),
    CLUE_CONTACT_TYPE_INVALID(20040004, HttpStatus.BAD_REQUEST.value(), "联系方式类型非法", ""),
    CLUE_CONTACT_VALUE_EMPTY(20040005, HttpStatus.BAD_REQUEST.value(), "联系方式内容不能为空", ""),
    CLUE_CONTENT_SOURCE(20040006, HttpStatus.BAD_REQUEST.value(), "内容来源不在允许范围内", ""),
    CLUE_NOT_FOUND(20040007, HttpStatus.NOT_FOUND.value(), "线索不存在", ""),
    CLUE_STATUS_INVALID(20040008, HttpStatus.BAD_REQUEST.value(), "状态值非法", ""),
    CLUE_STATUS_TRANSITION(20040009, HttpStatus.BAD_REQUEST.value(), "状态不可逆，不允许此变更", ""),
    CLUE_AUTHOR_NAME_TOO_LONG(20040010, HttpStatus.BAD_REQUEST.value(), "作者姓名超长（≤50 字）", ""),
    CLUE_SPACE_NAME_TOO_LONG(20040011, HttpStatus.BAD_REQUEST.value(), "空间名称超长（≤100 字）", ""),

    // -------- Dict 模块（20050xxx 段） --------
    META_DICT_TYPE_INVALID(20050001, HttpStatus.BAD_REQUEST.value(), "字典类型未注册", ""),
    META_DICT_TYPES_REQUIRED(20050002, HttpStatus.BAD_REQUEST.value(), "字典类型列表缺失或为空", ""),

    // -------- Feed 模块（20060xxx 段） --------
    FEED_REBUILD_FAILED(20060001, HttpStatus.INTERNAL_SERVER_ERROR.value(), "Feed 全量重建失败", ""),

    // -------- TemplateGroup 模块（20070xxx 段） --------
    TEMPLATE_GROUP_NOT_FOUND(20070001, HttpStatus.NOT_FOUND.value(), "模板组不存在或已被删除", ""),
    TEMPLATE_GROUP_NAME_DUPLICATE(20070002, HttpStatus.BAD_REQUEST.value(), "模板组名称已存在", ""),
    TEMPLATE_GROUP_ENABLED(20070003, HttpStatus.BAD_REQUEST.value(), "启用中的模板组不可删除", ""),
    TEMPLATE_GROUP_NAME_EMPTY(20070004, HttpStatus.BAD_REQUEST.value(), "模板组名称不能为空", ""),
    TEMPLATE_GROUP_NAME_TOO_LONG(20070005, HttpStatus.BAD_REQUEST.value(), "模板组名称超长（≤20 字）", ""),
    TEMPLATE_GROUP_INVALID_AUDIENCE(20070006, HttpStatus.BAD_REQUEST.value(), "投放对象不在允许范围内", ""),
    TEMPLATE_GROUP_INVALID_STATUS(20070007, HttpStatus.BAD_REQUEST.value(), "模板组状态不在允许范围内", ""),
    TEMPLATE_GROUP_ITEMS_EMPTY(20070008, HttpStatus.BAD_REQUEST.value(), "模板素材不能为空", ""),
    TEMPLATE_GROUP_ITEM_URL_EMPTY(20070009, HttpStatus.BAD_REQUEST.value(), "模板素材图片URL不能为空", ""),
    TEMPLATE_GROUP_ITEM_URL_TOO_LONG(20070010, HttpStatus.BAD_REQUEST.value(), "模板素材图片URL超长", ""),
    TEMPLATE_GROUP_LIMIT_EXCEEDED(20070011, HttpStatus.BAD_REQUEST.value(), "模板组数量已达上限（最多 20 个）", "");

    private final int code;
    private final int httpStatus;
    private final String message;
    private final String reason;
}
