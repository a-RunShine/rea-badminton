# Settings and booking preferences

The settings gear opens a settings page with booking preference summary/entry, booking cap, the trial `运行日志` entry, the 17:50 notification preview, phone background setup steps, the clear-all-credentials confirmation, and the version row. Values edited here persist in local DataStore and the preference editor saves each tap immediately.

## Sub-features

- `settings-open` opens settings from the home gear, shows title `设置` with the `测试版` subtitle on trial builds, and lists the booking preference summary, `抢场上限`, `运行日志`, `17:50 提醒预览`, `手机后台设置`, `清掉所有凭证`, and the version row.
- `settings-cap-invalid` opens the booking-cap dialog, shows `只能填 1 到 60` when the field is not an integer in 1–60, and leaves `保存` unavailable.
- `settings-cap-save` saves a numeric cap (`12`) and shows `抢场上限，12 场` in settings.
- `settings-cap-unlimited` turns on `不限` and saves, showing `抢场上限，不限`.
- `settings-preference` edits single-slot mode, cross-court switch, time tri-state (`已选 → ⭐最优先 → 不抢`), and persists changes across app restart; `恢复默认` restores `单场逐个抢 · 工作日18-21点全选 · 周末8-21点全选 · 场地1-6全选`.
- `settings-notify-preview` opens `17:50 提醒预览` and shows both the normal notification copy and the re-login callout.
- `settings-background-guide` opens `手机后台设置`, shows the brand list and OEM steps, and exposes `打开应用设置`.
- `settings-clear-credentials` opens the destructive `清掉所有凭证？` confirmation with `再想想` and `清掉`.

## How to get to it (user POV)

- Tap the gear (`设置`) in the header of the 值守 home screen, or the same gear on the 账号/结果/历史 headers.
- On the settings page tap `抢场偏好`, the `抢场上限` row (`抢场上限，6 场` initially), `17:50 提醒预览`, `手机后台设置`, `清掉所有凭证`, or `版本 0.2.3`.
- Use `返回` in the header, or system back (`KEYCODE_BACK`), to go from a subpage back to settings and from settings back to the main tabs.

## Driving it with control-badminton

Preconditions:

- Fresh `control-badminton launch` + `doctor: OK`; default booking cap is `6 场`, default preference is `单场逐个抢 · 工作日18-21点全选 · 周末8-21点全选 · 场地1-6全选`, no saved accounts.
- The app is on the 值守 home screen.

- **Open settings.** Tap the gear and confirm the trial settings page. Run `control-badminton tap --desc "设置"`, `control-badminton wait --text "测试版"`, `control-badminton wait --desc "抢场上限，6 场"`, `control-badminton wait --text "运行日志"`, `control-badminton wait --text "17:50 提醒预览"`, `control-badminton wait --text "手机后台设置"`, `control-badminton save-ui --name settings/00-settings.xml`, and `control-badminton screenshot --name settings/00-settings.png`.
- **Cap validation.** Open the cap dialog and enter `0`. Run `control-badminton tap --desc "抢场上限，6 场"`, `control-badminton wait --text "值守一晚最多自动订几个场次，白天手动抢的也算进去。"`, `control-badminton tap --text "6"`, `control-badminton type --text "0" --clear 1`, `control-badminton wait --text "只能填 1 到 60"`, `control-badminton save-ui --name settings/01-cap-invalid.xml`, and `control-badminton screenshot --name settings/01-cap-invalid.png`. The field shows `0`, the inline error `只能填 1 到 60` is visible, and the dialog is still open.
- **Save numeric cap and persist.** Replace `0` with `12`, save, and confirm the settings row updates. Run `control-badminton tap --text "0"`, `control-badminton type --text "12" --clear 1`, `control-badminton wait --text "12"`, `control-badminton tap --text "保存"`, `control-badminton wait --desc "抢场上限，12 场"`, `control-badminton save-ui --name settings/02-cap-saved.xml`, and `control-badminton screenshot --name settings/02-cap-saved.png`. Then prove persistence: `control-badminton restart`, `control-badminton tap --desc "设置"`, `control-badminton wait --text "测试版"`, `control-badminton wait --desc "抢场上限，12 场"`, and `control-badminton save-ui --name settings/02b-cap-after-restart.xml`.
- **Unlimited cap.** Reopen the dialog, enable `不限`, save, and confirm the row. Run `control-badminton tap --desc "抢场上限，12 场"`, `control-badminton wait --text "值守一晚最多自动订几个场次，白天手动抢的也算进去。"`, `control-badminton tap --desc "不限"`, `control-badminton tap --text "保存"`, and `control-badminton wait --desc "抢场上限，不限"`. The settings row now shows `不限`.
- **Preference editing and persistence.** Open `抢场偏好`, change the mode/cross switch/time slot, prove persistence, then restore defaults. Run:
  `control-badminton tap --text "抢场偏好"`, `control-badminton wait --text "恢复默认"`, `control-badminton wait --text "单场逐个抢 · 工作日18-21点全选 · 周末8-21点全选 · 场地1-6全选"`,
  `control-badminton tap --text "单场逐个抢"`, `control-badminton wait --text "连场打包 · 允许跨场地连场 · 工作日18-21点全选 · 周末8-21点全选 · 场地1-6全选"`,
  `control-badminton tap --text "允许跨场地连场"`, `control-badminton wait --text "连场打包 · 仅同场地连场 · 工作日18-21点全选 · 周末8-21点全选 · 场地1-6全选"`,
  `control-badminton tap --text "时段偏好"`, `control-badminton wait --text "18-19"`, `control-badminton tap --text "18-19"`, `control-badminton wait --text "连场打包 · 仅同场地连场 · 工作日18点优先 · 周末8-21点全选 · 场地1-6全选"`,
  `control-badminton save-ui --name settings/03-pref-changed.xml`, `control-badminton screenshot --name settings/03-pref-changed.png`.
  Restart and reopen settings to see the changed summary persisted: `control-badminton restart`, `control-badminton tap --desc "设置"`, `control-badminton wait --text "测试版"`, `control-badminton wait --text "连场打包 · 仅同场地连场 · 工作日18点优先 · 周末8-21点全选 · 场地1-6全选"`, `control-badminton save-ui --name settings/04-pref-after-restart.xml`. Then restore defaults and leave the page: `control-badminton tap --text "抢场偏好"`, `control-badminton wait --text "恢复默认"`, `control-badminton tap --text "恢复默认"`, `control-badminton wait --text "单场逐个抢 · 工作日18-21点全选 · 周末8-21点全选 · 场地1-6全选"`, `control-badminton tap --desc "返回"`, `control-badminton wait --text "测试版"`.
