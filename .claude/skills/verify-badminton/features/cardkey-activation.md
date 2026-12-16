# 首次打开卡密激活

正式版和测试版第一次打开（以及清除数据/重装后）会先显示全屏卡密激活页：只有一个输入框和一个「激活」按钮，没有跳过或返回，激活通过前进不了主界面。激活成功后本机记住，重启 App 直接进值守主页；清数据后重新要求激活。

## Sub-features

- 新建 `trialDebug` 首次启动停在「激活抢场值守」页，不显示底部页签和主页面内容。
- 测试版输入测试专用卡密 `REA-TEST-0000-0001` 本地通过（不联网），输入带空格/连字符/小写也能识别。
- 输错（无效/停用/格式错误）给出明确提示；连续 5 次后按钮禁用并显示 30 秒倒计时，结束后可再试。
- 激活成功后 `control-badminton restart` 直接进「今晚值守」主页，不再出现卡密页。
- 清除 App 数据后重新打开，再次出现卡密激活页。
- 点击「激活」请求期间按钮显示「正在验证…」并禁用，防重复提交。
- 测试版也接受正常卡密走服务器（`https://47.108.21.100:8443/api/v1/activate`，固定证书）。

## How to get to it (user POV)

装好 `trialDebug` 包后点开 App；或者已经激活过时，在系统设置里清除本应用数据（`control-badminton clear-data` 等价于在模拟器上 `pm clear` 后重开），再点开 App。

## Driving it with control-badminton

`launch` 在全新安装后会自动用测试专用卡密完成激活再进主页，所以其余 recipe 不受影响。要单独验证激活页：

```sh
export PATH="$PWD/.claude/skills/verify-badminton/scripts:$PATH"
control-badminton launch                  # 自动用测试卡密激活并进入主页
control-badminton save-ui --name cardkey/01-home.xml
control-badminton clear-data             # 清数据重开，断言停在卡密激活页
control-badminton save-ui --name cardkey/02-activation.xml
control-badminton screenshot --name cardkey/02-activation.png
control-badminton type --text "REA-TEST-0000-0001"   # 先 tap 一下输入框
control-badminton tap --text "激活"
control-badminton wait --text "今晚值守"  # 进入主页
control-badminton restart                 # 不再要求激活
control-badminton clear-data             # 重新要求激活
```

手动输入时先 `tap --text "卡密"`（或占位文本）聚焦输入框，再 `type --text "<卡密>"`，然后 `tap --text "激活"`。
验证测试版也能用正常卡密时，`activate --key "<临时生成的卡密>"` 会走真实服务器；卡密用 `work/cardkey/rea-cardkey` 生成并在测试后停用，不要把明文写进证据或报告。

## Gotchas

- 全新安装或清除数据后，首次启动不会出现「今晚值守」，`launch`/`doctor` 在自动激活完成后才按主页断言；`restart` 若看到激活页会报错（说明本地激活记录没保留）。
- 测试专用卡密只在 `trial` 包里有效，`prod` 包中不存在这个类；正式版验证需要真实卡密和网络，不在本技能离线范围内。
- 清数据会把现有账号凭证一起清掉，之后需要重新登录账号（全新建模底状态）。
- 模拟器默认没有网络也能用测试卡密完成激活；真实卡密路径需要模拟器能访问 `47.108.21.100:8443`。
