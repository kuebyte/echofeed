package com.echofeed.account.constant;

/**
 * 用户中心静态常量定义（发号业务标签、Redis 键前缀、查询上限与格式正则）。
 */
public final class AccountConstants {

    /**
     * Leaf-Segment 发号业务标签（与 id_segments 表及 account-service.yaml 严格一致）
     */
    public static final String BIZ_TAG_USER = "user_id";
    public static final String BIZ_TAG_SPACE = "space_id";
    public static final String BIZ_TAG_USER_SPACE = "user_space_id";

    /**
     * 批量查询单次最大 ID 数量上限
     */
    public static final int MAX_BATCH_QUERY_SIZE = 200;

    /**
     * 默认分页参数与分页上限
     */
    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;

    /**
     * 默认 Redis 键前缀（与存量 Redis 键契约保持完全一致）
     */
    public static final String DEFAULT_PROFILE_KEY_PREFIX = "account:user:profile:";
    public static final String DEFAULT_JWT_BLACKLIST_KEY_PREFIX = "account:jwt:blacklist:";

    /**
     * 默认注册自动加入空间 slug
     */
    public static final String DEFAULT_SPACE_SLUG = "public-square";

    /**
     * OAuth2 Bearer 令牌响应类型标识
     */
    public static final String TOKEN_TYPE_BEARER = "Bearer";

    /**
     * BCrypt 单密码最大有效字节数（UTF-8）
     */
    public static final int BCRYPT_MAX_PASSWORD_BYTES = 72;

    /**
     * 用户名格式正则：3-64 位字母、数字、下划线、点或短横线
     */
    public static final String USERNAME_REGEX = "^[a-zA-Z0-9_.-]{3,64}$";

    /**
     * 空间 slug 严格格式正则：2-64 位，首尾为字母或数字，中间允许短横线
     */
    public static final String SPACE_SLUG_REGEX = "^[a-z0-9][a-z0-9-]{0,62}[a-z0-9]$";

    /**
     * 非空白文本校验正则（用于可选局部更新字段，允许 null 但拒绝纯空白）
     */
    public static final String NON_BLANK_TEXT_REGEX = ".*\\S.*";

    /**
     * 空间可见性枚举正则（严格匹配 public 或 private）
     */
    public static final String SPACE_VISIBILITY_REGEX = "^(public|private)$";

    /**
     * 创建空间时可选可见性正则（允许空串回退为 public，或显式指定 public / private）
     */
    public static final String OPTIONAL_SPACE_VISIBILITY_REGEX = "^(|public|private)$";

    private AccountConstants() {
    }
}
