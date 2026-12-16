# Trial run log

On the trial build, 设置 → 运行日志 opens the duty-night log page. With no duty run yet it shows an explicit empty state; once the foreground duty service has written `duty-YYYY-MM-DD.log`, the same page shows the night summary, day chips, type filters, and share/copy actions. The prod build has no log page; only the hidden 7-tap version export remains.

## Sub-features

- `runlog-entry-empty` opens 运行日志 from trial settings and shows `还没有运行日志` with the explanation `17:50 值守开始后，这里会出现当晚的查场和下单记录。` on a fresh install.
- `runlog-summary-filters` shows the duty-night summary metrics, day selector, filter chips (`全部`/`查场`/`下单`/`空轮`/`异常`), and `显示 N / M 行` when a real duty log exists.
- `runlog-share-copy` shares or copies the selected day's log file (`分享文件` / `复制全文`).
- `prod-hidden-export` on the prod build opens the export dialog only after 7 quick taps on the version row when logs exist (or shows `还没有运行日志` when none do).

## How to get to it (user POV)

- Open the gear `设置` from the 值守/账号/结果/历史 header, then tap `运行日志` (present only on the trial build, subtitle `测试版`).
- On the log page use `返回` to go back to settings; in the populated state use the pull-to-refresh gesture, date chips, filter chips, and `分享文件`/`复制全文`.
- On a prod build the page is absent; in 设置 tap the `版本 0.2.3` row 7 times within the tap window to trigger the export banner/dialog.

## Driving it with control-badminton

Preconditions:

- Fresh `control-badminton launch` + `doctor: OK`; the app is the `trialDebug` build (`测试版` subtitle in settings) and has no duty logs (`filesDir/duty-logs/` is empty on first run).
- The app is on the 值守 home screen.

- **Open trial settings.** Run `control-badminton tap --desc "设置"` and `control-badminton wait --text "测试版"`.
- **Open the log page and verify the empty state.** Run `control-badminton tap --desc "运行日志"`, `control-badminton wait --text "还没有运行日志"`, `control-badminton wait --text "17:50 值守开始后，这里会出现当晚的查场和下单记录。"`, `control-badminton save-ui --name run-log/01-empty.xml`, and `control-badminton screenshot --name run-log/01-empty.png`. The hierarchy shows the header `运行日志` and the empty-state card; no summary metrics are rendered.
- **Return to settings/home.** Run `control-badminton tap --desc "返回"`, `control-badminton wait --text "测试版"`, `control-badminton tap --desc "返回"`, and `control-badminton wait --text "今晚值守"`.
- **Populated log, filters, share/copy (requires real duty-night logs).** After a real 17:50–18:05 duty run has written a log file, open 设置 → 运行日志 and confirm the `整晚摘要` metrics (`查场次数`, `可订峰值`, `提交次数`, `成交单数`, `空轮次数`), the date chips, the filter chips, and `显示 N / M 行`; tapping `分享文件` opens the system share sheet and `复制全文` copies the whole day's text. With no real duty log on the fresh emulator this precondition is missing; report it as unverified rather than fabricating `duty-YYYY-MM-DD.log`.
- **Prod hidden export (not reachable in the trialDebug APK used here).** The prod build omits `DutyLogScreen` by source set; `work/app/android/tools/check-flavors.sh` checks that boundary, and on a prod install tapping `版本 0.2.3` 7 times with logs opens `导出运行日志`, while with no logs it shows the `还没有运行日志` banner. To verify it, install a signed `prod` build on a disposable emulator and repeat the tap path; do not overwrite a real phone's install.
- **Proof.** Artifacts `run-log/01-empty.xml` and `01-empty.png` under `evidence/<run_id>/run-log/` show the real settings → 运行日志 path and empty state; they must remain after `control-badminton cleanup`.

## Gotchas

- The `运行日志` row exists only in the trial build (`isTrial`); if the settings page has no `运行日志` row, you are driving a prod build or the wrong flavor, not a failing app.
- The log page's populated state requires real files under the app's `filesDir/duty-logs/` written by the duty foreground service. Do not use `TEST_DUTY_RUN_NOW` or fake log files as proof of the real user path; keep this feature's offline proof to the empty state and report populated/share/copy as blocked on a real duty run.
- The prod-only hidden export needs 7 taps on the version row within the 3-second per-tap window; slower taps restart the counter. `版本 0.2.3` is the visible text for the current build (`versionName` from `build.gradle.kts`), so update the selector when the version bumps.
- The empty log page still has pull-to-refresh; no summary card or filter chips should be present. Assert the empty text `还没有运行日志`, not the absence of all text.
- Toggling `自动值守` on and off in the same install writes a real `duty-YYYY-MM-DD.log` (at least `evt run_stopped reason=user_off`), so the page is no longer empty afterward. Run the empty-state recipe on a fresh `launch` before the duty toggles, or `cleanup` and `launch` again; a single toggle-generated log is not a real duty-night run, so do not use it as proof of the full populated/share journey.
- The app hides the log page in prod at compile time, not at runtime; switching only the subtitle/flavor string does not test the exclusion. Use `work/app/android/tools/check-flavors.sh` with real APK outputs for that boundary.
