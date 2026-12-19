# 抢场值守 Android

Issue #8「安卓工程与账号登录」的基线工程：Kotlin + Jetpack Compose，单 Activity，
账号页 + 校内登录闭环。界面按干净系统工具方向做，没有套 Material 默认皮肤。

## 环境与构建

- JDK 17
- Android SDK：compileSdk / targetSdk 36，build-tools 36.0.0
- Gradle Wrapper 8.11.1（由本机 `gradle wrapper` 生成）
- minSdk 26，applicationId `cn.edu.swun.badminton`

工程有两个产品风味，applicationId、签名和 versionName 都相同，靠构建任务名区分：

- `trial`：值守夜自己用的测试版，设置页多「运行日志」入口和「测试版」小字。
- `prod`：对外发布的正式版，日志页在编译期就被排除，只剩连点版本号 7 次的隐蔽导出。

```sh
cd work/app/android
ANDROID_HOME="$HOME/Library/Android/sdk" \
  ./gradlew assembleTrialDebug testTrialDebugUnitTest
ANDROID_HOME="$HOME/Library/Android/sdk" \
  ./gradlew assembleProdDebug testProdDebugUnitTest
```

APK 在 `app/build/outputs/apk/trial/debug/app-trial-debug.apk` 和
`app/build/outputs/apk/prod/debug/app-prod-debug.apk`。

本地闸门（推送改动含 `work/app/android` 时 `.githooks/pre-push` 会自动跑）：

```sh
./tools/check.sh    # 两个风味单测 + 两个 debug 包 + 风味边界检查
```

`local.properties` 只在本机存在（已被 `.gitignore` 忽略），不要提交。

### 设备测试

真机上的 App 数据只跟着签名走：从正式版换装调试版（或反过来），系统会先卸载原
App，Room 数据和用设备密钥加密的账号一起删除，无法恢复。真机只装正式包；调试包
和 instrumented 测试都放模拟器：

```sh
tools/emulator-test.sh                     # emulator-5554，跑全部 instrumented
tools/emulator-test.sh emulator-5554 \
  cn.edu.swun.badminton.ui.AccountsOrderingTest
```

脚本只接受 `emulator-*` 序列号。仓库的 PreToolUse 钩子会拦住直接
`adb install/uninstall` 和 `connected*AndroidTest`。

### release 签名与发布

release 包用仓库外的 keystore 签名，签名配置通过 `keystore.properties`
（600 权限、已被 `.gitignore` 忽略）或环境变量 `RELEASE_KEYSTORE_PROPERTIES` 提供。
缺配置时 release 构建会直接报错，不会退回 debug 签名，也不会产出未签名包。

```sh
cd work/app/android
ANDROID_HOME=$HOME/Library/Android/sdk \
RELEASE_KEYSTORE_PROPERTIES=$HOME/orca/rea-run/keystore.properties \
  ./gradlew assembleTrialRelease    # 值守夜自用
ANDROID_HOME=$HOME/Library/Android/sdk \
RELEASE_KEYSTORE_PROPERTIES=$HOME/orca/rea-run/keystore.properties \
  ./gradlew assembleProdRelease     # 对外发布
```

发版前用 `./tools/check-flavors.sh` 检查两个包：trial 必须有日志页，prod 必须没有。
默认查 release 产物；还没构建 release 时可以直接传两个 debug 包路径。

生成 keystore、递增 versionCode、覆盖升级、签名丢失的后果，见
`docs/RELEASE.md`。验收进度见 `docs/ACCEPTANCE.md`，五品牌后台设置见
`docs/BACKGROUND-SETUP.md`。

## 首次打开：卡密激活

正式版和测试版第一次打开（包括从旧版升级、卸载重装、清除应用数据后）都先显示全屏
卡密激活页：只有一个输入框和一个「激活」按钮，没有跳过或返回，验证通过前进不了主界面。

- **服务端校验**：首次激活 `POST https://47.108.21.100:8443/api/v1/rea/activate`，JSON
  `{"card_key":"...","install_id":"...","device_name":"<系统机型，可选>"}`；`device_name`
  取 `Build.MODEL`，去掉换行等控制字符并截断到 100 字符，拿不到就不传。契约见
  `cardkey-platform` 仓库 `docs/specs/v1.md`。
- **打开 App 复查**：本地是已激活状态（且不是 trial 测试专用卡密 `serial == "TEST"`）时，
  每次打开先 `POST https://47.108.21.100:8443/api/v1/rea/verify`，请求 `{"install_id":"..."}`。
  - `valid:true` → 保持激活状态进入主界面（有 `serial` 时更新）。
  - `reason: revoked` / `invalid` → 清本机激活状态，回卡密输入页，提示「这张卡密已失效（可能已在后台解绑），请重新输入卡密」。
  - `reason: disabled` → 清本机激活状态，回卡密输入页，提示「这张卡密已停用」。
  - 网络不可用 / 非 200 / 响应不合法 / 未知 reason → 不清本机激活状态，显示「暂时无法验证，请检查网络后重试」和「重试」按钮；恢复网络后重试或重开可进，不永久锁死，也不算输错。
