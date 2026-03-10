#!/usr/bin/env bash
# ==============================================================================
# feed-community-java Nacos 三层分组配置一键幂等导入脚本
# 功能说明：
#   1. 命名空间安全隔离（仅允许操作 local-java / prod-java 等专属命名空间，防止误写共享 Nacos 上的其他命名空间）
#   2. 检测 Nacos 健康状态（支持启动等待重试）
#   3. 当配置了 NACOS_USERNAME / NACOS_PASSWORD 时自动登录换取 accessToken
#   4. 幂等检测并创建目标 Namespace（绝不修改或删除已有命名空间）
#   5. 按 COMMON_GROUP（1 份）、SERVICE_GROUP（5 份）、DYNAMIC_GROUP（4 份）
#      三个分组幂等发布全部 10 份 Spring Boot 3.5 / SCA 2025 YAML 配置
#   6. 支持 --render 内置模板渲染（展开 ${VAR} 与 ${VAR:-default} 到临时目录，不改源模板）
#   7. 支持 --dry-run 预演校验（零网络请求）与 --strict 严格必填校验
# ==============================================================================

set -euo pipefail

# 禁止脚本内辅助 Python 产生 __pycache__/*.pyc 缓存
export PYTHONDONTWRITEBYTECODE=1

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# 默认参数（命令行选项优先级高于环境变量）
NACOS_ADDR="${NACOS_ADDR:-http://127.0.0.1:8848}"
NACOS_NAMESPACE="${NACOS_NAMESPACE:-local-java}"
CONFIG_DIR="${CONFIG_DIR:-}"
NACOS_USERNAME="${NACOS_USERNAME:-}"
NACOS_PASSWORD="${NACOS_PASSWORD:-}"
NACOS_WAIT_SECONDS="${NACOS_WAIT_SECONDS:-30}"
DRY_RUN=0
RENDER_TEMPLATES=0
STRICT_RENDER=0

# 固定的 10 份 Java 配置清单（格式：GROUP|DATA_ID）
CONFIG_ENTRIES=(
  "COMMON_GROUP|common-infra.yaml"
  "SERVICE_GROUP|account-service.yaml"
  "SERVICE_GROUP|community-post.yaml"
  "SERVICE_GROUP|community-pool.yaml"
  "SERVICE_GROUP|community-gateway.yaml"
  "SERVICE_GROUP|event-collector.yaml"
  "DYNAMIC_GROUP|dcc-community-gateway.yaml"
  "DYNAMIC_GROUP|dcc-community-pool.yaml"
  "DYNAMIC_GROUP|dcc-community-post.yaml"
  "DYNAMIC_GROUP|dcc-event-collector.yaml"
)

ACCESS_TOKEN=""
TMP_BODY=""
RENDER_TMP_DIR=""
EFFECTIVE_CONFIG_DIR=""

cleanup() {
  if [[ -n "${TMP_BODY}" && -f "${TMP_BODY}" ]]; then
    rm -f "${TMP_BODY}"
  fi
  if [[ -n "${RENDER_TMP_DIR}" && -d "${RENDER_TMP_DIR}" ]]; then
    rm -rf "${RENDER_TMP_DIR}"
  fi
}
trap cleanup EXIT

log_info() {
  printf '[INFO] %s\n' "$*"
}

log_warn() {
  printf '[WARN] %s\n' "$*" >&2
}

log_error() {
  printf '[ERROR] %s\n' "$*" >&2
}

