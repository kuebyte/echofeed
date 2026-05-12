#!/usr/bin/env bash
# ==============================================================================
# feed-community-java 本地开发进程一键优雅停止脚本
#
# 功能说明：
#   1. 按反向依赖顺序，向 /tmp/feed-community-java/pids/*.pid 中记录的 Java
#      微服务进程发送 SIGTERM 并等待 Spring Boot 优雅停机（最长 15s，超时 SIGKILL）。
#   2. 基于唯一 JVM 标识参数 -Dechofeed.proc.name=<proc> 兜底清理丢失 PID 文件的
#      孤儿 Java 进程，绝不误杀外部服务或其他无关 JVM 进程。
#   3. 支持 --only <service> 仅停止指定服务（便于单服务独立重启与调试）。
#   4. 绝不触碰本机任何 Docker 中间件容器（PostgreSQL/Redis/Kafka/Nacos/MinIO）。
#
# 用法：
#   ./deploy/scripts/stop_java_stack.sh                     # 停止全部 Java 进程
#   ./deploy/scripts/stop_java_stack.sh --only account-service  # 仅停止单个 Java 服务
# ==============================================================================

set -euo pipefail

DEV_ROOT="${FEED_JAVA_DEV_DIR:-/tmp/feed-community-java}"
PID_DIR="${DEV_ROOT}/pids"

# 反向依赖停机顺序：先停网关、埋点与内容池消费者，再停内容池 API、帖子与用户中心
ALL_PROCS=(
  "community-gateway"
  "event-collector"
  "pool-report-consumer"
  "pool-event-consumer"
  "pool-api"
  "community-pool"
  "community-post"
  "account-service"
)

ONLY_PROCS=()
TARGET_PROCS=()

log_info() {
  printf '[JAVA-STOP] %s %s\n' "$(date '+%H:%M:%S')" "$*"
}

log_warn() {
  printf '[JAVA-STOP][WARN] %s %s\n' "$(date '+%H:%M:%S')" "$*" >&2
}

log_err() {
  printf '[JAVA-STOP][ERROR] %s %s\n' "$(date '+%H:%M:%S')" "$*" >&2
}

usage() {
  cat <<'EOF'
用法：./deploy/scripts/stop_java_stack.sh [选项]

选项：
      --only <service>   仅停止指定 Java 服务（可多次指定），不检查也不影响其他端口
                         合法值：account-service | community-post | community-pool |
                                 pool-api | pool-event-consumer | pool-report-consumer |
                                 community-gateway | event-collector
  -h, --help             显示本帮助信息
EOF
}

parse_args() {
  while [[ $# -gt 0 ]]; do
    case "$1" in
      --only)
        [[ $# -ge 2 ]] || { log_err "参数 --only 缺少服务名"; exit 2; }
        ONLY_PROCS+=("$2")
        shift 2
        ;;
      --only=*)
        ONLY_PROCS+=("${1#*=}")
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

# 解析本次停机目标进程列表
resolve_targets() {
  if [[ "${#ONLY_PROCS[@]}" -eq 0 ]]; then
    TARGET_PROCS=("${ALL_PROCS[@]}")
    return 0
  fi

  local item cand
  for item in "${ONLY_PROCS[@]}"; do
    case "${item}" in
      account-service|community-post|community-pool|pool-api|pool-event-consumer|pool-report-consumer|community-gateway|event-collector)
        ;;
      *)
        log_err "非法服务名：${item}"
        exit 2
        ;;
    esac
  done

  for cand in "${ALL_PROCS[@]}"; do
    for item in "${ONLY_PROCS[@]}"; do
      if [[ "${cand}" == "${item}" ]]; then
        TARGET_PROCS+=("${cand}")
        break
      fi
    done
  done
}

# 获取单个进程对应的监听端口（空格分隔）
proc_ports() {
  case "$1" in
    account-service)          echo "8081 9081" ;;
    community-post)       echo "8082 9082" ;;
    community-pool)       echo "8083 9083" ;;
    pool-api)             echo "8083 9083" ;;
    pool-event-consumer)  echo "9084" ;;
    pool-report-consumer) echo "9085" ;;
    community-gateway)    echo "8080 9080" ;;
    event-collector)      echo "8086 9086" ;;
    *)                    echo "" ;;
  esac
}

