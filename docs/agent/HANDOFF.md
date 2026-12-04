# HANDOFF: NVIDIA NIM Live Tests, License/SPDX Completion & 159/159 Moto G73 Device Gate Green
Date: 2026-12-04 16:00 IST
Status: COMPLETE ON MOTO G73 (`ZD2229P46Y`, Android 14 / SDK 34) + LIVE NVIDIA NIM + ALL SUITES

## What Changed (Commits on `main`)
1. `67f85b8` `chore(build): support NVIDIA NIM key/model pool and lock-free sherpa AAR`:
   - `app/build.gradle.kts`: Added `key1..key6` / `model1..model5` resolution (`API_KEY` -> `key1..6`, `Model` -> `model2`/`model3`/`model1`/`model4`/`model5`, plus `-PliveKeyProp`/`-PliveModelProp`) strictly scoped inside `buildTypes.debug`, and stamped `sherpaAar` (`-v1.aar`) without `buildFile.lastModified()` triggers to avoid Windows daemon file locks.
   - `scripts/test_live_models.py`: Added GPL-3.0-or-later SPDX header, `\:`/`\=` unescaping, `<think>` tag stripping, `max_tokens = 1200`, and NIM `key1..key6` + `model1..model5` Mine envelope verification.
2. `c1ee394` `test(device): add hardware CAM++ speaker and MiniLM ONNX Runtime tests`:
   - `SherpaVoiceEngineDeviceTest.kt`: Added idempotent `copyMissingOrChanged` (for `vad`, `stt`, `tts`, `speaker`) and `testNeuralSpeakerCamPlus_ExtractsStableEmbeddingsAndJudgesSpeakers` against real `campplus.onnx`.
   - `EmbedderAndSensingDeviceTest.kt`: Added `testOnnxEmbedder_MiniLmRealOrtInference_AndSwitchableLifecycle` running `OnnxEmbedder` (`all-MiniLM-L6-v2` int8, 384-dim) via `SwitchableEmbedder` + `OrtRuntime`.
3. `fc2b17d` `docs(license): complete THIRD_PARTY_LICENSES and add GPLv3 SPDX headers`:
   - `THIRD_PARTY_LICENSES.md`: Added all missing production/test dependencies (`sherpa-onnx` `2.0.1`, `litertlm-android` `0.16.1`, `phosphor-icon` `1.0.0`, `documentfile` `1.0.1`, `lifecycle-{viewmodel,runtime}-compose` `2.8.6`, `kotlinx-coroutines-test`, Compose UI tooling/manifest), bundled `Novaform`/`Tangeren Bold` font copyright notices, all 16 `ModelCatalog` entries per Blueprint 94 §3.5, and Apache-2.0 / MIT / EPL-1.0 notices.
   - Added 3-line `// SPDX-License-Identifier: GPL-3.0-or-later` headers to all `51` pre-existing `.kt` files missing them (`420/420` verified).

## Verification Evidence (Post-Final-Edit, `exit 0`)
- `.\gradlew.bat :core:check :app:test :app:connectedGateFixtures :app:lintDebug --max-workers=1 --continue --console=plain`: **BUILD SUCCESSFUL (`exit 0`)**
  - `:core:test`: **846/846** (`130` XML suites, `0` failed, `0` skipped)
  - `:app:testDebugUnitTest`: **60/60** (`14` XML suites, `0` failed, `0` skipped)
  - `:app:connectedGateFixtures` & `python gradle\test_connected_results_gate.py`: **4/4 passed** (`py_compile` clean across all `.py` scripts)
  - `:app:lintDebug`: **0 errors** (`4` expected `SCHEDULE_EXACT_ALARM` warnings, `121` info/none)
