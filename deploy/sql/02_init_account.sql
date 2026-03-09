-- =============================================================================
-- 02_init_account.sql
-- 账号与空间服务（account）数据库基线 DDL 与演示种子数据（幂等，可重复执行）
--
-- 说明：
--   1. 归属 account-service 微服务独占，与社区核心库 community 物理隔离。
--   2. 包含 4 张表：id_segments、users、spaces、user_spaces。
--   3. 全量语句采用 IF NOT EXISTS / ON CONFLICT DO NOTHING，可安全重复执行。
-- =============================================================================

\connect account

BEGIN;

-- =============================================================================
-- 1. id_segments（account-service 独立 Leaf-Segment 号段表）
-- =============================================================================
CREATE TABLE IF NOT EXISTS id_segments (
    biz_tag     VARCHAR(128) PRIMARY KEY,
    max_id      BIGINT       NOT NULL DEFAULT 0,
    step        BIGINT       NOT NULL DEFAULT 1000,
    description VARCHAR(256) NOT NULL DEFAULT '',
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_account_id_segments_step CHECK (step > 1)
);

COMMENT ON TABLE  id_segments             IS 'Leaf-Segment 分布式发号段表（account-service 独立物理隔离实例）';
COMMENT ON COLUMN id_segments.biz_tag     IS '业务标签主键，如 user_id / space_id';
COMMENT ON COLUMN id_segments.max_id      IS '当前已分配号段的最大值（初始预留至 100000 避让演示种子 ID）';
COMMENT ON COLUMN id_segments.step        IS '默认单次申请步长，必须大于 1，默认 1000';
COMMENT ON COLUMN id_segments.description IS '业务用途描述';
COMMENT ON COLUMN id_segments.created_at  IS '创建时间（UTC）';
COMMENT ON COLUMN id_segments.updated_at  IS '最后更新时间（UTC）';

CREATE INDEX IF NOT EXISTS idx_account_id_segments_updated_at
    ON id_segments (updated_at);

-- =============================================================================
-- 2. users（通用社区用户账号与资料表）
-- =============================================================================
CREATE TABLE IF NOT EXISTS users (
    id            BIGINT       PRIMARY KEY,
    username      VARCHAR(64)  NOT NULL UNIQUE,
    email         VARCHAR(128) UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    nickname      VARCHAR(64)  NOT NULL,
    avatar_url    VARCHAR(512) NOT NULL DEFAULT '',
    bio           VARCHAR(256) NOT NULL DEFAULT '',
    role          VARCHAR(32)  NOT NULL DEFAULT 'user',
    status        SMALLINT     NOT NULL DEFAULT 1,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_users_role   CHECK (role IN ('user', 'creator', 'admin')),
    CONSTRAINT chk_users_status CHECK (status IN (1, 2))
);

COMMENT ON TABLE  users               IS '社区用户账号与基础资料表';
COMMENT ON COLUMN users.id            IS '用户主键 ID（由 base-id-starter biz_tag=user_id 生成）';
COMMENT ON COLUMN users.username      IS '登录用户名（全局唯一）';
COMMENT ON COLUMN users.email         IS '绑定邮箱（可选，非空时全局唯一）';
COMMENT ON COLUMN users.password_hash IS 'bcrypt 密码哈希值';
COMMENT ON COLUMN users.nickname      IS '用户展示昵称';
COMMENT ON COLUMN users.avatar_url    IS '用户头像 URL';
COMMENT ON COLUMN users.bio           IS '个人简介';
COMMENT ON COLUMN users.role          IS 'RBAC 角色：user=普通成员、creator=创作者、admin=管理员';
COMMENT ON COLUMN users.status        IS '账号状态：1=正常、2=封禁';
COMMENT ON COLUMN users.created_at    IS '创建时间';
COMMENT ON COLUMN users.updated_at    IS '最后更新时间';

CREATE INDEX IF NOT EXISTS idx_users_role_status
    ON users (role, status);

CREATE INDEX IF NOT EXISTS idx_users_created_at
    ON users (created_at DESC);

-- =============================================================================
-- 3. spaces（空间 / 圈子表，泛化自组织概念）
-- =============================================================================
CREATE TABLE IF NOT EXISTS spaces (
    id          BIGINT       PRIMARY KEY,
    name        VARCHAR(128) NOT NULL,
    slug        VARCHAR(64)  NOT NULL UNIQUE,
    description VARCHAR(512) NOT NULL DEFAULT '',
    avatar_url  VARCHAR(512) NOT NULL DEFAULT '',
    visibility  VARCHAR(16)  NOT NULL DEFAULT 'public',
    status      SMALLINT     NOT NULL DEFAULT 1,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_spaces_visibility CHECK (visibility IN ('public', 'private')),
    CONSTRAINT chk_spaces_status     CHECK (status IN (0, 1))
);

COMMENT ON TABLE  spaces             IS '社区空间 / 圈子表（支持多圈子与租户归属）';
COMMENT ON COLUMN spaces.id          IS '空间主键 ID（由 base-id-starter biz_tag=space_id 生成）';
COMMENT ON COLUMN spaces.name        IS '空间展示名称';
COMMENT ON COLUMN spaces.slug        IS '空间唯一路由标识（URL 友好）';
COMMENT ON COLUMN spaces.description IS '空间简介';
COMMENT ON COLUMN spaces.avatar_url  IS '空间图标 URL';
COMMENT ON COLUMN spaces.visibility  IS '可见性：public=公开、private=私密';
COMMENT ON COLUMN spaces.status      IS '空间状态：1=正常、0=停用';
COMMENT ON COLUMN spaces.created_at  IS '创建时间';
COMMENT ON COLUMN spaces.updated_at  IS '最后更新时间';

