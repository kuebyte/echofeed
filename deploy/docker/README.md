# Docker 基础设施编排指南

本目录提供 EchoFeed 社区平台的统一中间件编排与反向代理入口模板，同时兼容**本机开发**（仅起中间件，Java 微服务在宿主机调试）与**云端/全栈部署**（通过 `--profile app` 连同入口网关与应用服务一同拉起）。

## 目录清单

| 文件 | 用途 |
| --- | --- |
| `docker-compose.yml` | 5 个中间件（PostgreSQL / Redis / Kafka KRaft / Nacos / MinIO）+ 2 个幂等初始化容器（`kafka-init` / `minio-init`）+ `app` profile 下的 `nginx` |
| `nginx.conf` | 统一 API 反向代理模板（支持 `/healthz`、媒体上传体积上限、默认关闭 `/api/admin/v1/`） |
| `.env.example` | 环境变量与端口/镜像标签覆盖模板（复制为 `.env` 使用） |
| `.gitignore` | 忽略本地持久化目录 `data/` 与敏感配置文件 `.env` |

## 服务与默认端口

| 服务名（容器内 DNS） | 默认镜像 | 宿主机默认端口 | 持久化目录 | 说明 |
| --- | --- | --- | --- | --- |
| `postgres` | `postgres:16-alpine` | `5432` | `./data/postgres` | 首次启动自动挂载执行 `../sql/` 下的基线建库建表脚本 |
| `redis` | `redis:7.4-alpine` | `6379` | `./data/redis` | 开启 AOF，默认无密码，支持 `REDIS_PASSWORD` |
| `kafka` | `apache/kafka:4.0.0` | `9094`（容器内 `9092`） | `./data/kafka` | KRaft 单节点无 ZK；`kafka-init` 自动幂等创建 5 个标准 Topic（3 分区 1 副本） |
| `nacos` | `nacos/nacos-server:v2.4.3` | `8848` / `9848` | `./data/nacos` | Standalone 内置 Derby；配合 `../nacos/import-java.sh` 一键导入配置 |
| `minio` | `minio/minio:latest` | `9000`（API） / `9001`（Console） | `./data/minio` | `minio-init` 自动幂等创建桶 `community-media` 并开放匿名只读下载 |
| `nginx` *(app profile)* | `nginx:1.27-alpine` | `8000` | 只读挂载 `./nginx.conf` | 统一 API 网关入口，默认不随基础中间件启动 |

### Kafka 自动初始化 Topic 清单

`kafka-init` 会在 `kafka` 健康检查通过后幂等创建以下 5 个 Topic（`partitions=3`, `replication-factor=1`）：

1. `community.post.events`
2. `community.track.events`
3. `track.page.duration`
4. `track.general.events`
5. `track.user.profile`

## 快速开始

### 1. 准备环境变量（可选）

```bash
cd deploy/docker
cp .env.example .env
```

- 所有服务均配置了 `pull_policy: if_not_present`，若本机已缓存对应镜像标签则不会重复拉取；如需复用本机其他版本标签，直接在 `.env` 修改 `*_IMAGE` 即可。
- **本机端口冲突提示**：若宿主机已有其他项目的 PostgreSQL（`5432`）、Redis（`6379`）或 Nacos（`8848`/`9848`）占用默认端口，**请勿随意停止无关容器**，只需在 `.env` 中修改对应端口（如 `POSTGRES_PORT=15432`、`REDIS_PORT=16379`、`NACOS_PORT=18848`、`NACOS_GRPC_PORT=19848`），并同步更新 Nacos `local-java` 配置即可并行隔离运行。

### 2. 本地开发启动（仅中间件）

```bash
# 启动 PostgreSQL、Redis、Kafka(+kafka-init)、Nacos、MinIO(+minio-init)
docker compose up -d

# 查看各容器健康状态与初始化任务退出码（kafka-init / minio-init 应为 Exited (0)）
docker compose ps -a
```

中间件就绪后，可继续导入 Nacos 本地配置（参见 `../nacos/README.md`）：

```bash
../nacos/import-java.sh --namespace local-java -u nacos -p nacos
```

### 3. 云端 / 全栈模式启动（含 Nginx 统一入口）

```bash
# 修改 .env 中的所有 dev-only-change-me 密码与外部地址后再启动
docker compose --profile app up -d

# 校验 Nginx 健康检查端点
curl -i http://127.0.0.1:${NGINX_PORT:-8000}/healthz
```

- Nginx 路由规则见 `nginx.conf`：
  - `/api/v1/auth/`、`/api/v1/users/` -> `account-service:8081`
  - `/api/v1/community/`、`/api/v1/upload/` -> `community-gateway:8080`
  - `/api/v1/events/` -> `event-collector:8086`
  - `/api/admin/v1/` -> `community-post:8082`（默认返回 `403`，按需放开并限制私网网段访问）

## 常用运维与排障

```bash
# 1. 校验编排语法（默认模式与 app 模式）
docker compose config >/dev/null && echo "base config ok"
docker compose --profile app config >/dev/null && echo "app config ok"

# 2. 查看 Kafka 已创建的 Topic
docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list

# 3. 查看一次性初始化容器日志
docker compose logs kafka-init minio-init

# 4. 停止服务（保留 ./data 持久化数据）
docker compose --profile app down

# 5. 如需重新触发 PostgreSQL 的 ../sql 初始化脚本（注意：会清空本地库数据）
docker compose down && rm -rf ./data/postgres && docker compose up -d postgres
```

> **Linux 云服务器提示**：`apache/kafka:4.0.0` 容器默认以 `uid=1000`（`appuser`）运行，若在 Linux 宿主机挂载 `./data/kafka` 时遇到写权限报错，请先执行：
> ```bash
> mkdir -p ./data/kafka && chown -R 1000:1000 ./data/kafka
> ```
