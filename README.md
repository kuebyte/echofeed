# EchoFeed

[![CI](https://github.com/kuebyte/echofeed/actions/workflows/ci.yml/badge.svg)](https://github.com/kuebyte/echofeed/actions/workflows/ci.yml)
[![Java](https://img.shields.io/badge/Java-21%20LTS-blue.svg)](https://adoptium.net/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![Spring Cloud](https://img.shields.io/badge/Spring%20Cloud-2025.0.3-brightgreen.svg)](https://spring.io/projects/spring-cloud)
[![Spring Cloud Alibaba](https://img.shields.io/badge/Spring%20Cloud%20Alibaba-2025.0.0.0-brightgreen.svg)](https://sca.aliyun.com/)
[![License](https://img.shields.io/badge/License-Apache%202.0-orange.svg)](LICENSE)

**EchoFeed** 是一套基于 **Java 21 LTS + Spring Boot 3.5 + Spring Cloud 2025.0 + Spring Cloud Alibaba 2025.0** 构建的社区内容 Feed 平台后端微服务工程，涵盖账号与空间（圈子）管理、多场景推荐 Feed 召回与精排重排、图文/视频发帖与定时发布、事务型 Outbox 事件投递、评论审核与跨空间互动提醒、月度贡献积分榜、MinIO/S3 预签名直传以及实时行为埋点推荐反馈闭环。

- **配套前端 Web 仓库**：[kuebyte/echofeed-web](https://github.com/kuebyte/echofeed-web)（React 19 + TypeScript + Vite 6 + Tailwind CSS + shadcn/ui 五屏社区前端）
- **配套通用基础设施底座**：[kuebyte/java-base](https://github.com/kuebyte/java-base)（`io.github.kuebyte:base-bom:0.1.0` + 7 个零业务耦合 Spring Boot Starter）

---

## 1. 系统架构与核心链路

### 微服务全景架构与通信拓扑

<p align="center">
  <img src="docs/assets/architecture.png" alt="EchoFeed 微服务全景架构与通信拓扑" width="100%" />
</p>

### 多场景 Feed 召回、重排与实时反馈闭环

<p align="center">
  <img src="docs/assets/feed-pipeline.png" alt="EchoFeed 多场景 Feed 召回、重排与实时反馈闭环" width="100%" />
</p>

### 配套 Web 端运行效果

> 更多 5 屏完整交互界面截图请见前端仓 [kuebyte/echofeed-web](https://github.com/kuebyte/echofeed-web)。

<p align="center">
  <img src="docs/assets/preview-feed.png" alt="EchoFeed 社区推荐时间流运行效果" width="100%" />
</p>

---

## 2. 技术栈与工程规范亮点

| 维度 | 选型与实现要点 |
| --- | --- |
| 运行时与并发 | **Java 21 LTS**（全服务开启虚拟线程 `spring.threads.virtual.enabled=true` + Spring 托管执行器 + `ContextPropagatingTaskDecorator` 透传 `UserContext` 与 MDC） |
| 微服务框架 | **Spring Boot `3.5.16` + Spring Cloud `2025.0.3` + Spring Cloud Alibaba `2025.0.0.0`**（通过 `io.github.kuebyte:base-bom:0.1.0` 统一托管） |
| 服务通信（RPC） | 100% 声明式 **OpenFeign + Nacos Discovery + LoadBalancer**（`api/` 聚合 7 个 `@FeignClient`，按 `contextId` 隔离超时，HttpClient 5 禁 3xx 重定向且绕过系统代理直连内网） |
| 代码分层 | 传统清晰四层：**`Controller -> Service -> (Manager) -> Mapper (+ XML)`**（全量 JSR-303 `@Valid` + `@CurrentUser` 参数解析 + MapStruct + Lombok） |
| 数据持久层 | **PostgreSQL 16 + MyBatis-Plus `3.5.19` + 35 份外置 XML Mapper**（简单查询走 `LambdaQueryWrapper`，复杂 PG 方言与聚合下推归 XML，`AuditMetaObjectHandler` 自动填充，严守事务外 RPC/Kafka/Redis 边界） |
| 缓存与并发 | **纯 Redisson `3.52.0`**（显式排除 Lettuce / Jedis，全局强制 `StringCodec.INSTANCE`）+ **14 份外置 `.lua` 脚本**（`evalSha` + `RBatch` Pipeline）+ `@DistributedLock` AOP + Caffeine 进程内有界缓存 |
| 消息与容错 | **Spring Kafka**（5 标准 Topic + `DefaultErrorHandler` & `*.DLT` 死信队列 + 批量异步发送）+ Redis 故障自动降级直查 PG |
| 分布式发号与存储 | Leaf-Segment 双缓冲与动态步长（`REQUIRES_NEW` 防回滚重号）+ 60-bit Feistel 混淆 + 63-bit 正交 Snowflake 无 Pinning 降级；AWS SDK v2 MinIO/S3 双 Endpoint 预签名 |
| 配置与文档 | Nacos 三层 Group（`COMMON_GROUP` / `SERVICE_GROUP` / `DYNAMIC_GROUP`）+ `EnvironmentChangeEvent` 预校验原子切换快照 + **SpringDoc OpenAPI 3**（`/v3/api-docs`） |

---

## 3. 仓库模块结构

本仓采用高度对称的双聚合模块布局（**11 个 Maven 模块**：根工程 + `api/` 3 契约模块 + `services/` 5 微服务模块）以及完整开箱即用的 `deploy/` 基础设施编排：

```text
echofeed/
├── pom.xml                           # 父工程（import io.github.kuebyte:base-bom:0.1.0）
├── api/                              # 声明式 OpenFeign RPC 契约聚合模块
│   ├── account-api/              # account-service Feign 契约与共享 DTO
│   ├── community-post-api/           # community-post 多 contextId Feign 契约与 CommentResponse
│   └── community-pool-api/           # community-pool 倒排/双场景正排/曝光点击契约
├── services/                         # 5 个独立 Spring Boot 微服务聚合模块
│   ├── account-service/                  # :8081/:9081 账号注册登录、JWT 签发与黑名单、资料缓存、空间 CRUD
│   ├── community-post/               # :8082/:9082 图文/视频发帖、定时发布、Outbox、点赞、评论审核与提醒、贡献榜
│   ├── community-pool/               # :8083/:9083 内容池召回与双 Kafka 消费者（支持合跑 all 与拆跑 api/event/report）
│   ├── community-gateway/            # :8080/:9080 C 端聚合主网关、Feed 多路召回精排重排、频道门禁与媒体预签名
│   └── event-collector/              # :8086/:9086 埋点批量采集（兼容 sendBeacon text/plain）、Kafka 分流与 Top500 频控
└── deploy/
    ├── docker/                       # PostgreSQL 16 + Redis 7 + Kafka KRaft + Nacos 2.4 + MinIO + Nginx 编排
    ├── sql/                          # 幂等建库、建表与种子初始化脚本（01~03）
    ├── nacos/                        # local-java / prod-java 三层配置模板与一键导入脚本
    └── scripts/                      # start_java_stack.sh / stop_java_stack.sh 一键启停脚本
```

---

## 4. 快速开始（从零一键启动）

### 前置环境
- **JDK 21 LTS**
- **Docker & Docker Compose**（拉起 PostgreSQL 16 / Redis 7 / Kafka / Nacos / MinIO）

### 步骤 1：克隆并安装通用基础库 `java-base`

```bash
git clone https://github.com/kuebyte/java-base.git
cd java-base
./mvnw -B -DskipTests install
cd ..
```

> 若 IDE（如 IntelliJ IDEA）配置了自定义 Maven `settings.xml` / 本地仓库路径，请加上 `-s <settings.xml>` 保持一致。

### 步骤 2：克隆本仓并启动 5 个基础中间件（自动建库/建表/建 Topic/建 MinIO 桶）

```bash
git clone https://github.com/kuebyte/echofeed.git
cd echofeed

# 启动 PostgreSQL 16、Redis 7、Kafka KRaft、Nacos 2.4、MinIO 及一次性初始化容器
cd deploy/docker
cp .env.example .env
docker compose up -d
docker compose ps -a
cd ../..
```

### 步骤 3：一键导入 Nacos 配置模板（`local-java` 命名空间）

```bash
# 幂等导入 10 份配置（COMMON_GROUP 1 + SERVICE_GROUP 5 + DYNAMIC_GROUP 4）
./deploy/nacos/import-java.sh --namespace local-java -u nacos -p nacos
```

> **安全提醒**：`deploy/nacos/local-java/**` 与 `deploy/docker/.env.example` 中的 `dev-only-change-me*` 密钥仅用于本地开发，生产部署请使用 `prod-java` 模板并通过环境变量注入真实凭据。

### 步骤 4：编译测试并一键拉起全部 5 个微服务

```bash
# 运行全部 11 个模块单元测试与切片集成测试（275 项用例）
./mvnw -B clean test

# 一键打包并拉起全部 5 个 Java 微服务（默认合跑 community-pool；日志与 JAR 隔离在 /tmp/feed-community-java/）
./deploy/scripts/start_java_stack.sh
```

常用运维命令：

```bash
# 跳过打包直接重拉已有 Fat JAR
./deploy/scripts/start_java_stack.sh --no-build

# 拆跑模式：将 community-pool 拆为 api / event-consumer / report-consumer 3 进程（消费进程自动关闭 Nacos 注册）
./deploy/scripts/start_java_stack.sh --pool-split

# 单独重启某个服务
./deploy/scripts/start_java_stack.sh --only community-gateway

# 优雅停止全部 Java 进程（不影响 Docker 容器）
./deploy/scripts/stop_java_stack.sh
```

---

## 5. 服务端口与 OpenAPI 文档

| 服务 | HTTP 业务端口 | Management / Actuator | Swagger / OpenAPI 3 | 说明 |
| --- | --- | --- | --- | --- |
| `community-gateway` | `8080` | `9080` | `http://127.0.0.1:8080/v3/api-docs` | C 端主网关与 Feed 排序编排 |
| `account-service` | `8081` | `9081` | `http://127.0.0.1:8081/v3/api-docs` | 账号认证、JWT 黑名单与空间管理 |
| `community-post` | `8082` | `9082` | `http://127.0.0.1:8082/v3/api-docs` | 帖子、评论、点赞、定时发布与贡献榜 |
| `community-pool` | `8083` | `9083` (`9084`/`9085` 拆跑) | `http://127.0.0.1:8083/v3/api-docs` | 内容池索引查询与双 Kafka 消费者 |
| `event-collector` | `8086` | `9086` | `http://127.0.0.1:8086/v3/api-docs` | 埋点批量采集、分流与分钟级 Top500 频控 |

## License

本项目基于 [Apache License 2.0](LICENSE) 开源。
