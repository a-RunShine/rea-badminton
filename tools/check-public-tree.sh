#!/bin/sh
# 公开仓库防泄露检查：只基于 git 已跟踪文件（git ls-files / git grep），
# 检查禁止入库的路径、必需文件和会被误提交的隐私/密钥内容。
#
# 用法：tools/check-public-tree.sh
# 退出码：0 通过；1 有违规（列出具体路径）；2 运行环境不对。

set -eu

if ! root=$(git rev-parse --show-toplevel 2>/dev/null); then
    echo "check-public-tree: 不在 git 仓库里" >&2
    exit 2
fi
cd "$root"

violations=0

report() {
    echo "违规：$*" >&2
    violations=$((violations + 1))
}

# ---------------------------------------------------------------------------
# 1. 必需存在的跟踪文件（迁移后公开仓库的骨架，缺了说明导出/清理出了问题）
# ---------------------------------------------------------------------------
for p in \
    .github/workflows/test.yml \
    README.md \
    tools/check-public-tree.sh \
    .claude/skills/verify-badminton/SKILL.md \
    .githooks/pre-push \
    work/booking/grab.py \
    work/cardkey/server.py \
    work/cardkey/server-cert.pem \
    work/cardkey/rea-cardkey \
    work/app/android/app/src/main/java/cn/edu/swun/badminton/MainActivity.kt \
    work/app/android/app/src/main/java/cn/edu/swun/badminton/cardkey/CardKeyActivation.kt \
    work/app/android/tools/check.sh
do
    if ! git ls-files --error-unmatch -- "$p" >/dev/null 2>&1; then
        report "缺少必需文件：$p"
    fi
done

# ---------------------------------------------------------------------------
# 2. 禁止被跟踪的路径（按路径匹配，不做全文搜索）
#    - research/ lessons/ assets/ reference/ 及顶级 tools/ 是旧私有仓库的目录
#      （work/booking/tools/、work/app/android/tools/ 是合法路径；顶级 tools/
#      只允许本脚本自己，别的文件一律算违规）
#    - AGENTS.md、REPORT*.md 是私人流程资料，已决定不进公开仓库
#    - 签名材料、本机运行数据、日志、数据库
# ---------------------------------------------------------------------------
while IFS= read -r f; do
    [ -n "$f" ] || continue
    case "$f" in
        tools/check-public-tree.sh)
            ;;
        research|research/*|lessons|lessons/*|assets|assets/*|reference|reference/*)
            report "禁止的私有目录：$f"
            ;;
        tools|tools/*)
            report "禁止的顶级 tools/ 路径：$f"
            ;;
        docs/agents|docs/agents/*|docs/wiki|docs/wiki/*)
            report "禁止的私人文档目录：$f"
            ;;
        work/booking/secrets|work/booking/secrets/*|work/booking/data|work/booking/data/*)
            report "禁止的凭证/运行数据目录：$f"
            ;;
        work/app/android/screenshots|work/app/android/screenshots/*)
            report "禁止的截图目录：$f"
            ;;
        AGENTS.md|*/AGENTS.md)
            report "公开仓库不允许 AGENTS.md：$f"
            ;;
        REPORT*.md|*/REPORT*.md)
            report "公开仓库不允许 REPORT*.md：$f"
            ;;
        .env|.env.*|*/.env|*/.env.*)
            report "禁止提交环境变量文件：$f"
            ;;
        keystore.properties|*/keystore.properties|release-signing.properties|*/release-signing.properties)
            report "禁止提交签名配置：$f"
            ;;
        *.keystore|*.jks)
            report "禁止提交签名密钥库：$f"
            ;;
        work/cardkey/*.db|work/cardkey/*.db-*|work/cardkey/*.key)
            report "禁止提交卡密数据库/密钥：$f"
            ;;
        server.key|*/server.key)
            report "禁止提交 server.key：$f"
            ;;
        *.sqlite)
            report "禁止提交 sqlite 数据库：$f"
            ;;
        *.log)
            report "禁止提交日志文件：$f"
            ;;
        *)
            ;;
    esac
done <<EOF
$(git ls-files)
EOF

# ---------------------------------------------------------------------------
# 3. 跟踪文件内容扫描（git grep -I 跳过二进制文件，例如测试用的 .p12）
#    - /Users/ 后面跟尖括号占位（如 /Users/<你的用户名>）不算真实路径；
#      /Users/sunshine、/Users/test 等具体路径算违规
#    - 本脚本自身包含这些模式字面量，扫描时排除自己
#    - 公开证书 server-cert.pem 只有 BEGIN CERTIFICATE，不会命中私钥头
#    - localhost-server.p12 是二进制测试证书，被 -I 跳过
# ---------------------------------------------------------------------------
content_pattern='/Users/[^<]|@qq\.com|2870868958|DongBo|刘航宇|sunshine|-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----|LTAI[0-9A-Za-z]{8,}|ghp_[A-Za-z0-9]{10,}|github_pat_[A-Za-z0-9_]{10,}'
set +e
hits=$(git grep -I -n -i -E "$content_pattern" -- . ':!tools/check-public-tree.sh')
status=$?
set -e
if [ "$status" -gt 1 ]; then
    echo "check-public-tree: git grep 执行失败（退出码 $status）" >&2
    exit 2
fi
if [ "$status" -eq 0 ] && [ -n "$hits" ]; then
    echo "$hits" >&2
    # 每个命中行按文件去重计数，避免重复计数太多；仍以文件数计违规。
    hit_files=$(printf '%s\n' "$hits" | cut -d: -f1 | sort -u)
    while IFS= read -r hf; do
        [ -n "$hf" ] || continue
        report "内容命中敏感模式：$hf"
    done <<EOF
$hit_files
EOF
fi

if [ "$violations" -gt 0 ]; then
    echo "公开仓库检查失败：$violations 项违规（见上）。" >&2
    exit 1
fi

echo "公开仓库检查通过：$(git ls-files | wc -l | tr -d ' ') 个跟踪文件。"
