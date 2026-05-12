#!/usr/bin/env bash
# ==============================================================================
# feed-community-java 本地全栈一键打包与启动脚本
#
# 功能说明：
#   1. 只读核查本机 5 个基础中间件（PostgreSQL/Redis/Kafka/Nacos/MinIO）存活状态，
#      绝不停止、重启或重置任何 Docker 容器。
#   2. 所有可执行 JAR、运行日志与 PID 文件统一隔离在 /tmp/feed-community-java/，
#      不污染代码仓库目录，Nacos SDK 本地日志与快照同样重定向至 /tmp。
#   3. 支持四种常用运行模式：
#        - 默认全栈合跑（5 个 JVM，community-pool 单进程 profile=all 省内存）
#        - --pool-split：将 community-pool 拆为 3 进程（:8083/:9083、:9084、:9085）
#        - --no-build：跳过 Maven 打包，直接重拉 /tmp/feed-community-java/jars/ 已有 JAR
#        - --only <service>：仅打包并启动指定单个服务（不干扰其他端口，便于单服务调试与灰度验证）
#   4. 按依赖顺序启动并轮询所有业务 /healthz 与 Actuator /actuator/health 绿灯。
#
# 用法示例：
#   ./deploy/scripts/start_java_stack.sh                        # 全栈打包并启动（5 JVM）
#   ./deploy/scripts/start_java_stack.sh --no-build             # 跳过打包直接重拉
#   ./deploy/scripts/start_java_stack.sh --pool-split           # 全栈拆跑 pool（7 JVM）
#   ./deploy/scripts/start_java_stack.sh --only account-service     # 仅启动单个 account-service 服务
# ==============================================================================

set -euo pipefail

# 禁止辅助 Python 产生 __pycache__/*.pyc 缓存
export PYTHONDONTWRITEBYTECODE=1

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"

# 运行态产物统一隔离在 /tmp，绝不污染 Git 仓库
DEV_ROOT="${FEED_JAVA_DEV_DIR:-/tmp/feed-community-java}"
JAR_DIR="${DEV_ROOT}/jars"
LOG_DIR="${DEV_ROOT}/logs"
PID_DIR="${DEV_ROOT}/pids"
NACOS_CACHE_DIR="${DEV_ROOT}/nacos-cache"

# Nacos 隔离配置与服务发现连接参数（默认连接本机 Nacos 的 local-java 命名空间与 SERVICE_GROUP 分组）
NACOS_ADDR="${NACOS_ADDR:-127.0.0.1:8848}"
NACOS_NAMESPACE="${NACOS_NAMESPACE:-local-java}"
NACOS_DISCOVERY_GROUP="${NACOS_DISCOVERY_GROUP:-SERVICE_GROUP}"
NACOS_USERNAME="${NACOS_USERNAME:-nacos}"
NACOS_PASSWORD="${NACOS_PASSWORD:-nacos}"

# JVM 默认内存与 GC 调优参数（可通过环境变量 JAVA_OPTS 覆盖）
JAVA_OPTS="${JAVA_OPTS:--Xms128m -Xmx384m -XX:+UseG1GC}"
HEALTH_TIMEOUT_SECONDS="${HEALTH_TIMEOUT_SECONDS:-60}"

NO_BUILD=0
POOL_SPLIT=0
ONLY_SERVICES=()
TARGET_PROCS=()
JAVA_BIN=""

log_info() {
  printf '[JAVA-START] %s %s\n' "$(date '+%H:%M:%S')" "$*"
}

log_warn() {
  printf '[JAVA-START][WARN] %s %s\n' "$(date '+%H:%M:%S')" "$*" >&2
}

log_err() {
  printf '[JAVA-START][ERROR] %s %s\n' "$(date '+%H:%M:%S')" "$*" >&2
}