- **响应 reason**：激活和复查都可能有 `invalid`、`disabled`；激活另有 `bound`（卡已绑定另一台手机，提示「这张卡密已在另一台手机上激活。要换手机请在后台解绑后再输入」并计一次失败）；复查另有 `revoked`（本机绑定已失效）。未知 reason 一律按「暂时无法验证」处理。
- **HTTPS 与证书**：客户端只信任随包的公开证书 `res/raw/cardkey_cert.pem`
  （公开证书随包放在 `res/raw/cardkey_cert.pem`，与卡密平台服务器
  `https://47.108.21.100:8443` 正在用的证书同一张；来源见私有仓库 `a-RunShine/cardkey-platform`），
  保留 OkHttp 默认的主机名校验，不信任系统证书库，也不接受其他证书。
- **本地记录**：`SharedPreferences` 文件 `cardkey` 保存 `install_id`（随机 UUID）、
  `activated` 和 `serial`（只存序号，不存明文卡密），写入用 `commit()`。激活成功后
  以后打开会先联网复查；清数据或重装会丢失这些记录，需要重新激活。
- **输入处理**：自动去掉首尾和中间空格、忽略大小写；请求期间显示「正在验证…」并
  禁用按钮防重复提交。
- **错误与冷却**：无效、已停用、格式错误都算一次失败，连续 5 次触发 30 秒冷却
  （按钮禁用、显示倒计时）；成功或重启 App 清零失败计数。网络错误或服务非 200
  统一提示「暂时无法验证，请检查网络后重试」，不算卡密错误，也不放行。
- **测试专用卡密**：测试版 `trial` 本地接受固定的 `REA-TEST-0000-0001`
  （规范化后 `REATEST00000001`，无需联网），本地记为 `serial == "TEST"`，每次打开跳过联网复查；同时也接受正常卡密走服务器。
  正式版 `prod` 不包含这个测试卡密，输入它必须走服务器并返回无效。
  代码在 `app/src/trial/.../TrialTestCardKeys.kt`，`prod` 包里没有这个类。

## 账号与登录流程

1. 账号页「添加账号」：名字（可空）、学号、密码。
2. 账号页「批量登录」：粘贴多行「学号 密码」（空格或逗号分隔，`#` 开头忽略），
   逐行驱动同一条登录流程；每行显示排队中 / 正在登录 / 登录好了 / 失败原因。
   页面结构识别不了时停在那一行，让用户在学校页面手动完成后自动继续下一行；
   单行失败或跳过不影响其他行。账号超过 20 个只提示「查场会变密，可能被学校限流」，
   不阻止继续添加。
3. 打开可见 WebView 的校内登录页，自动点击「校内登录」。
4. 到学校统一身份认证页后，按稳定属性填学号/密码并提交（不依赖界面语言和布局尺寸）：
   学号 `input[name="username"]`，可见密码 `input#password[name="passwordText"]`，
   隐藏的 `input#saltPassword[name="saltPassword"]` 保持不动，由页面自己加密。
   有可见验证码时停下来，让用户自己输入验证码再点登录。
5. 登录完成后从四个来源取 `accessToken`：回调 URL 的查询参数/片段、页面
   `localStorage`、页面 JSON 文本、Cookie；`openId` / `refreshToken` 同样尽量读取，
   还会尝试从 `weChatPersonCenter` 返回的用户资料里补 `openId`。
6. 用用户资料里的身份 id（`memberId`/`openId`）做同一人检测：同一个人用不同学号或
   登录方式重复添加时给出提醒，但不阻止保存。
7. 保存账号元数据到 Room，密码/token/openId 加密后放在单独的 SharedPreferences 文件。
8. 拿到 token 后立刻清掉 WebView 的 Cookie/localStorage/缓存，明文 token 不留在
   WebView 存储里。
9. 账号页每个账号有「可下单」开关，默认开。关掉的账号照样参与查场 **轮换**，
   只是不提交订单；一个都不选等于全部可下单，页面上会写明。

### 域名边界

WebView 顶层导航只允许 `swun.edu.cn` 及其子域（`zhcgm.swun.edu.cn`、
`authserver.swun.edu.cn` 等）；其他 http/https/`weixin://` 链接交给系统浏览器。
子资源不从域名白名单里拦，否则学校页面自己的 CDN 资源会加载失败。

### openId 说明