# 优雅停止单个指定 PID（SIGTERM 最长等待 15 秒，超时兜底 SIGKILL）
stop_single_pid() {
  local name="$1"
  local pid="$2"

  [[ -n "${pid}" ]] || return 0
  if ! kill -0 "${pid}" 2>/dev/null; then
    log_info "进程已退出（跳过）：${name} (pid=${pid})"
    return 0
  fi

  kill -TERM "${pid}" 2>/dev/null || true
  local i
  for i in $(seq 1 150); do
    if ! kill -0 "${pid}" 2>/dev/null; then
      log_info "进程已优雅停止：${name} (pid=${pid})"
      return 0
    fi
    sleep 0.1
  done

  log_warn "进程在 15s 内未响应 SIGTERM，执行 SIGKILL：${name} (pid=${pid})"
  kill -KILL "${pid}" 2>/dev/null || true
  sleep 0.2
}

# 通过 PID 文件停止服务
stop_by_pid_file() {
  local name="$1"
  local pf="${PID_DIR}/${name}.pid"
  if [[ ! -f "${pf}" ]]; then
    return 0
  fi
  local pid
  pid="$(tr -d '[:space:]' < "${pf}" 2>/dev/null || true)"
  rm -f "${pf}"
  if [[ -n "${pid}" && "${pid}" =~ ^[0-9]+$ ]]; then
    stop_single_pid "${name}" "${pid}"
  fi
}

# 按唯一 JVM 标识兜底清理孤儿 Java 进程（绝不误杀外部服务或其他无关进程）
stop_orphan_jvms() {
  local name pids p
  for name in "${TARGET_PROCS[@]}"; do
    pids="$(pgrep -f -- "-Dechofeed.proc.name=${name}([[:space:]]|$)" 2>/dev/null || true)"
    if [[ -n "${pids}" ]]; then
      for p in ${pids}; do
        log_warn "检测到缺少 PID 文件的残留 Java 进程：${name} (pid=${p})，执行优雅停止"
        stop_single_pid "${name}" "${p}"
      done
    fi
  done
}

# 校验已停服务端口释放情况（全量停机仅提示非 Java 进程占用，单服务模式严格校验目标端口）
verify_ports_released() {
  local ports_to_check=()
  local name p existing found
  for name in "${TARGET_PROCS[@]}"; do
    for p in $(proc_ports "${name}"); do
      found=0
      for existing in "${ports_to_check[@]+"${ports_to_check[@]}"}"; do
        if [[ "${existing}" == "${p}" ]]; then
          found=1
          break
        fi
      done
      if [[ "${found}" -eq 0 ]]; then
        ports_to_check+=("${p}")
      fi
    done
  done

  local busy_list=()
  for p in "${ports_to_check[@]}"; do
    if lsof -iTCP:"${p}" -sTCP:LISTEN -n -P >/dev/null 2>&1; then
      busy_list+=("${p}")
    fi
  done

  if [[ "${#busy_list[@]}" -gt 0 ]]; then
    if [[ "${#ONLY_PROCS[@]}" -gt 0 ]]; then
      log_warn "以下目标端口仍处于 LISTEN 状态（可能由外部服务或其他进程占用）：${busy_list[*]}"
    else
      log_warn "以下端口仍处于 LISTEN 状态（可能由其他外部进程占用）：${busy_list[*]}"
    fi
    for p in "${busy_list[@]}"; do
      lsof -iTCP:"${p}" -sTCP:LISTEN -n -P >&2 || true
    done
    return 0
  fi

  log_info "目标 Java 服务端口（${ports_to_check[*]}）已全部确认释放。"
}

main() {
  parse_args "$@"
  resolve_targets

  log_info "开始停止 feed-community-java 进程（目标：${TARGET_PROCS[*]}，运行目录：${DEV_ROOT}）..."

  local name
  for name in "${TARGET_PROCS[@]}"; do
    stop_by_pid_file "${name}"
  done

  # 全量停机时兜底清理 PID 目录其余残留文件
  if [[ "${#ONLY_PROCS[@]}" -eq 0 && -d "${PID_DIR}" ]]; then
    local pf
    for pf in "${PID_DIR}"/*.pid; do
      [[ -f "${pf}" ]] || continue
      stop_by_pid_file "$(basename "${pf}" .pid)"
    done
  fi

  stop_orphan_jvms
  verify_ports_released
  log_info "feed-community-java 停机流程完成。"
}

main "$@"