usage() {
  cat <<'EOF'
用法：./deploy/scripts/start_java_stack.sh [选项]

选项：
      --no-build             跳过 Maven 打包，直接重拉 /tmp/feed-community-java/jars/ 下已有 JAR
      --only <service>       仅启动指定服务（可多次指定），不干扰其他端口，便于单服务调试与灰度验证。
                             合法值：account-service | community-post | community-pool |
                                     pool-api | pool-event-consumer | pool-report-consumer |
                                     community-gateway | event-collector
      --pool-split           将 community-pool 拆分为 3 个独立进程启动（:8083/:9083、:9084、:9085）
                             默认合跑单进程（profile=all，:8083/:9083）以节省内存
  -h, --help                 显示本帮助信息

环境变量覆盖：
  FEED_JAVA_DEV_DIR          运行目录（默认 /tmp/feed-community-java）
  NACOS_ADDR                 Nacos 地址（默认 127.0.0.1:8848）
  NACOS_NAMESPACE            Nacos 命名空间（默认 local-java）
  NACOS_DISCOVERY_GROUP      Nacos 服务发现分组（默认 SERVICE_GROUP）
  NACOS_USERNAME             Nacos 用户名（默认 nacos）
  NACOS_PASSWORD             Nacos 密码（默认 nacos）
  JAVA_OPTS                  JVM 启动参数（默认 -Xms128m -Xmx384m -XX:+UseG1GC）
  HEALTH_TIMEOUT_SECONDS     单服务健康等待超时秒数（默认 60）
EOF
}

parse_args() {
  while [[ $# -gt 0 ]]; do
    case "$1" in
      --no-build)
        NO_BUILD=1
        shift
        ;;
      --pool-split)
        POOL_SPLIT=1
        shift
        ;;
      --only)
        [[ $# -ge 2 ]] || { log_err "参数 --only 缺少服务名"; exit 2; }
        ONLY_SERVICES+=("$2")
        shift 2
        ;;
      --only=*)
        ONLY_SERVICES+=("${1#*=}")
        shift
        ;;
      -h|--help)
        usage
        exit 0
        ;;
      *)
        log_err "未知参数：$1（使用 --help 查看用法）"
        exit 2
        ;;
    esac
  done
}

# 解析并校验 Java 21 运行时
detect_java21() {
  local candidates=()
  if [[ -n "${JAVA_HOME:-}" ]]; then
    candidates+=("${JAVA_HOME}")
  fi
  candidates+=(
    "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
    "/opt/homebrew/Cellar/openjdk@21/21.0.10/libexec/openjdk.jdk/Contents/Home"
  )
  if command -v /usr/libexec/java_home >/dev/null 2>&1; then
    local mac_j21
    mac_j21="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
    if [[ -n "${mac_j21}" ]]; then
      candidates+=("${mac_j21}")
    fi
  fi

  local home ver major
  for home in "${candidates[@]}"; do
    if [[ -x "${home}/bin/java" ]]; then
      ver="$("${home}/bin/java" -version 2>&1 | head -n 1)"
      major="$(printf '%s' "${ver}" | sed -n 's/.*"\([0-9][0-9]*\).*/\1/p')"
      if [[ -n "${major}" && "${major}" -ge 21 ]]; then
        export JAVA_HOME="${home}"
        export PATH="${JAVA_HOME}/bin:${PATH}"
        JAVA_BIN="${JAVA_HOME}/bin/java"
        log_info "使用 Java 运行时：${JAVA_BIN} (${ver})"
        return 0
      fi
    fi
  done

  if command -v java >/dev/null 2>&1; then
    ver="$(java -version 2>&1 | head -n 1)"
    major="$(printf '%s' "${ver}" | sed -n 's/.*"\([0-9][0-9]*\).*/\1/p')"
    if [[ -n "${major}" && "${major}" -ge 21 ]]; then
      JAVA_BIN="$(command -v java)"
      log_info "使用 PATH 中的 Java 运行时：${JAVA_BIN} (${ver})"
      return 0
    fi
  fi

  log_err "未找到 Java 21+ 运行环境，请安装 OpenJDK 21 或显式设置 JAVA_HOME"
  exit 1
}

# 将用户指定的服务名解析为严格按依赖顺序排列的进程清单
resolve_target_procs() {
  local requested=()
  if [[ "${#ONLY_SERVICES[@]}" -eq 0 ]]; then
    if [[ "${POOL_SPLIT}" -eq 1 ]]; then
      TARGET_PROCS=(
        "account-service"
        "community-post"
        "pool-api"
        "pool-event-consumer"
        "pool-report-consumer"
        "community-gateway"
        "event-collector"
      )
    else
      TARGET_PROCS=(
        "account-service"
        "community-post"
        "community-pool"
        "community-gateway"
        "event-collector"
      )
    fi
    return 0
  fi

  local item
  for item in "${ONLY_SERVICES[@]}"; do
    case "${item}" in
      account-service|community-post|community-gateway|event-collector|pool-api|pool-event-consumer|pool-report-consumer)
        requested+=("${item}")
        ;;
      community-pool)
        if [[ "${POOL_SPLIT}" -eq 1 ]]; then
          requested+=("pool-api" "pool-event-consumer" "pool-report-consumer")
        else
          requested+=("community-pool")
        fi
        ;;
      *)
        log_err "非法服务名：${item}（合法值：account-service/community-post/community-pool/pool-api/pool-event-consumer/pool-report-consumer/community-gateway/event-collector）"
        exit 2
        ;;
    esac
  done

  # 按标准依赖顺序去重排序
  local ordered=(
    "account-service"
    "community-post"
    "community-pool"
    "pool-api"
    "pool-event-consumer"
    "pool-report-consumer"
    "community-gateway"
    "event-collector"
  )
  local cand req
  for cand in "${ordered[@]}"; do
    for req in "${requested[@]}"; do
      if [[ "${cand}" == "${req}" ]]; then
        TARGET_PROCS+=("${cand}")
        break
      fi
    done
  done
}

