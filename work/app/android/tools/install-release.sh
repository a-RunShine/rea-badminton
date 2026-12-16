#!/bin/sh
# 把 release 包覆盖安装到真机：同一把签名 + `-r`，账号、值守开关和订单都保留。
#
# 只接受 release 构建产物或 ~/orca/rea-run 下的 APK；debug 包会被拒绝——
# 真机上装 debug 包会先卸载正式版，应用数据（含加密账号）一起没。
#
# 用法：
#   tools/install-release.sh <release.apk> [设备序列号]
# 不给序列号时，只在正好一台设备连着的时候装，否则报错。

set -eu

cd "$(dirname "$0")/.."
: "${ANDROID_HOME:=$HOME/Library/Android/sdk}"
export ANDROID_HOME

apk=${1:?用法: tools/install-release.sh <release.apk> [设备序列号]}
serial=${2:-}

case "$apk" in
    */release/*|"$HOME"/orca/rea-run/*.apk) ;;
    *)
        echo "只接受 release 包，收到：$apk" >&2
        exit 2
        ;;
esac

if [ ! -f "$apk" ]; then
    echo "找不到 APK：$apk" >&2
    exit 2
fi

aapt="$ANDROID_HOME/build-tools/36.0.0/aapt"
if ! "$aapt" dump badging "$apk" | grep -q "package: name='cn.edu.swun.badminton'"; then
    echo "包名不是 cn.edu.swun.badminton，拒绝安装：$apk" >&2
    exit 2
fi
if "$aapt" dump badging "$apk" | grep -q "application-debuggable"; then
    echo "这是 debug 包，真机上会清掉原 App 数据，拒绝安装：$apk" >&2
    exit 2
fi

adb="$ANDROID_HOME/platform-tools/adb"
if [ -z "$serial" ]; then
    devices=$("$adb" devices | awk 'NR > 1 && $2 == "device" { print $1 }')
    count=$(printf '%s\n' "$devices" | grep -c . || true)
    if [ "$count" != "1" ]; then
        echo "连着 $count 台设备，请显式给序列号：$devices" >&2
        exit 2
    fi
    serial=$devices
fi

"$adb" -s "$serial" install -r "$apk"
"$adb" -s "$serial" shell dumpsys package cn.edu.swun.badminton |
    grep -E "versionCode|firstInstallTime|lastUpdateTime" | head -3