CREATE INDEX IF NOT EXISTS idx_spaces_visibility_status
    ON spaces (visibility, status);

CREATE INDEX IF NOT EXISTS idx_spaces_created_at
    ON spaces (created_at DESC);

-- =============================================================================
-- 4. user_spaces（用户与空间成员关系表）
-- =============================================================================
CREATE TABLE IF NOT EXISTS user_spaces (
    id          BIGINT      GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    user_id     BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    space_id    BIGINT      NOT NULL REFERENCES spaces (id) ON DELETE CASCADE,
    member_role VARCHAR(32) NOT NULL DEFAULT 'member',
    joined_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_user_spaces_user_space UNIQUE (user_id, space_id),
    CONSTRAINT chk_user_spaces_role      CHECK (member_role IN ('owner', 'moderator', 'member'))
);

COMMENT ON TABLE  user_spaces             IS '用户与空间/圈子多对多成员关系表';
COMMENT ON COLUMN user_spaces.id          IS '关系记录主键 ID（支持数据库自增或分布式发号器显式写入）';
COMMENT ON COLUMN user_spaces.user_id     IS '成员用户 ID，关联 users.id';
COMMENT ON COLUMN user_spaces.space_id    IS '所属空间 ID，关联 spaces.id';
COMMENT ON COLUMN user_spaces.member_role IS '空间内成员角色：owner=创建者、moderator=版主、member=普通成员';
COMMENT ON COLUMN user_spaces.joined_at   IS '加入空间时间';

CREATE INDEX IF NOT EXISTS idx_user_spaces_user_id
    ON user_spaces (user_id);

CREATE INDEX IF NOT EXISTS idx_user_spaces_space_id
    ON user_spaces (space_id);

-- =============================================================================
-- 5. 幂等初始化种子数据
-- =============================================================================

-- 5.1 预置 account-service 发号段（初始 max_id=100000，避开下方演示种子 ID）
INSERT INTO id_segments (biz_tag, max_id, step, description)
VALUES
    ('user_id',       100000, 1000, '用户主键 ID'),
    ('space_id',      100000, 1000, '空间/圈子主键 ID'),
    ('user_space_id', 100000, 1000, '用户空间关系主键 ID')
ON CONFLICT (biz_tag) DO NOTHING;

-- 5.2 预置本地演示账号（不含任何真实个人信息）
-- 重要安全提示：
--   以下 3 个演示账号仅用于本地开发与冒烟联调，bcrypt(cost=10) 明文密码统一为：
--   DevOnly@2026
--   部署到生产或公网环境前，必须修改密码或禁用/删除演示账号！
INSERT INTO users (id, username, email, password_hash, nickname, avatar_url, bio, role, status)
VALUES
    (
        10001,
        'admin',
        'admin@example.local',
        '$2a$10$4wQSfhOg0p3nT8cFT0VDQev0gJyBKinJlJPTtZ8dO/ZGR.vYot6Wi',
        '社区管理员',
        '',
        '本地演示管理员账号，请勿在生产环境保留默认密码',
        'admin',
        1
    ),
    (
        10002,
        'creator',
        'creator@example.local',
        '$2a$10$iW528jygqcPCAbPcxmC4/.pVNrzC8Nlk58UxXWdMrQFWbk8pX/cnq',
        '示例创作者',
        '',
        '本地演示创作者账号，可用于发帖、投稿与积分榜测试',
        'creator',
        1
    ),
    (
        10003,
        'demo_user',
        'user@example.local',
        '$2a$10$PDwMRnMu8e7QMYYkvDLMguBxp5gxeMBshzPS0OjajhJw7Ienm3aIG',
        '示例成员',
        '',
        '本地演示普通成员账号，可用于刷 Feed、点赞与评论测试',
        'user',
        1
    )
ON CONFLICT DO NOTHING;

-- 5.3 预置默认公开空间（同时包含 general 与 docs/03 约定的 public-square）
INSERT INTO spaces (id, name, slug, description, avatar_url, visibility, status)
VALUES
    (20001, '综合广场', 'general',       '社区默认公开交流空间',                             '', 'public', 1),
    (20002, '公共广场', 'public-square', '社区公共讨论空间（兼容 account-service 默认空间配置）', '', 'public', 1),
    (20003, '精选专栏', 'featured-hub',  '社区精选内容与深度专题交流空间',                     '', 'public', 1)
ON CONFLICT DO NOTHING;

-- 5.4 预置演示账号与默认空间的成员关系
INSERT INTO user_spaces (user_id, space_id, member_role)
VALUES
    (10001, 20001, 'owner'),
    (10002, 20001, 'moderator'),
    (10003, 20001, 'member'),
    (10001, 20002, 'owner'),
    (10002, 20002, 'moderator'),
    (10003, 20002, 'member'),
    (10001, 20003, 'owner'),
    (10002, 20003, 'member')
ON CONFLICT (user_id, space_id) DO NOTHING;

COMMIT;