# 进程名 -> 所属 Maven 模块目录名映射
proc_to_module() {
  case "$1" in
    account-service)          echo "account-service" ;;
    community-post)       echo "community-post" ;;
    community-pool|pool-api|pool-event-consumer|pool-report-consumer)
                          echo "community-pool" ;;
    community-gateway)    echo "community-gateway" ;;
    event-collector)      echo "event-collector" ;;
    *)                    log_err "未知进程名：$1"; exit 2 ;;
  esac
}

# 进程名 -> 元数据（PROFILE|HTTP_PORT|MGMT_PORT）
proc_meta() {
  case "$1" in
    account-service)          echo "default|8081|9081" ;;
    community-post)       echo "default|8082|9082" ;;
    community-pool)       echo "all|8083|9083" ;;
    pool-api)             echo "api|8083|9083" ;;
    pool-event-consumer)  echo "event-consumer|-|9084" ;;
    pool-report-consumer) echo "report-consumer|-|9085" ;;
    community-gateway)    echo "default|8080|9080" ;;
    event-collector)      echo "default|8086|9086" ;;
    *)                    log_err "未知进程名：$1"; exit 2 ;;
  esac
}

# 1. 只读核查本机 5 个基础中间件存活状态（绝不触碰任何 Docker 容器状态）
check_middlewares() {
  log_info "步骤 1/5：只读核查本机 5 个基础中间件存活状态（PostgreSQL/Redis/Kafka/Nacos/MinIO）..."

  if ! curl -fsS --max-time 3 "http://127.0.0.1:9000/minio/health/live" >/dev/null 2>&1; then
    log_err "MinIO 存活探针失败：http://127.0.0.1:9000/minio/health/live"
    return 1
  fi
  if ! curl -fsS --max-time 3 "http://127.0.0.1:8848/nacos/v1/console/health/readiness" >/dev/null 2>&1; then
    log_err "Nacos 就绪探针失败：http://127.0.0.1:8848/nacos/v1/console/health/readiness"
    return 1
  fi

  python3 - <<'PY'
import socket, sys
targets = [
    ("PostgreSQL",    "127.0.0.1", 5432),
    ("Redis",         "127.0.0.1", 6379),
    ("Kafka",         "127.0.0.1", 9092),
    ("Nacos",         "127.0.0.1", 8848),
    ("MinIO API",     "127.0.0.1", 9000),
    ("MinIO Console", "127.0.0.1", 9001),
]
for name, host, port in targets:
    sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    sock.settimeout(3)
    try:
        sock.connect((host, port))
    except Exception as exc:
        print(f"[JAVA-START][ERROR] 中间件 {name} ({host}:{port}) 不可达：{exc}", file=sys.stderr)
        sys.exit(1)
    finally:
        sock.close()
PY

  log_info "5 个基础中间件全部存活就绪。"
}

