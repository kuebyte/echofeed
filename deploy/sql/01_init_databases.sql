-- =============================================================================
-- 01_init_databases.sql
-- 社区 Feed 平台：逻辑数据库初始化脚本（幂等，可重复执行）
--
-- 说明：
--   1. 适配 PostgreSQL 16 官方镜像 /docker-entrypoint-initdb.d/ 自动初始化机制，
--      也支持通过 psql -v ON_ERROR_STOP=1 -f 01_init_databases.sql 重复执行。
--   2. PostgreSQL 禁止在事务块或 DO $$ ... $$ 匿名块内执行 CREATE DATABASE，
--      因此采用 psql 原生支持的 SELECT ... WHERE NOT EXISTS ... \gexec 写法。
--   3. 逻辑数据库规划：
--      - account：用户中心服务独占（账号、认证、空间/圈子与独立发号段）
--      - community  ：社区内容服务与内容池共享（帖子、评论、置顶、模板组、内容池、积分榜与发号段）
-- =============================================================================

SELECT 'CREATE DATABASE account ENCODING ''UTF8'''
WHERE NOT EXISTS (
    SELECT 1 FROM pg_database WHERE datname = 'account'
)\gexec

SELECT 'CREATE DATABASE community ENCODING ''UTF8'''
WHERE NOT EXISTS (
    SELECT 1 FROM pg_database WHERE datname = 'community'
)\gexec

COMMENT ON DATABASE account IS '用户中心独立数据库（账号、JWT 认证、空间/圈子关系与独立发号段）';
COMMENT ON DATABASE community   IS '社区内容核心数据库（帖子、标签、定时发布、置顶、模板组、评论、内容池、积分榜与发号段）';
