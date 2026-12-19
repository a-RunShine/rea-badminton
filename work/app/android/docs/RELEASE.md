# release APK：签名、构建与覆盖升级

这份文档只讲侧载分发。App 不进应用商店，也不做应用内自动更新；新版本就是
一个新 APK，用同一个签名覆盖安装。

## 1. 签名材料放在哪

签名材料只在开发这台电脑上，**不进仓库**：

| 文件 | 本机位置 | 权限 |
| --- | --- | --- |
| keystore | `~/orca/rea-run/release.keystore` | 600 |
| 签名配置 | `~/orca/rea-run/keystore.properties` | 600 |

仓库里只有 `.gitignore` 规则（`keystore.properties`、`*.jks`、`*.keystore`、
`release-signing.properties`）和这份说明。任何时候都不要提交 keystore、
`keystore.properties`、口令或签名配置明文。

`keystore.properties` 的格式（`storeFile` 写绝对路径）：

```properties
storeFile=/Users/<你的用户名>/orca/rea-run/release.keystore
storePassword=<口令>
keyAlias=rea-release
keyPassword=<口令>
```

### 第一次生成

```sh
mkdir -p ~/orca/rea-run && chmod 700 ~/orca/rea-run

keytool -genkeypair \
  -keystore ~/orca/rea-run/release.keystore \
  -storetype PKCS12 \
  -alias rea-release \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=rea-badminton, OU=personal sideload, O=rea, L=Chengdu, ST=Sichuan, C=CN"
```

按提示输入口令，然后把同样的内容写进 `keystore.properties`，最后收紧权限：

```sh
chmod 600 ~/orca/rea-run/release.keystore ~/orca/rea-run/keystore.properties
```

口令用随机生成的一串，别用能猜到的词；它和 keystore 一样重要。

## 2. 构建 release

两个产品风味共用同一个 applicationId、签名和 versionName，只是代码内容不同：

| 风味 | 构建任务 | 产物 | 用途 |
| --- | --- | --- | --- |
| `trial` | `assembleTrialRelease` | `app-trial-release.apk` | 值守夜自用，设置页有日志页和「测试版」标记 |
| `prod` | `assembleProdRelease` | `app-prod-release.apk` | 对外发布，日志页物理上不在包里 |

`app/build.gradle.kts` 按下面的顺序找 `keystore.properties`：

1. 命令行 `-PreleaseKeystoreProperties=/绝对路径/keystore.properties`
2. 环境变量 `RELEASE_KEYSTORE_PROPERTIES`
3. `work/app/android/keystore.properties`（本机临时放这里也行，已被忽略）

构建：

```sh
cd work/app/android
ANDROID_HOME=~/Library/Android/sdk \
RELEASE_KEYSTORE_PROPERTIES=~/orca/rea-run/keystore.properties \
  ./gradlew assembleTrialRelease assembleProdRelease
```

产物：`app/build/outputs/apk/trial/release/app-trial-release.apk` 和
`app/build/outputs/apk/prod/release/app-prod-release.apk`。

### 发版前检查产物

trial 包必须有日志页，prod 包必须没有。构建完直接跑：

```sh
cd work/app/android
./tools/check-flavors.sh
```

脚本用 dex 里的类名做硬检查，默认查上面两个 release 产物；还没构建 release 时
可以传两个 debug 包路径。检查不通过就不要发版，先查源集是否放错。

签名方案：minSdk 26，只签 **v2 + v3**，不签 v1（v1 只给 Android 6 及更早）。
校验命令：

```sh
~/Library/Android/sdk/build-tools/36.0.0/apksigner verify --verbose --print-certs \
  app/build/outputs/apk/trial/release/app-trial-release.apk
```

两个包都要看到 `Verifies`、`v2 scheme: true`、`v3 scheme: true`。

### 找不到签名配置时

release 构建会直接失败并说明缺什么，**不会**退回 debug 签名，也不会产出未签名包：

```
> Task :app:checkReleaseSigning FAILED
release 构建需要签名配置，但没有找到 keystore.properties。
请放在 work/app/android/keystore.properties，或用
-PreleaseKeystoreProperties=/绝对路径/keystore.properties 指定。
生成方法见 docs/RELEASE.md。
```

如果文件存在但缺 `storeFile` / `storePassword` / `keyAlias` / `keyPassword`，
或者 `storeFile` 指向的文件不存在，报错会点名缺的字段或路径。

## 3. 递增 versionCode

Android 只允许 `versionCode` **不小于**已安装版本的 APK 覆盖升级。每次发布前改
`work/app/android/app/build.gradle.kts`：

```kotlin
defaultConfig {
    versionCode = 6          // 每次发布 +1（0.2.3 起为 6）
    versionName = "0.2.3"    // 默认只把最后一位 +1（0.1.1 → 0.1.2）
}
```

默认只改最后一位；要跳中间位（0.2.x → 0.3.0）先在对话里说清楚。