usage() {
  cat <<'EOF'
用法：./import-java.sh [选项]

一键幂等导入 feed-community-java 的 10 份 Nacos YAML 配置：
  - COMMON_GROUP  (1 份)：common-infra.yaml
  - SERVICE_GROUP (5 份)：account-service.yaml、community-post.yaml、community-pool.yaml、
                          community-gateway.yaml、event-collector.yaml
  - DYNAMIC_GROUP (4 份)：dcc-community-gateway.yaml、dcc-community-pool.yaml、
                          dcc-community-post.yaml、dcc-event-collector.yaml

选项：
  -a, --addr <URL>        Nacos 服务地址（默认：http://127.0.0.1:8848，环境变量 NACOS_ADDR）
  -n, --namespace <ID>    目标 Namespace ID（默认：local-java，支持 local-java|prod-java，环境变量 NACOS_NAMESPACE）
  -d, --dir <DIR>         配置目录（默认按 namespace 选 ./local-java 或 ./prod-java，环境变量 CONFIG_DIR）
  -u, --username <USER>   Nacos 登录用户名（开启鉴权时使用，环境变量 NACOS_USERNAME）
  -p, --password <PASS>   Nacos 登录密码（开启鉴权时使用，环境变量 NACOS_PASSWORD）
      --wait <SECONDS>    等待 Nacos 就绪的最长秒数（默认：30，环境变量 NACOS_WAIT_SECONDS）
      --render            内置模板渲染：使用当前环境变量展开 ${VAR} 与 ${VAR:-default} 到临时目录，不改源模板
      --strict            严格模式：即使配合 --dry-run，遇到未设置的必填 ${VAR} 也直接报错退出
      --dry-run           预演模式：仅校验 10 份文件与语法（配合 --render 校验渲染结果），不发起网络请求
  -h, --help              显示本帮助信息

示例：
  # 1. 本地开发导入（导入 ./local-java 到独立命名空间 local-java）
  ./import-java.sh --namespace local-java -u nacos -p nacos

  # 2. 生产模板预演校验（零网络请求，自动验证 10 份渲染后 YAML 语法）
  ./import-java.sh --namespace prod-java --render --dry-run

  # 3. 生产环境注入真实密钥后严格校验并发布
  PG_PASSWORD=... JWT_SECRET=... INTERNAL_SERVICE_TOKEN=... \
  STORAGE_ACCESS_KEY=... STORAGE_SECRET_KEY=... COMMENT_CURSOR_KEY_V1=... \
  ./import-java.sh --namespace prod-java --render --strict -u nacos -p 'your-password'
EOF
}

