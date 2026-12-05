# HANDOFF

## Date
2026-12-06 03:38 IST

## Status
Completed and verified: retired Google `EmbeddingGemma 2` (`LiteRtEmbedder`, `.litertlm` embedder scaffolding, comments, license, Gradle/ProGuard references) and established **IBM Granite Embedding R2** (`ModelCatalog.DEFAULT_EMBEDDER = EMBED_GRANITE_SMALL_R2`, `ModelCatalog.DEFAULT_EMBEDDER_CHAIN = listOf(EMBED_GRANITE_SMALL_R2, EMBED_GRANITE_R2)`) via ONNX Runtime (`OnnxEmbedder` / `OrtRuntime`) with zero-weight `SemanticProjectionEmbedder` (`hash-projection-v1`, `256`-d) offline fallback (`D-078`, `D-229`, `BLUEPRINT_PATCHES.md` Patch 2). Independent `research` code review returned `VERDICT: APPROVE`, and all post-final-edit unit, fixture, lint, release R8 minification, and unfiltered `161/161` Moto G73 connected instrumentation gates passed.

## What Changed
- `docs/agent/work/default-granite-r2-embedder.md` — branching analysis (5 confirmed hypotheses, 9 mandatory angles, 3 pre-mortems).
- Removed (`git rm`): `app/src/main/java/com/anchor/mine/retrieval/LiteRtEmbedder.kt`, `app/src/test/java/com/anchor/mine/retrieval/LiteRtEmbedderTest.kt`.
- Added: `app/src/main/java/com/anchor/mine/retrieval/SemanticProjectionEmbedder.kt` (`HASH_VERSION = "hash-projection-v1"`, `dim = 256`), `app/src/test/java/com/anchor/mine/retrieval/SemanticProjectionEmbedderTest.kt`, `core/src/test/java/com/anchor/core/voice/ModelCatalogDefaultEmbedderTest.kt`.
- Modified core/app:
  - `core/src/main/java/com/anchor/core/retrieval/Embedder.kt` (doc comment example updated).
  - `core/src/main/java/com/anchor/core/voice/ModelCatalog.kt` (`DEFAULT_EMBEDDER`, `DEFAULT_EMBEDDER_CHAIN`, `selectDefaultEmbedder(...)`).
  - `app/src/main/java/com/anchor/mine/models/ModelManager.kt` (`resolveInstalledDir` instance + companion, `hasStagedFiles` `.exists()` fix for dir `requiredFiles`, deferred `STAGED_HIDDEN_MARKER.delete()` after verified `MARKER.writeText(...)`, `lastActiveEmbedder`/`lastActiveTts` tracking).
  - `app/src/main/java/com/anchor/mine/AppGraph.kt` (uses `SemanticProjectionEmbedder()`, extracted `suspend fun syncEmbedderFromStorage()` after `chatController` construction, cleans `ui.models.embedder_error` / `embedder.use(null, null)`).
  - `app/src/main/java/com/anchor/mine/MineApp.kt` (wired `activeEmbedderProvider` into `AndroidExportManager`).
  - `app/src/main/java/com/anchor/mine/export/AndroidExportManager.kt` (post-import Granite R2 rebuild, clears stale imported `KEY_REINDEX_DONE`, safe `finally` cleanup for standalone `OnnxEmbedder` and transient storage helper).
  - `app/src/main/java/com/mine/companion/store/MineStore.kt` (`DeleteModel` active/pref check + sibling Granite fallback + reindex, `onModelInstalled` check, `backupImport` post-reload `graph?.syncEmbedderFromStorage()`).
- Modified build/license/device tests: `THIRD_PARTY_LICENSES.md`, `app/build.gradle.kts`, `app/proguard-rules.pro` (`litertlm-android` kept solely for `AndroidOnDeviceLlmEngine.kt`), `app/src/androidTest/java/com/anchor/mine/retrieval/EmbedderAndSensingDeviceTest.kt`, `app/src/androidTest/java/com/anchor/mine/export/ExportTest.kt`.
- Device staging (`moto g73 5G` `ZD2229P46Y`): staged `onnx-community/granite-embedding-small-english-r2-ONNX` under `/data/local/tmp/models/embed/granite-small-r2/{model.onnx, model_quantized.onnx_data, tokenizer.json}` (`598,902` / `51,885,568` / `2,128,614` B) and deleted `/data/local/tmp/models/embeddinggemma-2-text-270m.litertlm`.
- Docs: `docs/agent/DECISIONS.md` (`D-229`), `docs/agent/BLUEPRINT_PATCHES.md` (Patch 2), `docs/agent/STATE.md`, `docs/agent/TASKS.md`, `docs/agent/LEARNINGS.md`, `docs/agent/HANDOFF.md`.

