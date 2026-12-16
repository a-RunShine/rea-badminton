#!/usr/bin/env python3
"""PreToolUse(Bash) 护栏：拦住会安装或卸载真机 APK 的命令。

`connected*AndroidTest` 和 `adb install/uninstall` 会先在每台已连接设备上卸载
签名不同的 App，应用数据（包括用设备密钥加密的账号）会一起删除且不可恢复。
界面测试走 work/app/android/tools/emulator-test.sh，它只接受模拟器。

只检查每条命令段开头的程序；PR 正文、echo、grep 里提到这些词不会被误拦。
"""

import json
import re
import sys

command = json.load(sys.stdin).get("tool_input", {}).get("command", "")

# 换行、&&、||、;、| 切成命令段。
segments = re.split(r"\n|&&|\|\||;|\|", command)

# 允许前缀环境变量，例如 ANDROID_HOME=/x ./gradlew ...
PREFIX = r"^(?:\s*[A-Za-z_][A-Za-z0-9_]*=\S*)*\s*"
ADB = re.compile(PREFIX + r"(?:\S*/)?adb\b")
GRADLE = re.compile(PREFIX + r"(?:\S*/)?gradlew?\b")
DANGEROUS_ADB = re.compile(r"\b(?:install|uninstall)\b")
DANGEROUS_GRADLE = re.compile(
    r"\bconnected(?:[A-Za-z]*AndroidTest|Check)\b"
    r"|\b(?:install|uninstall)[A-Za-z]*(?:Debug|Release)\b"
)


def blocked(segment: str) -> bool:
    if ADB.match(segment):
        return bool(DANGEROUS_ADB.search(segment))
    if GRADLE.match(segment):
        return bool(DANGEROUS_GRADLE.search(segment))
    return False


if any(blocked(segment) for segment in segments):
    print(
        "拦住了：这条命令会在所有已连接设备上安装或卸载 APK，"
        "真机上的 App 和数据（含加密账号）会被删除。"
        "界面测试请用 work/app/android/tools/emulator-test.sh，它只针对模拟器。",
        file=sys.stderr,
    )
    sys.exit(2)

sys.exit(0)