- `.\gradlew.bat :app:lintRelease --max-workers=1 --console=plain`: **BUILD SUCCESSFUL (`exit 0`, 0 errors**, `4` warnings, `121` info/none)
- `.\gradlew.bat --stop; .\gradlew.bat :app:compileReleaseKotlin :app:minifyReleaseWithR8 --max-workers=1 --console=plain`: **BUILD SUCCESSFUL (`exit 0`)**
  - Emits 2 DEX (`16,122,680` bytes), release `BuildConfig.java` confirmed free of `LIVE_*`, `0` `nvapi-` full-key regex hits in release DEX, `16` `aapt_rules.txt` keepers, `0` whole-class strips of critical engine/receiver classes in `usage.txt`.
- `.\gradlew.bat :app:connectedDebugAndroidTest :app:connectedDebugAndroidTestVerify --continue --console=plain` (`moto g73 5G`, Android 14, USB `ZD2229P46Y`):
  - **CONNECTED GATE: PASS - 159 test(s), 0 failed, 0 skipped** (`exitCodeFile: "0"`, `source: xml`).
- Live `@LiveTest` on Moto G73 (`adb -s ZD2229P46Y shell am instrument -w -e class com.anchor.mine.smoke.O1SetAlarmLiveTest,com.anchor.mine.smoke.LiveSmoke15Test com.anchor.mine.test/androidx.test.runner.AndroidJUnitRunner`):
  - **OK (2 tests)** in `73.096s` against live NVIDIA NIM (`nvidia/nemotron-3.5-super-vl-120b-a12b`).
- `python -u scripts\test_live_models.py`: **exit 0** (`keys=6/6 ok` `HTTP 200` in `0.67s-0.97s`; `models=4/5 passed`: `model1`, `model2`, `model3`, `model5` passed, `model4` exhausted 1200 reasoning tokens on scenario 2 CREATE JSON).
- Live ADB runtime checks (`app-debug.apk`): cold start `2067ms`, `SherpaVoiceEngine` auto-loaded `/data/local/tmp/models/speaker/campplus.onnx` (`num_threads=4`), Doze `force-idle` (`ACTION_AGENT_WAKEUP` & `ACTION_PREPARE_QUOTE` `device_idle=-21ms`) -> `unforce` restored `ACTIVE`, `app-debug.apk` verified cleanly (`8` `.so` libs with aligned `VERS_1.27.0`, `0` weights per D-078, home UI screenshot verified), static checks `420/420` `.kt` SPDX and `0` emojis.

## Current Failing Tests
- None across CI/device/live suites (in `scripts/test_live_models.py` only, `model4: nvidia/nemotron-3.5-lightning-30b-a3b` failed scenario 2 by exhausting 1200 completion tokens inside reasoning).

## NOT VERIFIED
- Signed `:app:assembleRelease` (`RELEASE_STORE_FILE` intentionally unset per P0-2 and explicitly excluded).
- Physical reboot alarm survival and app reset/wipe paths (explicitly excluded by user).
- Physical vibration motor (hardware damaged on Moto G73).
- `LiteRtEmbedder` native `.litertlm` C++ token pooling (`HASH_VERSION = "hash-projection-v1"` uses deterministic `SemanticProjection`).
- Font licensing verification (`Novaform` / `Tangeren Bold` carry proprietary `"All rights reserved"` OpenType notices) prior to any public binary or source release per Blueprint 94 §3.4.

## Open Decisions & Exact Next Step
- Decide prior to public release whether `app/src/main/res/font/{novaform_*,tangeren_bold}.otf` have written redistribution rights compatible with the repo/APK (or add GPL Section 7 exception / swap to OFL typefaces).
- When ready for a signed release build: configure `RELEASE_STORE_FILE` in `local.properties` and run `.\gradlew.bat :app:assembleRelease --max-workers=1 --console=plain`.

## Traps for the Next Run
- Never pass `-Pandroid.testInstrumentationRunnerArguments.class=...` to Gradle (pollutes configuration cache). Use `adb -s <serial> shell am instrument -w -e class ...`.
- When running `adb exec-out screencap -p` from PowerShell 5.1, capture bytes with Python (`subprocess.check_output(...).write_bytes(...)`) rather than `>` redirection.
