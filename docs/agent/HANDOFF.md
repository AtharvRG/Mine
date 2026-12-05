# HANDOFF

## Date
2026-12-06 04:39 IST

## Status
Live network tests completed across NVIDIA NIM (`key1..key6`, `model1..model5`), remote catalog/updater endpoints (GitHub Releases, HuggingFace trees/Granite R2 files, `TTS_WOOF` assets), and on-device Android `@LiveTest` (`O1SetAlarmLiveTest` & `LiveSmoke15Test`) on `moto g73 5G` (`ZD2229P46Y`, 5G NR). No production `.kt` files were modified after the prior Granite R2 commit (`cdcc13e`), and `app-debug.apk` has been cleanly restored on the phone.

## What Changed
- `docs/agent/STATE.md`, `docs/agent/TASKS.md`, `docs/agent/HANDOFF.md` — recorded live network test results and observations (no code or test files altered).

## Verification Evidence (Latest Session + Baseline)
- `python scripts/test_live_models.py`: **exit 0** — `6/6` NIM keys HTTP 200 (`0.67s-9.74s` against `thinkingmachines/inkling-2-small`); `4/5` NIM models passed (`model1`, `model2`, `model3`, `model5` — `model5` answered `"For what?"` on greeting; `model4` `nvidia/nemotron-3.5-lightning-30b-a3b` failed Scenario 3 with empty JSON content under `max_tokens=1200`).
- Live Remote URL Checks (Python GET/HEAD):
  - `UpdateManager`: `https://api.github.com/repos/AtharvRG/mine/releases?per_page=15` -> **HTTP 200** (`items=0`, `cl=2`); `https://github.com/AtharvRG/mine` -> **HTTP 200**; `CHANGELOG.md` -> **HTTP 404** (none on `main`).
  - `ModelCatalog`: **14/14** HuggingFace `tree/main?recursive=true` URLs **HTTP 200**; **6/6** Granite Small/Base R2 ONNX resolve files **HTTP 200** (`598,902` / `51,885,568` / `2,128,614` B small; `1,215,232` / `157,506,560` / `2,128,614` B base); **8/8** `TTS_WOOF` assets (`woof_config.json`, `woof_{prefix,step,decoder}.onnx`, `respell.tsv`, `LICENSE`, `NOTICE`, `CHANGES.md`) **HTTP 200**; **18/19** direct license/asset URLs **HTTP 200** (`woof/raw/main/` directory root HTTP 404).
- Android On-Device `@LiveTest` (`ZD2229P46Y`):
  - `nvidia/nemotron-3.5-super-vl-120b-a12b` (`model2`) + `key1`: `OK (2 tests)` in `86.647s` (`O1SetAlarmLiveTest` 2/2 PASS; `LiveSmoke15Test` persisted `7` nodes incl. `(offline parser)` Turn 9 and Devanagari `२`, dropped DB tool actions on Turns `4,7,10,11,15`).
  - `model2` + `key3` (unquoted model ID fell back to `model2` since `-PliveModelProp` indexes `local.properties` key names): `LiveSmoke15Test` persisted `10` nodes (`Check laptop`, `Coffee`, `call doctor`, `Submit report` created; Turns 13-15 timed out/no-op); `O1SetAlarmLiveTest` failed `+-5s` tolerance on >5s HTTP delay (`fire_at = 1796511927856`).
  - `stepfun-ai/step-5-preview` (`-PliveModelProp=model3 -PliveKeyProp=key3`, `125.59s`): `LiveSmoke15Test` PASS (**15/15** turns executed real NIM tool calls, `0` offline parser fallbacks, AM/PM disambiguation proposals `[5:00 AM, 5:00 PM]` / `[6:00 AM, 6:00 PM]`, compound Turn 15 cancelling `Gym session` -> `status="cancelled"`); `O1SetAlarmLiveTest` Case 1 PASS, Case 2 (`Buy milk`) created node & armed `4:37 AM` (`1796512071472`) but tripped the tight `+-5_000L` window (`O1SetAlarmLiveTest.kt:122`) on >5s HTTP round-trip latency.
- Clean Restore (`ZD2229P46Y`): `.\gradlew.bat :app:installDebug --max-workers=1 --console=plain` (`BUILD SUCCESSFUL in 1m 5s`), cleared temporary test alarms with `am force-stop com.anchor.mine`, relaunched cleanly (`LaunchState: COLD`, `TotalTime: 1726ms`, `ACTION_SWEEP` & `ACTION_PREPARE_QUOTE` armed, `0` `AndroidRuntime:E` crashes).
- Prior Unchanged Code Baseline (`cdcc13e`): `:core:test` **849/849**, `:app:testDebugUnitTest` **60/60**, `:app:connectedGateFixtures` **4/4**, `:app:lintDebug` & `:app:lintRelease` `0` errors (`4` pre-existing `MissingPermission` alarm warnings), `:app:minifyReleaseWithR8` green (`2` DEX, `16,131,552 B`), `:app:connectedDebugAndroidTestVerify` **`PASS - 161 test(s), 0 failed, 0 skipped`**.

## Current Failing Tests
- Under `-PliveTests -PliveModelProp=model3` (`stepfun-ai/step-5-preview`): `O1SetAlarmLiveTest.setAlarmForSubjectPhrasings_CreateTheReminder` tripped the tight `sentAt + 180_000L +- 5_000L` latency margin on Case 2 (`Buy milk`, `O1SetAlarmLiveTest.kt:122`) even though the reminder & alarm were created/armed accurately; same timing margin tripped Case 1 under `model2` + `key3`.
- In `scripts/test_live_models.py`: `model4` (`nvidia/nemotron-3.5-lightning-30b-a3b`) failed Scenario 3 with empty response under `max_tokens = 1200`.

## NOT VERIFIED
- Full UI-driven APK self-update download/install (GitHub repository currently publishes `[]` empty releases array) and in-app UI button model-download pass (only server HTTP GET/HEAD reachability and checksummed catalog URLs verified live; on-device `Granite-Small-R2` uses debug `/data/local/tmp/models/` staging).
- Signed release APK build/install (`RELEASE_STORE_FILE` unconfigured) and physical vibration motor (broken on `moto g73 5G`).

## Open Decisions & Exact Next Step
1. Optionally prioritize `"model3"` (`stepfun-ai/step-5-preview`) ahead of `"model2"` in `app/build.gradle.kts` (`line 38`) or measure `O1SetAlarmLiveTest` relative-time tolerance after the HTTP round-trip completes.
2. Complete onboarding or restore personal backup on the debug `app-debug.apk` installed on `ZD2229P46Y`.

## Traps for the Next Run
- Always pass property **key names** (e.g. `-PliveModelProp=model3 -PliveKeyProp=key3`) to Gradle rather than literal model IDs (`app/build.gradle.kts` reads `localProps.getProperty(liveModelOverride)`).
- PowerShell 5.1 mangles `-Pandroid.testInstrumentationRunnerArguments.class=...` unless quoted carefully; prefer `:app:installDebug :app:installDebugAndroidTest -PliveTests` + `adb shell am instrument -w -r -e class ...`.
- Disconnect wireless duplicate ADB (`adb disconnect 10.27.141.15:5555`) before running connected suites so only single USB transport `ZD2229P46Y` is attached.
