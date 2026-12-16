#!/bin/sh
# 安卓本地闸门：两个风味的 JVM 单测 + 两个 debug 包 + 风味边界检查。
#
# 推送前由 .githooks/pre-push 调用（推送的提交动了 work/app/android 时）；
# 也可以手动跑。CI 的 android job 也执行同样的命令（ANDROID_HOME 由 setup-android 设置）。

set -eu

cd "$(dirname "$0")/.."
: "${ANDROID_HOME:=$HOME/Library/Android/sdk}"
export ANDROID_HOME
if [ -x /usr/libexec/java_home ]; then
    jdk17=$(/usr/libexec/java_home -v 17 2>/dev/null || true)
    [ -n "$jdk17" ] && export JAVA_HOME="$jdk17"
fi

./gradlew testTrialDebugUnitTest testProdDebugUnitTest assembleTrialDebug assembleProdDebug --console=plain

./tools/check-flavors.sh \
    app/build/outputs/apk/trial/debug/app-trial-debug.apk \
    app/build/outputs/apk/prod/debug/app-prod-debug.apk