# 2. 初始化运行目录、幂等停止目标旧进程并复核目标端口空闲
prepare_runtime_and_ports() {
  log_info "步骤 2/5：初始化运行目录（${DEV_ROOT}）并清理目标旧进程与端口..."
  mkdir -p "${JAR_DIR}" "${LOG_DIR}" "${LOG_DIR}/nacos" "${PID_DIR}" "${NACOS_CACHE_DIR}/snapshot" "${NACOS_CACHE_DIR}/naming"

  if [[ "${#ONLY_SERVICES[@]}" -eq 0 ]]; then
    if ls "${PID_DIR}"/*.pid >/dev/null 2>&1 || pgrep -f -- "-Dechofeed.proc.name=" >/dev/null 2>&1; then
      log_info "检测到已有运行中的 Java 开发进程，调用 stop_java_stack.sh 执行优雅停机..."
      "${SCRIPT_DIR}/stop_java_stack.sh"
    fi
  else
    # 仅停止本次指定的目标进程（若从合跑切拆跑或反之，自动清理互斥的 pool 进程）
    local stop_args=()
    local proc
    for proc in "${TARGET_PROCS[@]}"; do
      stop_args+=(--only "${proc}")
      if [[ "${proc}" == "community-pool" ]]; then
        stop_args+=(--only "pool-api" --only "pool-event-consumer" --only "pool-report-consumer")
      elif [[ "${proc}" == "pool-api" || "${proc}" == "pool-event-consumer" || "${proc}" == "pool-report-consumer" ]]; then
        stop_args+=(--only "community-pool")
      fi
    done
    "${SCRIPT_DIR}/stop_java_stack.sh" "${stop_args[@]}"
  fi

  # 仅检查本次目标进程需要监听的端口，避免 --only 单服务启动模式下误报无关端口占用
  local proc meta profile http_port mgmt_port p
  for proc in "${TARGET_PROCS[@]}"; do
    meta="$(proc_meta "${proc}")"
    IFS='|' read -r profile http_port mgmt_port <<< "${meta}"
    for p in "${http_port}" "${mgmt_port}"; do
      [[ "${p}" == "-" ]] && continue
      if lsof -iTCP:"${p}" -sTCP:LISTEN -n -P >/dev/null 2>&1; then
        log_err "目标端口 ${p}（服务 ${proc}）仍被占用，请先释放后再启动："
        lsof -iTCP:"${p}" -sTCP:LISTEN -n -P >&2 || true
        return 1
      fi
    done
  done

  log_info "目标服务所需端口全部空闲。"
}

# 定位模块编译产出的可执行 Spring Boot JAR 并复制到 /tmp/feed-community-java/jars/
stage_module_jar() {
  local mod="$1"
  local target_dir="${REPO_ROOT}/services/${mod}/target"
  if [[ ! -d "${target_dir}" ]]; then
    log_err "未找到模块编译输出目录：${target_dir}"
    return 1
  fi

  local jar_file=""
  local candidate
  for candidate in "${target_dir}"/*.jar; do
    [[ -f "${candidate}" ]] || continue
    case "${candidate}" in
      *.original|*-sources.jar|*-javadoc.jar|*-plain.jar|*-tests.jar)
        continue
        ;;
      *)
        jar_file="${candidate}"
        break
        ;;
    esac
  done

  if [[ -z "${jar_file}" ]]; then
    log_err "模块 ${mod} 未生成可执行 fat JAR（目录：${target_dir}）"
    return 1
  fi

  cp -f "${jar_file}" "${JAR_DIR}/${mod}.jar"
  log_info "已归档可执行 JAR：${JAR_DIR}/${mod}.jar <- $(basename "${jar_file}")"
}

# 3. 使用仓库内置 ./mvnw 打包所需模块并归档 JAR 至 /tmp/feed-community-java/jars/
build_jars() {
  # 收集去重后的目标模块列表
  local modules=()
  local proc mod existing found
  for proc in "${TARGET_PROCS[@]}"; do
    mod="$(proc_to_module "${proc}")"
    found=0
    for existing in "${modules[@]+"${modules[@]}"}"; do
      if [[ "${existing}" == "${mod}" ]]; then
        found=1
        break
      fi
    done
    if [[ "${found}" -eq 0 ]]; then
      modules+=("${mod}")
    fi
  done

  if [[ "${NO_BUILD}" -eq 1 ]]; then
    log_info "步骤 3/5：检测到 --no-build，跳过 Maven 打包并同步/校验已有 JAR..."
    for mod in "${modules[@]}"; do
      if stage_module_jar "${mod}" >/dev/null 2>&1; then
        log_info "已从模块 target 同步可执行 JAR：${JAR_DIR}/${mod}.jar"
      elif [[ ! -f "${JAR_DIR}/${mod}.jar" ]]; then
        log_err "缺少可执行 JAR：${JAR_DIR}/${mod}.jar（且 services/${mod}/target/ 无可用打包产物），请去掉 --no-build 后重新执行"
        return 1
      fi
    done
    return 0
  fi

  local mvnw="${REPO_ROOT}/mvnw"
  if [[ ! -x "${mvnw}" ]]; then
    log_err "未找到可执行的 Maven Wrapper：${mvnw}"
    return 1
  fi

  log_info "步骤 3/5：使用 ./mvnw 打包目标模块（${modules[*]}）..."
  local pl_list=""
  for mod in "${modules[@]}"; do
    if [[ ! -d "${REPO_ROOT}/services/${mod}" ]]; then
      log_err "目标微服务目录尚未创建：${REPO_ROOT}/services/${mod}"
      return 1
    fi
    if [[ -z "${pl_list}" ]]; then
      pl_list="services/${mod}"
    else
      pl_list="${pl_list},services/${mod}"
    fi
  done

  (
    cd "${REPO_ROOT}"
    "${mvnw}" -B -DskipTests -pl "${pl_list}" -am package
  )

  for mod in "${modules[@]}"; do
    stage_module_jar "${mod}"
  done
  log_info "目标模块打包并归档完成（目录：${JAR_DIR}）。"
}

# 等待单个端口健康探针绿灯（同时兼容 /healthz 与 /actuator/health）
wait_endpoint_ok() {
  local name="$1"
  local port="$2"
  local primary_path="$3"
  local fallback_path="$4"
  local pid_file="$5"
  local log_file="$6"
  local retries=$(( HEALTH_TIMEOUT_SECONDS * 2 ))
  local i pid

  for i in $(seq 1 "${retries}"); do
    if [[ -f "${pid_file}" ]]; then
      pid="$(cat "${pid_file}" 2>/dev/null || true)"
      if [[ -n "${pid}" ]] && ! kill -0 "${pid}" 2>/dev/null; then
        log_err "服务 ${name} (pid=${pid}) 启动后异常退出！日志尾部如下："
        tail -n 50 "${log_file}" >&2 || true
        return 1
      fi
    fi

    if curl -fsS --max-time 2 "http://127.0.0.1:${port}${primary_path}" >/dev/null 2>&1; then
      return 0
    fi
    if [[ -n "${fallback_path}" ]] && curl -fsS --max-time 2 "http://127.0.0.1:${port}${fallback_path}" >/dev/null 2>&1; then
      return 0
    fi
    sleep 0.5
  done

  log_err "等待服务 ${name} 健康探针超时（:${port}${primary_path} | ${fallback_path}），日志尾部如下："
  tail -n 50 "${log_file}" >&2 || true
  return 1
}

# 后台拉起单个 JVM 微服务进程
start_single_jvm() {
  local proc="$1"
  local mod meta profile http_port mgmt_port
  mod="$(proc_to_module "${proc}")"
  meta="$(proc_meta "${proc}")"
  IFS='|' read -r profile http_port mgmt_port <<< "${meta}"

  local jar_path="${JAR_DIR}/${mod}.jar"
  local log_file="${LOG_DIR}/${proc}.log"
  local pid_file="${PID_DIR}/${proc}.pid"

  # 组装 Spring Boot 启动参数
  local spring_args=(
    "--management.server.port=${mgmt_port}"
  )
  if [[ "${http_port}" != "-" ]]; then
    spring_args+=("--server.port=${http_port}")
  else
    # 独立消费者进程与管理端口共用同一监听端口，确保仅占用 9084 / 9085 且可响应 /actuator/health
    spring_args+=("--server.port=${mgmt_port}")
  fi

  local register_discovery="true"
  if [[ "${profile}" != "default" ]]; then
    spring_args+=("--spring.profiles.active=${profile}")
    spring_args+=("--echofeed.pool.active-profile=${profile}")
  fi

  # 拆跑模式下的纯异步消费进程不提供业务 HTTP 接口，显式关闭 Nacos 服务注册，防止负载均衡将 HTTP 流量误路由至消费节点
  if [[ "${profile}" == "event-consumer" || "${profile}" == "report-consumer" ]]; then
    register_discovery="false"
    spring_args+=("--spring.cloud.nacos.discovery.register-enabled=false")
  fi

  # 清理当次启动前旧日志
  : > "${log_file}"

  # 将 JAVA_OPTS 拆分为参数数组，避免字面引号解析问题
  local jvm_opts_arr=()
  read -r -a jvm_opts_arr <<< "${JAVA_OPTS}"

  (
    cd "${DEV_ROOT}"
    export NACOS_ADDR NACOS_NAMESPACE NACOS_DISCOVERY_GROUP NACOS_USERNAME NACOS_PASSWORD
    nohup "${JAVA_BIN}" \
      "${jvm_opts_arr[@]}" \
      -Dfile.encoding=UTF-8 \
      -Duser.timezone=Asia/Shanghai \
      -Dechofeed.proc.name="${proc}" \
      -DJM.LOG.PATH="${LOG_DIR}/nacos" \
      -DJM.SNAPSHOT.PATH="${NACOS_CACHE_DIR}/snapshot" \
      -Dcom.alibaba.nacos.client.naming.cache.dir="${NACOS_CACHE_DIR}/naming" \
      -Dspring.cloud.nacos.server-addr="${NACOS_ADDR}" \
      -Dspring.cloud.nacos.username="${NACOS_USERNAME}" \
      -Dspring.cloud.nacos.password="${NACOS_PASSWORD}" \
      -Dspring.cloud.nacos.config.namespace="${NACOS_NAMESPACE}" \
      -Dspring.cloud.nacos.discovery.namespace="${NACOS_NAMESPACE}" \
      -Dspring.cloud.nacos.discovery.group="${NACOS_DISCOVERY_GROUP}" \
      -jar "${jar_path}" \
      "${spring_args[@]}" \
      </dev/null >>"${log_file}" 2>&1 &
    echo $! > "${pid_file}"
  )

  log_info "已后台启动 ${proc} (profile=${profile}, discovery_group=${NACOS_DISCOVERY_GROUP}, register=${register_discovery}, pid=$(cat "${pid_file}"))"
}

# 4. 按依赖顺序启动并轮询所有目标进程健康探针
start_and_wait_targets() {
  log_info "步骤 4/5：按依赖顺序启动 ${#TARGET_PROCS[@]} 个 Java 进程并轮询健康检查..."

  local proc meta profile http_port mgmt_port
  for proc in "${TARGET_PROCS[@]}"; do
    meta="$(proc_meta "${proc}")"
    IFS='|' read -r profile http_port mgmt_port <<< "${meta}"

    start_single_jvm "${proc}"

    if [[ "${http_port}" != "-" ]]; then
      wait_endpoint_ok "${proc}" "${http_port}" "/healthz" "/actuator/health" "${PID_DIR}/${proc}.pid" "${LOG_DIR}/${proc}.log"
    fi
    wait_endpoint_ok "${proc}-mgmt" "${mgmt_port}" "/actuator/health" "/healthz" "${PID_DIR}/${proc}.pid" "${LOG_DIR}/${proc}.log"
  done

  # 留出短暂缓冲，等待 Kafka 消费者组与 Nacos 服务发现完成注册
  sleep 2
}

# 5. 输出运行状态汇总表
print_status_table() {
  log_info "步骤 5/5：Java 目标服务已全部就绪，运行状态汇总如下："
  printf '\n'
  printf '%-22s %-16s %-8s %-8s %-8s %-8s %s\n' "SERVICE" "PROFILE" "PID" "HTTP" "MGMT" "HEALTH" "LOG"
  printf '%-22s %-16s %-8s %-8s %-8s %-8s %s\n' "----------------------" "----------------" "--------" "--------" "--------" "--------" "----------------------------------------------"

  local proc meta profile http_port mgmt_port pid probe_port status http_disp
  for proc in "${TARGET_PROCS[@]}"; do
    meta="$(proc_meta "${proc}")"
    IFS='|' read -r profile http_port mgmt_port <<< "${meta}"
    pid="$(cat "${PID_DIR}/${proc}.pid" 2>/dev/null || echo "-")"
    if [[ "${http_port}" != "-" ]]; then
      http_disp=":${http_port}"
      probe_port="${http_port}"
    else
      http_disp="-"
      probe_port="${mgmt_port}"
    fi

    if curl -fsS --max-time 2 "http://127.0.0.1:${probe_port}/healthz" >/dev/null 2>&1 || \
       curl -fsS --max-time 2 "http://127.0.0.1:${mgmt_port}/actuator/health" >/dev/null 2>&1; then
      status="UP"
    else
      status="DOWN"
    fi

    printf '%-22s %-16s %-8s %-8s %-8s %-8s %s\n' \
      "${proc}" "${profile}" "${pid}" "${http_disp}" ":${mgmt_port}" "${status}" "${LOG_DIR}/${proc}.log"
  done
  printf '\n'
  log_info "提示：使用 ./deploy/scripts/stop_java_stack.sh 可一键优雅停止 Java 进程（支持 --only <service>）。"
}

main() {
  parse_args "$@"
  resolve_target_procs
  detect_java21
  check_middlewares
  prepare_runtime_and_ports
  build_jars
  start_and_wait_targets
  print_status_table
}

main "$@"
