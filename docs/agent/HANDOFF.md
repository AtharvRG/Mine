# HANDOFF: Post-Review Fixes Verified Offline; Prior 154/154 Moto G73 Device Gate Recorded
Date: 2026-12-02 19:34 IST
Status: COMPLETE FOR OFFLINE VERIFICATION; DEVICE RE-RUN PENDING RECONNECTION AFTER REVIEW FIXES

## Executive Summary
Resolved all hardware issues discovered on `moto g73 5G` (Android 14 / SDK 34) AND all 5 independent code review findings:
1. **ONNX Runtime + `sherpa-onnx` Shared Library Fix (D-228)**: Aligned `.gnu.version_r` (`VERS_1.28.2` + `elfHash` -> `VERS_1.27.0` + `0x27bff80`) in `app/build.gradle.kts` (`sherpaAar`) using atomic `Files.move(..., StandardCopyOption.REPLACE_EXISTING)` so `sherpa-onnx` (`ORT_API_VERSION = 26`) and `onnxruntime-android:1.27.0` (XNNPACK EP, API `[1, 27]`) share one `libonnxruntime.so`. Replaced silent `catch (_: Throwable)` blocks in `SherpaVoiceEngine.kt` with `Log.e`.
2. **Atomic SQLite Upserts (`AndroidStorage.kt`)**: Eliminated live startup `UNIQUE constraint failed: reliability_state.id (code 1555)` (which flipped Home into `BootRecoveryScreen`) by converting `saveReliabilityState` and `saveSoulFactInternal` to atomic `INSERT ... ON CONFLICT(id) DO UPDATE`, verified with a 24-coroutine concurrent upsert test (`AndroidStorageTest.kt`).
3. **3-Action Notification Limit, Boot Hook & Test Isolation**: Extracted `AlarmReceiver.silenceAction` shared across DirectBoot and fallback, trimmed `AlarmTier.ALARM` to 3 visible actions (`Done`, `Snooze 10m`, `Reply`) so SystemUI never clips `Reply`, added `CaptureNotifications.replyAction` to fallback notifications, added `QuickCaptureDeviceTest` `<= 3` action guard, added `BootReceiver.storageOverrideForTest` with `reliability_state` restoration & null-safe alarm cancel, isolated `ProviderDeepLinkTest` settings/single-intent launch, reset singleton in `SherpaVoiceEngineDeviceTest`, and fixed 8 additional instrumentation suites.

---

## Verification Evidence
### Post-Final-Edit Suite (Ran AFTER all 6 review edits)
- `.\gradlew.bat :core:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:lintDebug :app:connectedGateFixtures :app:assembleDebug :app:compileReleaseKotlin :app:minifyReleaseWithR8 --console=plain`: **BUILD SUCCESSFUL** (`exit code 0`).
  - `:core:test`: **846/846 passed** (130 XML files, `0` failed, `0` errors, `0` skipped).
  - `:app:testDebugUnitTest`: **60/60 passed** (14 XML files, `0` failed, `0` errors, `0` skipped).
  - `:app:compileDebugAndroidTestKotlin`: **PASSED** (all 35 instrumentation test files compile).
  - `:app:lintDebug`: **PASSED** (`0` errors, 124 non-error items in `app/build/reports/lint-results-debug.sarif`).
  - `:app:connectedGateFixtures`: **4/4 passed**.
  - `:app:assembleDebug`, `:app:compileReleaseKotlin`, `:app:minifyReleaseWithR8`: **PASSED**.

### Pre-Review-Edit Hardware Run on `moto g73 5G` (Android 14 / API 34)
*(Ran cleanly before the phone went `offline` prior to the final 6-file review patch)*
- `.\gradlew.bat :app:connectedDebugAndroidTest --console=plain` (unfiltered offline suite excluding `@LiveTest`) + `.\gradlew.bat :app:connectedDebugAndroidTestVerify --console=plain`: **CONNECTED GATE: PASS - 154 test(s), 0 failed, 0 errors, 0 skipped** (`exit code 0`, XML source, D-123) — including `SherpaVoiceEngineDeviceTest` (18.597s real Silero VAD + Zipformer STT + Kokoro synthesis/transcription), `EmbedderAndSensingDeviceTest` (LiteRT + ORT Java), `AndroidStorageTest` (53/53), `ExportTest`, `BootReceiverTest` (3/3), `StatusBarAlarmIconTest`, and Compose UI tests.
- Live `moto g73 5G` checks: `am start -W` cold launch `1762ms`; post-`force-stop` relaunch `1343ms` with `ACTION_PREPARE_QUOTE` + `ACTION_SWEEP` re-armed; steady-state `dumpsys gfxinfo` GPU p50 `2ms` / p99 `3ms`, CPU+UI p50 `10ms`; `mine_reminders_v3` `mVibrationEnabled=true` (`mine_gentle_reminders_v3`/ambient/call channels `false`); zero `logcat --pid` errors.

## NOT VERIFIED
- Hardware re-run of `:app:connectedDebugAndroidTest` / `QuickCaptureDeviceTest` on `moto g73 5G` **after** the 6 post-review edits (device `10.175.0.186:5555` went `offline`).
- `@LiveTest` network tests (`LiveSmoke15Test`, `O1SetAlarmLiveTest`; require `-PliveTests` + credentials).
- On-device CAM++ speaker x-vector enrollment match rate/latency (`/data/local/tmp/models/speaker/` is not staged on the phone).
- Physical vibration motor hardware output (Moto G73 motor broken per `adb-checks`).
- Physical reboot persistence check (`adb-checks` requires explicit user approval) and signed release APK (`RELEASE_STORE_FILE` intentionally unset in local uncommitted `local.properties` per P0-2).

## Current Failing Tests
- None in post-final-edit offline/compile/lint/R8 suites; `0` failures in the prior 154-test Moto G73 run.

## Noticed, Not Changed
- `ReminderActionReceiver.kt:56` reads `app?.sharedStorage?.await()` directly instead of `app?.ensureStorageInitialized()?.await()`; tracked in `TASKS.md`.

## Next Step
When `moto g73 5G` reconnects online: run `.\gradlew.bat :app:connectedDebugAndroidTest :app:connectedDebugAndroidTestVerify --continue --console=plain` to confirm the 6 post-review fixes (`AlarmReceiver` 3-action layout, `BootReceiverTest`/`ProviderDeepLinkTest`/`SherpaVoiceEngineDeviceTest` cleanup guards) on hardware, install `app/build/outputs/apk/debug/app-debug.apk`, optionally stage `campplus.onnx` under `/data/local/tmp/models/speaker/` for real CAM++ benchmarking, and configure `RELEASE_STORE_FILE` in `local.properties` when ready to sign `./gradlew :app:assembleRelease`.
