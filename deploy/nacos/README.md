# EchoFeed Java Nacos 隔离配置体系说明

本目录管理 `feed-community-java` 的三层分组 Nacos 配置（10 份 YAML）及一键幂等导入脚本 `import-java.sh`。

## 1. 命名空间与三层分组隔离设计

- **独立命名空间**：本地环境使用 `local-java`，生产环境使用 `prod-java`，与共享 Nacos 实例上的其他命名空间彻底隔离。
- **脚本安全守卫**：`import-java.sh` 仅允许操作 `local-java` / `prod-java` 等专属命名空间，显式拦截对 `local` / `prod` 等其他命名空间的写入操作，并基于 `yaml.safe_load_all` 完整支持 Spring Boot 3 多文档 `---` 校验（如 `community-pool.yaml` 拆跑 Profile 禁注册片段）。
- **双前缀职责分离**：通用基础底座配置统一使用 **`base.*`** 前缀（`base.{core,security,feign,mybatis,redis,id,storage}.*`），直接绑定独立通用底座库 `io.github.kuebyte:java-base:0.1.0`；业务专属配置保持 **`echofeed.*`** 前缀（`echofeed.{account,post,pool,gateway,collector,dcc}.*`）。
- **服务发现与 OpenFeign 统一治理**：全部内部微服务通信统一使用 Nacos Discovery（`spring.cloud.nacos.discovery.group: SERVICE_GROUP`）与声明式 OpenFeign（HttpClient5 连接池 + 按 `contextId` 差异化超时 + 禁用 3xx 重定向 + 绕过系统代理），零硬编码 `http://127.0.0.1:808x`。
- **单一凭据源收敛**：HS256 JWT 密钥、内部微服务共享令牌及服务凭证表（默认头 `X-Service-Name` / `X-Service-Token`，支持 `service-aliases` 归一化）统一收口于 `COMMON_GROUP/common-infra.yaml`（`base.security.*` 与 `base.feign.internal-token`），各 `SERVICE_GROUP/*.yaml` 不再重复平铺密钥或令牌。
- **SCA 原生动态配置刷新**：4 份 `DYNAMIC_GROUP/dcc-*.yaml` 均通过各服务 `spring.config.import`（`refreshEnabled=true`）自动加载，配合 `EnvironmentChangeEvent` + `Binder` 预校验原子快照实现零重启安全热更新。

## 2. 三层 Group 与 10 份 DataId 清单