- **Notification preview.** View the reminder copy, then return. Run `control-badminton tap --desc "17:50 提醒预览"`, `control-badminton wait --text "正在值守中，等待开场"`, `control-badminton wait --text "5 个账号可用 · 网络正常 · 电量 62%"`, `control-badminton wait --text "需要重登：小周"`, `control-badminton save-ui --name settings/05-notify-preview.xml`, `control-badminton screenshot --name settings/05-notify-preview.png`, `control-badminton tap --desc "返回"`, and `control-badminton wait --text "测试版"`.
- **Background setup guide.** View the OEM steps and back-out button, then return. Run `control-badminton tap --desc "手机后台设置"`, `control-badminton wait --text "手机牌子"`, `control-badminton wait --text "打开应用设置"`, `control-badminton save-ui --name settings/06-background-guide.xml`, `control-badminton screenshot --name settings/06-background-guide.png`, `control-badminton tap --desc "返回"`, and `control-badminton wait --text "测试版"`. On the verification emulator the detected brand falls back to `其他品牌`, whose heading is `其他品牌 上这么设`.
- **Clear-credentials confirmation (cancel path).** Open the destructive dialog and back out with `再想想`. Run `control-badminton tap --desc "清掉所有凭证"`, `control-badminton wait --text "清掉所有凭证？"`, `control-badminton wait --text "再想想"`, `control-badminton save-ui --name settings/07-clear-confirm.xml`, `control-badminton screenshot --name settings/07-clear-confirm.png`, `control-badminton tap --text "再想想"`, and `control-badminton wait --text "测试版"`. Confirming `清掉` is destructive and requires a separate disposable-data test; do not tap it while collecting normal proof.
- **Proof.** Capture the action and resulting state for each edited setting (`save-ui`/`screenshot`), plus the restart checks for cap and preference persistence; artifacts live under `evidence/<run_id>/settings/` and survive cleanup.

## Gotchas

- The booking cap row has no ordinary label text; its accessibility label includes the current value (`抢场上限，6 场` / `抢场上限，12 场` / `抢场上限，不限`). Tap with `--desc` on the current value and update the selector after saving.
- The cap input is a `BasicTextField` whose visible text is just the number (`6` then `0`), so tap the exact digit text before typing and pass `--clear` equal to the number of existing characters: e.g. `--clear 1` when replacing the single digit `6` or `0`, `--clear 2` when replacing `12`. Invalid input stays in the dialog and keeps `保存` disabled; the warning `只能填 1 到 60` is the reliable assertion.
- `单场逐个抢` defaults to on; the cross-court row `允许跨场地连场` only appears after toggling it off. The preview summary at the bottom is the single source of truth for the combined preference and changes immediately on each tap.
- Settings persist in DataStore (`duty` preferences file) across `restart`; the restart returns to the 值守 home screen, so tap the `设置` gear again before asserting persisted values.
- `运行日志` is trial-only; on a prod build the row is absent and only the hidden 7-tap version export exists. The header subtitle `测试版` is a quick way to tell the trial debug build used by this skill.
- Tapping `清掉` in the clear-credentials dialog deletes accounts, saved passwords, and tokens irreversibly. Keep the proof on the `再想想` cancel path unless the data is disposable and the destructive path is specifically under test.
- Opening `打开应用设置` leaves the app for the system settings page; it is an external-system handoff and not needed for an in-app proof. Use `KEYCODE_BACK` to return if you tap it.
