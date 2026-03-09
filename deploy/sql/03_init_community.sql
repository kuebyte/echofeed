-- =============================================================================
-- 03_init_community.sql
-- 社区核心库（community）合并清洗后的最终态基线 DDL 与种子数据（幂等，可重复执行）
--
-- 说明：
--   1. 归属 community-post、community-pool 与分布式发号器共享。
--   2. 已合并全部历史增量演进（核心帖子/视频帖/匿名/定时发布/多场景置顶 v2/
--      模板组/评论审核与互动提醒/内容池倒排与轻排序/积分贡献榜/分布式发号表）。
--   3. 业务语义已完成泛化：
--      - 频道场景统一为 discover（主发现流）/ featured（精选频道）；
--      - 内容池轻排序表去前缀定型为 community_post_rank_forward / community_post_rank_reverse；
--      - 积分贡献榜月度快照表泛化为 tbl_score_space_month_snapshot（space_id）与
--        tbl_score_creator_month_snapshot（user_id），账本与状态表同步对齐；
--      - 帖子、线索、评论表列名与索引已全面泛化为通用社区字段（space / author / creator）。
--   4. 共 32 张业务表，全量语句支持幂等重复执行。
-- =============================================================================

\connect community

BEGIN;

-- 启用三元组扩展，支撑标题、正文、标签与评论模糊检索（ILIKE '%关键词%'）
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- =============================================================================
-- 一、分布式发号表（base-id-starter）
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. id_segments
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS id_segments (
    biz_tag     VARCHAR(128) PRIMARY KEY,
    max_id      BIGINT       NOT NULL DEFAULT 0,
    step        BIGINT       NOT NULL DEFAULT 1000,
    description VARCHAR(256) NOT NULL DEFAULT '',
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_id_segments_step CHECK (step > 1)
);

COMMENT ON TABLE  id_segments             IS 'Leaf-Segment 分布式发号段表';
COMMENT ON COLUMN id_segments.biz_tag     IS '业务标签主键，如 post_id / comment_id / clue_id / template_group_id';
COMMENT ON COLUMN id_segments.max_id      IS '当前已分配号段的最大值';
COMMENT ON COLUMN id_segments.step        IS '默认单次号段步长，必须大于 1，默认 1000';
COMMENT ON COLUMN id_segments.description IS '业务描述';
COMMENT ON COLUMN id_segments.created_at  IS '创建时间（UTC）';
COMMENT ON COLUMN id_segments.updated_at  IS '最后更新时间（UTC）';

CREATE INDEX IF NOT EXISTS idx_id_segments_updated_at
    ON id_segments (updated_at);

-- =============================================================================
-- 二、社区核心内容表（标签、帖子、点赞、统计、投稿线索、事件补偿）
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 2. tag_categories（标签分类表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tag_categories (
    id              BIGSERIAL    PRIMARY KEY,
    name            VARCHAR(20)  NOT NULL UNIQUE,
    content_source  SMALLINT     NOT NULL DEFAULT 0,
    target_audience SMALLINT     NOT NULL DEFAULT 3,
    sort_order      SMALLINT     NOT NULL DEFAULT 0,
    is_deleted      BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      BIGINT       NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT
);

COMMENT ON TABLE  tag_categories                 IS '社区标签分类表';
COMMENT ON COLUMN tag_categories.name            IS '分类名称（全局唯一，≤20 字）';
COMMENT ON COLUMN tag_categories.content_source  IS '内容来源（兼容旧字段）：1=主发现流 2=精选频道 0=通用';
COMMENT ON COLUMN tag_categories.target_audience IS '适用频道范围：1=主发现流(discover) 2=精选频道(featured) 3=全频道通用';
COMMENT ON COLUMN tag_categories.sort_order      IS '排序权重，越小越靠前';
COMMENT ON COLUMN tag_categories.is_deleted      IS '软删除标记：true=已删除';
COMMENT ON COLUMN tag_categories.created_at      IS '创建时间（Unix 秒）';

CREATE INDEX IF NOT EXISTS idx_tag_categories_alive_sort
    ON tag_categories (sort_order, id)
    WHERE is_deleted = FALSE;

-- -----------------------------------------------------------------------------
-- 3. tags（标签表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tags (
    id              BIGSERIAL    PRIMARY KEY,
    category_id     BIGINT       NOT NULL REFERENCES tag_categories (id),
    name            VARCHAR(16)  NOT NULL,
    status          SMALLINT     NOT NULL DEFAULT 1,
    is_deleted      BOOLEAN      NOT NULL DEFAULT FALSE,
    content_source  SMALLINT     NOT NULL DEFAULT 0,
    target_audience SMALLINT     NOT NULL DEFAULT 3,
    created_at      BIGINT       NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT,
    updated_at      BIGINT       NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT,
    CONSTRAINT uk_tags_category_name UNIQUE (category_id, name),
    CONSTRAINT chk_tags_status       CHECK (status IN (1, 2))
);

COMMENT ON TABLE  tags                 IS '社区内容标签表';
COMMENT ON COLUMN tags.category_id     IS '所属标签分类 ID，关联 tag_categories.id';
COMMENT ON COLUMN tags.name            IS '标签名称（业务侧建议中文 ≤6 字，列宽 16 兼容英文短标签）';
COMMENT ON COLUMN tags.status          IS '状态：1=启用 2=停用';
COMMENT ON COLUMN tags.is_deleted      IS '软删除标记：true=已删除';
COMMENT ON COLUMN tags.content_source  IS '内容来源（兼容旧字段）：1=主发现流 2=精选频道 0=通用';
COMMENT ON COLUMN tags.target_audience IS '适用频道范围：1=主发现流(discover) 2=精选频道(featured) 3=全频道通用';
COMMENT ON COLUMN tags.created_at      IS '创建时间（Unix 秒）';
COMMENT ON COLUMN tags.updated_at      IS '最后更新时间（Unix 秒）';

CREATE INDEX IF NOT EXISTS idx_tags_category_status
    ON tags (category_id, status)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_tags_target_audience
    ON tags (target_audience, status)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_tags_name_trgm
    ON tags USING GIN (name gin_trgm_ops)
    WHERE is_deleted = FALSE;

-- -----------------------------------------------------------------------------
-- 4. posts（社区帖子主表，合并图文/文字/视频帖、模板组、匿名、精选、定时发布全部列）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS posts (
    id                      BIGSERIAL       PRIMARY KEY,
    post_id                 BIGINT          UNIQUE,
    title                   VARCHAR(50)     NOT NULL DEFAULT '',
    cover_type              SMALLINT        NOT NULL DEFAULT 1,
    cover_image_url         VARCHAR(512),
    cover_thumbnail         VARCHAR(512),
    cover_ratio             SMALLINT        NOT NULL DEFAULT 1,
    cover_template_id       VARCHAR(64),
    cover_background_color  VARCHAR(7),
    cover_text              VARCHAR(255)    DEFAULT '',
    summary                 VARCHAR(255),
    content                 TEXT            NOT NULL DEFAULT '',
    content_source          SMALLINT        NOT NULL DEFAULT 1,
    target_audience         SMALLINT[]      NOT NULL DEFAULT ARRAY[1]::SMALLINT[],
    source_space_id         BIGINT,
    source_space            VARCHAR(100),
    source_author           VARCHAR(50),
    contributor_user_id     BIGINT,
    base_like_count         INT             NOT NULL DEFAULT 0,
    real_like_count         INT             NOT NULL DEFAULT 0,
    display_like_count      INT             NOT NULL DEFAULT 0,
    status                  SMALLINT        NOT NULL DEFAULT 1,
    unpublish_reason        VARCHAR(100),
    is_deleted              BOOLEAN         NOT NULL DEFAULT FALSE,
    is_pinned               BOOLEAN         NOT NULL DEFAULT FALSE,
    pinned_at               BIGINT,
    pinned_expire_at        BIGINT,
    media                   JSONB,
    post_type               BIGINT          NOT NULL DEFAULT 1,
    video_url               VARCHAR(2048),
    video_vid               TEXT            NOT NULL DEFAULT '',
    cover_url               VARCHAR(512),
    template_group_id       BIGINT,
    template_item_id        BIGINT,
    template_snapshot       JSONB,
    weight                  INT             NOT NULL DEFAULT 0,
    comments_enabled        BOOLEAN         NOT NULL DEFAULT TRUE,
    anonymous_enabled       BOOLEAN         NOT NULL DEFAULT FALSE,
    anonymous_eligible      BOOLEAN         NOT NULL DEFAULT FALSE,
    is_featured             BOOLEAN         NOT NULL DEFAULT FALSE,
    first_featured_at       TIMESTAMPTZ,
    first_featured_month    DATE,
    current_publish_task_id BIGINT,
    created_by              BIGINT          NOT NULL,
    updated_by              BIGINT,
    created_at              BIGINT          NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT,
    updated_at              BIGINT          NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT,
    published_at            BIGINT,
    CONSTRAINT chk_posts_base_like_count CHECK (base_like_count BETWEEN 0 AND 99),
    CONSTRAINT chk_posts_weight          CHECK (weight BETWEEN 0 AND 999),
    CONSTRAINT chk_posts_status          CHECK (status IN (1, 2, 3, 4)),
    CONSTRAINT chk_cover_ratio           CHECK (cover_ratio IN (1, 2)),
    CONSTRAINT chk_cover_type            CHECK (cover_type IN (1, 2, 3)),
    CONSTRAINT chk_post_type             CHECK (post_type IN (0, 1, 2, 3)),
    CONSTRAINT chk_cover_image_url       CHECK (cover_type <> 1 OR cover_image_url IS NOT NULL OR cover_url IS NOT NULL),
    CONSTRAINT chk_cover_template        CHECK (cover_type <> 2 OR cover_template_id IS NOT NULL OR cover_url IS NOT NULL),
    CONSTRAINT chk_cover_bgcolor         CHECK (cover_type <> 2 OR cover_background_color IS NOT NULL OR cover_url IS NOT NULL)
);

