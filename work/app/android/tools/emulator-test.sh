#!/bin/sh
# 在模拟器上跑 instrumented 测试。真机一律不碰。
#
# 真机上装另一个签名的调试包，系统会先卸载原 App，应用数据（包括用设备密钥
# 加密的账号）一起删除，无法恢复。所以这里只接受 emulator-* 序列号。
#
# 用法：
#   tools/emulator-test.sh [模拟器序列号] [测试类名...]
# 默认序列号 emulator-5554；不给类名就跑 trial 风味的全部 instrumented 测试。

set -eu

cd "$(dirname "$0")/.."
: "${ANDROID_HOME:=$HOME/Library/Android/sdk}"
export ANDROID_HOME
adb="$ANDROID_HOME/platform-tools/adb"

serial=${1:-emulator-5554}
shift || true

case "$serial" in
    emulator-*) ;;
    *)
        echo "只接受模拟器序列号（emulator-*），收到：$serial" >&2
        exit 2
        ;;
esac

if ! "$adb" devices | awk 'NR > 1 { print $1 }' | grep -qx "$serial"; then
    echo "模拟器 $serial 没连上。先启动一个：emulator -avd <名字>" >&2
    exit 2
fi

./gradlew assembleTrialDebug assembleTrialDebugAndroidTest --console=plain

app_apk=app/build/outputs/apk/trial/debug/app-trial-debug.apk
test_apk=app/build/outputs/apk/androidTest/trial/debug/app-trial-debug-androidTest.apk

"$adb" -s "$serial" install -r "$app_apk"
"$adb" -s "$serial" install -r "$test_apk"

classes=""
if [ "$#" -gt 0 ]; then
    classes="-e class $(IFS=,; echo "$*")"
fi

# shellcheck disable=SC2086
"$adb" -s "$serial" shell am instrument -w $classes \
    cn.edu.swun.badminton.test/androidx.test.runner.AndroidJUnitRunner
