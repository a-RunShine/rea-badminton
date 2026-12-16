# 抢场值守（badminton Android）验证功能地图

This directory is the maintained source for verifying the user-facing behavior of the `rea-badminton` Android app (`work/app/android`, package `cn.edu.swun.badminton`, flavor `trialDebug`). Read this index before driving the app, then use the matching feature file as the recipe.

## Baseline preconditions

- Run from the repo root and put the helper on `PATH`:
  `export PATH="$PWD/.claude/skills/verify-badminton/scripts:$PATH"`.
- Launch with `control-badminton launch`; it builds `assembleTrialDebug`, starts the disposable emulator if needed, uninstalls any previous `cn.edu.swun.badminton` on that emulator, installs the fresh `trialDebug` APK, opens `cn.edu.swun.badminton/.MainActivity`. On a fresh install the app first shows the card-key activation page (`激活抢场值守`); `launch` fills the trial-only test card key (`REA-TEST-0000-0001`) and submits it, then waits for the `今晚值守` home screen. See [cardkey-activation](./cardkey-activation.md) for driving the activation page itself.
- Run `control-badminton doctor` and require `doctor: OK` before any recipe. The installed APK hash must match this run's build and the package must be `DEBUGGABLE`.
- Default run state lives under `~/orca/rea-verify/`: evidence in `evidence/<run_id>/`, scratch in `runs/<run_id>/`, active-run metadata in `active.json`. Override the root with `VERIFY_ROOT`, the run id with `VERIFY_RUN_ID`, the serial with `VERIFY_SERIAL` (default `emulator-5554`), and the AVD with `VERIFY_AVD` (default `Pixel_8_API_35`). Single-layer run ids only (no `/`, `\`, or `..`).
- Use only a disposable emulator (`emulator-*` serial). The helper rejects physical-device serials. `launch` replaces the app package on that emulator and `cleanup` uninstalls it again only when this run installed it.
- Never drive a physical device, a personal AVD, or another agent's emulator. If an emulator is already connected on the target serial, `launch` refuses to touch it unless you pass `--use-existing-emulator` and its AVD name matches `VERIFY_AVD`; a reused emulator is left running by `cleanup`. Never use debug test broadcasts or direct DataStore/database edits as proof.

## Driving conventions

- Start every recipe from the freshly launched, empty-data state unless its preconditions say otherwise.
- Prefer stable Compose text and accessibility handles: use `--text` for visible text and `--desc` for content descriptions such as tabs (`值守`, `账号`, `结果`, `历史`), the gear (`设置`), back (`返回`), and the duty switch (`自动值守`). Use `--contains` only for labels that include dynamic values or multi-line placeholders.
- Treat every command as literal. After each tap/type/restart, wait with `control-badminton wait` for the new text or description rather than sleeping.
- `control-badminton visible` prints the current nodes and flags when a label needs to be discovered.
- `control-badminton longpress --text|--desc|--contains <selector>` holds a node center for 800 ms for long-press menus (for example a saved account row's `改名`/`删除账号`).
- `control-badminton type` accepts ASCII letters, digits, `. _ @ % + -` and spaces only; avoid journeys that require typing Chinese through an IME.
- `control-badminton restart` force-stops and reopens the app without clearing data; use it to prove settings and duty persistence.
- Evidence commands: `save-ui --name <feature>/<step>.xml`, `screenshot --name <feature>/<step>.png`, and redirect read-only dumps such as `control-badminton alarm > "$(control-badminton evidence-dir)/duty/03-alarms-on.txt"`.

## Proof and skip reporting

- Capture the user action and the resulting state, not only the final screen.
- UI proof includes an accessibility hierarchy XML (`save-ui`) and a PNG (`screenshot`) with the app content visible.
- Side-effect proof includes a read-only second view: `control-badminton alarm` for scheduled duty alarms, `control-badminton restart` followed by reading the persisted value for DataStore settings.
- Record the feature ID and entry point used with every artifact by naming files `<feature>/<sequence>-<state>` and stating the command path in the report.
- Report an unreachable path with the attempted command and the unmet precondition. The real school login, session query, and order submission need campus network and real accounts; do not report them as verified through a different path or a fake stub.
- State the proven scope in the report: only paths actually driven and captured count as verified; source inspection and unit tests do not stand in for unrun journeys.
- Cleanup removes the app install, scratch dir, and the emulator it started; proof artifacts under `evidence/<run_id>/` must still exist afterward.

## Feature entry contract

Each feature file starts with an H1 title and one paragraph describing the user-visible behavior. It then uses exactly four H2 sections in this order: `Sub-features`, `How to get to it (user POV)`, `Driving it with control-badminton`, and `Gotchas`.

Keep implementation details out of the map. Name only user paths, stable handles, required state, commands, and observable proof.

## Features

- [Duty home and alarms](./duty-home.md) covers the 值守 tab home screen, turning automatic duty on/off, alarm scheduling, and persistence across app restart.
- [Accounts and login forms](./accounts.md) covers the 账号 tab empty state, add-account validation, batch-paste parsing, and the credential-gated login paths.
- [Settings and booking preferences](./settings.md) covers the gear entry, booking cap validation/save/unlimited, booking preference editing/reset, notification preview, background setup guide, and clear-credentials confirmation.
- [Results and history](./results-history.md) covers the 结果 and 历史 tabs, their empty states, and the order/retreat paths that require real bookings.
- [Card-key activation](./cardkey-activation.md) covers the first-run activation page, the trial-only test card key, cooldown on repeated failures, persistence across restart, and re-asking after clearing app data.
- [Trial run log](./run-log.md) covers the trial-only 运行日志 entry and its empty state, plus what needs a real duty-night log.