COMMENT ON TABLE  posts                         IS '社区帖子主表（支持图文帖、文字帖、视频帖、定时发布、匿名与积分精选）';
COMMENT ON COLUMN posts.id                      IS '帖子物理自增主键 ID';
COMMENT ON COLUMN posts.post_id                 IS '业务全局唯一帖子 ID（由分布式发号器生成，用于对外暴露与分表扩展）';
COMMENT ON COLUMN posts.title                   IS '帖子标题，≤50 字';
COMMENT ON COLUMN posts.cover_type              IS '封面类型：1=图片封面 2=文字封面 3=视频封面';
COMMENT ON COLUMN posts.cover_image_url         IS '图片封面 URL';
COMMENT ON COLUMN posts.cover_thumbnail         IS '列表缩略图 URL（可空，缺省降级到 cover_image_url）';
COMMENT ON COLUMN posts.cover_ratio             IS '封面比例：1=4:3 2=3:4';
COMMENT ON COLUMN posts.cover_template_id       IS '文字封面模板 ID';
COMMENT ON COLUMN posts.cover_background_color  IS '文字封面背景色（#RRGGBB）';
COMMENT ON COLUMN posts.cover_text              IS '文字封面展示文案（可空，服务层可用 summary 兜底）';
COMMENT ON COLUMN posts.summary                 IS '帖子摘要，≤255 字';
COMMENT ON COLUMN posts.content                 IS '帖子正文内容';
COMMENT ON COLUMN posts.content_source          IS '内容来源枚举：1=创作者 2=普通成员 3=官方运营';
COMMENT ON COLUMN posts.target_audience         IS '目标频道/受众数组：1=主发现流(discover) 2=精选频道(featured) 3/4=扩展频道，支持多选如 {1,2}';
COMMENT ON COLUMN posts.source_space_id         IS '来源空间/圈子 ID（语义映射到 account.spaces.id）';
COMMENT ON COLUMN posts.source_space            IS '来源空间/圈子名称快照';
COMMENT ON COLUMN posts.source_author           IS '来源创作者展示名称快照';
COMMENT ON COLUMN posts.contributor_user_id     IS '来源投稿创作者用户 ID（由投稿线索建帖时固化）';
COMMENT ON COLUMN posts.base_like_count         IS '初始展示点赞基数（0-99）';
COMMENT ON COLUMN posts.real_like_count         IS '真实用户点赞数';
COMMENT ON COLUMN posts.display_like_count      IS '前端展示点赞数 = base_like_count + real_like_count';
COMMENT ON COLUMN posts.status                  IS '帖子状态：1=已发布 2=已下架 3=定时待发布 4=定时发布失败';
COMMENT ON COLUMN posts.unpublish_reason        IS '下架原因枚举值';
COMMENT ON COLUMN posts.is_deleted              IS '软删除标记：true=已删除';
COMMENT ON COLUMN posts.is_pinned               IS '历史单场景置顶兼容标记（多场景置顶以 tbl_post_scene_pins 为准）';
COMMENT ON COLUMN posts.pinned_at               IS '置顶开始时间（Unix 秒）';
COMMENT ON COLUMN posts.pinned_expire_at        IS '置顶过期时间（Unix 秒）';
COMMENT ON COLUMN posts.media                   IS '媒体资源 JSONB 数组 [{url,type,duration?,cover_url?,width?,height?,file_size?,format?}]；type: 1=图片 2=视频 3=其他';
COMMENT ON COLUMN posts.post_type               IS '帖子类型：0=历史兼容 1=图文帖 2=文字帖 3=视频帖';
COMMENT ON COLUMN posts.video_url               IS '视频播放地址（仅视频帖使用，列宽 2048 兼容签名 URL）';
COMMENT ON COLUMN posts.video_vid               IS '视频持久资产标识（对象存储 Key 或 VOD Asset ID，用于刷新过期播放链接）';
COMMENT ON COLUMN posts.cover_url               IS '统一封面 URL（视频帖/文字帖使用）';
COMMENT ON COLUMN posts.template_group_id       IS '关联发帖模板组 ID（弱引用 template_groups.id）';
COMMENT ON COLUMN posts.template_item_id        IS '关联子模板条目 ID（弱引用 template_items.id）';
COMMENT ON COLUMN posts.template_snapshot       IS '历史模板快照 JSONB（已废弃，兼容保留）';
COMMENT ON COLUMN posts.weight                  IS '运营加权分值（0-999，预留字段）';
COMMENT ON COLUMN posts.comments_enabled        IS '逐帖评论发表开关；关闭仅阻止新评论，历史评论仍按原可见性展示';
COMMENT ON COLUMN posts.anonymous_enabled       IS '帖子是否启用匿名展示';
COMMENT ON COLUMN posts.anonymous_eligible      IS '创建时固化的匿名资格标记，后续普通编辑与重发不可改写';
COMMENT ON COLUMN posts.is_featured             IS '是否入选积分精选（与置顶独立）';
COMMENT ON COLUMN posts.first_featured_at       IS '首次入选精选时间（UTC）';
COMMENT ON COLUMN posts.first_featured_month    IS '首次入选精选归属月份（月初日期）';
COMMENT ON COLUMN posts.current_publish_task_id IS '当前生效的定时发布任务 ID，复合外键关联 tbl_post_publish_tasks(post_id, id)';
COMMENT ON COLUMN posts.created_by              IS '创建人用户 ID';
COMMENT ON COLUMN posts.updated_by              IS '最后编辑人用户 ID';
COMMENT ON COLUMN posts.created_at              IS '创建时间（Unix 秒）';
COMMENT ON COLUMN posts.updated_at              IS '最后更新时间（Unix 秒）';
COMMENT ON COLUMN posts.published_at            IS '实际公开发布时间（Unix 秒）';

CREATE INDEX IF NOT EXISTS idx_posts_status_deleted
    ON posts (status, created_at DESC)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_posts_pinned
    ON posts (is_pinned, pinned_at DESC)
    WHERE is_deleted = FALSE AND is_pinned = TRUE;

CREATE INDEX IF NOT EXISTS idx_posts_content_source
    ON posts (content_source, status)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_posts_target_audience_gin
    ON posts USING GIN (target_audience)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_posts_title_trgm
    ON posts USING GIN (title gin_trgm_ops)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_posts_post_type
    ON posts (post_type, status)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_posts_template_group
    ON posts (template_group_id)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_posts_current_publish_task_id
    ON posts (current_publish_task_id)
    WHERE current_publish_task_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_posts_first_featured_month_space
    ON posts (first_featured_month, source_space_id)
    WHERE first_featured_month IS NOT NULL;

