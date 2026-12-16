# #16 发布验收清单

对应 GitHub issue #16「模拟器验收与真机放场夜发布」。本工单只做“发布工程与验收准备”：
签名 release、两个可覆盖升级的包、模拟器安装/升级、三份文档。真实账号、真实下单和
真机放场夜由协调者人工完成。

状态只有三种：

- **已完成**：本工单亲自执行并留有证据。
- **待人工**：需要真实账号、真实放场夜或本工单之外的设备。
- **部分完成**：文档或准备已交付，但 issue 要求的现场验证还没做。

## 验收项对照

| # | issue #16 验收项 | 状态 | 证据 / 说明 |
| --- | --- | --- | --- |
| 1 | 签名 APK 能在模拟器上安装并覆盖升级 | **已完成** | Pixel_8_API_35（Android 15）：先装 `release-v1.apk`（versionCode 1），再 `adb install -r release-v2.apk`；`dumpsys package` 显示 versionCode=2，`firstInstallTime=2026-12-08 21:05:55` 保持不变，`lastUpdateTime=2026-12-08 21:06:19`。升级前后值守开关都开着，说明本机数据没被清空。 |
| 2 | 模拟器上用测试闹钟触发 17:50 流程：提醒内容、账号检查、17:59:50 开跑、18:10 收工都能看到 | **待人工** | 需要真实账号才能看到账号检查和真实下单。测试闹钟入口只在 debug 包：`adb shell am broadcast -a cn.edu.swun.badminton.action.TEST_DUTY_ALARM_IN --ei seconds 60 -p cn.edu.swun.badminton`。 |
| 3 | 模拟器上完成一次真实登录 + 真实下单 + 取消 + 历史同步 | **待人工** | 涉及真实学号/密码，按约束不在本工单执行。 |
| 4 | 模拟器上按实际账号数逐级验证（2 → 5 → 更多），记录是否被同一 IP 限流 | **待人工** | 同上；拿不到 20 个账号时按实际数量如实记录。 |
| 5 | 模拟器重启后值守自动恢复 | **待人工** | 需要先在 App 里打开值守（当前模拟器已装 v2 且值守开着，可直接复用），重启后看 `adb shell dumpsys alarm \| grep -A6 badminton` 是否重新排到 17:50。 |
| 6 | 自用真机跑一次真实放场夜（至少 5 个账号）：锁屏状态下 17:50 提醒出现，18:10 停止 | **待人工** | 只能真机 + 真实账号。 |
| 7 | 五个品牌的后台设置说明可以照着操作；只有实测机型标“已实测”，其余标“按系统文档整理” | **部分完成** | 文档已交付：`docs/BACKGROUND-SETUP.md`，步骤与 App 内文案一致。本工单没有这五个品牌的真机，五家全部标“按系统文档整理”，没有把任何一家写成已实测。 |
| 8 | 17:50 提醒、18:10 停止、结果、取消、历史都有截图或日志证据 | **部分完成** | 安装/覆盖升级已有截图（见下）；17:50 提醒、18:10 停止、结果、取消、历史要等人工验收时补。 |

## 本工单已完成的发布工程项

| 事项 | 状态 | 位置 / 结果 |
| --- | --- | --- |
| 仓库外生成 release keystore 与口令文件，权限 600 | 已完成 | `~/orca/rea-run/release.keystore`、`~/orca/rea-run/keystore.properties`（口令不写进仓库和本文件） |
| `app/build.gradle.kts` 从 `keystore.properties` 读签名，缺配置时明确报错 | 已完成 | 见 `docs/RELEASE.md`；已实际跑过“删掉配置 → assembleRelease 失败并报错”的路径 |
| 不提交 keystore / 口令 / 签名明文 | 已完成 | `.gitignore` 增加 `keystore.properties`、`*.jks`、`*.keystore`、`release-signing.properties` |
| versionCode 1 的 release APK | 已完成 | `~/orca/rea-run/release-v1.apk`，apksigner 校验 v2/v3 通过 |
| versionCode 2 的 release APK | 已完成 | `~/orca/rea-run/release-v2.apk`，apksigner 校验 v2/v3 通过 |
| 模拟器安装 v1 → 覆盖升级 v2，数据保留 | 已完成 | 见验收项 1 与截图 |
| `assembleDebug` + `testDebugUnitTest` | 已完成 | 362 个测试，0 失败、0 跳过 |
| release 构建 | 已完成 | `assembleRelease` 成功，产物已签名 |

## 证据位置

本机运行目录（不在仓库里）：

- `~/orca/rea-run/release.keystore` — 签名密钥（600）
- `~/orca/rea-run/keystore.properties` — 签名配置（600，口令不公开）
- `~/orca/rea-run/release-v1.apk` — versionCode 1
- `~/orca/rea-run/release-v2.apk` — versionCode 2
- `~/orca/rea-run/evidence/v1-duty-on.png` — v1 安装后打开值守
- `~/orca/rea-run/evidence/v2-after-upgrade.png` — 覆盖升级 v2 后值守仍开着

仓库内副本：


签名校验（`apksigner verify --verbose`，两个包结果相同）：

```
Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
```

证书 SHA-256：`42:36:DA:4E:5B:01:37:20:5F:2D:C0:2A:49:DC:97:78:84:E9:7E:65:4D:48:17:F3:8A:C2:A1:A0:A7:D1:13:1B`

## 覆盖升级的现场记录

```text
# 安装 v1
$ adb install ~/orca/rea-run/release-v1.apk
Success
$ adb shell dumpsys package cn.edu.swun.badminton | grep -E "versionCode|firstInstallTime"
    versionCode=1 ...
    firstInstallTime=2026-12-08 21:05:55

# 在 v1 里打开“自动值守”，确认闹钟排到 2026-12-09 17:50

# 覆盖升级 v2
$ adb install -r ~/orca/rea-run/release-v2.apk
Success
$ adb shell dumpsys package cn.edu.swun.badminton | grep -E "versionCode|firstInstallTime|lastUpdateTime"
    versionCode=2 ...
    lastUpdateTime=2026-12-08 21:06:19
    firstInstallTime=2026-12-08 21:05:55
```

升级后 App 主页仍显示“自动值守”开着、闹钟仍在，说明数据目录没有被清空。

## 待人工项清单

1. 用测试闹钟在模拟器上跑完整的 17:50 流程（提醒内容、账号检查、17:59:50 开跑、18:10 收工）。
2. 模拟器上真实登录、真实下单、取消、历史同步。
3. 按实际账号数做 2 → 5 → 更多的逐级验证，记录同 IP 是否限流。
4. 模拟器重启后确认值守自动恢复。
5. 自用真机至少 5 个账号跑一次真实放场夜，锁屏确认 17:50 提醒与 18:10 停止。
6. 五个品牌后台设置按 `docs/BACKGROUND-SETUP.md` 在对应真机上走一遍，把实测过的行改成“已实测”。
7. 补齐 17:50 提醒、18:10 停止、结果、取消、历史的截图或日志。

## 约束确认

- 没有提交 keystore、口令、签名配置明文、真实学号/密码/token。
- 没有读取 `work/booking/secrets/`。
- 没有改 `work/booking/`。
- 没有用真实账号登录或下单。
- 没有关闭或修改 issue #16 状态。
- 模拟器保持 App 已安装（当前为 versionCode 2）。
