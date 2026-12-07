#!/usr/bin/env bash
# =====================================================================================
# 绪见 · 新服务器数据恢复脚本
#
# 用途：把从 Railway（或任何 MySQL）导出的 .sql 备份，恢复到本仓库的 docker-compose 栈，
#       并一次性启动 MySQL + Redis + 后端 + Nginx。
#
# 用法（在仓库根目录执行）：
#   bash deploy/restore_from_dump.sh /path/to/backup.sql
#
# 前置条件：
#   1. 已 cp .env.example .env 并填好 DB_PASSWORD / JWT_SECRET / AI_API_KEY
#   2. 已安装 Docker 与 docker compose 插件
#   3. backup.sql 是从源库用 mysqldump 导出的逻辑备份（不是 Railway 的卷快照）
# =====================================================================================
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
COMPOSE_FILE="$REPO_ROOT/deploy/docker-compose.yml"
BACKUP_SQL="${1:-}"

log()  { echo -e "\033[32m[restore]\033[0m $*"; }
warn() { echo -e "\033[33m[warn]\033[0m $*"; }
die()  { echo -e "\033[31m[error]\033[0m $*" >&2; exit 1; }

[ -n "$BACKUP_SQL" ] || die "用法: bash deploy/restore_from_dump.sh <backup.sql>"
[ -f "$BACKUP_SQL" ] || die "找不到 SQL 文件：$BACKUP_SQL"
[ -f "$REPO_ROOT/.env" ] || die "缺少 .env，请先执行：cp .env.example .env 并填写真实值"
command -v docker >/dev/null || die "未安装 Docker"
docker compose version >/dev/null 2>&1 || die "docker compose 插件不可用"

# 从 .env 读数据库密码（去掉可能包裹的引号）
DB_PASSWORD="$(grep '^DB_PASSWORD=' "$REPO_ROOT/.env" | head -1 | cut -d= -f2- | sed -e 's/^"//' -e 's/"$//' -e "s/^'//" -e "s/'\$//")"
[ -n "$DB_PASSWORD" ] || die ".env 里的 DB_PASSWORD 为空"

cd "$REPO_ROOT"

log "1/4 启动 MySQL 与 Redis"
docker compose -f "$COMPOSE_FILE" up -d mysql redis

log "2/4 等待 MySQL 就绪（最长 120 秒）"
READY=0
for i in $(seq 1 60); do
  if docker compose -f "$COMPOSE_FILE" exec -T \
      -e MYSQL_PWD="$DB_PASSWORD" mysql \
      mysqladmin ping -h 127.0.0.1 -uroot --silent >/dev/null 2>&1; then
    READY=1
    break
  fi
  sleep 2
done
[ "$READY" -eq 1 ] || die "MySQL 120 秒内未就绪，请查看日志：docker compose logs mysql"

log "3/4 导入数据（目标库 see_you）"
# 过滤掉 CREATE DATABASE / USE / DROP DATABASE，避免覆盖 compose 里固定的库名
# 若你的备份含这些语句，过滤后数据仍会导入到 see_you 库
if ! grep -v -E '^(CREATE DATABASE|USE |DROP DATABASE)' "$BACKUP_SQL" | \
     docker compose -f "$COMPOSE_FILE" exec -T \
       -e MYSQL_PWD="$DB_PASSWORD" mysql \
       mysql -uroot --default-character-set=utf8mb4 see_you; then
  die "数据导入失败，请检查备份文件格式与 DB_PASSWORD 是否正确"
fi

log "4/4 启动全部服务（含前端与后端镜像构建）"
docker compose -f "$COMPOSE_FILE" up -d --build

echo
log "完成。打开浏览器访问：http://<服务器公网IP>/"
warn "若打不开：检查云服务器安全组是否放行 80 端口；用 docker compose logs -f 查看日志"
