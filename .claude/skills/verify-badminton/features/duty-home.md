# Duty home and alarms

The 值守 tab is the app's home screen. It shows the countdown to 18:00, the `自动值守` switch and its state, account/tonight/上周 counts, and the entry cards for tomorrow's sessions, accounts, and tonight's results. Turning automatic duty on schedules real `AlarmManager` alarms for 17:50, 17:58, and 17:59:50 (today's remaining times and tomorrow's three) and persists the switch in DataStore; turning it off cancels those alarms.

## Sub-features

- `duty-home-empty` shows the fresh-install home state with duty off, zero accounts, zero tonight/last-week sessions, and `暂无记录`.
- `duty-on` switches `自动值守` from closed to waiting (`待命中`) and schedules the real duty alarms.
- `duty-persist` keeps duty on and the same alarms after a force-stop and reopen of the app.
- `duty-off` switches duty back off, shows the closed copy, and clears all duty alarms.
- `duty-entries` exposes the user entry cards to tomorrow's sessions (`查看明天场次`), accounts (`账号`), tonight's results (`查看今晚结果`), and the settings gear (`设置`).

## How to get to it (user POV)

- Open the app (`cn.edu.swun.badminton/.MainActivity`); it lands on the 值守 tab with the bottom tabs `值守` / `账号` / `结果` / `历史`.
- Tap the `自动值守` switch on the duty card to turn automatic duty on or off.
- Tap the `今晚值守` hero card (`查看明天场次`) to open tomorrow's sessions; tap the accounts/results cards or the bottom tabs to reach those areas; tap the gear (`设置`) to open settings.
- Reopen the app after force-closing it to see the persisted duty state.

## Driving it with control-badminton

Preconditions:

- `control-badminton launch` succeeded from a fresh install (no package data) and `control-badminton doctor` reports `doctor: OK`.
- The app is on the 值守 home screen and duty is initially off (`自动值守 · 已关闭`).
- The emulator clock is on the same day/timezone shown by the home screen; `alarm` reports `no duty alarms scheduled` before the first toggle.

- **Before state.** Read the fresh home screen. Run `control-badminton wait --text "自动值守 · 已关闭"`, `control-badminton wait --text "值守关着，今晚不会自动抢"`, `control-badminton wait --text "暂无记录"`, `control-badminton save-ui --name duty/01-home-before.xml`, and `control-badminton screenshot --name duty/01-home-before.png`. The hierarchy shows the title `今晚值守`, duty closed, zero counts, and all four bottom tabs.
- **Turn duty on.** Tap the duty switch. Run `control-badminton tap --desc "自动值守"`, then `control-badminton wait --contains "自动值守 · 待命中"` and `control-badminton wait --text "还没有账号，去账号页添加"` (fresh install has no account). Capture `control-badminton save-ui --name duty/02-duty-on.xml` and `control-badminton screenshot --name duty/02-duty-on.png`.
- **Verify alarm side effect.** Read the real scheduled alarms. Run `control-badminton alarm > "$(control-badminton evidence-dir)/duty/03-alarms-on.txt"`. The output lists `DUTY_ALARM triggerTime=...` entries including tomorrow's 17:50, 17:58, and 17:59:50 plus today's times that have not yet passed, ending with `total=N`; it is not `no duty alarms scheduled`.
- **Verify persistence.** Restart the app process without clearing data and re-read the state. Run `control-badminton restart`, `control-badminton wait --contains "自动值守 · 待命中"`, `control-badminton save-ui --name duty/04-after-restart.xml`, `control-badminton screenshot --name duty/04-after-restart.png`, and `control-badminton alarm > "$(control-badminton evidence-dir)/duty/05-alarms-after-restart.txt"`. The reopened app still shows `待命中` and the alarm list still contains the same triggers.
- **Turn duty off.** Tap the switch again and confirm the reverse side effect. Run `control-badminton tap --desc "自动值守"`, `control-badminton wait --text "自动值守 · 已关闭"`, `control-badminton wait --text "值守关着，今晚不会自动抢"`, and `control-badminton alarm > "$(control-badminton evidence-dir)/duty/06-alarms-off.txt"`. The alarm file contains `no duty alarms scheduled`.
- **Entry cards.** From the home screen run `control-badminton tap --desc "账号"` to reach the 账号 tab with `control-badminton wait --text "还没有账号"`, `control-badminton tap --desc "值守"` to return, then `control-badminton tap --desc "设置"` to reach settings with `control-badminton wait --text "测试版"` (trial build). Use `control-badminton key --code KEYCODE_BACK` or `control-badminton tap --desc "返回"` to come back. The hero card `查看明天场次` opens `明天场次`; without accounts/network it shows `还没有查到场次` or refresh failure, so live session data is not an offline proof.
- **Proof.** Capture the before/after UI plus `03-alarms-on.txt`/`05-alarms-after-restart.txt`/`06-alarms-off.txt`; confirm after `control-badminton cleanup` that the files remain under `evidence/<run_id>/duty/`.

## Gotchas

- The `自动值守` switch has no ordinary label text; target it with `tap --desc "自动值守"`. Tapping the text `自动值守 · 已关闭` also lies inside the card but is not the switch handle used by this map.
- Today's alarm count depends on current time: before 17:50 you see six triggers (today's three plus tomorrow's three); later in the evening some of today's may be omitted, but tomorrow's 17:50/17:58/17:59:50 must be present. Assert the specific trigger times, not a hardcoded `total=6`.
- On a fresh install the home hero note after turning duty on is `还没有账号，去账号页添加`; once an account exists it shows account/network status instead. Keep this recipe on a fresh install or adjust only that assertion, not the alarm proof.
- Opening `查看明天场次` triggers a real school-gateway query. On the offline verification emulator it may stay empty or show a network error; that path is listed for entry coverage, not as an offline booking proof.
- The status line `自动值守 · 待命中` is driven by the duty state machine, not a static label; wait for it after `restart` rather than assuming the UI painted instantly.
- Debug builds include a `TEST_DUTY_ALARM_IN` broadcast for instrumented checks. Do not use it as proof of the user path; only the `自动值守` switch + `dumpsys alarm` side effect counts.