改完重新构建 `assembleTrialRelease` / `assembleProdRelease`。`versionCode` 只能往上加：
同号可以重装，降号会被系统拒绝。测试版和正式版共用这个版本号。

## 4. 侧载与覆盖升级

首次安装（手机上还没有同包名的 App）：

```sh
adb install app/build/outputs/apk/trial/release/app-trial-release.apk
# 或对外版本
adb install app/build/outputs/apk/prod/release/app-prod-release.apk
```

如果已经装过同包名的 App，`adb install` 会报 `INSTALL_FAILED_ALREADY_EXISTS`，
不会静默覆盖，也不会清数据；升级请用下面的 `-r`，要保留数据就不要先卸载。

覆盖升级（保留账号、值守开关、订单等本机数据）：

```sh
adb install -r app/build/outputs/apk/prod/release/app-prod-release.apk
```

也可以走脚本，它会拒绝 debug 包，并在装完打印版本号和时间：

```sh
./tools/install-release.sh ~/orca/rea-run/release-0.2.0-trial.apk
```

trial 和 prod 是同一个包名，手机上只能装其中一个；从测试版换正式版（或反过来）
同样是覆盖安装，数据保留。

`-r` 要求新旧 APK 用**同一把签名密钥**。装完可以用下面的命令核对：

```sh
adb shell dumpsys package cn.edu.swun.badminton | grep -E "versionCode|firstInstallTime|lastUpdateTime"
```

- `versionCode` 应为新版本号；
- `firstInstallTime` 保持首次安装时间不变；
- `lastUpdateTime` 变成这次升级的时间。

这三点同时成立，说明是原地覆盖升级，App 数据目录没有被清空。

想在模拟器/真机上回到干净状态时再卸载：

```sh
adb uninstall cn.edu.swun.badminton
```

卸载会删除本机全部账号、加密凭证、值守开关和订单记录，且无法恢复。

## 5. 签名丢了会怎样

keystore 或口令只要丢一个，就等于签名丢了：

- **已经装了这个 App 的手机无法再升级**。新 APK 用新密钥签名后，`adb install -r`
  会报 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`（签名不一致），系统拒绝覆盖。
- **唯一出路是卸载重装**。卸载会清掉手机上的全部账号、密码、token、值守开关和订单；
  重新装好后所有账号都要重新登录，值守要重新打开。
- 没有任何办法把新密钥“变成”旧密钥，也没有办法让旧安装接受新签名。

所以：

- keystore 和 `keystore.properties` 至少留两份离线备份（比如加密 U 盘、密码管理器附件），
  不要只放在这一台电脑上；
- 备份时两个文件一起备份，口令分开记；
- 不要把备份放进这个仓库或任何 Git 仓库。

## 6. 当前发布记录

| 文件 | versionCode | 签名校验 | 用途 |
| --- | --- | --- | --- |
| `~/orca/rea-run/release-v1.apk` | 1 | v2/v3 通过 | 覆盖升级测试的旧包 |
| `~/orca/rea-run/release-v2.apk` | 2 | v2/v3 通过 | 覆盖升级测试的新包 |
| `~/orca/rea-run/release-0.2.0-trial.apk` | 3 | v2/v3 通过 | 值守自用，有日志页（含 #22 抢场上限） |
| `~/orca/rea-run/release-0.2.0-prod.apk` | 3 | v2/v3 通过 | 对外发布，无日志页（含 #22 抢场上限） |
| `~/orca/rea-run/release-0.2.2-trial.apk` | 5 | v2/v3 通过 | 值守自用，有日志页（含单场逐个抢开关、单账号满 3 场只查不下） |
| `~/orca/rea-run/release-0.2.2-prod.apk` | 5 | v2/v3 通过 | 对外发布，无日志页（含单场逐个抢开关、单账号满 3 场只查不下） |
| `~/orca/rea-run/release-0.2.3-trial.apk` | 6 | v2/v3 通过 | 值守自用，有日志页（含首次打开卡密激活） |
| `~/orca/rea-run/release-0.2.3-prod.apk` | 6 | v2/v3 通过 | 对外发布，无日志页（含首次打开卡密激活） |
| `~/orca/rea-run/release-0.2.5-trial.apk` | 8 | v2/v3 通过 | 值守自用，有日志页（含时钟校准与抢场时序修复） |
| `~/orca/rea-run/release-0.2.5-prod.apk` | 8 | v2/v3 通过 | 对外发布，无日志页（含时钟校准与抢场时序修复） |

证书指纹（SHA-256）：

```
42:36:DA:4E:5B:01:37:20:5F:2D:C0:2A:49:DC:97:78:84:E9:7E:65:4D:48:17:F3:8A:C2:A1:A0:A7:D1:13:1B
```

指纹是公开信息，可以用来核对 APK 是不是这把密钥签的；口令不要写进任何文档。

模拟器覆盖升级的实际结果和证据位置见 `docs/ACCEPTANCE.md`。
