---
name: verify-badminton
description: "Drive the rea-badminton booking app (Android / 抢场值守) on a disposable Android emulator to prove user-facing behavior. Use when verifying Android UI, settings, duty, account, results/history, or trial run-log changes in this repo."
---

This skill verifies the Android app in `work/app/android`（包名 `cn.edu.swun.badminton`，产品风味 `trialDebug`）by driving it on a headless Android emulator the way a user would. The Python booking script in `work/booking/` is a secondary surface and is noted under "Other surfaces" below.

From the repo root, put the helper on `PATH` for every command in this skill:

```sh
export PATH="$PWD/.claude/skills/verify-badminton/scripts:$PATH"
```

The helper reads `ANDROID_HOME` when set (otherwise `~/Library/Android/sdk`) and defaults to AVD `Pixel_8_API_35` (`VERIFY_AVD`), serial `emulator-5554` (`VERIFY_SERIAL`; when the helper starts an emulator it derives `-port` from the serial's numeric suffix), root `~/orca/rea-verify` (`VERIFY_ROOT`), and run id `VERIFY_RUN_ID` or `YYYYMMDD-HHMMSS`. It refuses any serial that does not start with `emulator-`, so it cannot install or uninstall on a physical phone. All proof runs use a fresh app install: `launch` uninstalls any existing `cn.edu.swun.badminton` on that emulator before installing the newly built `trialDebug` APK, and records `installed: true` only after this run's install succeeds; `cleanup` uninstalls it again only when that record is set. If an emulator is already connected on the target serial, `launch` refuses to touch it unless you pass `--use-existing-emulator` and the running emulator's AVD name matches `VERIFY_AVD`; cleanup leaves a reused emulator running. Point `VERIFY_AVD` at a disposable AVD if you have data on `Pixel_8_API_35` that you care about; never use a personal AVD or a real device.

## Launch

```sh
control-badminton launch
```

What `launch` does, in order:

1. Validates the target serial (`emulator-<port>`; rejects path separators in the run id). If an emulator is already connected on that serial, requires `--use-existing-emulator` and checks its AVD name equals `VERIFY_AVD`; otherwise refuses before touching the device. Creates the run scratch/evidence directories under `VERIFY_ROOT` (default `~/orca/rea-verify`) and records `installed: false` in `active.json`.
2. Runs `./gradlew assembleTrialDebug --console=plain` in `work/app/android` with `ANDROID_HOME` and JDK 17 from `/usr/libexec/java_home -v 17` (same toolchain as `work/app/android/tools/check.sh`), then records the built APK SHA-256/version in `active.json`.
3. If the serial is not connected, starts `emulator -avd $VERIFY_AVD -port <serial suffix> -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot-save` and owns that process; a reused emulator is **not** owned by the run and cleanup will leave it running.
4. Waits until `adb get-state` is `device` and `sys.boot_completed` is `1`.
5. Uninstalls any existing package on the emulator (`empty data dir` starts here), installs `work/app/android/app/build/outputs/apk/trial/debug/app-trial-debug.apk`, records `installed: true` in `active.json`, wakes/unlocks the emulator, and runs `am start -W -n cn.edu.swun.badminton/.MainActivity`.
6. On a fresh install the app first shows the card-key activation page (`激活抢场值守`) because first run (and clearing app data / upgrading from an older version) requires a card key. `launch` fills the trial-only test card key `REA-TEST-0000-0001` (accepted locally by `trialDebug`, no network) and taps `激活`; then it waits for usable UI: the title `今晚值守` and the `自动值守` accessibility node are visible. Ready means that home-screen check passed, not merely that the process started. See `features/cardkey-activation.md` for driving the activation page, `control-badminton clear-data` to re-trigger it, and `control-badminton activate --key <normal card key>` to try a real server-validated card key on the trial build.

It prints `launch: OK`, `run_id`, `serial`, the APK SHA-256/version, and `evidence_dir`. Use `control-badminton launch --no-build` to reuse the existing APK, `VERIFY_RUN_ID=my-run control-badminton launch` to name the run, `VERIFY_SERIAL=emulator-5556` (with matching disposable `VERIFY_AVD`) to target another emulator port, or `--use-existing-emulator` only when intentionally reusing a disposable emulator whose AVD matches `VERIFY_AVD`. If a launch fails partway, run `control-badminton cleanup` before retrying.

Teardown is `control-badminton cleanup` (see Cleanup).

## Doctor

```sh
control-badminton doctor
```

Read-only check that the running instance is worth driving. It verifies: an active run exists; serial starts with `emulator-` (any other serial prints `[FAIL]` and returns 1 immediately without running adb against it); adb works; emulator is online and booted; `cn.edu.swun.badminton` is installed; the installed base APK SHA-256 matches the APK built for this run; the installed package is `DEBUGGABLE` (`trialDebug`, not a release build); `versionName` matches `output-metadata.json`; the `ResumedActivity` line of `dumpsys activity activities` contains `cn.edu.swun.badminton/.MainActivity`; and the UI hierarchy contains `今晚值守` plus the four tab accessibility labels `值守`/`账号`/`结果`/`历史`. It exits non-zero and prints `[FAIL]` lines with a hint when any check fails; run it first whenever a drive command looks wrong.

## Drive

The helper drives the real app through `adb shell input` and reads the real Compose semantics tree through `uiautomator dump`. Prefer the stable handles that Compose exposes as text or `contentDescription` (`desc`), not screen coordinates.

- `control-badminton visible` lists every visible node as `text=... desc=...` with `bounds=...` and flags. Use it when an exact label is unknown.
- `control-badminton wait --text "今晚值守"` waits for exact visible text; `--desc "设置"` waits for an exact content description; `--contains "自动值守"` waits for a substring. Default timeout is 20 s; add `--timeout 30` for slow transitions.
- `control-badminton tap --text "今晚值守"` taps the center of the first node with that exact text. `tap --desc "设置"` taps by content description. `tap --contains "18-19"` is for labels that include dynamic text or multi-line placeholders. Only one of the three flags may be given; `--index N` picks another match.
- `control-badminton longpress --text "<账号名>"` (or `--desc`/`--contains`, with optional `--index N`) holds the node center for 800 ms (`input swipe x y x y 800`); use it for the saved-account row's `改名`/`删除账号` menu.
- `control-badminton type --text "12"` types into the focused field; `--clear N` sends N DEL key events first. It supports ASCII letters, digits, and `. _ @ % + -` plus spaces only, so use a path that does not require Chinese IME input.
- `control-badminton key --code KEYCODE_BACK` sends a hardware key. `control-badminton scroll down` / `scroll up` swipes one screen for long pages.
- `control-badminton restart` force-stops `cn.edu.swun.badminton` and reopens `MainActivity`, preserving local data. Use it to prove persistence across process death.
- `control-badminton alarm` prints every scheduled `DUTY_ALARM` trigger from `dumpsys alarm` (`no duty alarms scheduled` when none), e.g. `DUTY_ALARM triggerTime=2026-12-16 17:50:00.000 ...`. It is read-only.
- `control-badminton save-ui --name duty/01-home-before.xml` writes the current hierarchy XML under the evidence dir; `control-badminton screenshot --name duty/01-home-before.png` writes a PNG there.
- `control-badminton evidence-dir`, `control-badminton run-id`, `control-badminton cleanup` complete the workflow.

Every feature recipe with exact commands, preconditions, and observable outcomes lives in `features/README.md` and the linked files there. Start every recipe from a freshly launched app (`launch` then `doctor`) unless its preconditions say otherwise.

## Evidence

Proof artifacts go under:

```text
${VERIFY_ROOT:-$HOME/orca/rea-verify}/evidence/<run_id>/
```

Default: `~/orca/rea-verify/evidence/<run_id>/`. The helper creates it at `launch` and prints it as `evidence_dir`. Use a per-feature subdirectory (`duty/`, `accounts/`, `settings/`, `results-history/`, `run-log/`) and prefix files with the feature ID/sequence number. `save-ui` stores the accessibility hierarchy (machine-readable interaction evidence); `screenshot` stores the visible screen. Shell captures can be redirected with:

```sh
control-badminton alarm > "$(control-badminton evidence-dir)/duty/03-alarms-on.txt"
```

Proof scope: only paths actually run and captured in a recorded proof count as verified. The map marks which journeys are offline-drivable (duty switch and alarms, settings edits/previews/clear-credentials cancel, account empty/validation/batch parse, results/history empty states, run-log empty state) and which require real credentials, campus network, real orders, real duty-night logs, or a prod build; report the latter as unverified until such a run exists, never as passed by source inspection alone.

Proof standards:

- Exercise the real user path: launch from the app, tap the real control, type into the real field, then confirm what the user sees. Do not use debug test broadcasts (`TEST_DUTY_ALARM_IN`, `TEST_DUTY_RUN_NOW`), `run-as`/DataStore edits, or direct database changes as proof.
- Capture the action and the resulting state, not only the final screen: `save-ui`/`screenshot` before the action and after it, plus the side effect observable from outside the UI (`alarm` after toggling duty, state after `restart` for persisted settings).
- Verify side effects alongside what is visible: for example, turning on `自动值守` must change the home text and schedule real `DUTY_ALARM` entries; turning it off must clear them; saving `抢场上限` must show the new value in settings and still be there after `restart`.
- Mocks are only acceptable where a production boundary already isolates an external system. This skill's offline journeys (duty switch, settings/preference editing, account form/batch parsing, empty results/history/log states) need no external service and must not be faked. Journeys that require the real school login, session query, or order submission are listed in the feature files with their unmet precondition in Gotchas; report them as unverified rather than replacing the network with a stub.
- Name artifacts with the feature ID and entry point used. The map is the maintained source: a proof that drives one convenient entry point is incomplete when the map lists other entry points.

## Cleanup

```sh
control-badminton cleanup
```

Run after every successful or failed run. It:

1. Only if this run's `active.json` has `installed: true`: uninstalls `cn.edu.swun.badminton` and force-stops it on the active emulator serial. A failed launch before install leaves an existing package untouched.
2. If this run's `launch` started the emulator, kills it via `adb -s <serial> emu kill` and falls back to the exact recorded `emulator_pid` (never `pkill`/kill by process name). If the emulator was already running before `launch`, it is left running.
3. Deletes only this run's scratch directory under `~/orca/rea-verify/runs/<run_id>/` (emulator log, build log), after resolving both paths and checking the scratch directory is strictly inside the resolved `runs/` root, then deletes `active.json`.
4. Never deletes `~/orca/rea-verify/evidence/<run_id>/`. It prints the preserved path and file count/list; after cleanup, confirm the evidence files still exist at that path.

`cleanup` is idempotent: with no active run it exits 0 without touching evidence. Never run raw `adb install`/`adb uninstall` against a physical device or another agent's emulator; this helper only operates on `emulator-*` serials from its own `active.json`.

## Helpers

The skill ships one executable helper, `scripts/control-badminton` (Python 3 standard library only; uses the emulator's `adb` and `uiautomator`). Invocation after adding the scripts directory to `PATH`:

```sh
export PATH="$PWD/.claude/skills/verify-badminton/scripts:$PATH"
control-badminton launch
control-badminton doctor
control-badminton visible
control-badminton wait --text "今晚值守"
control-badminton tap --desc "自动值守"
control-badminton longpress --text "<账号名>"
control-badminton type --text "12" --clear 1
control-badminton key --code KEYCODE_BACK
control-badminton scroll down
control-badminton restart
control-badminton activate
control-badminton clear-data
control-badminton alarm
control-badminton save-ui --name duty/02-duty-on.xml
control-badminton screenshot --name duty/02-duty-on.png
control-badminton evidence-dir
control-badminton cleanup
```

Run `control-badminton --help` for all subcommands. The helper is deliberately `PATH`-based like a `control-<app>` CLI; every command in `features/*.md` assumes the `export PATH=...` line above was run from the repo root.

## Other surfaces

- **Python booking CLI (`work/booking/grab.py`)**: its real check/query/live modes talk to the school gateway `http://zhcgm.swun.edu.cn` and require local credentials in `work/booking/secrets/token*.txt` (never committed). Offline verification in this skill does not drive those external modes; the repo's unit tests cover the scheduler and naming logic with constructed data:

  ```sh
  cd work/booking && python3 -m unittest
  ```

  The README's dry-run (`python3 -I work/booking/grab.py` without `--live`/`--check`/`--query`) only prints account count/rotation interval and does not submit; it is not a substitute for driving the Android UI.
- **Android build/flavor gate**: `cd work/app/android && ./tools/check.sh` runs both flavors' unit tests, both debug APKs, and `./tools/check-flavors.sh`. Instrumented tests live on the emulator via `work/app/android/tools/emulator-test.sh` (accepts only `emulator-*` serials); this verification skill drives the installed app directly instead of running instrumentation.
