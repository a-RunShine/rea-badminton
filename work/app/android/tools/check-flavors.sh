#!/bin/sh
# 发版前检查：trial 包必须有日志页，prod 包必须没有。
#
# 用法：
#   ./tools/check-flavors.sh
#   ./tools/check-flavors.sh <trial.apk> <prod.apk>
#
# 默认检查 release 产物；还没构建 release 时可以直接传 debug 包路径。

set -eu

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
trial_apk=${1:-"$root/app/build/outputs/apk/trial/release/app-trial-release.apk"}
prod_apk=${2:-"$root/app/build/outputs/apk/prod/release/app-prod-release.apk"}

for apk in "$trial_apk" "$prod_apk"; do
    if [ ! -f "$apk" ]; then
        echo "找不到 APK：$apk" >&2
        exit 2
    fi
done

has_log_page() {
    unzip -p "$1" 'classes*.dex' | grep -aq 'DutyLogScreen'
}

if ! has_log_page "$trial_apk"; then
    echo "trial 包里没有日志页：检查 app/src/trial 是否被编进去。" >&2
    exit 1
fi

if has_log_page "$prod_apk"; then
    echo "prod 包里出现了日志页：不要发版，先查源集是否放错。" >&2
    exit 1
fi

echo "trial: 有日志页；prod: 没有日志页"