- 前端代码里 `openId` 只在微信授权路径写入（`setOpenId`），
  `loginSelect` 的「校内登录」读取 `localStorage.openId` 后跳
  `http://zhcgm.swun.edu.cn:8099/api/docking/getLoginUserInfo?openId=...`。
- 非微信 WebView 里没有代码会生成 `openId`；清空 WebView 后它是空的。
- 该 docking 地址在 `openId` 为空时仍会 302 到
  `https://authserver.swun.edu.cn/authserver/login?...`，说明到达 CAS 登录页不依赖
  `openId`。CAS 成功之后 docking 服务返回什么、是否要求非空 `openId`，
  本工单没有真实账号，无法验证。

## 值守与定时

- 值守开关存在 DataStore（`duty` 文件），重启手机、App 更新、进程被杀后都还在；
  关闭后立刻撤销今晚剩余和明天的全部三段闹钟。
- 每天 17:50 / 17:58 / 17:59:50 三段闹钟，用 `AlarmManager.setAlarmClock` 拉起
  `DutyForegroundService`（`dataSync`，约 15 分钟）。权限用 `USE_EXACT_ALARM`，侧载安装即授予。
  打开开关排好今晚尚未到达的后续闹钟和明天完整的三段；收工撤掉今晚剩余后由开关同步重排明天。
- 通知就是提醒：高重要性渠道「值守提醒」，标题固定「正在值守中，等待开场」，
  正文「N 个账号可用 · 网络正常/网络断了 · 电量 62%」（拿不到电量时写「电量未知」）；
  服务端时间校准过（来自接口响应的 `Date` 头）就再追加「 · 时钟已校准」或「 · 时钟未校准」。正文下方按需另起
  一行（多条用「；」连接）：「需要重登：…」点名登录失效的账号，
  「未确认（被限流或网络出错，凭证多半没问题）：…」点名这次没能确认的账号；
  一个账号都没有时显示「还没有账号，打开 App 添加」。
- 抢满**抢场上限**提前收工时，标题换成「已抢满，提前收工」，正文写明已抢满几场；
  这条结果通知在前台状态收掉后仍留在通知栏，可以划掉。
- 服务端时钟偏移来自账号检查、查场、下单这些接口响应里的 `Date` 头（不再单独发 HEAD 请求）；
  每个阶段在账号检查之后记一条 `clock_sync offset=<n>ms`（没有样本则记 `uncalibrated`）。
- 服务内时间线：启动后并行检查全部账号（每个账号一次规则请求）→ 17:58 复查 →
  17:59:50 进入抢场循环（复用 #12 查场调度器 + 并行下单器）→ 18:05 停止发新请求，
  等在途请求回包落库后结束。没有「暂时没场就收工」；整晚所有账号合计订满
  **抢场上限**（设置页可设 1–60 或「不限」，默认 6 场）时提前收工。
- 抢场循环的时序（2026-12-18 日志复盘后）：17:59:50 只唤醒循环，**不发查场**；
  学校 18:00:00 放场，首次查场在服务端 18:00:00 + 1.5 秒（`DutySchedule.QUERY_START_DELAY_MILLIS`），
  避免放场前的查询吃 400 还把该账号的 5.6 秒冷却烧掉。每拍查场放后台发、不等回包，
  不同账号的查询可同时在途；轮到某账号时它正忙或还在冷却，就把这一拍让给后面空闲的账号。
  同一账号的 5.6 秒冷却按请求**回包完成时刻**起算（查场与下单一致），不按发出时刻。
- 失效账号在 17:50 自动重登：用一个不挂窗口的隐藏 WebView 走同一条校内登录路径，
  单账号限时 60 秒；同一进程的 WebView 共用 Cookie/localStorage，所以一次只登一个。
  一整批重登共用 6 分钟预算，避免 20 个账号逐个卡满 60 秒挤掉 17:58 复查和 18:00 抢场。
  成功写回 token 并恢复「可用」；超时、页面走不通、学号对不上、超出预算都只标记需要
  人工重登，由 17:50 的提醒点名，不影响其他账号继续值守。
- `ManualLoginRequiredRefresher` 保留为「永远要求人工」的兜底实现，当前默认用
  `AutoLoginRefresher` + `WebViewAutoLoginDriver`。
- `BOOT_COMPLETED`、`MY_PACKAGE_REPLACED`、`TIMEZONE_CHANGED`、`TIME_SET` 只重排闹钟；
  Android 15+ 开机时不直接启动前台服务。
- 主页四块卡下方会提示通知权限/电池优化没开，给跳转；「后台运行设置说明」按品牌
  （小米/红米、华为/荣耀、OPPO、vivo、三星）列步骤，并说明强行停止 App 后闹钟会消失。

### 运行日志（值守夜 17:50–18:05）