-- 管理端需检索含已下架/历史帖子的标题与正文，建立全量 trigram 索引
CREATE INDEX IF NOT EXISTS idx_posts_admin_title_trgm
    ON posts USING GIN (title gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_posts_admin_content_trgm
    ON posts USING GIN (content gin_trgm_ops);

-- -----------------------------------------------------------------------------
-- 5. post_tag_relations（帖子标签关联表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS post_tag_relations (
    id         BIGSERIAL PRIMARY KEY,
    post_id    BIGINT    NOT NULL REFERENCES posts (id),
    tag_id     BIGINT    NOT NULL REFERENCES tags (id),
    created_at BIGINT    NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT
);

COMMENT ON TABLE  post_tag_relations            IS '帖子与标签多对多关系表';
COMMENT ON COLUMN post_tag_relations.post_id    IS '帖子物理主键 ID，关联 posts.id';
COMMENT ON COLUMN post_tag_relations.tag_id     IS '标签主键 ID，关联 tags.id';
COMMENT ON COLUMN post_tag_relations.created_at IS '关联创建时间（Unix 秒）';

CREATE INDEX IF NOT EXISTS idx_post_tag_post_id        ON post_tag_relations (post_id);
CREATE INDEX IF NOT EXISTS idx_post_tag_tag_id         ON post_tag_relations (tag_id);
CREATE INDEX IF NOT EXISTS idx_post_tag_tag_id_post_id ON post_tag_relations (tag_id, post_id);

-- -----------------------------------------------------------------------------
-- 6. post_like_records（帖子点赞记录表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS post_like_records (
    id             BIGSERIAL PRIMARY KEY,
    post_id        BIGINT    NOT NULL REFERENCES posts (id),
    user_id        BIGINT    NOT NULL,
    content_source SMALLINT  NOT NULL DEFAULT 0,
    created_at     BIGINT    NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT,
    CONSTRAINT uk_post_like_post_user UNIQUE (post_id, user_id)
);

COMMENT ON TABLE  post_like_records                IS '用户点赞帖子记录表（单用户单帖唯一）';
COMMENT ON COLUMN post_like_records.post_id        IS '帖子物理主键 ID，关联 posts.id';
COMMENT ON COLUMN post_like_records.user_id        IS '点赞用户 ID';
COMMENT ON COLUMN post_like_records.content_source IS '点赞来源频道/角色标识：1=主发现流 2=精选频道 0=未标注';
COMMENT ON COLUMN post_like_records.created_at     IS '点赞时间（Unix 秒）';

CREATE INDEX IF NOT EXISTS idx_like_post           ON post_like_records (post_id);
CREATE INDEX IF NOT EXISTS idx_like_user           ON post_like_records (user_id);
CREATE INDEX IF NOT EXISTS idx_like_content_source ON post_like_records (content_source);

-- -----------------------------------------------------------------------------
-- 7. post_statistics（帖子曝光/浏览/完读统计汇总表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS post_statistics (
    id                BIGSERIAL PRIMARY KEY,
    post_id           BIGINT    NOT NULL UNIQUE REFERENCES posts (id),
    valid_view_count  BIGINT    NOT NULL DEFAULT 0,
    finish_read_count BIGINT    NOT NULL DEFAULT 0,
    exposure_count    BIGINT    NOT NULL DEFAULT 0,
    page_view_count   BIGINT    NOT NULL DEFAULT 0,
    updated_at        BIGINT    NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT
);

COMMENT ON TABLE  post_statistics                   IS '帖子行为统计汇总表（由 community-pool 埋点聚合写入，供详情与数据看板直查）';
COMMENT ON COLUMN post_statistics.post_id           IS '帖子物理主键 ID，关联 posts.id';
COMMENT ON COLUMN post_statistics.valid_view_count  IS '有效浏览次数';
COMMENT ON COLUMN post_statistics.finish_read_count IS '正文完读 / 视频完播次数';
COMMENT ON COLUMN post_statistics.exposure_count    IS 'Feed 卡片累计曝光次数';
COMMENT ON COLUMN post_statistics.page_view_count   IS '页面浏览次数（预留扩展统计字段）';
COMMENT ON COLUMN post_statistics.updated_at        IS '最后统计更新时间（Unix 秒）';

CREATE INDEX IF NOT EXISTS idx_stats_post_id ON post_statistics (post_id);

-- -----------------------------------------------------------------------------
-- 8. post_submission_clues（社区投稿 / 选题线索表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS post_submission_clues (
    id                BIGSERIAL    PRIMARY KEY,
    intent_tags       JSONB        NOT NULL,
    description       TEXT         NOT NULL,
    images            JSONB,
    contact_type      SMALLINT     NOT NULL,
    contact_value     VARCHAR(64)  NOT NULL,
    status            SMALLINT     NOT NULL DEFAULT 1,
    operator_id       BIGINT,
    operator          VARCHAR(100) NOT NULL DEFAULT '',
    operator_note     TEXT,
    content_source    SMALLINT     NOT NULL,
    source_user_id    BIGINT       NOT NULL,
    author_name       VARCHAR(50),
    space_name        VARCHAR(100),
    anonymous_enabled BOOLEAN      NOT NULL DEFAULT FALSE,
    linked_post_id    BIGINT,
    created_at        BIGINT       NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT,
    updated_at        BIGINT       NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT
);

COMMENT ON TABLE  post_submission_clues                   IS '社区投稿与选题线索表';
COMMENT ON COLUMN post_submission_clues.intent_tags       IS '意向标签 ID 数组（JSONB，多选必填）';
COMMENT ON COLUMN post_submission_clues.description       IS '投稿线索描述正文';
COMMENT ON COLUMN post_submission_clues.images            IS '附图 URL 数组（JSONB，最多 9 张）';
COMMENT ON COLUMN post_submission_clues.contact_type      IS '联系方式类型：1=电话 2=即时通讯账号';
COMMENT ON COLUMN post_submission_clues.contact_value     IS '联系方式内容';
COMMENT ON COLUMN post_submission_clues.status            IS '线索状态：1=待处理 2=已联系 3=已采纳 4=已拒绝';
COMMENT ON COLUMN post_submission_clues.operator_id       IS '处理人用户 ID';
COMMENT ON COLUMN post_submission_clues.operator          IS '处理人展示名称快照';
COMMENT ON COLUMN post_submission_clues.operator_note     IS '运营处理备注';
COMMENT ON COLUMN post_submission_clues.content_source    IS '提交来源频道/角色标识：1=创作者 2=普通成员';
COMMENT ON COLUMN post_submission_clues.source_user_id    IS '提交人用户 ID';
COMMENT ON COLUMN post_submission_clues.author_name       IS '提交创作者展示名称（可空）';
COMMENT ON COLUMN post_submission_clues.space_name        IS '提交人所属空间/圈子名称（可空）';
COMMENT ON COLUMN post_submission_clues.anonymous_enabled IS '投稿人是否期望匿名发布';
COMMENT ON COLUMN post_submission_clues.linked_post_id    IS '由本线索转化生成的帖子 ID（弱引用 posts.id，删除帖子后保留不级联）';
COMMENT ON COLUMN post_submission_clues.created_at        IS '提交时间（Unix 秒）';
COMMENT ON COLUMN post_submission_clues.updated_at        IS '最后更新时间（Unix 秒）';

CREATE INDEX IF NOT EXISTS idx_clues_status
    ON post_submission_clues (status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_clues_content_source
    ON post_submission_clues (content_source);

CREATE INDEX IF NOT EXISTS idx_clues_author_name_trgm
    ON post_submission_clues USING GIN (author_name gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_clues_space_name_trgm
    ON post_submission_clues USING GIN (space_name gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_clues_description_trgm
    ON post_submission_clues USING GIN (description gin_trgm_ops);

-- -----------------------------------------------------------------------------
-- 9. event_outbox（Kafka 生产失败补偿表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS event_outbox (
    id          BIGSERIAL PRIMARY KEY,
    topic       TEXT      NOT NULL,
    payload     JSONB     NOT NULL,
    retry_count INT       NOT NULL DEFAULT 0,
    status      SMALLINT  NOT NULL DEFAULT 0,
    created_at  BIGINT    NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT,
    updated_at  BIGINT    NOT NULL DEFAULT FLOOR(EXTRACT(EPOCH FROM NOW()))::BIGINT
);

COMMENT ON TABLE  event_outbox             IS '帖子生命周期事件 Kafka 生产失败补偿表';
COMMENT ON COLUMN event_outbox.topic       IS '目标 Kafka Topic（如 community.post.events）';
COMMENT ON COLUMN event_outbox.payload     IS '事件消息体 JSONB';
COMMENT ON COLUMN event_outbox.retry_count IS '已重试次数';
COMMENT ON COLUMN event_outbox.status      IS '补偿状态：0=待重试 1=已发送成功 2=已终止失败';
COMMENT ON COLUMN event_outbox.created_at  IS '创建时间（Unix 秒）';
COMMENT ON COLUMN event_outbox.updated_at  IS '最后更新时间（Unix 秒）';

CREATE INDEX IF NOT EXISTS idx_event_outbox_status_created
    ON event_outbox (status, created_at);

-- =============================================================================
-- 三、定时发布与多场景置顶表
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 10. tbl_post_publish_tasks（定时发布任务表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_post_publish_tasks (
    id              BIGSERIAL    PRIMARY KEY,
    post_id         BIGINT       NOT NULL REFERENCES posts (id),
    generation      INTEGER      NOT NULL,
    status          SMALLINT     NOT NULL DEFAULT 1,
    scheduled_at    BIGINT       NOT NULL,
    next_attempt_at BIGINT       NOT NULL,
    attempt_count   INTEGER      NOT NULL DEFAULT 0,
    lease_owner     VARCHAR(128) NOT NULL DEFAULT '',
    lease_expire_at BIGINT,
    failure_code    VARCHAR(64)  NOT NULL DEFAULT '',
    failure_reason  VARCHAR(255) NOT NULL DEFAULT '',
    idempotency_key VARCHAR(64)  NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    request_id      VARCHAR(128) NOT NULL DEFAULT '',
    created_by      BIGINT       NOT NULL,
    created_at      BIGINT       NOT NULL,
    updated_at      BIGINT       NOT NULL,
    finished_at     BIGINT,
    CONSTRAINT chk_post_publish_tasks_generation    CHECK (generation > 0),
    CONSTRAINT chk_post_publish_tasks_status        CHECK (status IN (1, 2, 3, 4, 5, 6)),
    CONSTRAINT chk_post_publish_tasks_attempt_count CHECK (attempt_count >= 0),
    CONSTRAINT uk_post_publish_tasks_post_generation UNIQUE (post_id, generation),
    CONSTRAINT uk_post_publish_tasks_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT uk_post_publish_tasks_post_id_id      UNIQUE (post_id, id)
);

COMMENT ON TABLE  tbl_post_publish_tasks                 IS '帖子定时发布任务表，一次预约对应一个递增 generation，历史任务永久保留';
COMMENT ON COLUMN tbl_post_publish_tasks.post_id         IS '关联帖子物理主键 ID';
COMMENT ON COLUMN tbl_post_publish_tasks.generation      IS '单帖预约代次（从 1 递增）';
COMMENT ON COLUMN tbl_post_publish_tasks.status          IS '任务状态：1=待执行 2=重试中 3=已成功 4=已失败 5=已取消 6=已过期作废';
COMMENT ON COLUMN tbl_post_publish_tasks.scheduled_at    IS '原计划发布时间（Unix 秒）';
COMMENT ON COLUMN tbl_post_publish_tasks.next_attempt_at IS '下次调度扫描时间（Unix 秒）';
COMMENT ON COLUMN tbl_post_publish_tasks.attempt_count   IS '已尝试执行次数';
COMMENT ON COLUMN tbl_post_publish_tasks.lease_owner     IS '当前持有任务租约的 Worker 实例标识';
COMMENT ON COLUMN tbl_post_publish_tasks.lease_expire_at IS '任务租约过期时间（Unix 秒）';
COMMENT ON COLUMN tbl_post_publish_tasks.failure_code    IS '失败错误码';
COMMENT ON COLUMN tbl_post_publish_tasks.failure_reason  IS '失败原因详情';
COMMENT ON COLUMN tbl_post_publish_tasks.idempotency_key IS '创建预约请求的幂等键';
COMMENT ON COLUMN tbl_post_publish_tasks.request_hash    IS '规范化预约请求参数摘要（SHA256）';
COMMENT ON COLUMN tbl_post_publish_tasks.request_id      IS '上游请求追踪 ID';
COMMENT ON COLUMN tbl_post_publish_tasks.finished_at     IS '任务终态完成时间（Unix 秒）';

CREATE UNIQUE INDEX IF NOT EXISTS uk_post_publish_tasks_one_active
    ON tbl_post_publish_tasks (post_id)
    WHERE status IN (1, 2);

CREATE INDEX IF NOT EXISTS idx_post_publish_tasks_due
    ON tbl_post_publish_tasks (next_attempt_at, id)
    WHERE status IN (1, 2);

CREATE INDEX IF NOT EXISTS idx_post_publish_tasks_lease_expire
    ON tbl_post_publish_tasks (lease_expire_at)
    WHERE status IN (1, 2) AND lease_expire_at IS NOT NULL;

-- 幂等补充 posts.current_publish_task_id 复合外键，保证指针始终属于同一篇帖子
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'fk_posts_current_publish_task'
          AND conrelid = 'posts'::regclass
          AND contype = 'f'
    ) THEN
        ALTER TABLE posts
            ADD CONSTRAINT fk_posts_current_publish_task
            FOREIGN KEY (id, current_publish_task_id)
            REFERENCES tbl_post_publish_tasks (post_id, id);
    END IF;
END $$;

-- -----------------------------------------------------------------------------
-- 11. tbl_post_publish_event_outbox（定时发布事务型事件发件箱）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_post_publish_event_outbox (
    id                BIGSERIAL    PRIMARY KEY,
    event_key         VARCHAR(200) NOT NULL UNIQUE,
    post_id           BIGINT       NOT NULL REFERENCES posts (id),
    topic             TEXT         NOT NULL,
    payload           JSONB        NOT NULL,
    attempt_count     INTEGER      NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
    next_attempt_at   BIGINT       NOT NULL DEFAULT (EXTRACT(EPOCH FROM clock_timestamp())::BIGINT),
    lease_owner       VARCHAR(128) NOT NULL DEFAULT '',
    lease_expire_at   BIGINT,
    delivered_at      BIGINT,
    last_failure_code VARCHAR(64)  NOT NULL DEFAULT '',
    created_at        BIGINT       NOT NULL DEFAULT (EXTRACT(EPOCH FROM clock_timestamp())::BIGINT),
    updated_at        BIGINT       NOT NULL DEFAULT (EXTRACT(EPOCH FROM clock_timestamp())::BIGINT)
);

COMMENT ON TABLE  tbl_post_publish_event_outbox                   IS '定时发布事务型持久事件发件箱（至少一次派发，下游按 event_key 幂等）';
COMMENT ON COLUMN tbl_post_publish_event_outbox.event_key         IS '全局唯一事件幂等键';
COMMENT ON COLUMN tbl_post_publish_event_outbox.post_id           IS '关联帖子物理主键 ID';
COMMENT ON COLUMN tbl_post_publish_event_outbox.topic             IS '目标 Kafka Topic（如 community.post.events）';
COMMENT ON COLUMN tbl_post_publish_event_outbox.payload           IS '发布事件载荷 JSONB';
COMMENT ON COLUMN tbl_post_publish_event_outbox.delivered_at      IS '成功投递时间（Unix 秒，未投递为 NULL）';
COMMENT ON COLUMN tbl_post_publish_event_outbox.last_failure_code IS '最近一次派发失败错误码';

CREATE INDEX IF NOT EXISTS idx_post_publish_event_outbox_due
    ON tbl_post_publish_event_outbox (next_attempt_at, id)
    WHERE delivered_at IS NULL;

-- -----------------------------------------------------------------------------
-- 12. tbl_post_scene_pins（多场景置顶表 v2）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_post_scene_pins (
    id             BIGSERIAL   PRIMARY KEY,
    scene          VARCHAR(32) NOT NULL,
    post_record_id BIGINT      NOT NULL REFERENCES posts (id) ON DELETE CASCADE,
    pin_type       SMALLINT    NOT NULL,
    pinned_at      BIGINT      NOT NULL,
    expire_at      BIGINT      NOT NULL,
    operator_id    BIGINT      NOT NULL,
    created_at     BIGINT      NOT NULL,
    updated_at     BIGINT      NOT NULL,
    CONSTRAINT uk_post_scene_pins_scene_post UNIQUE (scene, post_record_id)
);

COMMENT ON TABLE  tbl_post_scene_pins                IS '多场景帖子置顶策略表 v2（pin_type 枚举由应用层校验以支持平滑扩展）';
COMMENT ON COLUMN tbl_post_scene_pins.scene          IS '频道场景标识：discover（主发现流）、featured（精选频道），支持扩展';
COMMENT ON COLUMN tbl_post_scene_pins.post_record_id IS '关联帖子物理主键 posts.id（非对外 post_id）';
COMMENT ON COLUMN tbl_post_scene_pins.pin_type       IS '置顶类型：1=强置顶(strong) 2=优质加权置顶(quality)';
COMMENT ON COLUMN tbl_post_scene_pins.pinned_at      IS '置顶生效时间（Unix 秒）';
COMMENT ON COLUMN tbl_post_scene_pins.expire_at      IS '置顶过期时间（Unix 秒）';
COMMENT ON COLUMN tbl_post_scene_pins.operator_id    IS '操作人用户 ID';

CREATE INDEX IF NOT EXISTS idx_post_scene_pins_active
    ON tbl_post_scene_pins (scene, pin_type, expire_at, pinned_at, id);

-- =============================================================================
-- 四、发帖 / 运营模板组表
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 13. template_groups（模板组表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS template_groups (
    id              BIGINT      PRIMARY KEY,
    name            VARCHAR(20) NOT NULL,
    target_audience BIGINT      NOT NULL,
    status          BIGINT      NOT NULL DEFAULT 1,
    created_by      BIGINT      NOT NULL DEFAULT 0,
    updated_by      BIGINT      NOT NULL DEFAULT 0,
    created_at      BIGINT      NOT NULL,
    updated_at      BIGINT      NOT NULL,
    is_deleted      BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT chk_tg_target_audience CHECK (target_audience IN (1, 2)),
    CONSTRAINT chk_tg_status          CHECK (status IN (1, 2))
);

COMMENT ON TABLE  template_groups                 IS '社区发帖与运营卡片模板组表';
COMMENT ON COLUMN template_groups.id              IS '主键 ID（由 base-id-starter biz_tag=template_group_id 生成）';
COMMENT ON COLUMN template_groups.name            IS '模板组名称（≤20 字，未删除记录忽略大小写唯一）';
COMMENT ON COLUMN template_groups.target_audience IS '适用频道：1=主发现流(discover) 2=精选频道(featured)';
COMMENT ON COLUMN template_groups.status          IS '状态：1=启用 2=停用';
COMMENT ON COLUMN template_groups.created_by      IS '创建人 ID';
COMMENT ON COLUMN template_groups.updated_by      IS '最后操作人 ID';
COMMENT ON COLUMN template_groups.created_at      IS '创建时间（UTC Unix 秒）';
COMMENT ON COLUMN template_groups.updated_at      IS '更新时间（UTC Unix 秒）';
COMMENT ON COLUMN template_groups.is_deleted      IS '软删除标记';

CREATE UNIQUE INDEX IF NOT EXISTS uk_template_groups_name
    ON template_groups (LOWER(name))
    WHERE NOT is_deleted;

CREATE INDEX IF NOT EXISTS idx_template_groups_status_audience
    ON template_groups (status, target_audience)
    WHERE NOT is_deleted;

CREATE INDEX IF NOT EXISTS idx_template_groups_created_at
    ON template_groups (created_at DESC)
    WHERE NOT is_deleted;

-- -----------------------------------------------------------------------------
-- 14. template_items（模板条目表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS template_items (
    id                BIGINT        PRIMARY KEY,
    template_group_id BIGINT        NOT NULL,
    image_url         VARCHAR(2048) NOT NULL,
    sort_order        BIGINT        NOT NULL,
    created_at        BIGINT        NOT NULL,
    is_deleted        BOOLEAN       NOT NULL DEFAULT FALSE
);

COMMENT ON TABLE  template_items                   IS '发帖模板组子条目表';
COMMENT ON COLUMN template_items.id                IS '主键 ID（由 base-id-starter biz_tag=template_item_id 生成）';
COMMENT ON COLUMN template_items.template_group_id IS '所属模板组 ID（业务层保证引用完整性，无物理外键）';
COMMENT ON COLUMN template_items.image_url         IS '模板背景图 URL（对象存储访问地址）';
COMMENT ON COLUMN template_items.sort_order        IS '组内排序序号';
COMMENT ON COLUMN template_items.created_at        IS '创建时间（UTC Unix 秒）';
COMMENT ON COLUMN template_items.is_deleted        IS '软删除标记';

CREATE INDEX IF NOT EXISTS idx_template_items_group
    ON template_items (template_group_id, sort_order)
    WHERE NOT is_deleted;

-- =============================================================================
-- 五、评论、审核、管理审计与站内互动提醒表（9 张）
-- 说明：沿用领域设计，不建立跨表物理外键与 CHECK，一致性由领域事务保证；
--       created_at / updated_at 为无时区 timestamp，应用层统一写入 UTC。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 15. tbl_community_comments（评论与回复主表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_community_comments (
    id                   BIGINT        GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    scene                VARCHAR(32)   NOT NULL,
    post_id              BIGINT        NOT NULL,
    parent_id            BIGINT,
    root_id              BIGINT        NOT NULL,
    level                INTEGER       NOT NULL,
    author_id            BIGINT        NOT NULL,
    author_space_id      BIGINT        NOT NULL,
    author_name          VARCHAR(256)  NOT NULL,
    author_space_name    VARCHAR(512)  NOT NULL,
    author_avatar_url    VARCHAR(2048),
    is_anonymous         BOOLEAN       NOT NULL DEFAULT FALSE,
    anonymous_no         BIGINT,
    anonymous_nickname   VARCHAR(64),
    anonymous_avatar_key VARCHAR(256),
    content              TEXT          NOT NULL,
    client_request_id    UUID          NOT NULL,
    request_hash         VARCHAR(64)   NOT NULL,
    status               SMALLINT      NOT NULL DEFAULT 1,
    manage_version       BIGINT        NOT NULL DEFAULT 0,
    published_at         BIGINT        NOT NULL,
    selected_at          BIGINT,
    deleted_at           BIGINT,
    deleted_by           BIGINT,
    is_featured          BOOLEAN       NOT NULL DEFAULT FALSE,
    first_featured_at    TIMESTAMPTZ,
    first_featured_month DATE,
    created_at           TIMESTAMP     NOT NULL,
    updated_at           TIMESTAMP     NOT NULL,
    deleted              SMALLINT      NOT NULL DEFAULT 0,
    CONSTRAINT uk_cc_scene_author_req UNIQUE (scene, author_id, client_request_id)
);

COMMENT ON TABLE  tbl_community_comments                      IS '社区评论及多级回复主表';
COMMENT ON COLUMN tbl_community_comments.id                   IS '主键 ID（在帖子状态锁内通过 identity 序列分配）';
COMMENT ON COLUMN tbl_community_comments.scene                IS '社区场景标识：discover（主发现流）、featured（精选频道）';
COMMENT ON COLUMN tbl_community_comments.post_id              IS '所属帖子 ID，对应 posts.id';
COMMENT ON COLUMN tbl_community_comments.parent_id            IS '直接父评论 ID，一级主评论为空';
COMMENT ON COLUMN tbl_community_comments.root_id              IS '根评论 ID，一级主评论等于自身 ID';
COMMENT ON COLUMN tbl_community_comments.level                IS '评论层级：主评论为 0，直接回复为父级 level + 1';
COMMENT ON COLUMN tbl_community_comments.author_id            IS '作者用户 ID';
COMMENT ON COLUMN tbl_community_comments.author_space_id      IS '作者所属空间 ID（语义映射 space_id）';
COMMENT ON COLUMN tbl_community_comments.author_name          IS '作者展示名称快照';
COMMENT ON COLUMN tbl_community_comments.author_space_name    IS '作者所属空间名称快照';
COMMENT ON COLUMN tbl_community_comments.author_avatar_url    IS '作者头像 URL 创建快照（匿名展示时不得返回）';
COMMENT ON COLUMN tbl_community_comments.is_anonymous         IS '单条评论是否匿名（统一匿名标记：主场景用匿名编号，精选场景用匿名昵称快照）';
COMMENT ON COLUMN tbl_community_comments.anonymous_no         IS '同场景同帖子同作者持久匿名编号（含删除墓碑查号，不回收）';
COMMENT ON COLUMN tbl_community_comments.anonymous_nickname   IS '匿名发表时固化的随机昵称';
COMMENT ON COLUMN tbl_community_comments.anonymous_avatar_key IS '匿名发表时从头像池抽取并固化的头像标识';
COMMENT ON COLUMN tbl_community_comments.content              IS '评论或回复正文（纯文本）';
COMMENT ON COLUMN tbl_community_comments.client_request_id    IS '客户端提交幂等请求号（UUID）';
COMMENT ON COLUMN tbl_community_comments.request_hash         IS '规范化请求参数的 SHA256 摘要';
COMMENT ON COLUMN tbl_community_comments.status               IS '业务状态：1=已发布/已精选 2=待精选 3=暂不精选 4=用户删除 5=风险软删';
COMMENT ON COLUMN tbl_community_comments.manage_version       IS '评论管理状态乐观锁版本号，每次状态变更或作者删除成功后加 1';
COMMENT ON COLUMN tbl_community_comments.published_at         IS '公开发布或创建时间（UTC Unix 秒）';
COMMENT ON COLUMN tbl_community_comments.selected_at          IS '首次精选时间（UTC Unix 秒，首次写入后不清空）';
COMMENT ON COLUMN tbl_community_comments.deleted_at           IS '逻辑删除时间（UTC Unix 秒）';
COMMENT ON COLUMN tbl_community_comments.deleted_by           IS '执行删除的用户 ID';
COMMENT ON COLUMN tbl_community_comments.is_featured          IS '是否入选积分精选（与置顶/selected 独立）';
COMMENT ON COLUMN tbl_community_comments.first_featured_at    IS '首次积分精选时间（UTC）';
COMMENT ON COLUMN tbl_community_comments.first_featured_month IS '首次积分精选归属月份（月初日期）';
COMMENT ON COLUMN tbl_community_comments.created_at           IS '创建时间（UTC 无时区时间戳）';
COMMENT ON COLUMN tbl_community_comments.updated_at           IS '最后更新时间（UTC 无时区时间戳）';
COMMENT ON COLUMN tbl_community_comments.deleted              IS '逻辑删除标记：0=未删除 1=已删除';

CREATE INDEX IF NOT EXISTS idx_cc_post
    ON tbl_community_comments (scene, post_id, id);

CREATE INDEX IF NOT EXISTS idx_cc_roots
    ON tbl_community_comments (scene, post_id, published_at, id)
    WHERE deleted = 0 AND status = 1 AND parent_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_cc_children
    ON tbl_community_comments (scene, post_id, parent_id, published_at, id)
    WHERE deleted = 0 AND status = 1;

CREATE INDEX IF NOT EXISTS idx_cc_parent
    ON tbl_community_comments (scene, parent_id, id);

CREATE INDEX IF NOT EXISTS idx_cc_root
    ON tbl_community_comments (scene, root_id, id);

CREATE INDEX IF NOT EXISTS idx_cc_own
    ON tbl_community_comments (scene, author_id, post_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_cc_flat_replies
    ON tbl_community_comments (scene, post_id, root_id, published_at, id)
    WHERE deleted = 0 AND status = 1 AND parent_id IS NOT NULL;
COMMENT ON INDEX idx_cc_flat_replies IS '根下全部层级回复平铺与双向游标索引';

CREATE INDEX IF NOT EXISTS idx_cc_admin_content_trgm
    ON tbl_community_comments USING GIN (content gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_cc_admin_published_page
    ON tbl_community_comments (scene, id DESC)
    WHERE deleted = 0 AND status = 1;

CREATE INDEX IF NOT EXISTS idx_cc_admin_deleted_page
    ON tbl_community_comments (scene, id DESC)
    WHERE deleted = 1 AND status = 4;

CREATE INDEX IF NOT EXISTS idx_cc_scene_public_page
    ON tbl_community_comments (scene, post_id, created_at, id)
    WHERE deleted = 0 AND status = 1 AND parent_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_cc_scene_own_root
    ON tbl_community_comments (scene, post_id, author_id, id DESC)
    WHERE deleted = 0 AND parent_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_cc_admin_status_root
    ON tbl_community_comments (scene, status, id DESC)
    WHERE parent_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_cc_admin_space
    ON tbl_community_comments (scene, author_space_id, id DESC)
    WHERE parent_id IS NULL;

-- -----------------------------------------------------------------------------
-- 16. tbl_community_comment_ext（评论高频计数扩展表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_community_comment_ext (
    id                 BIGINT       GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    scene              VARCHAR(32)  NOT NULL,
    comment_id         BIGINT       NOT NULL,
    post_id            BIGINT       NOT NULL DEFAULT 0,
    direct_reply_count BIGINT       NOT NULL DEFAULT 0,
    like_count         BIGINT       NOT NULL DEFAULT 0,
    like_reached_at    TIMESTAMP(6) NOT NULL,
    created_at         TIMESTAMP    NOT NULL,
    updated_at         TIMESTAMP    NOT NULL,
    deleted            SMALLINT     NOT NULL DEFAULT 0,
    CONSTRAINT uk_cce_scene_comment UNIQUE (scene, comment_id)
);

COMMENT ON TABLE  tbl_community_comment_ext                    IS '社区评论扩展表，垂直拆分高频点赞/回复计数与点赞达成时间';
COMMENT ON COLUMN tbl_community_comment_ext.scene              IS '社区场景标识：discover / featured';
COMMENT ON COLUMN tbl_community_comment_ext.comment_id         IS '对应评论主表 ID，同一场景每条评论唯一一条扩展记录';
COMMENT ON COLUMN tbl_community_comment_ext.post_id            IS '冗余帖子 ID（新写入必须填写真实 posts.id，0 仅兼容历史数据）';
COMMENT ON COLUMN tbl_community_comment_ext.direct_reply_count IS '已发布且未删除的直接子回复数';
COMMENT ON COLUMN tbl_community_comment_ext.like_count         IS '当前有效点赞数';
COMMENT ON COLUMN tbl_community_comment_ext.like_reached_at    IS '最近达到当前点赞数的 UTC 时间（微秒精度）';
COMMENT ON COLUMN tbl_community_comment_ext.deleted            IS '逻辑删除标记：0=未删除 1=随评论删除';

CREATE INDEX IF NOT EXISTS idx_cce_scene_rank
    ON tbl_community_comment_ext (scene, post_id, like_count DESC, comment_id)
    WHERE deleted = 0;

-- -----------------------------------------------------------------------------
-- 17. tbl_community_comment_post_states（帖子级评论统计、置顶与匿名号状态表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_community_comment_post_states (
    id                   BIGINT      GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    scene                VARCHAR(32) NOT NULL,
    post_id              BIGINT      NOT NULL,
    public_comment_count BIGINT      NOT NULL DEFAULT 0,
    public_root_count    BIGINT      NOT NULL DEFAULT 0,
    pinned_comment_id    BIGINT,
    last_allocated_no    BIGINT      NOT NULL DEFAULT 0,
    created_at           TIMESTAMP   NOT NULL,
    updated_at           TIMESTAMP   NOT NULL,
    deleted              SMALLINT    NOT NULL DEFAULT 0,
    CONSTRAINT uk_ccps_scene_post UNIQUE (scene, post_id)
);

COMMENT ON TABLE  tbl_community_comment_post_states                      IS '社区帖子评论统计、置顶及匿名编号分配状态表';
COMMENT ON COLUMN tbl_community_comment_post_states.scene                IS '社区场景标识：discover / featured';
COMMENT ON COLUMN tbl_community_comment_post_states.post_id              IS '所属帖子 ID，同一场景每篇帖子唯一一条状态记录';
COMMENT ON COLUMN tbl_community_comment_post_states.public_comment_count IS '全部层级已发布且未删除的评论总数';
COMMENT ON COLUMN tbl_community_comment_post_states.public_root_count    IS '已发布且未删除的一级主评论数';
COMMENT ON COLUMN tbl_community_comment_post_states.pinned_comment_id    IS '当前置顶评论或回复 ID，无置顶时为空';
COMMENT ON COLUMN tbl_community_comment_post_states.last_allocated_no    IS '在帖子状态锁内最后分配的匿名序号（随评论事务一起提交）';
COMMENT ON COLUMN tbl_community_comment_post_states.deleted              IS '逻辑删除标记：0=未删除 1=已删除';

-- -----------------------------------------------------------------------------
-- 18. tbl_community_comment_likes（评论点赞关系表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_community_comment_likes (
    id         BIGINT      GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    scene      VARCHAR(32) NOT NULL,
    comment_id BIGINT      NOT NULL,
    user_id    BIGINT      NOT NULL,
    created_at TIMESTAMP   NOT NULL,
    updated_at TIMESTAMP   NOT NULL,
    deleted    SMALLINT    NOT NULL DEFAULT 0,
    CONSTRAINT uk_ccl_scene_comment_user UNIQUE (scene, comment_id, user_id)
);

COMMENT ON TABLE  tbl_community_comment_likes            IS '社区评论点赞关系表';
COMMENT ON COLUMN tbl_community_comment_likes.scene      IS '社区场景标识：discover / featured';
COMMENT ON COLUMN tbl_community_comment_likes.comment_id IS '被点赞评论 ID';
COMMENT ON COLUMN tbl_community_comment_likes.user_id    IS '点赞用户 ID';
COMMENT ON COLUMN tbl_community_comment_likes.deleted    IS '逻辑删除标记：0=有效点赞 1=已取消点赞';

-- -----------------------------------------------------------------------------
-- 19. tbl_community_comment_audit_records（评论同步审核记录表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_community_comment_audit_records (
    id                  BIGINT       GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    scene               VARCHAR(32)  NOT NULL,
    execution_id        UUID         NOT NULL,
    actor_id            BIGINT       NOT NULL,
    client_request_id   UUID         NOT NULL,
    comment_id          BIGINT       NOT NULL DEFAULT 0,
    provider            VARCHAR(16)  NOT NULL,
    result              VARCHAR(16)  NOT NULL,
    reason_code         VARCHAR(64),
    provider_request_id VARCHAR(256),
    policy_version      VARCHAR(64)  NOT NULL,
    model_version       VARCHAR(128),
    latency_ms          INTEGER      NOT NULL,
    created_at          TIMESTAMP    NOT NULL,
    updated_at          TIMESTAMP    NOT NULL,
    deleted             SMALLINT     NOT NULL DEFAULT 0,
    CONSTRAINT uk_ccar_scene_exec_provider UNIQUE (scene, execution_id, provider)
);

COMMENT ON TABLE  tbl_community_comment_audit_records                     IS '社区评论同步审核记录表（支持本地词库与外部 HTTP 审核扩展）';
COMMENT ON COLUMN tbl_community_comment_audit_records.scene               IS '社区场景标识：discover / featured';
COMMENT ON COLUMN tbl_community_comment_audit_records.execution_id        IS '本次审核执行流水号（区分同请求号的并发重试）';
COMMENT ON COLUMN tbl_community_comment_audit_records.actor_id            IS '提交评论的用户 ID';
COMMENT ON COLUMN tbl_community_comment_audit_records.client_request_id   IS '客户端幂等请求号';
COMMENT ON COLUMN tbl_community_comment_audit_records.comment_id          IS '审核通过并发布的评论 ID，未发布为 0';
COMMENT ON COLUMN tbl_community_comment_audit_records.provider            IS '审核提供方：local（本地敏感词库）、http（外部审核服务）等';
COMMENT ON COLUMN tbl_community_comment_audit_records.result              IS '审核结果：pass=通过 reject=拒绝 error=异常 cancelled=取消';
COMMENT ON COLUMN tbl_community_comment_audit_records.reason_code         IS '命中原因、超时或错误编码';
COMMENT ON COLUMN tbl_community_comment_audit_records.provider_request_id IS '外部审核服务请求追踪号';
COMMENT ON COLUMN tbl_community_comment_audit_records.policy_version      IS '当前场景审核策略版本号';
COMMENT ON COLUMN tbl_community_comment_audit_records.model_version       IS '审核模型或词库版本号';
COMMENT ON COLUMN tbl_community_comment_audit_records.latency_ms          IS '审核耗时（毫秒）';

CREATE INDEX IF NOT EXISTS idx_cc_audit_request
    ON tbl_community_comment_audit_records (scene, actor_id, client_request_id, created_at);

CREATE INDEX IF NOT EXISTS idx_cc_audit_comment
    ON tbl_community_comment_audit_records (scene, comment_id)
    WHERE deleted = 0 AND comment_id > 0;

-- -----------------------------------------------------------------------------
-- 20. tbl_community_interaction_reminders（站内互动提醒收件箱表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_community_interaction_reminders (
    id                 BIGINT       GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    scene              VARCHAR(32)  NOT NULL,
    type               VARCHAR(8)   NOT NULL,
    recipient_id       BIGINT       NOT NULL,
    actor_id           BIGINT       NOT NULL,
    post_id            BIGINT       NOT NULL,
    source_comment_id  BIGINT       NOT NULL,
    parent_comment_id  BIGINT       NOT NULL,
    root_comment_id    BIGINT       NOT NULL,
    actor_name         VARCHAR(256) NOT NULL,
    actor_is_anonymous BOOLEAN      NOT NULL DEFAULT FALSE,
    actor_anonymous_no BIGINT,
    read_at            BIGINT,
    created_at         TIMESTAMP    NOT NULL,
    updated_at         TIMESTAMP    NOT NULL,
    deleted            SMALLINT     NOT NULL DEFAULT 0,
    CONSTRAINT uk_ccir_scene_type_src_actor UNIQUE (scene, type, source_comment_id, actor_id)
);

COMMENT ON TABLE  tbl_community_interaction_reminders                    IS '社区评论互动提醒收件箱表（承接回复与评论点赞站内通知）';
COMMENT ON COLUMN tbl_community_interaction_reminders.scene              IS '社区场景标识：discover / featured';
COMMENT ON COLUMN tbl_community_interaction_reminders.type               IS '提醒类型：reply=回复 like=点赞';
COMMENT ON COLUMN tbl_community_interaction_reminders.recipient_id       IS '接收人用户 ID（reply 为父级作者，like 为被赞评论作者）';
COMMENT ON COLUMN tbl_community_interaction_reminders.actor_id           IS '触发互动的用户 ID';
COMMENT ON COLUMN tbl_community_interaction_reminders.post_id            IS '所属帖子 ID';
COMMENT ON COLUMN tbl_community_interaction_reminders.source_comment_id  IS '定位目标评论 ID（reply 为新回复，like 为被赞评论）';
COMMENT ON COLUMN tbl_community_interaction_reminders.parent_comment_id  IS '定位目标直接父评论 ID，一级评论为 0';
COMMENT ON COLUMN tbl_community_interaction_reminders.root_comment_id    IS '定位目标所属根评论 ID';
COMMENT ON COLUMN tbl_community_interaction_reminders.actor_name         IS '互动者名称快照';
COMMENT ON COLUMN tbl_community_interaction_reminders.actor_is_anonymous IS '互动发起者是否匿名（reply 复制发起回复匿名态，like 保持原点赞者展示）';
COMMENT ON COLUMN tbl_community_interaction_reminders.actor_anonymous_no IS '互动发起者持久匿名编号快照';
COMMENT ON COLUMN tbl_community_interaction_reminders.read_at            IS '首次已读时间（UTC Unix 秒，未读为 NULL）';

CREATE INDEX IF NOT EXISTS idx_cc_reminder_list
    ON tbl_community_interaction_reminders (scene, recipient_id, id DESC)
    WHERE deleted = 0;

CREATE INDEX IF NOT EXISTS idx_cc_reminder_unread
    ON tbl_community_interaction_reminders (scene, recipient_id, id DESC)
    WHERE deleted = 0 AND read_at IS NULL;

-- -----------------------------------------------------------------------------
-- 21. tbl_community_comment_admin_logs（评论管理操作审计表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_community_comment_admin_logs (
    id                BIGINT       GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    scene             VARCHAR(32)  NOT NULL,
    scope             VARCHAR(16)  NOT NULL DEFAULT 'comment',
    action            VARCHAR(32)  NOT NULL DEFAULT 'legacyPin',
    post_id           BIGINT       NOT NULL,
    comment_id        BIGINT,
    operator_id       BIGINT       NOT NULL,
    operator_name     VARCHAR(200) NOT NULL DEFAULT '',
    old_pinned_id     BIGINT,
    new_pinned_id     BIGINT,
    client_request_id UUID         NOT NULL,
    before_state      JSONB        NOT NULL DEFAULT '{}'::jsonb,
    after_state       JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at        TIMESTAMP    NOT NULL,
    updated_at        TIMESTAMP    NOT NULL,
    deleted           SMALLINT     NOT NULL DEFAULT 0,
    CONSTRAINT uk_ccal_scene_op_req UNIQUE (scene, operator_id, client_request_id)
);

COMMENT ON TABLE  tbl_community_comment_admin_logs                   IS '社区评论管理操作审计表';
COMMENT ON COLUMN tbl_community_comment_admin_logs.scene             IS '社区场景标识：discover / featured';
COMMENT ON COLUMN tbl_community_comment_admin_logs.scope             IS '操作范围：comment=评论操作 scene=场景总开关 post=逐帖评论开关';
COMMENT ON COLUMN tbl_community_comment_admin_logs.action            IS '操作类型：pin/unpin/setSceneEnabled/select/notSelect/unselect/riskDelete/restore/setPostCommentsEnabled/legacyPin';
COMMENT ON COLUMN tbl_community_comment_admin_logs.post_id           IS '关联帖子 ID；场景全局设置操作为 0';
COMMENT ON COLUMN tbl_community_comment_admin_logs.comment_id        IS '目标评论 ID；取消置顶或场景设置时可为空';
COMMENT ON COLUMN tbl_community_comment_admin_logs.operator_id       IS '管理操作人用户 ID';
COMMENT ON COLUMN tbl_community_comment_admin_logs.operator_name     IS '管理操作人名称快照';
COMMENT ON COLUMN tbl_community_comment_admin_logs.old_pinned_id     IS '操作前置顶评论 ID';
COMMENT ON COLUMN tbl_community_comment_admin_logs.new_pinned_id     IS '操作后置顶评论 ID';
COMMENT ON COLUMN tbl_community_comment_admin_logs.client_request_id IS '管理操作幂等请求号';
COMMENT ON COLUMN tbl_community_comment_admin_logs.before_state      IS '操作前状态 JSONB 快照';
COMMENT ON COLUMN tbl_community_comment_admin_logs.after_state       IS '操作后状态 JSONB 快照';

CREATE INDEX IF NOT EXISTS idx_cc_admin_post
    ON tbl_community_comment_admin_logs (scene, post_id, id DESC)
    WHERE deleted = 0;

CREATE INDEX IF NOT EXISTS idx_cc_admin_log_comment
    ON tbl_community_comment_admin_logs (scene, comment_id, id DESC)
    WHERE deleted = 0 AND scope = 'comment' AND comment_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cc_admin_log_old_pin
    ON tbl_community_comment_admin_logs (scene, old_pinned_id, id DESC)
    WHERE deleted = 0 AND scope = 'comment' AND old_pinned_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_cc_admin_log_new_pin
    ON tbl_community_comment_admin_logs (scene, new_pinned_id, id DESC)
    WHERE deleted = 0 AND scope = 'comment' AND new_pinned_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- 22. tbl_community_comment_scene_settings（频道评论全局开关与匿名策略表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_community_comment_scene_settings (
    id                         BIGINT      GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    scene                      VARCHAR(32) NOT NULL UNIQUE,
    enabled                    BOOLEAN     NOT NULL DEFAULT TRUE,
    new_anonymous_enabled      BOOLEAN     NOT NULL DEFAULT FALSE,
    anonymous_first_enabled_at TIMESTAMPTZ,
    version                    BIGINT      NOT NULL DEFAULT 0,
    created_at                 TIMESTAMP   NOT NULL,
    updated_at                 TIMESTAMP   NOT NULL,
    deleted                    SMALLINT    NOT NULL DEFAULT 0
);

COMMENT ON TABLE  tbl_community_comment_scene_settings                            IS '社区频道级评论总开关与匿名准入配置表';
COMMENT ON COLUMN tbl_community_comment_scene_settings.scene                      IS '频道场景标识（唯一）：discover / featured';
COMMENT ON COLUMN tbl_community_comment_scene_settings.enabled                    IS '场景评论总开关：true=允许新增评论和回复 false=禁止新增';
COMMENT ON COLUMN tbl_community_comment_scene_settings.new_anonymous_enabled      IS '新增匿名评论/投稿独立准入开关（不替代整体 enabled）';
COMMENT ON COLUMN tbl_community_comment_scene_settings.anonymous_first_enabled_at IS '匿名功能首次正式启用时间（UTC，仅 NULL 时由设置事务写入，关闭重开不重置）';
COMMENT ON COLUMN tbl_community_comment_scene_settings.version                    IS '乐观锁版本号，每次修改成功后加 1';

-- -----------------------------------------------------------------------------
-- 23. tbl_community_comment_opportunities（评论发表机会终态账本表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_community_comment_opportunities (
    id         BIGINT      GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    scene      VARCHAR(32) NOT NULL,
    post_id    BIGINT      NOT NULL,
    user_id    BIGINT      NOT NULL,
    created_at TIMESTAMP   NOT NULL,
    CONSTRAINT uq_comment_opportunity_once UNIQUE (scene, post_id, user_id)
);

COMMENT ON TABLE  tbl_community_comment_opportunities            IS '单频道单人单帖一次性发表机会终态账本（受限模式使用，删除评论不释放机会）';
COMMENT ON COLUMN tbl_community_comment_opportunities.scene      IS '社区场景标识';
COMMENT ON COLUMN tbl_community_comment_opportunities.post_id    IS '被评论帖子 ID';
COMMENT ON COLUMN tbl_community_comment_opportunities.user_id    IS '用户 ID（审核明确拒绝或发布成功均占用）';
COMMENT ON COLUMN tbl_community_comment_opportunities.created_at IS '机会占用写入时间（UTC）';

-- =============================================================================
-- 六、内容池持久化与轻量排序表（归属 community-pool）
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 24. community_post_inverted_index（倒排索引持久化兜底表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS community_post_inverted_index (
    id           BIGSERIAL    PRIMARY KEY,
    index_type   VARCHAR(32)  NOT NULL,
    index_name   VARCHAR(128) NOT NULL,
    post_id      BIGINT       NOT NULL REFERENCES posts (id),
    publish_time TIMESTAMP    NOT NULL,
    created_at   TIMESTAMP    NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_inverted_index_name_post UNIQUE (index_name, post_id)
);

COMMENT ON TABLE  community_post_inverted_index              IS '社区帖子倒排索引 PG 持久化兜底表（多频道共用，仅保留在线帖子）';
COMMENT ON COLUMN community_post_inverted_index.index_type   IS '频道类型：discover（主发现流）| featured（精选频道）';
COMMENT ON COLUMN community_post_inverted_index.index_name   IS '倒排索引键名，如 community:feed:inverted:discover | community:feed:inverted:featured';
COMMENT ON COLUMN community_post_inverted_index.post_id      IS '关联帖子物理主键 ID';
COMMENT ON COLUMN community_post_inverted_index.publish_time IS '帖子发布时间（倒排 ZSET 排序分值源）';

CREATE INDEX IF NOT EXISTS idx_inverted_index_name_time
    ON community_post_inverted_index (index_name, publish_time DESC);

-- -----------------------------------------------------------------------------
-- 25. community_post_rank_forward（轻量频道正排快照表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS community_post_rank_forward (
    id              BIGSERIAL   PRIMARY KEY,
    post_id         BIGINT      NOT NULL UNIQUE,
    publish_time    BIGINT      NOT NULL DEFAULT 0,
    real_like_count INT         NOT NULL DEFAULT 0,
    status          SMALLINT    NOT NULL DEFAULT 1,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

COMMENT ON TABLE  community_post_rank_forward                 IS '轻量排序频道正排快照持久化表（供 Redis 冷启动与故障恢复）';
COMMENT ON COLUMN community_post_rank_forward.post_id         IS '帖子 ID（全局唯一）';
COMMENT ON COLUMN community_post_rank_forward.publish_time    IS '发布时间（Unix 秒）';
COMMENT ON COLUMN community_post_rank_forward.real_like_count IS '真实点赞数快照';
COMMENT ON COLUMN community_post_rank_forward.status          IS '状态：1=已发布 2=已下架';

-- -----------------------------------------------------------------------------
-- 26. community_post_rank_reverse（轻量频道倒排索引持久化表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS community_post_rank_reverse (
    id             BIGSERIAL    PRIMARY KEY,
    rank_name      VARCHAR(128) NOT NULL,
    post_id        BIGINT       NOT NULL,
    publish_time   BIGINT       NOT NULL DEFAULT 0,
    offline_status SMALLINT     NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_rank_reverse_name_post UNIQUE (rank_name, post_id)
);

COMMENT ON TABLE  community_post_rank_reverse                IS '轻量排序频道倒排索引持久化表';
COMMENT ON COLUMN community_post_rank_reverse.rank_name      IS '榜单 / 倒排索引名称';
COMMENT ON COLUMN community_post_rank_reverse.post_id        IS '帖子 ID';
COMMENT ON COLUMN community_post_rank_reverse.publish_time   IS '发布时间（Unix 秒）';
COMMENT ON COLUMN community_post_rank_reverse.offline_status IS '上下架状态：0=在架 1=下架';

CREATE INDEX IF NOT EXISTS idx_rank_reverse_name_time
    ON community_post_rank_reverse (rank_name, publish_time DESC);

-- =============================================================================
-- 七、积分账本与月度贡献榜表（泛化为空间 space_id 与创作者 user_id）
-- 说明：所有月份字段为月初日期（YYYY-MM-01）；时间戳统一使用 TIMESTAMPTZ。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 27. tbl_score_content_state（内容计分状态表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_score_content_state (
    id                BIGSERIAL   PRIMARY KEY,
    content_type      SMALLINT    NOT NULL,
    content_id        BIGINT      NOT NULL,
    source            SMALLINT    NOT NULL,
    user_id           BIGINT      NOT NULL,
    space_id          BIGINT      NOT NULL,
    attributed_month  DATE        NOT NULL,
    points            INT         NOT NULL,
    status            SMALLINT    NOT NULL,
    first_occurred_at TIMESTAMPTZ NOT NULL,
    updated_at        TIMESTAMPTZ NOT NULL,
    version           INT         NOT NULL DEFAULT 0,
    CONSTRAINT uk_score_state_content UNIQUE (content_type, content_id, source)
);

COMMENT ON TABLE  tbl_score_content_state                   IS '内容计分当前状态表（每内容每积分来源唯一一行）';
COMMENT ON COLUMN tbl_score_content_state.content_type      IS '内容类型：1=帖子 2=评论';
COMMENT ON COLUMN tbl_score_content_state.content_id        IS '内容主键 ID';
COMMENT ON COLUMN tbl_score_content_state.source            IS '积分来源：1=帖子基础分 2=帖子精选分 3=评论基础分 4=评论精选分';
COMMENT ON COLUMN tbl_score_content_state.user_id           IS '创作者用户 ID';
COMMENT ON COLUMN tbl_score_content_state.space_id          IS '归属空间/圈子 ID（首次授予时冻结）';
COMMENT ON COLUMN tbl_score_content_state.attributed_month  IS '归属统计月份（月初日期）';
COMMENT ON COLUMN tbl_score_content_state.points            IS '对应分值';
COMMENT ON COLUMN tbl_score_content_state.status            IS '计分状态：1=已授予(GRANTED) 2=已撤回(REVOKED) 3=已删除终结(DELETED)';
COMMENT ON COLUMN tbl_score_content_state.first_occurred_at IS '首次计分发生时间';
COMMENT ON COLUMN tbl_score_content_state.version           IS '乐观锁版本号';

CREATE INDEX IF NOT EXISTS idx_score_state_status
    ON tbl_score_content_state (content_type, status);

-- -----------------------------------------------------------------------------
-- 28. tbl_score_ledger（积分变动只追加账本表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_score_ledger (
    id                 BIGSERIAL   PRIMARY KEY,
    content_type       SMALLINT    NOT NULL,
    content_id         BIGINT      NOT NULL,
    source             SMALLINT    NOT NULL,
    event              SMALLINT    NOT NULL,
    delta              INT         NOT NULL,
    user_id            BIGINT      NOT NULL,
    user_name          TEXT        NOT NULL DEFAULT '',
    space_id           BIGINT      NOT NULL,
    space_name         TEXT        NOT NULL DEFAULT '',
    attributed_month   DATE        NOT NULL,
    occurred_at        TIMESTAMPTZ NOT NULL,
    origin_occurred_at TIMESTAMPTZ NOT NULL,
    idempotency_key    TEXT        NOT NULL UNIQUE,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

COMMENT ON TABLE  tbl_score_ledger                    IS '积分变动只追加流水账本表';
COMMENT ON COLUMN tbl_score_ledger.content_type       IS '内容类型：1=帖子 2=评论';
COMMENT ON COLUMN tbl_score_ledger.content_id         IS '内容主键 ID';
COMMENT ON COLUMN tbl_score_ledger.source             IS '积分来源：1=帖子基础分 2=帖子精选分 3=评论基础分 4=评论精选分';
COMMENT ON COLUMN tbl_score_ledger.event              IS '流水事件：1=授予 2=下架撤回 3=上架恢复 4=删除撤回';
COMMENT ON COLUMN tbl_score_ledger.delta              IS '本次分值变动量（正为增加，负为扣减）';
COMMENT ON COLUMN tbl_score_ledger.user_id            IS '创作者用户 ID';
COMMENT ON COLUMN tbl_score_ledger.user_name          IS '创作者名称快照（仅展示）';
COMMENT ON COLUMN tbl_score_ledger.space_id           IS '归属空间/圈子 ID';
COMMENT ON COLUMN tbl_score_ledger.space_name         IS '归属空间/圈子名称快照（仅展示）';
COMMENT ON COLUMN tbl_score_ledger.attributed_month   IS '归属统计月份（月初日期）';
COMMENT ON COLUMN tbl_score_ledger.occurred_at        IS '本条流水发生时间';
COMMENT ON COLUMN tbl_score_ledger.origin_occurred_at IS '原始内容首次发生时间';
COMMENT ON COLUMN tbl_score_ledger.idempotency_key    IS '账本写入幂等键';

CREATE INDEX IF NOT EXISTS idx_score_ledger_month_space
    ON tbl_score_ledger (attributed_month, space_id);

CREATE INDEX IF NOT EXISTS idx_score_ledger_content
    ON tbl_score_ledger (content_type, content_id, occurred_at);

-- -----------------------------------------------------------------------------
-- 29. tbl_score_snapshot_batch（月度榜单快照批次表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_score_snapshot_batch (
    id          BIGSERIAL   PRIMARY KEY,
    cutoff_at   TIMESTAMPTZ NOT NULL UNIQUE,
    status      SMALLINT    NOT NULL,
    months      DATE[]      NOT NULL DEFAULT '{}',
    started_at  TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ,
    error       TEXT
);

COMMENT ON TABLE  tbl_score_snapshot_batch             IS '月度贡献榜快照生成批次表';
COMMENT ON COLUMN tbl_score_snapshot_batch.cutoff_at   IS '批次统计截止时间点（唯一）';
COMMENT ON COLUMN tbl_score_snapshot_batch.status      IS '批次状态：1=运行中 2=已成功 3=已失败';
COMMENT ON COLUMN tbl_score_snapshot_batch.months      IS '本批次涵盖统计月份数组';
COMMENT ON COLUMN tbl_score_snapshot_batch.started_at  IS '批次开始时间';
COMMENT ON COLUMN tbl_score_snapshot_batch.finished_at IS '批次结束时间';
COMMENT ON COLUMN tbl_score_snapshot_batch.error       IS '失败错误信息';

-- -----------------------------------------------------------------------------
-- 30. tbl_score_month_publication（月度榜单已发布版本指针表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_score_month_publication (
    id           BIGSERIAL   PRIMARY KEY,
    month        DATE        NOT NULL UNIQUE,
    batch_id     BIGINT      NOT NULL,
    cutoff_at    TIMESTAMPTZ NOT NULL,
    published_at TIMESTAMPTZ NOT NULL,
    revised      BOOLEAN     NOT NULL DEFAULT FALSE,
    delayed      BOOLEAN     NOT NULL DEFAULT FALSE
);

COMMENT ON TABLE  tbl_score_month_publication              IS '月度贡献榜已发布生效版本指针表';
COMMENT ON COLUMN tbl_score_month_publication.month        IS '榜单月份（月初日期，唯一）';
COMMENT ON COLUMN tbl_score_month_publication.batch_id     IS '当前生效快照批次 ID';
COMMENT ON COLUMN tbl_score_month_publication.cutoff_at    IS '生效批次统计截止时间';
COMMENT ON COLUMN tbl_score_month_publication.published_at IS '发布生效时间';
COMMENT ON COLUMN tbl_score_month_publication.revised      IS '是否发生过历史修订';
COMMENT ON COLUMN tbl_score_month_publication.delayed      IS '最新批次是否延迟（失败告警标记）';

-- -----------------------------------------------------------------------------
-- 31. tbl_score_space_month_snapshot（空间/圈子月度贡献快照表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_score_space_month_snapshot (
    id                  BIGSERIAL PRIMARY KEY,
    batch_id            BIGINT    NOT NULL REFERENCES tbl_score_snapshot_batch (id),
    month               DATE      NOT NULL,
    space_id            BIGINT    NOT NULL,
    space_name          TEXT      NOT NULL DEFAULT '',
    total_points        INT       NOT NULL,
    post_base           INT       NOT NULL,
    post_featured       INT       NOT NULL,
    comment_base        INT       NOT NULL,
    comment_featured    INT       NOT NULL,
    contributor_count   INT       NOT NULL,
    featured_post_count INT       NOT NULL,
    rank                INT,
    CONSTRAINT uk_score_space_snapshot UNIQUE (batch_id, month, space_id)
);

COMMENT ON TABLE  tbl_score_space_month_snapshot                     IS '空间 / 圈子月度积分贡献榜快照表';
COMMENT ON COLUMN tbl_score_space_month_snapshot.batch_id            IS '所属快照批次 ID';
COMMENT ON COLUMN tbl_score_space_month_snapshot.month               IS '统计月份（月初日期）';
COMMENT ON COLUMN tbl_score_space_month_snapshot.space_id            IS '空间/圈子 ID';
COMMENT ON COLUMN tbl_score_space_month_snapshot.space_name          IS '空间/圈子名称快照';
COMMENT ON COLUMN tbl_score_space_month_snapshot.total_points        IS '月度总贡献积分';
COMMENT ON COLUMN tbl_score_space_month_snapshot.post_base           IS '帖子基础积分小计';
COMMENT ON COLUMN tbl_score_space_month_snapshot.post_featured       IS '帖子精选积分小计';
COMMENT ON COLUMN tbl_score_space_month_snapshot.comment_base        IS '评论基础积分小计';
COMMENT ON COLUMN tbl_score_space_month_snapshot.comment_featured    IS '评论精选积分小计';
COMMENT ON COLUMN tbl_score_space_month_snapshot.contributor_count   IS '本月有效贡献创作者人数';
COMMENT ON COLUMN tbl_score_space_month_snapshot.featured_post_count IS '本月精选帖子数';
COMMENT ON COLUMN tbl_score_space_month_snapshot.rank                IS '月度排名（0 分可为空）';

-- -----------------------------------------------------------------------------
-- 32. tbl_score_creator_month_snapshot（创作者月度贡献快照表）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS tbl_score_creator_month_snapshot (
    id        BIGSERIAL PRIMARY KEY,
    batch_id  BIGINT    NOT NULL REFERENCES tbl_score_snapshot_batch (id),
    month     DATE      NOT NULL,
    space_id  BIGINT    NOT NULL,
    user_id   BIGINT    NOT NULL,
    user_name TEXT      NOT NULL DEFAULT '',
    points    INT       NOT NULL,
    CONSTRAINT uk_score_creator_snapshot UNIQUE (batch_id, month, space_id, user_id)
);

COMMENT ON TABLE  tbl_score_creator_month_snapshot           IS '创作者月度积分贡献快照表';
COMMENT ON COLUMN tbl_score_creator_month_snapshot.batch_id  IS '所属快照批次 ID';
COMMENT ON COLUMN tbl_score_creator_month_snapshot.month     IS '统计月份（月初日期）';
COMMENT ON COLUMN tbl_score_creator_month_snapshot.space_id  IS '归属空间/圈子 ID';
COMMENT ON COLUMN tbl_score_creator_month_snapshot.user_id   IS '创作者用户 ID';
COMMENT ON COLUMN tbl_score_creator_month_snapshot.user_name IS '创作者展示名称快照';
COMMENT ON COLUMN tbl_score_creator_month_snapshot.points    IS '创作者本月在该空间下的净贡献积分';

-- =============================================================================
-- 八、幂等初始化种子数据
-- =============================================================================

-- 8.1 预置 community 分布式发号段（默认步长 1000）
INSERT INTO id_segments (biz_tag, max_id, step, description)
VALUES
    ('post_id',           100000, 1000, '帖子业务主键 ID（posts.post_id）'),
    ('comment_id',        100000, 1000, '评论主键 ID（tbl_community_comments）'),
    ('clue_id',           100000, 1000, '投稿线索主键 ID（post_submission_clues）'),
    ('template_group_id', 100000, 1000, '发帖模板组主键 ID（template_groups.id）'),
    ('template_item_id',  100000, 1000, '发帖模板条目主键 ID（template_items.id）')
ON CONFLICT (biz_tag) DO NOTHING;

-- 8.2 预置通用社区标签分类
INSERT INTO tag_categories (name, content_source, target_audience, sort_order)
VALUES
    ('经验分享',   0, 3, 1),
    ('精选案例',   0, 3, 2),
    ('工具与方法', 0, 3, 3),
    ('社区活动',   0, 3, 4)
ON CONFLICT (name) DO NOTHING;

-- 8.3 预置示例通用社区标签（按分类名关联，不硬编码自增分类 ID，保证幂等）
INSERT INTO tags (category_id, name, status, content_source, target_audience)
SELECT c.id, v.tag_name, 1, 0, 3
FROM tag_categories AS c
JOIN (
    VALUES
        ('经验分享',   '实战复盘'),
        ('经验分享',   '避坑指南'),
        ('经验分享',   '进阶技巧'),
        ('精选案例',   '深度长文'),
        ('精选案例',   '视频讲解'),
        ('精选案例',   '精华合集'),
        ('工具与方法', '效率工具'),
        ('工具与方法', '模板资源'),
        ('工具与方法', '工作流'),
        ('社区活动',   '官方公告'),
        ('社区活动',   '话题讨论'),
        ('社区活动',   '每周推荐')
) AS v(category_name, tag_name)
  ON c.name = v.category_name
WHERE c.is_deleted = FALSE
ON CONFLICT (category_id, name) DO NOTHING;

-- 8.4 预置默认双频道评论场景开关（discover 与 featured 默认开启）
INSERT INTO tbl_community_comment_scene_settings (
    scene, enabled, new_anonymous_enabled, anonymous_first_enabled_at,
    version, created_at, updated_at, deleted
)
VALUES
    (
        'discover', TRUE, FALSE, NULL, 0,
        CURRENT_TIMESTAMP AT TIME ZONE 'UTC',
        CURRENT_TIMESTAMP AT TIME ZONE 'UTC',
        0
    ),
    (
        'featured', TRUE, FALSE, NULL, 0,
        CURRENT_TIMESTAMP AT TIME ZONE 'UTC',
        CURRENT_TIMESTAMP AT TIME ZONE 'UTC',
        0
    )
ON CONFLICT (scene) DO NOTHING;

COMMIT;