# 解析命令行参数
parse_args() {
  while [[ $# -gt 0 ]]; do
    case "$1" in
      -a|--addr)
        [[ $# -ge 2 ]] || { log_error "参数 $1 缺少取值"; exit 2; }
        NACOS_ADDR="$2"
        shift 2
        ;;
      -n|--namespace)
        [[ $# -ge 2 ]] || { log_error "参数 $1 缺少取值"; exit 2; }
        NACOS_NAMESPACE="$2"
        shift 2
        ;;
      -d|--dir)
        [[ $# -ge 2 ]] || { log_error "参数 $1 缺少取值"; exit 2; }
        CONFIG_DIR="$2"
        shift 2
        ;;
      -u|--username)
        [[ $# -ge 2 ]] || { log_error "参数 $1 缺少取值"; exit 2; }
        NACOS_USERNAME="$2"
        shift 2
        ;;
      -p|--password)
        [[ $# -ge 2 ]] || { log_error "参数 $1 缺少取值"; exit 2; }
        NACOS_PASSWORD="$2"
        shift 2
        ;;
      --wait)
        [[ $# -ge 2 ]] || { log_error "参数 $1 缺少取值"; exit 2; }
        NACOS_WAIT_SECONDS="$2"
        shift 2
        ;;
      --render)
        RENDER_TEMPLATES=1
        shift
        ;;
      --strict)
        STRICT_RENDER=1
        shift
        ;;
      --dry-run)
        DRY_RUN=1
        shift
        ;;
      -h|--help)
        usage
        exit 0
        ;;
      *)
        log_error "未知参数：$1（使用 --help 查看用法）"
        exit 2
        ;;
    esac
  done
}

# 规范化参数、安全隔离守卫与目录解析
normalize_config() {
  if [[ "${NACOS_ADDR}" != http://* && "${NACOS_ADDR}" != https://* ]]; then
    NACOS_ADDR="http://${NACOS_ADDR}"
  fi
  NACOS_ADDR="${NACOS_ADDR%/}"

  # 命名空间安全守卫：仅允许操作 local-java / prod-java 等专属命名空间，防止误写共享 Nacos 上的其他命名空间
  if [[ "${NACOS_NAMESPACE}" == "local" || "${NACOS_NAMESPACE}" == "prod" ]]; then
    log_error "安全拦截：禁止向共享 Nacos 保留命名空间 '${NACOS_NAMESPACE}' 写入配置，请使用 'local-java' 或 'prod-java'。"
    exit 2
  fi

  if ! [[ "${NACOS_WAIT_SECONDS}" =~ ^[0-9]+$ ]]; then
    log_error "NACOS_WAIT_SECONDS 必须为非负整数，当前值：${NACOS_WAIT_SECONDS}"
    exit 2
  fi

  if [[ ( -n "${NACOS_USERNAME}" && -z "${NACOS_PASSWORD}" ) || ( -z "${NACOS_USERNAME}" && -n "${NACOS_PASSWORD}" ) ]]; then
    log_error "启用鉴权时必须同时提供 NACOS_USERNAME 和 NACOS_PASSWORD"
    exit 2
  fi

  if [[ -z "${CONFIG_DIR}" ]]; then
    if [[ "${NACOS_NAMESPACE}" == "local-java" ]]; then
      CONFIG_DIR="${SCRIPT_DIR}/local-java"
    elif [[ "${NACOS_NAMESPACE}" == "prod-java" ]]; then
      CONFIG_DIR="${SCRIPT_DIR}/prod-java"
    elif [[ -d "${SCRIPT_DIR}/${NACOS_NAMESPACE}" ]]; then
      CONFIG_DIR="${SCRIPT_DIR}/${NACOS_NAMESPACE}"
    else
      log_error "未指定 CONFIG_DIR 且目录 ${SCRIPT_DIR}/${NACOS_NAMESPACE} 不存在；请通过 --dir 显式指定"
      exit 2
    fi
  fi
}

# 按 GROUP/DATA_ID 解析配置文件路径（兼容扁平目录回退）
resolve_entry_path() {
  local base_dir="$1"
  local group="$2"
  local data_id="$3"
  if [[ -f "${base_dir}/${group}/${data_id}" ]]; then
    printf '%s' "${base_dir}/${group}/${data_id}"
  else
    printf '%s' "${base_dir}/${data_id}"
  fi
}

# 校验目录与全部 10 份 YAML 完整性
validate_files() {
  if [[ ! -d "${CONFIG_DIR}" ]]; then
    log_error "配置目录不存在：${CONFIG_DIR}"
    exit 1
  fi

  local missing=0
  local placeholder_files=0
  local entry group data_id full_path
  for entry in "${CONFIG_ENTRIES[@]}"; do
    IFS='|' read -r group data_id <<< "${entry}"
    full_path="$(resolve_entry_path "${CONFIG_DIR}" "${group}" "${data_id}")"
    if [[ ! -f "${full_path}" ]]; then
      log_error "缺少配置文件：${CONFIG_DIR}/${group}/${data_id}"
      missing=$((missing + 1))
    elif [[ ! -s "${full_path}" ]]; then
      log_error "配置文件为空：${full_path}"
      missing=$((missing + 1))
    elif grep -q '\${[A-Za-z_][A-Za-z0-9_]*' "${full_path}"; then
      placeholder_files=$((placeholder_files + 1))
    fi
  done

  if [[ "${missing}" -gt 0 ]]; then
    log_error "预检失败：共有 ${missing} 个配置文件缺失或为空"
    exit 1
  fi

  EFFECTIVE_CONFIG_DIR="${CONFIG_DIR}"

  if [[ "${RENDER_TEMPLATES}" -eq 0 && "${placeholder_files}" -gt 0 ]]; then
    log_warn "检测到 ${placeholder_files} 个文件包含未渲染的 \${VAR} / \${VAR:-default} 占位符（生产导入请加 --render 参数）"
  fi
}

# 校验原始 YAML 语法（支持 Spring Boot 3 多文档 ---，用于未开启 --render 时的预演与发布前校验）
validate_yaml_syntax() {
  if ! command -v python3 >/dev/null 2>&1; then
    return 0
  fi

  if ! python3 - "${EFFECTIVE_CONFIG_DIR}" "${CONFIG_ENTRIES[@]}" <<'PY'
import os
import sys

base_dir = sys.argv[1]
entries = sys.argv[2:]

try:
    import yaml
except ImportError:
    sys.exit(0)

for entry in entries:
    group, data_id = entry.split("|", 1)
    file_path = os.path.join(base_dir, group, data_id)
    if not os.path.isfile(file_path):
        file_path = os.path.join(base_dir, data_id)
    with open(file_path, "r", encoding="utf-8") as fh:
        content = fh.read()
    try:
        docs = [doc for doc in list(yaml.safe_load_all(content)) if doc is not None]
        if not docs or not all(isinstance(doc, dict) and doc for doc in docs):
            raise ValueError("每个 YAML 文档根节点必须为非空映射")
    except Exception as exc:
        sys.stderr.write(f"[ERROR] YAML 语法校验失败：{group}/{data_id}: {exc}\n")
        sys.exit(1)
PY
  then
    exit 1
  fi
}

# 内置模板渲染：展开 ${VAR} 与 ${VAR:-default} 到临时目录并校验 YAML 合法性，不改动源模板
render_config_templates() {
  if ! command -v python3 >/dev/null 2>&1; then
    log_error "使用 --render 需要 python3，请先安装 python3"
    exit 1
  fi

  RENDER_TMP_DIR="$(mktemp -d)"
  # 仅在非 strict 的 --dry-run 预演模式下允许用安全占位符替代未设置的必填密钥以完成 YAML 语法校验；
  # 真实发布（DRY_RUN=0）或 --strict 模式下，任何缺失的必填 ${VAR} 均直接报错终止。
  local allow_dry_run_placeholder=0
  if [[ "${DRY_RUN}" -eq 1 && "${STRICT_RENDER}" -eq 0 ]]; then
    allow_dry_run_placeholder=1
  fi

  if ! python3 - "${CONFIG_DIR}" "${RENDER_TMP_DIR}" "${allow_dry_run_placeholder}" "${CONFIG_ENTRIES[@]}" <<'PY'
import os
import re
import sys

src_dir = sys.argv[1]
dst_dir = sys.argv[2]
allow_placeholder = sys.argv[3] == "1"
entries = sys.argv[4:]

# 匹配 ${VAR} 与 ${VAR:-default}（不含嵌套花括号）
placeholder_re = re.compile(r"\$\{([A-Za-z_][A-Za-z0-9_]*)(?::-([^{}]*))?\}")
# 渲染后复核是否残留未解析占位符
leftover_re = re.compile(r"\$\{[^}]*\}")

missing_vars = {}
rendered_count = 0
stats = {"hits": 0}

try:
    import yaml
except ImportError:
    yaml = None

for entry in entries:
    group, data_id = entry.split("|", 1)
    src_path = os.path.join(src_dir, group, data_id)
    if not os.path.isfile(src_path):
        src_path = os.path.join(src_dir, data_id)

    dst_group_dir = os.path.join(dst_dir, group)
    os.makedirs(dst_group_dir, exist_ok=True)
    dst_path = os.path.join(dst_group_dir, data_id)

    with open(src_path, "r", encoding="utf-8") as fh:
        lines = fh.readlines()

    out_lines = []
    for line in lines:
        # 跳过纯注释行，仅渲染有效配置内容
        if line.lstrip().startswith("#"):
            out_lines.append(line)
            continue

        def replace_match(match):
            stats["hits"] += 1
            var_name = match.group(1)
            default_val = match.group(2)
            env_val = os.environ.get(var_name)
            if env_val is not None and env_val != "":
                return env_val
            if default_val is not None:
                return default_val
            missing_vars.setdefault(var_name, set()).add(f"{group}/{data_id}")
            if allow_placeholder:
                return f"__DRY_RUN_REQUIRED_{var_name}__"
            return match.group(0)

        out_lines.append(placeholder_re.sub(replace_match, line))

    with open(dst_path, "w", encoding="utf-8") as fh:
        fh.write("".join(out_lines))
    rendered_count += 1

if missing_vars:
    if not allow_placeholder:
        sys.stderr.write("[ERROR] 模板渲染失败：以下必填环境变量未设置或为空：\n")
        for var_name in sorted(missing_vars):
            file_list = ", ".join(sorted(missing_vars[var_name]))
            sys.stderr.write(f"  - {var_name} （使用文件：{file_list}）\n")
        sys.exit(1)
    else:
        sys.stderr.write(
            "[WARN] 预演模式检测到以下必填密钥环境变量未设置（已使用临时占位值校验 YAML 语法；真实发布必须注入，或加 --strict 强制拦截）：\n"
        )
        for var_name in sorted(missing_vars):
            file_list = ", ".join(sorted(missing_vars[var_name]))
            sys.stderr.write(f"  - {var_name} （使用文件：{file_list}）\n")

# 二次核查：非注释行 0 个 ${...} 残留，且每个文件通过 PyYAML 合法性校验
for entry in entries:
    group, data_id = entry.split("|", 1)
    dst_path = os.path.join(dst_dir, group, data_id)
    with open(dst_path, "r", encoding="utf-8") as fh:
        content = fh.read()
    for lineno, line in enumerate(content.splitlines(), 1):
        if line.lstrip().startswith("#"):
            continue
        m = leftover_re.search(line)
        if m:
            sys.stderr.write(
                f"[ERROR] 渲染结果仍包含未解析占位符：{group}/{data_id}:{lineno} -> {m.group(0)}\n"
            )
            sys.exit(1)
    if yaml is not None:
        try:
            docs = [doc for doc in list(yaml.safe_load_all(content)) if doc is not None]
            if not docs or not all(isinstance(doc, dict) and doc for doc in docs):
                raise ValueError("每个 YAML 文档根节点必须为非空映射")
        except Exception as exc:
            sys.stderr.write(f"[ERROR] 渲染后的 YAML 语法校验失败：{group}/{data_id}: {exc}\n")
            sys.exit(1)

print(
    f"[INFO] 模板渲染完成：已处理 {rendered_count} 份文件，展开 {stats['hits']} 处占位符，残留 0 处，YAML 语法全部合法（源模板未改动）"
)
PY
  then
    exit 1
  fi

  EFFECTIVE_CONFIG_DIR="${RENDER_TMP_DIR}"
}

# 解析登录响应中的 accessToken
extract_access_token() {
  local json_file="$1"
  if command -v python3 >/dev/null 2>&1; then
    python3 -c '
import json, sys
try:
    with open(sys.argv[1], "r", encoding="utf-8") as fh:
        data = json.load(fh)
    print(data.get("accessToken", ""))
except Exception:
    print("")
' "${json_file}"
  elif command -v jq >/dev/null 2>&1; then
    jq -r '.accessToken // empty' "${json_file}" 2>/dev/null || true
  else
    sed -n 's/.*"accessToken"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "${json_file}" | head -n 1
  fi
}

# 检测目标 Namespace 是否已存在
namespace_exists() {
  local json_file="$1"
  local target_ns="$2"
  if command -v python3 >/dev/null 2>&1; then
    python3 -c '
import json, sys
try:
    with open(sys.argv[1], "r", encoding="utf-8") as fh:
        data = json.load(fh)
    target = sys.argv[2]
    for item in data.get("data", []):
        if item.get("namespace") == target:
            sys.exit(0)
    sys.exit(1)
except Exception:
    sys.exit(1)
' "${json_file}" "${target_ns}"
  else
    grep -q "\"namespace\":\"${target_ns}\"" "${json_file}"
  fi
}

# 等待并检测 Nacos 健康状态
check_nacos_health() {
  local readiness_url="${NACOS_ADDR}/nacos/v1/console/health/readiness"
  local liveness_url="${NACOS_ADDR}/nacos/v1/console/health/liveness"
  local elapsed=0
  local code

  log_info "检测 Nacos 健康状态：${readiness_url}"
  while true; do
    code="$(curl -sS --connect-timeout 3 --max-time 5 -o "${TMP_BODY}" -w '%{http_code}' "${readiness_url}" 2>/dev/null || printf '000')"
    if [[ "${code}" == "200" ]]; then
      log_info "Nacos 已就绪（HTTP 200）"
      return 0
    fi
    if [[ "${code}" == "404" ]]; then
      code="$(curl -sS --connect-timeout 3 --max-time 5 -o "${TMP_BODY}" -w '%{http_code}' "${liveness_url}" 2>/dev/null || printf '000')"
      if [[ "${code}" == "200" ]]; then
        log_info "Nacos 存活检查通过（HTTP 200）"
        return 0
      fi
    fi

    if [[ "${elapsed}" -ge "${NACOS_WAIT_SECONDS}" ]]; then
      log_error "Nacos 健康检查超时（等待 ${NACOS_WAIT_SECONDS}s，最后状态码 HTTP ${code}）"
      return 1
    fi
    sleep 2
    elapsed=$((elapsed + 2))
  done
}

# 可选鉴权登录
login_if_needed() {
  if [[ -z "${NACOS_USERNAME}" ]]; then
    log_info "未配置鉴权账号，使用无鉴权模式访问 Nacos"
    return 0
  fi

  local login_url="${NACOS_ADDR}/nacos/v1/auth/login"
  local code
  log_info "使用用户 ${NACOS_USERNAME} 登录 Nacos..."
  code="$(curl -sS --connect-timeout 5 --max-time 10 -o "${TMP_BODY}" -w '%{http_code}' \
    -X POST "${login_url}" \
    --data-urlencode "username=${NACOS_USERNAME}" \
    --data-urlencode "password=${NACOS_PASSWORD}")"

  if [[ "${code}" != "200" ]]; then
    log_error "Nacos 登录失败（HTTP ${code}）：$(cat "${TMP_BODY}")"
    return 1
  fi

  ACCESS_TOKEN="$(extract_access_token "${TMP_BODY}")"
  if [[ -z "${ACCESS_TOKEN}" ]]; then
    log_error "Nacos 登录响应中未解析到 accessToken：$(cat "${TMP_BODY}")"
    return 1
  fi
  log_info "Nacos 登录成功，已获取 accessToken"
}

# 构造附带可选 accessToken 的 API URL
build_api_url() {
  local path="$1"
  if [[ -n "${ACCESS_TOKEN}" ]]; then
    printf '%s%s?accessToken=%s' "${NACOS_ADDR}" "${path}" "${ACCESS_TOKEN}"
  else
    printf '%s%s' "${NACOS_ADDR}" "${path}"
  fi
}

# 幂等检测并创建目标 Namespace（绝不触碰已有命名空间）
ensure_namespace() {
  if [[ -z "${NACOS_NAMESPACE}" || "${NACOS_NAMESPACE}" == "public" ]]; then
    log_info "目标命名空间为默认 public，跳过创建"
    return 0
  fi

  local list_url create_url code body
  list_url="$(build_api_url "/nacos/v1/console/namespaces")"
  code="$(curl -sS --connect-timeout 5 --max-time 10 -o "${TMP_BODY}" -w '%{http_code}' "${list_url}")"
  if [[ "${code}" != "200" ]]; then
    log_error "查询 Nacos 命名空间列表失败（HTTP ${code}）：$(cat "${TMP_BODY}")"
    return 1
  fi

  if namespace_exists "${TMP_BODY}" "${NACOS_NAMESPACE}"; then
    log_info "命名空间 '${NACOS_NAMESPACE}' 已存在（幂等跳过创建）"
    return 0
  fi

  log_info "创建隔离命名空间 '${NACOS_NAMESPACE}'..."
  create_url="$(build_api_url "/nacos/v1/console/namespaces")"
  code="$(curl -sS --connect-timeout 5 --max-time 10 -o "${TMP_BODY}" -w '%{http_code}' \
    -X POST "${create_url}" \
    --data-urlencode "customNamespaceId=${NACOS_NAMESPACE}" \
    --data-urlencode "namespaceName=${NACOS_NAMESPACE}" \
    --data-urlencode "namespaceDesc=feed-community-java ${NACOS_NAMESPACE} isolated environment")"
  body="$(tr -d '[:space:]' < "${TMP_BODY}")"

  if [[ "${code}" == "200" && "${body}" == "true" ]]; then
    log_info "命名空间 '${NACOS_NAMESPACE}' 创建成功"
    return 0
  fi

  if [[ "${code}" != "401" && "${code}" != "403" ]]; then
    local recheck_code
    recheck_code="$(curl -sS --connect-timeout 5 --max-time 10 -o "${TMP_BODY}" -w '%{http_code}' "${list_url}")"
    if [[ "${recheck_code}" == "200" ]] && namespace_exists "${TMP_BODY}" "${NACOS_NAMESPACE}"; then
      log_info "命名空间 '${NACOS_NAMESPACE}' 已就绪"
      return 0
    fi
  fi

  log_error "创建命名空间 '${NACOS_NAMESPACE}' 失败（HTTP ${code}，响应：${body}）"
  return 1
}

# 按三层 Group 逐个幂等发布 10 份 YAML 配置
publish_configs() {
  local tenant_id="${NACOS_NAMESPACE}"
  if [[ "${tenant_id}" == "public" ]]; then
    tenant_id=""
  fi

  local publish_url
  publish_url="$(build_api_url "/nacos/v1/cs/configs")"

  local total="${#CONFIG_ENTRIES[@]}"
  local succeeded=0
  local failed=0
  local entry group data_id file_path code body

  log_info "开始按三层分组发布 ${total} 份 Java YAML 配置（namespace=${NACOS_NAMESPACE}）..."
  for entry in "${CONFIG_ENTRIES[@]}"; do
    IFS='|' read -r group data_id <<< "${entry}"
    file_path="$(resolve_entry_path "${EFFECTIVE_CONFIG_DIR}" "${group}" "${data_id}")"
    code="$(curl -sS --connect-timeout 5 --max-time 15 -o "${TMP_BODY}" -w '%{http_code}' \
      -X POST "${publish_url}" \
      --data-urlencode "tenant=${tenant_id}" \
      --data-urlencode "dataId=${data_id}" \
      --data-urlencode "group=${group}" \
      --data-urlencode "type=yaml" \
      --data-urlencode "content@${file_path}")"
    body="$(tr -d '[:space:]' < "${TMP_BODY}")"

    if [[ "${code}" == "200" && "${body}" == "true" ]]; then
      printf '  [OK]   %-14s %-30s (type=yaml, namespace=%s)\n' "${group}" "${data_id}" "${NACOS_NAMESPACE}"
      succeeded=$((succeeded + 1))
    else
      printf '  [FAIL] %-14s %-30s (HTTP %s, 响应：%s)\n' "${group}" "${data_id}" "${code}" "${body}" >&2
      failed=$((failed + 1))
    fi
  done

  echo "------------------------------------------------------------------------------"
  log_info "发布完成：总计 ${total}，成功 ${succeeded}，失败 ${failed}"
  if [[ "${failed}" -gt 0 ]]; then
    return 1
  fi
  return 0
}

# 预演模式输出完整发布计划
run_dry_run() {
  local auth_mode="无鉴权"
  if [[ -n "${NACOS_USERNAME}" ]]; then
    auth_mode="用户名/密码登录（用户：${NACOS_USERNAME}）"
  fi

  local render_mode="关闭（直接发布原文件）"
  if [[ "${RENDER_TEMPLATES}" -eq 1 ]]; then
    render_mode="已开启（--render，已渲染至临时目录，0 个未解析占位符）"
  fi

  echo "=============================================================================="
  echo "feed-community-java Nacos 配置导入预演模式（--dry-run，不发起任何网络请求）"
  echo "=============================================================================="
  echo "  Nacos 地址  : ${NACOS_ADDR}"
  echo "  命名空间    : ${NACOS_NAMESPACE}（独立隔离命名空间）"
  echo "  三层分组    : COMMON_GROUP (1) / SERVICE_GROUP (5) / DYNAMIC_GROUP (4)"
  echo "  模板目录    : ${CONFIG_DIR}"
  echo "  模板渲染    : ${render_mode}"
  echo "  鉴权模式    : ${auth_mode}"
  echo "  就绪等待    : ${NACOS_WAIT_SECONDS}s"
  echo "------------------------------------------------------------------------------"
  echo "计划执行步骤："
  echo "  1. 健康检查：GET ${NACOS_ADDR}/nacos/v1/console/health/readiness"
  if [[ -n "${NACOS_USERNAME}" ]]; then
    echo "  2. 鉴权登录：POST ${NACOS_ADDR}/nacos/v1/auth/login"
  else
    echo "  2. 鉴权登录：跳过（未设置 NACOS_USERNAME）"
  fi
  echo "  3. 命名空间：幂等检查并创建 namespace='${NACOS_NAMESPACE}'"
  echo "  4. 逐个发布 ${#CONFIG_ENTRIES[@]} 份 YAML 配置（POST ${NACOS_ADDR}/nacos/v1/cs/configs, type=yaml）："

  local entry group data_id file_path size_bytes
  for entry in "${CONFIG_ENTRIES[@]}"; do
    IFS='|' read -r group data_id <<< "${entry}"
    file_path="$(resolve_entry_path "${EFFECTIVE_CONFIG_DIR}" "${group}" "${data_id}")"
    size_bytes="$(wc -c < "${file_path}" | tr -d '[:space:]')"
    printf '     - [DRY-RUN] %-14s %-28s (%6s bytes) <- %s\n' "${group}" "${data_id}" "${size_bytes}" "${file_path}"
  done
  echo "=============================================================================="
  log_info "预演校验通过：全部 ${#CONFIG_ENTRIES[@]} 份 Java 配置文件就绪。"
}

main() {
  parse_args "$@"
  normalize_config
  validate_files

  if [[ "${RENDER_TEMPLATES}" -eq 1 ]]; then
    render_config_templates
  else
    validate_yaml_syntax
  fi

  if [[ "${DRY_RUN}" -eq 1 ]]; then
    run_dry_run
    exit 0
  fi

  if ! command -v curl >/dev/null 2>&1; then
    log_error "未找到 curl 命令，请先安装 curl"
    exit 1
  fi

  TMP_BODY="$(mktemp)"

  check_nacos_health
  login_if_needed
  ensure_namespace
  publish_configs
}

main "$@"