| Group | DataId | 归属服务 / 作用域 | 关键配置项 |
| --- | --- | --- | --- |
| `COMMON_GROUP` | `common-infra.yaml` | 全部 5 个 Java 微服务共享 | 虚拟线程、Nacos Discovery（`SERVICE_GROUP`）、OpenFeign 全局连接池（`httpclient.max-connections=200` / `hc5.enabled=true`）与默认超时、Redis（Redisson `StringCodec`）、Kafka、MinIO 双 Endpoint（`base.storage.*`）、MyBatis 插件（`base.mybatis.*`）、单一凭据源（`base.security.*` & `base.feign.*`）、SpringDoc、Actuator / OTel Tracing |
| `SERVICE_GROUP` | `account-service.yaml` | `account-service` (`:8081`/`:9081`) | PG `account`、bcrypt、Redis 用户资料键前缀 `account:user:profile:`、默认空间 `public-square`、分布式发号器（`base.id.*`） |
| `SERVICE_GROUP` | `community-post.yaml` | `community-post` (`:8082`/`:9082`) | PG `community`、OpenFeign `accountClient`（5s）、Kafka `community.post.events`、Outbox、定时发布、评论审核与游标签名密钥、分布式发号器（`base.id.*`） |
| `SERVICE_GROUP` | `community-pool.yaml` | `community-pool` (`:8083`/`:9083`，拆跑 `:9084`/`:9085`) | PG `community`、Kafka 双消费者组（`community-pool-event-consumer` / `community-pool-report-consumer`）、多文档 `event-consumer \| report-consumer` 强制 `discovery.register-enabled: false` 且 `config.enabled: true` |
| `SERVICE_GROUP` | `community-gateway.yaml` | `community-gateway` (`:8080`/`:9080`) | `base.core.global-exception-handler.enabled: false`、`base.feign.service-name: community-gateway`、OpenFeign 7 套独立 `contextId` 差异化超时（`accountClient` / `communityPoolClient` / `communityPostClient` / `communityPinClient` 50ms / `communityPostProxyClient` / `communityCommentClient` 6.5s / `contributionRankClient` 5s）、Nacos 服务发现模式、游客浏览公开 Feed、Caffeine L1 降级缓存 |
| `SERVICE_GROUP` | `event-collector.yaml` | `event-collector` (`:8086`/`:9086`) | OpenFeign `accountClient`、请求体 10MiB 上限、Kafka 4 Topic 路由默认值、可选 JWT 验签、Redis Top500 频控前缀 `collector:freq:uid:` / `collector:freq:device:` |
| `DYNAMIC_GROUP` | `dcc-community-gateway.yaml` | `community-gateway`（前缀 `echofeed.dcc.gateway`） | 频道准入门禁（`admission.enabled: false` 透传）、排序权重、Feed 降级开关、上传白名单 |
| `DYNAMIC_GROUP` | `dcc-community-pool.yaml` | `community-pool`（前缀 `echofeed.dcc.pool`） | 置顶时长（`post.pin-duration`）、排序权重、曝光未点降权（阈值 3 / `-80`）、已读沉底（`-500`）、浏览时长门禁与时段静默窗 |
| `DYNAMIC_GROUP` | `dcc-community-post.yaml` | `community-post`（前缀 `echofeed.dcc.post`） | 置顶时长（`post.pin-duration`）、本地敏感词审核策略、评论/点赞限流参数、定时发布开关与分场景匿名词池 |
| `DYNAMIC_GROUP` | `dcc-event-collector.yaml` | `event-collector`（前缀 `echofeed.dcc.collector`） | 场景路由至 `community.track.events`、分钟级 Top500 频控阈值与防刷拦截开关、鉴权降级策略 |

## 3. 导入命令

```bash
# 本地开发预演校验（零网络请求，含多文档 YAML 语法检查）
./deploy/nacos/import-java.sh --namespace local-java --dry-run

# 本地开发一键幂等导入（自动创建 local-java 命名空间，不影响共享 Nacos 上的其他命名空间）
./deploy/nacos/import-java.sh --namespace local-java -u nacos -p nacos

# 生产模板预演与渲染校验（零网络请求）
./deploy/nacos/import-java.sh --namespace prod-java --render --dry-run

# 生产环境注入真实密钥后严格校验并发布
PG_PASSWORD=... JWT_SECRET=... INTERNAL_SERVICE_TOKEN=... \
STORAGE_ACCESS_KEY=... STORAGE_SECRET_KEY=... COMMENT_CURSOR_KEY_V1=... \
./deploy/nacos/import-java.sh --namespace prod-java --render --strict -u nacos -p '<password>'
```

## 4. `prod-java` 必填密钥环境变量（零硬编码）

| 环境变量 | 说明 | 引用文件 |
| --- | --- | --- |
| `PG_PASSWORD` | PostgreSQL 数据库密码 | `account-service.yaml`、`community-post.yaml`、`community-pool.yaml` |
| `JWT_SECRET` | JWT HS256 签名密钥（要求 ≥32 字节） | `common-infra.yaml` |
| `INTERNAL_SERVICE_TOKEN` | 内部服务调用共享令牌（单一凭据源） | `common-infra.yaml` |
| `STORAGE_ACCESS_KEY` | MinIO / S3 Access Key | `common-infra.yaml` |
| `STORAGE_SECRET_KEY` | MinIO / S3 Secret Key | `common-infra.yaml` |
| `COMMENT_CURSOR_KEY_V1` | 评论游标签名密钥 | `community-post.yaml` |