## Verification Evidence
- `.\gradlew.bat :core:check :app:test :app:connectedGateFixtures :app:lintDebug --max-workers=1 --continue --console=plain`: **exit 0** (`BUILD SUCCESSFUL`). Verified reports: `:core:test` **849/849** (`131` XML files, `0` fail, `0` err, `0` skip, `6.044s`; `ModelCatalogDefaultEmbedderTest` `3/3`, `RebuildManagerTest` `5/5`, `HybridRetrieverTest` `6/6`, `HfTokenizerTest` `5/5`), `:app:testDebugUnitTest` **60/60** (`14` XML files, `0` fail, `0` err, `0` skip, `1.422s`; `SemanticProjectionEmbedderTest` `3/3`, `StoreHelpersTest` `5/5`), `:app:connectedGateFixtures` **4/4**, `lint-results-debug.sarif` `0` errors (`4` pre-existing `MissingPermission` alarm warnings, `125` total findings).
- `.\gradlew.bat :app:lintRelease --max-workers=1 --console=plain`: **exit 0** (`BUILD SUCCESSFUL`); `lint-results-release.sarif` `0` errors (`4` pre-existing `MissingPermission` warnings, `125` total findings).
- `.\gradlew.bat --stop; .\gradlew.bat :app:minifyReleaseWithR8 --max-workers=1 --console=plain`: **exit 0** (`BUILD SUCCESSFUL in 2m 17s`); `2` DEX files (`16,131,552` bytes total), `0` whole critical classes stripped in `usage.txt` (`MineApp`, `AndroidStorage`, `ToolEnvelope`, `OnnxEmbedder`, `OrtRuntime`, `SwitchableEmbedder`, `AndroidOnDeviceLlmEngine`, `BootReceiver`), `16` `-keep` rules in `aapt_rules.txt`, `0` secret `nvapi-` keys in DEX (UI hint `nvapi-...` only).
- `.\gradlew.bat --stop; adb -s ZD2229P46Y logcat -c; .\gradlew.bat :app:connectedDebugAndroidTest :app:connectedDebugAndroidTestVerify --max-workers=1 --continue --console=plain`: **exit 0** (`BUILD SUCCESSFUL in 7m 12s`); **`CONNECTED GATE: PASS - 161 test(s), 0 failed, 0 skipped (source: xml)`** (`app/build/reports/connected-gate/gate.json`, `exitCodeFile: "0"`; `@LiveTest` `LiveSmoke15Test` & `O1SetAlarmLiveTest` excluded via default `notAnnotation`). Real device telemetry: `Granite-Small-R2: elapsed=47ms simRelated=0.7970058 simUnrelated=0.72692335 qHealth=0.8878338 qTax=0.75715023`, `ExportTest.testPostImportEmbeddingRebuild_UsesDefaultGraniteR2WhenInstalled` PASS, `SherpaVoiceEngineDeviceTest` `4/4` PASS, `AndroidStorageTest` `53/53` PASS.
- Static & APK checks: `421/421` `.kt` files carry GPLv3 SPDX header (`missing_spdx=0`), `src_emoji_hits=0`, `0` secret keys in `src/main` (only 2 test fixtures at `KeyPoolTest.kt:85` and `PrivacyAuditE16Test.kt:48`), `app-debug.apk` carries `8` `.so` libs and `0` bundled model weights (only `DebugProbesKt.bin` `1,728 B`, preserving `D-078`).
- Live device reinstall (`ZD2229P46Y`): `adb -s ZD2229P46Y install -r app\build\outputs\apk\debug\app-debug.apk` + clean cold launch: `LaunchState: COLD`, `TotalTime: 3736ms`, `WaitTime: 3806ms`, `TOTAL PSS: 232777 KB`, `ACTION_PREPARE_QUOTE` + `ACTION_SWEEP` armed, `0` `AndroidRuntime:E` crashes; `mine_encrypted.db` opened under UID `11611` (prior instrumentation teardown uninstalled previous debug UID `11608`, leaving fresh install at onboarding until user completes setup/backup import).

## Current Failing Tests
None (`0` failures across `849` `:core:test`, `60` `:app:testDebugUnitTest`, `4` `:app:connectedGateFixtures`, and `161` `:app:connectedDebugAndroidTestVerify`).

## NOT VERIFIED
- Signed release APK build/install (`assembleRelease` / `validateSigningRelease` blocked until `RELEASE_STORE_FILE` is configured in `local.properties`, per `P0-2` / user exclusion).
- `@LiveTest` online tests (`LiveSmoke15Test`, `O1SetAlarmLiveTest`) and physical phone vibration motor (motor hardware broken on `moto g73 5G`).
- `docs/blueprints/21-retrieval-embeddings.md` left unmodified on disk because upstream blueprints are ACL read-only (`docs/agent/BLUEPRINT_PATCHES.md` Patch 2 documents the exact delta).

## Open Decisions & Exact Next Step
1. Complete onboarding or restore backup on the freshly installed `app-debug.apk` on `moto g73 5G` (`ZD2229P46Y`) if restoring personal app data after instrumentation cleanup.
2. When ready to release, configure `RELEASE_STORE_FILE` in `local.properties` (`RELEASE_SIGNING.md`), run `./gradlew :app:assembleRelease`, and confirm proprietary font (`Novaform`, `Tangeren Bold`) redistribution rights before public binary/repo release.

## Traps for the Next Run
- `Granite-Small-R2` ModernBERT CLS embeddings have an anisotropic baseline (`~0.727` unrelated, `~0.797` synonyms, `~0.888` relevant query) — assert rank margin (`related > unrelated`), not zero orthogonal baseline.
- Always inspect `app/build/reports/connected-gate/gate.json` after `:app:connectedDebugAndroidTestVerify` (`D-123`) and reinstall `app-debug.apk` after connected runs (AGP uninstalls test/app APKs on teardown).
- Keep `com.google.ai.edge.litertlm:litertlm-android:0.16.1` in `app/build.gradle.kts` and `app/proguard-rules.pro` — only `EmbeddingGemma 2` was retired; `AndroidOnDeviceLlmEngine.kt` still uses LiteRT-LM.