- 前台服务把查场、轮次、下单和时间线写成
  `filesDir/duty-logs/duty-YYYY-MM-DD.log`，按学校时区一天一个文件，保留 7 天；
  白天的界面查场不写。
- 测试版：设置 →「运行日志」。顶部是整晚摘要（查场次数、可订峰值、提交次数、
  成交单数、空轮次数），明细可按 全部 / 查场 / 下单 / 空轮 / 异常 筛选，
  旁边显示「显示 N / M 行」；可切最近 7 天、分享当天文件或复制全文。
- 正式版：没有日志页。设置页连续点版本号 7 次，弹出同一个分享/复制对话框。
- 行里有账号显示名、片区、场次时间、结果和耗时，以及查场/轮次/下单的计数和失败原因；
  不放 token、学号、密码，落盘前统一过 `Redactor`。
- 行前缀：`query`（查场）、`beat skip`（跳过）、`round`（轮次）、`book`（下单）、
  `evt`（时间线）。写入侧还会出现 `rule`（登录预检），它不属于五个筛选项，只在「全部」里显示。

### 模拟器验收入口（仅 debug 包）

instrumentation / Compose 测试用模拟器跑。值守用的真机上不要装 debug 包，也不要跑
`connectedTrialDebugAndroidTest`：同一个 applicationId，会覆盖安装或和 release 签名冲突。

```sh
# 60 秒后触发一次真实 setAlarmClock → DutyAlarmReceiver → 前台服务
adb shell am broadcast -a cn.edu.swun.badminton.action.TEST_DUTY_ALARM_IN \
  --ei seconds 60 -p cn.edu.swun.badminton
# 直接拉起前台服务
adb shell am broadcast -a cn.edu.swun.badminton.action.TEST_DUTY_RUN_NOW -p cn.edu.swun.badminton
# 看排好的闹钟
adb shell dumpsys alarm | grep -A6 badminton
```

## 安全设计

- 每个账号一把 Android Keystore AES-256-GCM 密钥（随机 IV，AAD 绑定账号 id）。
  删除账号时先删密文，再删该账号的 Keystore 密钥，残留密文也解不开。
- 不要求用户认证/指纹，保证以后 17:50 无人值守也能解密。
- `allowBackup=false`，并显式排除云备份和换机迁移；换机/清数据后必须重登。
- Room 只存账号元数据（显示名、学号、状态、时间），不存密码或 token。
- 所有日志统一走 `SafeLog` → `Redactor`，遮掉 10 位学号、`token`/`accessToken`/
  `openId`/`password` 等参数；WebView 页面的 console 一律丢弃。
- WebView 关闭文件访问、内容访问、多窗口和远端调试；明文 HTTP 只对
  `zhcgm.swun.edu.cn` 放行（`network_security_config.xml`）。
- 测试/演示数据全部是合成的（`1000000xxx`），仓库里没有任何真实学号、密码或 token。

## 手工验收清单

需要一台真机和真实账号（不要把真实凭证写进仓库、issue 或日志）：

- [ ] 添加真实账号，处理验证码/二次验证，账号出现在列表且状态为「可用」。
- [ ] 杀掉并重开 App，账号和登录态还在。
- [ ] 断网/飞行模式下登录，界面给出失败提示，不崩溃。
- [ ] 在 WebView 里点一个非 `swun.edu.cn` 链接，系统浏览器打开。
- [ ] 长按账号删除；确认后列表、数据库行和本机凭证都消失，重登无法恢复。
- [ ] 用 `adb logcat` 检查：没有密码、token、完整学号明文。
- [ ] 登录成功后在 WebView 里查看回调 URL/localStorage/`weChatPersonCenter`，
      记录 `openId` 是否非空、从哪个来源拿到。
- [ ] 如果 CAS 成功后 docking 服务要求非空 `openId`，记录错误并确认降级方案
      （微信侧登录后导入 token/openId，或让用户手动补 openId）。
- [ ] 大字体、长名字、空列表、多个账号（2 个起）分别看一眼布局。
- [ ] 批量粘贴 5 行：确认逐行状态、单行失败继续、手动完成后自动进下一行。
- [ ] 模拟一个失效 token：17:50 的隐藏 WebView 自动重登成功，或失败后在提醒里点名；
      确认其他账号照常查场下单。
- [ ] 同一个人用两个学号/登录方式各加一次：确认出现「和「账号XXXX」是同一个人」提醒。
- [ ] 真机上确认隐藏 WebView 在无人值守时能执行 JS 并走完 CAS；这是自动重登
      唯一无法用 JVM 单测覆盖的部分。

## 当前范围外

四 tab 主界面与视觉收口（#15）属于后续工单。账号页、单人/批量登录、自动重登、
查场/下单引擎、值守闹钟与前台服务已经在当前分支里。
