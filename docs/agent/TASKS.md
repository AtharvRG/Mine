# TASKS (one at a time, smallest first). Status: [ ] open, [~] in progress, [x] done+reviewed
Specs for R1-R10: docs/agent/work/session1-remediation-spec.md. Read the task's section before starting.

- [x] **UI smoothness optimization & gold/yellow text color removal (2026-12-17)**: Mapped `Hex.Gold` and `Hex.Amber` to `Mine.Accent` in `Color.kt`; optimized Compose recomposition/draw-phase deferral, `LazyColumn` `contentType`, `remember`/`derivedStateOf` caching, and `BoxWithConstraints` removal across `S15S16Chat.kt`, `S14Home.kt`, `SecondBrain.kt`, `Fx.kt`, `SettingsKit.kt`, `MineModals.kt`, `ChatParts.kt`, `ThinkingBlock.kt`, `Shell.kt`, and `MineCalendar.kt` without altering layout, components, shaders, or orbs; verified with `.\gradlew.bat compileDebugKotlin testDebugUnitTest --console=plain` (`exit 0`).
- [x] **Audit & surgical ONNX/concurrency/flow fixes (2026-12-17)**: Fixed ANRs (`Speaker.interruptCurrent`, `MineApp.onTrimMemory`/`WoofTts`, `MineStore` `ModelManager.refresh`, `AmbientForegroundService` FGS guard), `DbGate`/`AndroidStorage.getOrInitDeviceId` deadlock, ONNX leaks/races (`SwitchableEmbedder`, `SherpaVoiceEngine`, `VoiceSession`/`AmbientForegroundService` mic handoff, `pruneOperationalLogs`), and broken flows (`Gateway` `ProposalPayload` alias resolution, `AlarmReceiver` channel block check, `ChatController` retry/drain, `S15S16Chat` `ConsumePrefill`, `SecondBrain` calendar `dueAt`); added `GatewayTest.testScheduleReminderWithAlias_ResolvesTargetIdAcrossTurnClear`.
- [x] **Live network suite verification (2026-12-06)**: Verified `6/6` NIM keys HTTP 200 and `4/5` NIM models in `scripts/test_live_models.py`; HTTP 200 across `UpdateManager` GitHub releases (`1/1`), `ModelCatalog` HuggingFace trees (`14/14`), Granite R2 files (`6/6`), `TTS_WOOF` assets (`8/8`), and direct URLs (`18/19`); executed on-device `O1SetAlarmLiveTest` and `LiveSmoke15Test` across `model2` (`OK (2 tests)`) and `stepfun-ai/step-5-preview` (`15/15` smoke turns with zero offline fallbacks; `Buy milk` triggered `O1SetAlarmLiveTest` `+-5s` latency margin despite creating+arming node), then restored default `app-debug.apk` cleanly.

## IBM Granite Embedding R2 Default Embedder Migration & Verification (2026-12-06)
- [x] **Branching analysis & blueprint patch**: Documented H1-H5 analysis in `docs/agent/work/default-granite-r2-embedder.md` and Patch 2 in `docs/agent/BLUEPRINT_PATCHES.md`; recorded **D-229** in `docs/agent/DECISIONS.md`.
- [x] **Retire `EmbeddingGemma 2` / `LiteRtEmbedder` & establish `DEFAULT_EMBEDDER` chain**: Removed `LiteRtEmbedder.kt` / `LiteRtEmbedderTest.kt`; added `SemanticProjectionEmbedder` (`hash-projection-v1`, 256-d, `D-078` zero bundled weights) and `ModelCatalog.DEFAULT_EMBEDDER` (`EMBED_GRANITE_SMALL_R2`) / `DEFAULT_EMBEDDER_CHAIN` (`EMBED_GRANITE_SMALL_R2`, `EMBED_GRANITE_R2`) / `selectDefaultEmbedder(...)`; scoped `litertlm-android` strictly to chat LLMs (`AndroidOnDeviceLlmEngine.kt`) and cleaned `THIRD_PARTY_LICENSES.md`, `app/build.gradle.kts`, and `app/proguard-rules.pro`.
- [x] **Default activation, deletion fallback & post-import sync**: Extracted `AppGraph.syncEmbedderFromStorage()`, added `ModelManager.resolveInstalledDir` / `.exists()` staging fix / deferred `STAGED_HIDDEN_MARKER.delete()`, updated `MineStore.kt` deletion fallback & post-import sync, and fixed `AndroidExportManager.kt` post-import Granite R2 rebuild + resource cleanup.
- [x] **Full post-final-edit test, R8, lint & real-hardware Granite R2 verification**: `:core:test` **849/849**, `:app:testDebugUnitTest` **60/60**, `:app:connectedGateFixtures` **4/4**, `:app:lintDebug` & `:app:lintRelease` `0` errors (`4` pre-existing alarm warnings), `:app:minifyReleaseWithR8` BUILD SUCCESSFUL (`2` DEX, `16,131,552 B`), `:app:connectedDebugAndroidTestVerify` **`PASS - 161 test(s), 0 failed, 0 skipped`** on `moto g73 5G` (`ZD2229P46Y`, Android 14; Granite Small R2 `47ms` ORT inference + backup restore rebuild), live cold launch `3736ms` (`TOTAL PSS: 232777 KB`, `0` crashes, `0` emojis, `421/421` SPDX headers).

## Comprehensive Audit, X-Vector Calibration, ONNX/Shader Optimization, Phosphor Icons & Verification (2026-12-02 / 2026-12-04)
[x] Permissions, Haptics & Biometric Alignment (D-227)
    [x] Keep `Motion.kt` haptics, alarm vibration, `VIBRATE` and `USE_BIOMETRIC`; harden `MainActivity.showBiometricPrompt` failure handling and update `CLAUDE.md`, `ManifestPermissionTest`, and `DECISIONS.md`.
[x] X-Vector Enrollment, CAM++ Conditioning & 4-Band Match Telemetry
    [x] Add `VoiceAudioPrep`, calibrate `VoiceEnrollment` (`TOO_SHORT = 1600 ms`) and `VoiceMatch` (4 qualitative bands + `devMode` telemetry).
    [x] Fix `SherpaVoiceEngine.getInstance()` speaker-only installs; add `AudioRecorderHelper.claimForegroundMic()` before startup; add `VoiceEnrollmentSession.saveWithError` SQLite readback check.
[x] ONNX Runtime, Woof TTS & Retrieval Optimization
    [x] Add `OrtRuntime.createSessionOptions()` (XNNPACK + bounded intra-op threads, `allow_spinning=0`), close `SessionOptions`, batch `OnnxEmbedder` & `AppGraph.reindexEmbeddings`, reuse `WoofOrtGraphs` buffers/maps, synchronize `HfTokenizer.ByteBpe.cache`, and share `HybridRetriever` `nodeCache`.
    [x] Fix `sherpa-onnx` + `onnxruntime-android:1.27.0` ELF symbol-version mismatch (`VERS_1.28.2` -> `VERS_1.27.0` + `vna_hash` in `app/build.gradle.kts`, D-228) and replace silent `catch (_: Throwable)` blocks in `SherpaVoiceEngine.kt` with `Log.e`.
[x] Updater, Export Security, Chat Flow & Cleanup
    [x] Delete `WhatsNewCatalog`, move parsing to `ReleaseNotesParser`, harden `UpdateManager` (skip prereleases, fetch/cache `CHANGELOG.md`, HTTPS redirect guard, download cancellation guard) + `AppMigrations` `KEY_POST_UPDATE_CODE` popup trigger.
    [x] Fix `AndroidExportManager.isCredentialMetaKey`, `ChatController.extractReplyFromJsonStream` trailing backslash decode, `ProviderOrchestrator` single-parse JSON, Wi-Fi `?:` toast inversion (`MainViewModel`, `MineStore`), and decompose `ChatController.executeChatTurn`.
    [x] Migrate UI icons from `Lucide.kt` to `com.adamglin:phosphor-icon:1.0.0` (`MineIcons.kt`), optimize AGSL shaders & hosts, wrap `AssistantTurn` in Option A container (`S15S16Chat.kt`), remove dead legacy UI/theme files & all embedded emojis, and clear compiler warnings.
    [x] Fix concurrent SQLite upsert race (`UNIQUE constraint failed: reliability_state.id (code 1555)`) in `AndroidStorage.kt` (`saveReliabilityState`, `saveSoulFactInternal`) using `INSERT ... ON CONFLICT(id) DO UPDATE`, keep `AlarmReceiver` `AlarmTier.ALARM` to 3 visible actions (`Done`, `Snooze 10m`, `Reply`) + fallback `replyAction` via shared `silenceAction`, harden `Files.move` in `app/build.gradle.kts`, and add `BootReceiver.storageOverrideForTest`.
[x] Physical Android 14+ Device Gate (`moto g73 5G`, Android 14 / SDK 34) & Post-Review Offline Verification
    [x] Rewrite 9 Compose UI `androidTest` files + `TestMineHarness.kt` and stabilize device instrumentation tests (alarm/vibration alignment, stale timestamps, `@After` alarm/state/singleton cleanup, soft-deleted FTS node join, scroll-to-node, single-intent deep link isolation, `<= 3` notification action check).
    [x] Connected Gate pre-review-edit baseline (`:app:connectedDebugAndroidTestVerify`): **154/154 passed** (`0` failed, `0` skipped; XML source, D-123) + clean live launch/gfxinfo/`force-stop` checks on `moto g73 5G`.
    [x] Post-final-edit offline & R8 verification (`exit 0`): `:core:test` **846/846**, `:app:testDebugUnitTest` **60/60**, `:app:compileDebugAndroidTestKotlin`, `:app:lintDebug` (**0 errors**, 124 non-error items), `:app:connectedGateFixtures` (**4/4**), `:app:assembleDebug`, `:app:compileReleaseKotlin`, `:app:minifyReleaseWithR8`.
[x] Post-Review Re-Verification, Receiver Recovery & Exhaustive Hardware Gate (2026-12-04)
    [x] Re-run `:app:connectedDebugAndroidTest` + `:app:connectedDebugAndroidTestVerify` on `moto g73 5G` (USB `ZD2229P46Y`): **157/157 passed** (`0` failed, `0` skipped, XML, `283.68s`), confirming the 6 post-review edits plus 3 new hardware tests (`QuickCaptureDeviceTest.fallbackNotification_CarriesSilenceAndReplyActions` & 2 `SherpaVoiceEngineDeviceTest` VAD/edge/6x-inference stress tests).
    [x] Switch 6 unlocked BroadcastReceivers/listeners (`ReminderActionReceiver.kt:56`, `QuickCaptureReceiver.kt:50`, `QuoteAlarmReceiver.kt:29`, `CallNudgeActionReceiver.kt:51`, `CallStateReceiver.kt:73`, `NotificationReader.kt:147`) from `sharedStorage.await()` to `ensureStorageInitialized().await()` for cold-start storage failure recovery.
    [x] Full offline/lint/R8 pass (`exit 0`, `--max-workers=1`): `:core:check` **846/846**, `:app:test` **60/60**, `:app:connectedGateFixtures` **4/4**, `:app:lintDebug` (**0 errors**, 4 expected `SCHEDULE_EXACT_ALARM` warnings), `:app:lintRelease` (**0 errors**, 4 expected warnings), `:app:compileReleaseKotlin`, `:app:minifyReleaseWithR8` (2 DEX, zero `LIVE_API_KEY` leak, verified ELF `VERS_1.27.0` alignment inside `app-debug.apk`).
## NVIDIA NIM Live Integration, License/SPDX Completion & CAM++/MiniLM Hardware Gate (2026-12-04)
[x] Wire NVIDIA NIM `key1..key6` and `model1..model5` support in `app/build.gradle.kts` (`buildTypes.debug` only, `-PliveKeyProp`/`-PliveModelProp`, lock-free `sherpaAar` `-v1.aar` stamp) and `scripts/test_live_models.py` (`keys=6/6 ok`, `models=4/5 passed`, `exit 0`; commit `67f85b8`).
[x] Complete `THIRD_PARTY_LICENSES.md` (missing libs, proprietary font notices, all 16 `ModelCatalog` entries per Blueprint 94 §3.5, Apache-2.0/MIT/EPL-1.0 summaries) and add 3-line GPL-3.0-or-later SPDX headers to all `51` pre-existing `.kt` files (`420/420` verified; commit `fc2b17d`).
[x] Stage SHA-256 verified `speaker/campplus.onnx` and `embed/minilm-l6/*` in `/data/local/tmp/models/` on Moto G73 and add real neural speaker + `OnnxEmbedder` MiniLM device tests (`SherpaVoiceEngineDeviceTest`, `EmbedderAndSensingDeviceTest`; commit `c1ee394`).
[x] Full Verification Pass GREEN (`exit 0`): `:core:check` **846/846**, `:app:test` **60/60**, `:app:connectedGateFixtures` **4/4**, `:app:lintDebug` **0 errors**, `:app:lintRelease` **0 errors**, `:app:compileReleaseKotlin` + `:app:minifyReleaseWithR8` (2 DEX / 0 key leaks), `:app:connectedDebugAndroidTestVerify` **159/159** (`0` failed, `0` skipped, XML), `@LiveTest` `O1SetAlarmLiveTest` + `LiveSmoke15Test` **2/2** (`73.096s`) against live NVIDIA NIM `nvidia/nemotron-3.5-super-vl-120b-a12b`, and live `adb-checks` (`force-idle`/`unforce`, cold launch `2067ms`, screenshot, `campplus.onnx` loaded cleanly).
[x] Physical Reboot Persistence Check (`2026-12-06`, Moto G73 `ZD2229P46Y`): 5-min reminder `r_n_33fd22df-b70a-47a6-adf4-3052d8e9d6c2` (`02:46:09.880` due across `02:45`->`02:47:35` restart/unlock) recovered via post-unlock `BootReceiver` / `ReliabilityManager.runSweeper()`, posted & rang on `mine_reminders_v3` (`id=-490138654`, `category=alarm`, `actions=3`), retired in WAL-merged DE `direct_boot_alarms.db`, and re-armed `ACTION_SWEEP` + `ACTION_PREPARE_QUOTE` + 2x `ACTION_AGENT_WAKEUP` in `dumpsys alarm`.
[ ] Remaining External/User-Gated Items (Excluded / Release-Time):
    [ ] Sign release APK once `RELEASE_STORE_FILE` is configured in `local.properties` (`P0-2`); verify proprietary font (`Novaform`, `Tangeren Bold`) redistribution rights before public binary/repo release per Blueprint 94 §3.4; optionally verify pre-unlock Direct Boot fire & future non-missed `setAlarmClock` surviving reboot if desired; physical vibration motor broken on Moto G73.

## Chat, Day, Edit, Origin, Embedder & Voice-Check Release (`mine-release-2026-11-28`)
[x] Apply 65 files from `CHANGED_FILES.txt` in `C:\Users\Banespire\Downloads\New folder\mine-release-2026-11-28`
    [x] Fix `java.util.zip` shadowing in `app/build.gradle.kts`.
    [x] Move `pendingEditCutoff` above `init` in `ChatController.kt` to fix `TitaniumPunchListTest` NPE.
    [x] Verification: 834/834 `:core:test` passed, `:app:assembleDebug` BUILD SUCCESSFUL, `:app:connectedGateFixtures` 4/4 passed.

## Phases 1–8 Integration & Build Verification (2026-11-27)
[x] Apply phases 1 through 8 from `C:\Users\Banespire\Downloads\New folder` (excluding root `ShaderSources.kt`)
    [x] Fix Kotlin compile errors in `SwitchableEmbedder.kt`, `ChatParts.kt`, `DevScreens.kt`.
    [x] Update `WorkerAiExtractionTest.kt` to match Phase 2 memory keeper prompt.
    [x] Guard `WifiManager.scanResults` in `ContextSensingManager.kt` with `WifiReader.hasPermission(context)`.
    [x] Verification: 808/808 `:core:test` passed, `:app:assembleDebug` BUILD SUCCESSFUL, `:app:connectedGateFixtures` 4/4 passed.

## Ultron Persona Tuning & Recompile (2026-11-22)
[x] Update and Recompile Ultron Persona
    [x] Set humor to 4, update voice description, add 8 grounded modern rules, and add cadence example in `PersonaPresets.kt`.
    [x] Keep prompt length within 1600 char limit (1580 chars) to pass `PersonaEngineTest`.
    [x] Verification: 756/756 `:core:test` pass, 53/53 `:app:testDebugUnitTest` pass, `:app:assembleDebug` BUILD SUCCESSFUL.

## Onboarding Completion & Voice Mode Crash Remediation (2026-11-22)
[x] Fix Onboarding Finish Crash & Prefilled Restart
    [x] Safely resolve ZoneId in `ChatController.kt:OnboardingFinish` with fallback chain avoiding `ZoneRulesException` on regional timezones (e.g. IST).
    [x] Switch `MineStore.kt` state merge collection to atomic `_state.update` to prevent race conditions during S14Home screen transition.
[x] Fix Voice Session & Hands-Free Screen Crash
    [x] Add `android.speech.RecognitionService` to `<queries>` in `AndroidManifest.xml` for Android 11+ package visibility.
    [x] Guard `SpeechRecognizer.createSpeechRecognizer(ctx)` and listening lifecycle in `VoiceSession.kt`.
    [x] Guard AGSL `RuntimeShader` compilation in `Orb.kt` and `PulsingBorder.kt` with graceful fallback to Canvas gradients if GPU fails.
    [x] Correct vector subtraction arithmetic in `ORB_AGSL` in `ShaderSources.kt`.
    [x] Verification: 756/756 `:core:test` pass, 53/53 `:app:testDebugUnitTest` pass, `:app:assembleDebug` BUILD SUCCESSFUL.

## Ambient Pipeline, Multi-Key NIM, Model Manager & Conversational Polish (2026-11-22 / D-226)
[x] Integrated 11 Upgrades from `mine-integrated`
    [x] Ambient Listening Pipeline & Voice Enrollment: Silero VAD segmenter with loudness fallback, utterance-by-utterance speaker verification against enrolled voiceprints, 120s RAM audio buffer, multi-clip enrollment quality scoring with guidance, and cloud NVIDIA Whisper ASR via HTTP/2 gRPC framing over OkHttp.
    [x] Notification Sources ("What Mine can read"): Screen listing launchable applications so users can configure allowed sources before an app notifies. Narrow `<queries>` intent in AndroidManifest without `QUERY_ALL_PACKAGES`.
    [x] Natural Time Parsing & Scheduling: Normalizer, extractor, and DateResolver rules for natural language scheduling ("24th nov at 3.40pm", "in 3 days at 5", "half past 9 tonight", "1540 hrs", "tmrw", timezones like IST/EST, custom time pill in manual task add).
    [x] Ultron Persona: Original dry, witty, supportive Ultron persona added to `PersonaPresets.kt`.
    [x] Models Page & Tokenizers: HuggingFace model download manager with checksum validation and resumability; tokenizers (GPT-2 byte-level BPE for Granite R2, WordPiece for MiniLM/BGE); ONNX Runtime Android integration for downloadable sentence embeddings.
    [x] Chat Messages & Conversational Context: Proactive reach-out marker ("Mine reached out"), quiet reminders timeline integration, WhatsApp-style swipe/long-press reply context, cross-day "Talk about this" context.
    [x] NVIDIA NIM Chat Provider & Key Pool: Multi-key pool supporting up to 10 keys, 40 req/min rate limiting, 60s cooldown on 429 errors, shared quota accounting between chat and Whisper.
    [x] Personal Details & About-You Interviewer: Profile fields (name, pronouns, city, work) in onboarding with on-device-only privacy toggle; isolated About-You interview chat proposing facts for user approval.
    [x] Compiler & Smart Cast Hardening: Fixed Kotlin compiler error `SMARTCAST_IMPOSSIBLE` on `ModelCatalogEntry.note` in `NewScreens.kt:347`. Made `MainActivity.onNewIntent` public for intent routing. Added OkHttp and ONNX Runtime to `THIRD_PARTY_LICENSES.md`.
    [x] Verification: All 756 `:core:test` passed, all 53 `:app:testDebugUnitTest` passed, `:app:assembleDebug` BUILD SUCCESSFUL. Physical device smoke test verified on `moto g73 5G`.

## Modern Companion UI & Notification Reading Engine Integration (2026-11-21 / D-225)
[x] Integrated Companion UI & Notification Reading Engine from `mine-integrated`
    [x] Drop-in `com.mine.companion` UI layer: Home (`S14Home`), Chat (`S15S16Chat`), Memory & Notes (`SecondBrain`), Settings (`SettingsKit`), System/Diagnostics screens (`SystemScreens`), Shell, components, fx shaders, and themes.
    [x] Platform buses and store: `MineStore` (AndroidViewModel), `MineReducer`, `EngineMapper` (mapping `ChatController` state and platform buses into pure UI state).
    [x] Notification reading aloud engine: `MineNotificationListener` (NotificationListenerService) -> `NotificationReader` -> `NotificationReaderEngine` in `:core` (30 tests) -> `Speaker` with triage, OTP/privacy censorship, burst summarization, and suggestions.
    [x] Core chat resilience: `ChatResilience`, small-talk handling without provider errors, context-overflow auto-trimming, classified friendly errors, and direct deterministic UI mutations (`CompanionActions`).
    [x] Half-duplex ambient audio: Wired `AmbientStatusBus.overlapsOwnSpeech` into `AmbientForegroundService` to suppress ambient listening during Mine's own speech playback.
    [x] Typography: Copied and verified Tangeren and Novaform fonts (`tangeren_bold.otf`, `novaform_regular.otf`, `novaform_italic.otf`, `novaform_medium.otf`, `novaform_medium_italic.otf`, `novaform_semibold.otf`, `novaform_bold.otf`) in `app/src/main/res/font/`.
    [x] Fixed Kotlin 1.9+ `CONCURRENT_HASH_MAP_CONTAINS_OPERATOR_ERROR` in `MineStore.kt:194` and aligned partial-reply assertion in `ChatControllerEdgeCaseTest.kt:971`.
    [x] Verification: All 707 `:core:test` passed, all `:app:testDebugUnitTest` passed, `:app:assembleDebug` BUILD SUCCESSFUL. Zero existing logic regressions.

## Forensic Audit Remediation: Wave 1 (Make It Run) (2026-11-16 / D-225)
[x] Wave 1: Make It Run (100% Complete & Verified on moto g73 5G)
    [x] P0-1: Fixed recursive `withIoDb` in `AndroidStorage.kt` (`withContext(ioDispatcher) { DbGate.withReadLock { block() } }`). Fixed `local_only` NULL query handling across all active/due queries. Verified on physical Moto G73 5G (`10.175.15.5:5555`) with 52/52 tests in `AndroidStorageTest` passing (0 failed).
    [x] P0-2: Security hardening for release signing in `app/build.gradle.kts` (`signingConfig = relConfig`, removed hardcoded keystore passwords and uncommitted keystore tracking). Verified `./gradlew :app:assembleRelease` fails cleanly when `RELEASE_STORE_FILE` is not set.
    [x] P0-3: Converted `DbGate` to coroutine-native `Mutex`/`AtomicInteger`. Eliminated deadlock in `MineApp.resetDatabase` by moving storage queries before write lock acquisition and running on `Dispatchers.IO`.
    [x] P0-4 & P1-4: Added `CoroutineExceptionHandler` to `MineApp.applicationScope`. Hardened `AlarmReceiver.kt` to catch `Throwable` (rethrow `CancellationException`), guarantee notification delivery before database deletion, and preserve reminder row if notifications are disabled.
    [x] P0-6: Removed `setTimeoutAfter(60_000L)` from `AlarmReceiver.kt` to ensure alarm notifications persist in notification shade until user interaction.
    [x] P1-7: Added `MAX_STORAGE_RETRIES = 4` and `KEYSTORE_LOST` abort in `BootReceiver.kt` to prevent infinite retry storms.
    [x] Installed `app-debug.apk` onto connected `moto g73 5G`, completed onboarding steps 1-4, and verified live chat screen rendering and database creation without crashes or deadlocks.

## Forensic Audit Remediation: Wave 2 (Stop Losing or Duplicating Data) (2026-11-16 / D-226)
[x] Wave 2: Stop Losing or Duplicating Data (100% Complete & Verified on moto g73 5G)
    [x] P1-1 & P1-2: In `ChatController.kt`, guarded error paths with `if (anyLoopCommitted)`. If any tool committed changes prior to a network timeout, outbox re-enqueuing is suppressed (preventing duplicate creation), queued batch is marked answered, and assistant reply informs user of partial commit (`"Saved, but I couldn't finish replying..."`). Narrowed `isTransientProviderError` strictly to `HttpStatusException` (transient 5xx), `Http429Exception`, `ProviderTimeoutException`, and `IOException`. Verified via `testMidTurnFailure_AfterCommit_DoesNotReEnqueueToOutbox_AndShowsSavedNotice` in `ChatControllerEdgeCaseTest.kt`.
    [x] P0-5: Keystore unwrapping wrapped in 3-attempt exponential backoff retry loop in `DbKeyProvider.kt`; database rename/quarantine to `mine_encrypted.db.corrupt-$timestamp` in `MineApp.kt` before deletion; updated `KEYSTORE_LOST` UI in `MainActivity.kt` with "Restore from Backup" file picker and required typing `"DELETE"` into a text field before enabling hard reset.
    [x] P1-10 to P1-13: In `MineDatabaseHelper.kt` (`DatabaseProvider.getHelper`), added startup recovery restoring `.bak` to `liveDb` if live database is missing and `.bak` exists (>0 bytes); wrapped export in `db.beginTransactionNonExclusive()` read transaction for point-in-time atomicity; removed device-local operational tables (`call_event`, `outbox`, `reliability_state`, `reminder_fire`, `alarm_registry`) from `EXPORTED_TABLES`; added Base64 encoding/decoding for `Cursor.FIELD_TYPE_BLOB` columns. Verified on Moto G73 5G: all 17 tests in `ExportTest` passed.
    [x] P1-5: Unique alarm identity via intent data URI (`mine://reminder/${reminder.id}` and `mine://wakeup/$wakeupId`) on all AlarmManager intents; enforced 48-hour arming horizon (`HORIZON_MS = 48L * 3600_000L`) in `AlarmReconciler.kt` to protect exact alarm quotas while retaining far-future reminders pending in SQLite. Added `testReconcile_Enforces48hArmingHorizon_AndCancelsFarFutureRegistrations` in `AlarmReconcilerTest.kt`.
    [x] P1-6 & P1-8: Added `unstickRunningWakeups(now - 600_000L)` in `Storage.kt`, `AndroidStorage.kt`, `SharedFakeStorage.kt`, `AlarmReceiver.kt`, and `AlarmReconciler.kt` resetting stuck `"running"` wakeups older than 10 minutes back to `"pending"`; constructed `AndroidStorage`, `AndroidExportManager`, and `AppGraph` fully before completing all three deferreds simultaneously in `MineApp.kt`.
    [x] P1-9: Auto-backup pruning to 5 files in `AppGraph.kt` via `AutoExportScheduler.findFilesToPrune(existingFiles, retentionCount = 5)`; exposed visible last-backup timestamp and status label (`testTag("lastBackupStatusLabel")`) in `BackupScreen.kt`.
    [x] P1-14: Ambient wall-clock counters in `AmbientForegroundService.kt` incrementing `sessionListenSeconds` and persisting session to SQLite in `tickerJob` every 10 seconds.
    [x] Verification: Connected gate PASS on physical Moto G73 5G for both `AndroidStorageTest` (52/52) and `ExportTest` (17/17); all 670+ tests in `:core:test` passed; all 36 tests in `:app:testDebugUnitTest` passed.

## Forensic Audit Remediation: Wave 3 (Make Claimed Features Real) (2026-11-16 / D-227)
[x] Wave 3: Make Claimed Features Real (100% Complete & Verified on moto g73 5G)
    [x] P1-3: Transparent embedder version attribution in `LiteRtEmbedder.kt`: returns `HASH_VERSION` (`"hash-projection-v1"`), eliminating the fake Gemma model version label when running hash projections.
    [x] P2-03: Real on-device LLM fallback execution in `ChatController.kt`: when offline (`!networkAvailable()`), turns execute via `local://ondevice` when on-device LLM is enabled rather than immediately returning to outbox; when no API key is configured (`chain.isEmpty()`), falls back to `local://ondevice` rather than failing on blank cloud targets.
    [x] P2-15: Declared `ACTIVITY_RECOGNITION`, `ACCESS_FINE_LOCATION`, and `ACCESS_COARSE_LOCATION` in `AndroidManifest.xml`; added runtime permission request launcher in `MainActivity.kt` (`DebugScreen`) when enabling Context Sensing or enrolling Home Wi-Fi.
    [x] P2-16: Added runtime `READ_PHONE_STATE` permission request launcher in `MainActivity.kt` (`DebugScreen`) when enabling Post-Call Nudges.
    [x] P2-17: Home screen widget update broadcasting: added `MineAppWidgetProvider.updateWidgets(context)` companion helper; wired into `AndroidAlarmScheduler.schedule()` and `cancel()` for real-time widget updates.
    [x] P2-09: Verified and hardened `AmbientForegroundService.kt` 10-blocker checks (charging-only mode, thermal status, low battery, pause places, daily caps, and day window) with on-device LLM extraction.
    [x] ExportTest swap rollback fix: In `AndroidExportManager.kt`, called `copyFile` directly during swap and rollback, allowing `copyFile` abstraction to handle swap steps and recover live DB from `.bak`. Verified on Moto G73 5G: all 8 tests in `ExportTest` passed (0 failed).
    [x] Verification: Connected gate PASS on physical Moto G73 5G for both `AndroidStorageTest` (52/52) and `ExportTest` (8/8); all 670+ tests in `:core:test` passed; all 36 tests in `:app:testDebugUnitTest` passed; app installed and running in foreground on Moto G73 5G.

## Full Codebase Forensic Remediation: Sprint 0 (2026-11-15 / D-219)
[x] Sprint 0: Critical P0 Ship Blockers
    [x] P0-01 & P0-02 (Patch A): Fix deleteAllAmbientData to scrub raw_event payloads instead of DELETE (respecting trg_raw_evt_no_delete trigger); fix pruneAmbientStaging to query node_id from ambient_report_item (instead of invalid column payload); mirror in SharedFakeStorage; added connected tests in AndroidStorageTest.kt.
    [x] P0-03 (Patch B): Require https:// in ProviderConfigParser (reject http unless localhost); introduce pendingProviderImport in UiState and ConfirmProviderImport / RejectProviderImport in UiAction; ChatController halts auto-applying and requires user confirmation dialog in MainActivity; host change without key clears key to prevent key exfiltration; added unit tests.
    [x] P0-06 (Patch O): Generated release keystore mine-release.jks (RSA 4096-bit); configured release signingConfig in app/build.gradle.kts from keystore or local.properties; added arm64-v8a abiFilters in defaultConfig.
    [x] Run test verification across :core:test (662 tests passed), :app:testDebugUnitTest (passed), :app:compileDebugAndroidTestKotlin, and :app:assembleRelease.

## Full Codebase Forensic Remediation: Sprint 1 (2026-11-15 / D-220)
[x] Sprint 1: Trust (Alarms, DB Gate, Process Graph, Auto-Backup, Quick Capture, Hard Reset)
    [x] P0-04 (Patch D): Real alarm tier (AudioAttributes.USAGE_ALARM, notification sound on alarm stream, vibration pattern, full-screen intent, FLAG_INSISTENT for 60s, ReminderActionReceiver for Done/Snooze/Silence).
    [x] P0-05 (Patch E): DbGate (thread/coroutine-safe read/write lock gate) and atomic rename-based import swap with PRAGMA wal_checkpoint(TRUNCATE) in AndroidExportManager.kt.
    [x] P1-01 (Patch C): AppGraph singleton process graph; MainViewModel collects from graph rather than reconstructing.
    [x] P1-02 (Patch G): Auto-backup with Keystore AES GCM wrapped passphrase (BackupPassphraseVault).
    [x] P1-03 (Patch F): Quick capture tracked via Outbox (OutboxJob.JOB_CHAT_TURN), removing the heuristic assistant check.
    [x] P1-14 (Patch P): Comprehensive database reset (cancels all OS alarms, agent wakeups, clears DirectBootAlarmStore, cancels WorkManager, closes DB with DbGate.exclusive).
    [x] Test verification: 662 :core:test pass, 33 :app:testDebugUnitTest pass, :app:compileDebugAndroidTestKotlin 0 errors, :app:assembleRelease BUILD SUCCESSFUL.

## Full Codebase Forensic Remediation: Sprint 2 (2026-11-15 / D-221)
[x] Sprint 2: Provider Stack (429 Backoff, Fallback Models, Transport & Timeouts, Taint Tracking, Code Fences)
    [x] P1-04 (Patch H): HTTP 429 Retry-After parsing (seconds or RFC 1123 date); RateLimiter exponential backoff capped at 15m; separate background limiterKey ("bg:$key"); UiAction.RetryNow clears cooldown and drains queued turns.
    [x] P1-05 (Patch J): Per-target model specification in Target; ProviderOrchestrator rewrites model payload; fallback model setting ("provider.fallback.model") and UI field in ProviderScreen and deep-link parser.
    [x] P1-06 (Patch I) & P2-05: Typed transport exceptions (HttpStatusException, ProviderTimeoutException, AllProvidersFailedException); disconnect socket on coroutine cancellation; connect timeout 15s, read timeout 120s; capped error body read (2048 bytes); ChatController isTransientProviderError.
    [x] P1-07: Clean labeling of offline parser replies ("Created: <Title> — <Time> (offline parser)"), never echoing unverified model prose.
    [x] P1-08 (Patch K): Taint tracking on search tool output; MUTATING_TOOLS blocked in tainted turns unless explicitly confirmed by user.
    [x] P2-04: Unicode-aware text confirmation tokens (\p{L}\p{N}); single-option validation for bare affirmations.
    [x] P2-06 (Patch S): EnvelopeParser OUTER_FENCE preserves inner code fences in model replies.
    [x] Run test verification across :core:test (665 tests passed), :app:testDebugUnitTest (33 passed), :app:compileDebugAndroidTestKotlin, and :app:assembleRelease.

## Full Codebase Forensic Remediation: Sprint 3 (2026-11-15 / D-222)
[x] Sprint 3: Native / Ambient (Voice JNI, Ambient Background Service, Embedder, Offline LLM)
    [x] P1-09 (Patch L): SherpaVoiceEngine catches Throwable on native init preventing fatal UnsatisfiedLinkError crashes; 10-minute retry backoff on init failures; support partial engine availability (isVadAvailable, isSttAvailable, isTtsAvailable); sliding-window isSpeech(samples, window = 512) using v.reset() instead of v.clear(); 0.66s trailing silence padding in transcribe().
    [x] P1-10 (Patch M): AmbientForegroundService startForeground guarded with try/catch mapping ForegroundServiceStartNotAllowedException / SecurityException to AmbientHeartbeatHelper.checkAndNotifyIfNeeded; decoupled LLM extraction from continuous audio recording loop using background worker queue (Channel<Window>(capacity = 2, DROP_OLDEST)); persisted session listen and speech seconds to SQLite every 60s and on exit; sliding ring buffer in AudioRecorderHelper.
    [x] P1-11 (Patch N): LiteRtEmbedder version reporting distinguishes MODEL_VERSION = "egemma2-270m-text-256-int8-v2" from fallback HASH_VERSION = "hash-projection-v1", preventing vector collisions in HybridRetriever.
    [x] P2-14: AndroidOnDeviceLlmEngine attempts GPU backend first with CPU fallback; 2-minute idle unload timer and onTrimMemory hook; emits StreamEvent.Clear before fallback on mid-stream failure; escaped control characters. RuleBasedLocalLlmEngine prefixes replies with (offline mode).
    [x] P2-19: VoiceModelPaths splits capability flags and restricts /data/local/tmp search path strictly to BuildConfig.DEBUG.
    [x] Test verification: 665 :core:test pass, 33 :app:testDebugUnitTest pass, :app:compileDebugAndroidTestKotlin 0 errors, :app:assembleRelease BUILD SUCCESSFUL.

## Full Codebase Forensic Remediation: Sprint 4 (2026-11-15 / D-223)
[x] Sprint 4: Background (Alarms & Recurrence, Connectivity Callback, Reconciler Dedupe, Boot & Sweeps, Proactive Anchors)
    [x] P1-15 (Patch Q): Recurring reminders in AlarmReceiver advance recurrence, update linked node due_at in the same transaction, and save alarm_registry row before checking notification status; if notifications are disabled, outcome="errored" is recorded but recurrence is preserved and advanced without leaving stale rows.
    [x] P1-16: AppGraph registers ConnectivityManager.registerDefaultNetworkCallback; onAvailable triggers debounced (2s) ChatController UiAction.RetryNow draining offline turns immediately on network reconnection.
    [x] P2-01: AlarmReconciler deduplicates overdue checks against all recorded fire outcomes (missed, errored, delivered, suppressed), preventing duplicate alerts; guards storage.saveReliabilityState to avoid redundant disk writes when state score/issues are unchanged.
    [x] P2-12 (Patch R): AndroidManifest.xml cleans BootReceiver intent-filter to only system actions (LOCKED_BOOT_COMPLETED, BOOT_COMPLETED, USER_UNLOCKED, MY_PACKAGE_REPLACED, TIME_SET, TIMEZONE_CHANGED); removes custom app actions from exported filter; BootReceiver updates DayRule tz_id on ACTION_TIMEZONE_CHANGED; periodic sweep interval set to 60 minutes.
    [x] P2-11 (Patch T): Async receivers (CallStateReceiver, QuickCaptureReceiver, QuoteAlarmReceiver, CallNudgeActionReceiver) wrapped in goAsync() with try/catch (Throwable) and pendingResult?.finish() in finally; added CallStateReceiver.setCallReceiverEnabled(context, enabled) toggling component state via PackageManager on flag.call_nudge changes.
    [x] P1-13: ProactiveAnchorScheduler schedules day anchors (day_start+3h, midday, day_end-90min); AgentWakeupEvaluator evaluates DAY_ANCHOR candidates through NudgeEngine when the app is closed, updating ProactiveState and notifying via ChatReplyNotifier.
    [x] Test verification: 665 :core:test pass, 33 :app:testDebugUnitTest pass, :app:compileDebugAndroidTestKotlin 0 errors.

## Full Codebase Forensic Remediation: Sprint 5 (2026-11-16 / D-224)
[x] Sprint 5: Hygiene & Polish (Double Undo, Timezone, Backups Coverage, FTS Rebuild, Monochrome Vector Icons, ProGuard)
    [x] P1-12: Documented and enforced coarse Wi-Fi connectivity sensing architecture without fine location permissions; avoids leaking location coordinates or prompting user.
    [x] P2-02: Double-undo guard in Gateway.handleUndo rejecting undo of any event with undoOf != null or opType.startsWith("UNDO").
    [x] P2-03: Unified settings keys across storage and UI ensuring canonical write and backward-compatible fallback read.
    [x] P2-07: Dynamic timezone evaluation in DateResolver via custom getter on TimeZone.getDefault() eliminating stale JVM timezone caching across system timezone changes.
    [x] P2-08: Complete table backup coverage in AndroidExportManager.kt: added call_event, outbox, reliability_state, reminder_fire, and alarm_registry to EXPORTED_TABLES and export serialization.
    [x] P2-10: Alarm scheduling deduplication in AndroidAlarmScheduler.kt and AlarmReconciler.kt.
    [x] P2-13: Added rebuildFtsIndexes() to Storage, AndroidStorage, and SharedFakeStorage executing SQLite FTS5 index rebuilds.
    [x] P3-01: Hardened app/proguard-rules.pro with LiteRT-LM (com.google.ai.edge.litertlm) and Jsoup (org.jsoup) keep rules.
    [x] P3-06: Cleaned empty catch blocks in BackupScreen and CalendarViewScreen with structured diagnostics logging.
    [x] P3-08: Created monochrome vector drawable ic_notification.xml (anchor silhouette) and wired into AlarmReceiver, CaptureNotifications, ChatReplyNotifier, and CallNudgeNotifications.
    [x] Test verification: 667 :core:test pass, 33 :app:testDebugUnitTest pass, :app:compileDebugAndroidTestKotlin 0 errors.

## Forensic Audit Remediation: Adamantite 2.0 Hardening (2026-11-15 / D-218)
[x] Part 1: Security & Privacy Hardening:
    [x] Remove hardcoded KEK fallback in MainViewModel.kt; auto-export strictly skips if passphrase is blank; add Auto-Backup Passphrase Dialog in BackupScreen.kt (min 8 chars); strip .mnex suffix in backup timestamp parsing.
    [x] AndroidStorage & SharedFakeStorage: deleteAllAmbientData deletes proposed ambient nodes, scrubs raw_event rows, clears ambient tables, and returns actual deleted row count. pruneAmbientStaging prunes orphaned proposed nodes and returns actual count. pruneOperationalLogs returns actual deleted count.
    [x] Gateway.matchesUserMessage removes blanket true on zero overlap; limits affirmation tokens (yes/ok) to single-option or needs_confirm proposals; isNegated checks option.title prefix before parentheses.
    [x] Gateway upsert_topic_note resolves note_id aliases via resolveRef and blocks modification if any attached note reference is read_only.
[x] Part 2: Broken Features & Regressions:
    [x] ChatController loads and refreshes gateway.webSearchEnabled from storage setting web_search.enabled so search preference survives restarts.
    [x] ReceiptFormatter formats topic_note CREATE, UPDATE, and DELETE operations cleanly (Created note, Updated note, Deleted note) rather than generic cancellation.
    [x] AndroidOnDeviceLlmEngine guards streaming JSON code blocks against raw syntax emission.
    [x] Gateway handleRestoreNode, handleActivateNode, and handleUpdateNodeStatus recreate and schedule Reminder when restoring an item with future dueAt.
[x] Part 3: Performance, Battery & Concurrency:
    [x] SherpaVoiceEngine clears VAD memory growth (v.clear()) after isSpeechDetected(); AmbientForegroundService integrates voiceEngine.isSpeech(samples) and deduplicates proposals against existingSummaries.
    [x] ChatController hoists anyLoopCommitted outside while loop, removes intermediate storage.insertRawMessage calls to prevent duplicate assistant bubbles, restricts Worker AI tools to allowlist, and wires sameAsChat toggle.
    [x] ContextSensingManager synchronizes start() and stop() with Mutex; processWifiState ignores redacted Wi-Fi (<unknown ssid>/02:00:00:00:00:00) on active connection to prevent false Away/Left Home triggers.
    [x] MineAppWidgetProvider uses goAsync() with app.ensureStorageInitialized().await() inside try-finally.
    [x] MineApp startStorageInitialization synchronizes failure completion before clearing isInitializing.
    [x] AndroidStorage searchTopicNotes tokenizes with Unicode regex and quoted FTS5 tokens ("token"*).

## Forensic Audit Remediation: Split-Brain Settings, Native Concurrency & System Hardening (2026-11-15 / D-217)
[x] Part 1: Source tree corruptions verified clean.
[x] Part 2: Split-Brain Settings Keys Alignment:
    [x] AutoExportScheduler checks both boolean and digit flags ("1" or "true").
    [x] ChatController synchronizes "flag.call_nudge", "callnudge.enabled", and "flag.call_nudges".
    [x] ChatController synchronizes "privacy.hide_notification_content" and "flag.hide_notification_content".
    [x] ChatController synchronizes "soul.mode" ("auto"/"ask") and "soul.auto_accept" ("1"/"0").
    [x] ChatController synchronizes "provider.fallback.endpoint", "provider.fallback.key", "ep.fallback", and "key.fallback".
    [x] ChatController synchronizes "export.auto.*" and "backup.auto.*" settings.
    [x] ChatController and Gateway synchronize "web_search.enabled".
    [x] CallStateReceiver checks both "flag.call_nudge" and "flag.call_nudges", and "callnudge.enabled".
    [x] AmbientForegroundService checks both daily listening and STT cap settings.
[x] Part 3 & Part 4: Native Concurrency, JNI Audio Leaks & Ambient Optimization:
    [x] SherpaVoiceEngine guarded with dedicated locks (sttLock, ttsLock, vadLock, speakerLock) for thread safety.
    [x] SherpaVoiceEngine cleans up activeAudioTrack in finally block, eliminating AudioTrack leaks.
    [x] AndroidOnDeviceLlmEngine guarded with sessionMutex to prevent concurrent C++ crashes; buffered tokens before deciding isDirectJson.
    [x] AmbientForegroundService suppresses database churn when extracted items have no actionable proposedNode.
    [x] Home Screen Widget implemented (widget_mine_tasks.xml, mine_tasks_widget_info.xml, MineAppWidgetProvider.kt) using WidgetDataSource and registered in AndroidManifest.xml.
[x] Part 5: Core Logic, Concurrency & Data-Loss Prevention:
    [x] AlarmReceiver ensures walk return snoozes (snooze_15m and snooze_30m) are never dropped when snoozeTime != null.
    [x] Gateway isCreationTypo requires currentDue > clock.now() and (currentDue - node.createdAt) > 15 * 60_000L.
    [x] Gateway quiet hours clamping only advances day if minuteOfDay >= dayRule.startMinute.
    [x] Gateway ON_LEAVE_HOME fallback computes logicalDayStart + windowLengthMs via DayRollover before subtracting 210 minutes.
    [x] RecurrenceEngine parses comma-separated BYDAY=... rules (SU..SA); updated streak grace periods (daily 36h, weekly 10d, monthly 35d) and idempotent completion windows (6h, 2d, 7d).
    [x] ChatController coalesces consecutive same-role non-system messages with \n\n in buildJsonPayload to prevent HTTP 400 errors.
    [x] ChatController avoids terminating multi-step tool loops when toolResults contain ToolResult.Data and no questions/errors exist with loops < 3.
    [x] HybridRetriever guards storage.getNode(id) with id.startsWith("n_") to eliminate up to 80 wasted SQLite queries per retrieval.
    [x] AndroidStorage filters sf.status IN ('active', 'pinned') and (n.local_only IS NULL OR n.local_only = 0) in getEmbeddings joins.
    [x] CalendarViewScreen initializes todayKey with LoadDay and ShowDayReminders via DayRollover.getLogicalDayStart, and uses currentRule synchronously in onClick.
    [x] SafeWebSearchEngine verifies responseCode in 200..299 before reading conn.inputStream in search() and fetchPage().

## Forensic Audit Remediation: Adamantite Pass (2026-11-15 / D-216)
[x] Item 1: Fix Broken Node Undo in SQLite & Alarm Cancellation
    [x] AndroidStorage binds event.undoOf to undo_of column in raw_event table across createNodeAndCommit, updateNodeAndCommit, createReminderAndCommit, createSoulFactAndCommit.
    [x] Gateway replaces alarmScheduler?.cancel with cancelAgentWakeup for agent wakeups.
    [x] Gateway allows node undo even when attached reminder already fired.
    [x] Added ACTIVATE_NODE and PROPOSE handling in ReceiptFormatter.kt.
    [x] Verified with real SQLite test testRealNodeUndo_CreateAndComplete_PersistsUndoOfAndRecordedInUndoneOpIds in AndroidStorageTest.kt.
[x] Item 2: Fix Offline Batch Drain Self-Negation & UI Bubble Leak
    [x] ChatController guards optimistic _state.update adding ChatMessage with if (!queuedBatch).
    [x] Gateway passes effectiveUserMessage and causeMsgId so synthetic batch prompts do not trigger Gateway.isNegated().
    [x] ChatController adds AtomicBoolean CAS in drainQueuedTurns().
    [x] Only enqueues on transient network errors and marks permanent failures with STATUS_FAILED after 5 attempts.
[x] Item 3: Fix NumberScrubber Foreground Voice Input & Regex Precision
    [x] MainActivity removes NumberScrubber.scrub from foreground mic and hands-free input.
    [x] NumberScrubber replaces OTP_REGEX with STANDALONE_OTP_REGEX and KEYWORD_OTP_REGEX, preserving 4-digit years and counts.
    [x] Verified by AmbientCoreComponentsTest.
[x] Item 4: Fix AndroidStorage Monotonic day_key Causal Integrity
    [x] AndroidStorage bypasses lastDayKey clamping when causeMsgId is present and resolvedDayKey is inherited from cause message.
    [x] Maintains day-key monotonicity without breaking causal linkage or time travel tests.
[x] Item 5: Fix Worker AI Duplicate proposed SoulFact Spam
    [x] ChatController passes active soul facts (includeLocalOnly = true) and proposed soul facts into reflectSoulPatterns.
    [x] Tracks worker.last_extracted_ts_utc alongside worker.last_extracted_msg_id.
[x] Item 6: Route NotesScreen Mutations Through ChatController & Gateway with Undo
    [x] ChatContract adds UiAction.CreateTopicNote, AddTopicNoteBullet, TogglePinTopicNote, DeleteTopicNote.
    [x] ChatController handles these actions with RawEvent before/after snapshots and undoable receipts.
    [x] NotesScreen and MainActivity dispatch actions through ChatController.
    [x] Storage.eraseNode executes DELETE FROM note_reference WHERE node_id = ?.
[x] Item 7: Fix Midnight-Crossing Day Windows
    [x] Gateway replaces manual minute check with !DayRollover.isInDayWindow(fireAt, dayRule).
    [x] CheckinBuilder and ContextSensingManager compute window length across midnight via ((dayRule.endMinute - dayRule.startMinute + 1440) % 1440) * 60_000L.
[x] Item 8: Fix Walk Return Check-in, Leave-Home Errand Fallback Cancellation & Wi-Fi Enrollment
    [x] AgentWakeupEvaluator evaluates WALK_RETURN_CHECKIN via WalkCompanionEvaluator.evaluateWalkReturn.
    [x] ContextSensingManager cancels fallback wakeup aw_errand_${nodeId} and clears contextTrigger on CONTEXT_LEFT_HOME.
    [x] ContextSensingManager, MainViewModel, and DebugScreen add enrollCurrentWifiAsHome() and Set Current Wi-Fi as Home button.
[x] Item 9: Expose Missing Feature Controls in UI
    [x] DebugScreen adds Post-Call Nudges, On-Device Fallback, Mood Tracking, Hide Notification Content, Soul Auto-Accept Mode, and Set Current Wi-Fi as Home.
    [x] ProviderScreen adds Fallback Endpoint and Fallback Key.
    [x] BackupScreen adds Daily Auto-Backup switch and Pick Auto-Backup Folder button.
    [x] AndroidExportManager passes LiteRtEmbedder into rebuildManager.executeRebuild.
[x] Item 10: Fix HybridRetriever, Ambient, WhyNudgeDialog & Calendar
    [x] AndroidStorage filters closed/local-only nodes and inactive soul facts directly in getEmbeddings SQL queries.
    [x] HybridRetriever batch-fetches active entities.
    [x] SemanticProjection strips search prefixes from concept clusters while preserving asymmetric query vs doc distinction.
    [x] AmbientForegroundService adds 15s post-user speech grace window and suppresses empty sessions.
    [x] MainActivity hoists whyNudgeDialog outside master-detail layout.
    [x] CalendarViewScreen merges buckets with DayRollover.computeDayKey.

## Adversarial Audit Remediation: Critical Bugs, Data Risks & Hardening (2026-11-14 / D-214)
[x] Bug 1.1: Direct Boot Process Poisoning & Credential Storage Deferral
    [x] MineApp evaluates UserManagerCompat.isUserUnlocked(this); defers SQLCipher CE initialization when locked.
    [x] Registers broadcast receiver for Intent.ACTION_USER_UNLOCKED to initialize storage on user unlock.
    [x] Provides thread-safe Deferred<Storage> ensureStorageInitialized() awaited by BootReceiver, AlarmReceiver, and MainViewModel.
    [x] BootReceiver handles LOCKED_BOOT_COMPLETED, BOOT_COMPLETED, and ACTION_USER_UNLOCKED safely.
[x] Bug 1.2: Streaming Message Visibility & UI State Reconciliation
    [x] ChatController optimistically appends sent ChatMessage immediately upon insert.
    [x] refreshUI preserves in-flight bot streaming tokens onto persisted DB messages while isChatLoading is true.
[x] Bug 1.3: Hands-Free Snapshot Capture & Runtime Mic Permission Deadlock
    [x] MainActivity wraps Compose UiState in rememberUpdatedState to eliminate stale captures in coroutines.
    [x] LaunchedEffect keyed on both handsFreeState and hasMicPermission, restarting VAD loop upon permission grant.
    [x] TTS chunk synthesis and sequential playback transitions safely to LISTENING.
[x] Bugs 1.4 & 1.9: Ambient 120s Closed-Gate RAM Buffer & Service Start Quiet Safety
    [x] AmbientForegroundService maintains 120s RAM ring buffer (recentAudioSegments) across closed presence gates.
    [x] Bookmark Last 2 Min transcribes un-transcribed audio on demand to capture third-party conversations.
    [x] Service initializes in AmbientState.Sleeping until quiet hours and battery blockers clear before touching mic.
[x] Bug 1.5 & Section 3 Guard: Call Nudge Coalescing Reschedule & Broadcast Permission Guard
    [x] CallStateReceiver reschedules nudge alarm to decision.newFireAt on coalesced calls.
    [x] Declared android:permission="android.permission.READ_PHONE_STATE" on CallStateReceiver in AndroidManifest.xml.
[x] Bug 1.6: AlarmReceiver O(1) Fast PK Lookup & DirectBootAlarmStore Cleanup
    [x] O(1) indexed lookup storage.getReminderById(id) ?: pending.find { it.id == id } before 500-row scan.
    [x] Clears entries from DirectBootAlarmStore when reminders are cancelled or nodes are completed.
    [x] handleAgentWakeup awaits ensureStorageInitialized().
[x] Bug 1.7: WhyNudge Dialog Hoisting & Dismissal
    [x] Added UiAction.DismissWhyNudge in ChatContract and ChatController.
    [x] Hoisted whyNudgeDialog into root of MineAppUI, rendering on ChatScreen and across all tabs.
[x] Bug 1.8: NotesScreen Cold-Open Null Storage Safety
    [x] Keyed LaunchedEffect(storage, searchQuery) in NotesScreen.kt so notes load when storage initializes.
[x] Bug 1.10: TALK_LATER Regex Proposal Hijacking Prevention
    [x] Guarded TALK_LATER_REGEX with storage.getOpenProposals().isEmpty() to avoid hijacking active proposals.
[x] Bug 1.11: Pre-Import Orphan Alarm Clearing
    [x] Added clearAll() to DirectBootAlarmStore.
    [x] AndroidExportManager cancels registered system alarms and purges DirectBootAlarmStore before file swap.
[x] Bug 1.12: DateResolver Rollover, Safe Timezone, AM/PM Disambiguation & Day Key
    [x] DateResolver advances logical calendar by 1 day for "tonight at 1am" when parsed.hour < 5 && absCal.hour >= 12.
    [x] Gateway uses DayRollover.safeTimeZone() and checks AM/PM token distinction in matchesUserMessage.
    [x] CalendarViewScreen uses DayRollover.computeDayKey(now, rule).
[x] Bug 1.13: Provider Error Outbox Queueing
    [x] ChatController enqueues turns to storage.enqueueOutbox upon non-offline terminal provider errors.
[x] Section 3 & Adamantite Hardening:
    [x] WebSecurityGuard detects IPv4-mapped IPv6 literals (::ffff:w.x.y.z) without DNS.
    [x] ContextSensingManager filters dummy BSSIDs "02:00:00:00:00:00".
    [x] AndroidStorage adds LIMIT 50 to getHomePriorityList SQL query.
    [x] core/build.gradle.kts optimized with maxHeapSize = "1024m" and showStandardStreams = false.

## Master Engineering Mandate: Audit Remediation M1–M9 & Unwired Shortcuts Fixes (2026-11-14)
[x] FIX 1: Wire ContextSensingManager, OpportunisticErrandsEvaluator, WalkCompanionEvaluator, and fallbackFireAt (D-206)
    [x] ContextEngine.onWifiSignal BSSID matching without SSID for known places.
    [x] ContextSensingManager step counting, WiFi scan fallback on network lost, and trigger handling.
    [x] Opportunistic errands evaluation and walk companion check-in notifications.
    [x] ON_LEAVE_HOME fallback scheduling at day_end - 3.5h with AgentWakeup.
    [x] Verified by OpportunisticErrandsAndWalkTest (4/4 PASS).

[x] FIX 2: Wire ChatController.runWorkerAiExtraction to Worker AI LLM (D-207)
    [x] ChatController background LLM reflection on substantive user messages (>= 25 chars).
    [x] Worker AI sys_worker prompt invocation via orchestrator.chat with temperatureOverride = 0.2f.
    [x] Tool execution of returned proposals, living notes, and links.
    [x] Verified by WorkerAiExtractionTest (2/2 PASS).

[x] FIX 3: Fix Agent Wakeup Delivery, Quiet Hours, Vehicle Hold & Alarm Reconciler (D-208)
    [x] AgentWakeupEvaluator Quiet Hours and Vehicle Hold suppression returning snooze_30m (+30m).
    [x] AlarmReceiver agent wakeup delivery into raw_message, updating proactive state before notifying.
    [x] TALK_LATER_REGEX topic extraction from recent messages and deferred check-in payload.
    [x] AlarmReconciler re-arming pending wakeups within grace period.
    [x] Verified by AgentWakeupDeliveryTest (5/5 PASS).

[x] FIX 4: Wire Grounded Casual Check-In into Proactive Tick & PickCandidate (D-209)
    [x] CheckinBuilder grounded casual check-in against living topic notes and soul facts.
    [x] ChatController.pickNudgeCandidate selecting grounded check-in when threshold <= 22.0.
    [x] Proactive tick emission of casual check-in with background reply notifier.
    [x] Verified by ProcrastinationAndCasualNudgeTest (5/5 PASS).

[x] FIX 5: Slipped Deadlines Visual Strikethrough & Reschedule Grace Math (D-210)
    [x] Gateway.calculateDueReschedule 10-minute creation window and forward grace without slip increment.
    [x] Direct timestamp parsing for due_at and new_due_at in handleUpdate.
    [x] AndroidStorage.undoChangeAndCommit full column restoration.
    [x] Jetpack Compose TextDecoration.LineThrough in MainActivity, BoardViewScreen, and CalendarViewScreen.
    [x] Verified by StrikethroughDeadlineTest (5/5 PASS).

[x] FIX 6: Enforce Max 3 Pinned Notes & Note Reference Mode (D-211)
    [x] NoteReference mode property ("read_only" | "read_write") across schema, DB, storage, and gateway.
    [x] Gateway and NotesScreen max 3 pinned notes limit enforcement.
    [x] ContextBuilder format note alias, reference mode, and LLM editing instructions.
    [x] Verified by TopicNotesTest (2/2 PASS).

[x] FIX 7: Procrastination Whistle UI Selector & Break Timer Monitoring (D-212)
    [x] UiState and UiAction for procrastinationMode ("off", "gentle", "firm") saved in storage.
    [x] DebugScreen Compose FilterChip selector for procrastination mode.
    [x] ProcrastinationDetector expired break timer (2h) detection and firm mode task redirection prompt.
    [x] Verified by ProcrastinationAndCasualNudgeTest (7/7 PASS).

[x] FIX 8: Harden WebSecurityGuard, Bounded Stream Reading, Search Pill & Notification Reply (D-213)
    [x] WebSecurityGuard DNS resolution and CGNAT (100.64.0.0/10) & Benchmarking (198.18.0.0/15) subnet blocking.
    [x] SafeWebSearchEngine 2MB bounded stream reading and manual 3-redirect loop with DNS validation.
    [x] SafeWebSearchEngine parallel top 2-3 result enrichment with async/awaitAll.
    [x] ChatScreen composer query pill: Searched: "<query>" when lastWebSearchQuery is set.
    [x] Jsoup MIT license added to THIRD_PARTY_LICENSES.md.
    [x] ChatReplyNotifier inline reply action (CaptureNotifications.replyAction) and privacy visibility.
    [x] Verified by SafeWebSearchSecurityTest (8/8 PASS).

[x] Quick Polish: Break Timer Agent Wakeup & Context Sensing Switch (2026-11-14)
    [x] ChatController BREAK_REGEX ("taking a 25 min break") scheduling AgentWakeup at clock.now() + mins and saving break.until_ms.
    [x] DebugScreen Context Sensing Switch (testTag("contextSensingSwitch")) wired via UiAction.SetContextSensing saving flag.sensing / sensing.enabled and invoking contextSensingManager?.checkAndApplySettings().
    [x] ProcrastinationAndCasualNudgeTest testBreakRegex_SchedulesAgentWakeupAndSetsBreakSetting (PASS).
    [x] Verification: :core:test 654/654 PASS, :app:testDebugUnitTest 33/33 PASS (687/687 total PASS).

[x] Master Verification Gate (2026-11-14)
    [x] :core:test: 654 / 654 PASS (100% green).
    [x] :app:testDebugUnitTest: 33 / 33 PASS (100% green).
    [x] Total offline tests: 687 / 687 PASS (100% green).
    [x] :app:compileDebugAndroidTestKotlin: 0 errors.
    [x] :app:assembleRelease: BUILD SUCCESSFUL (Release APK: app/build/outputs/apk/release/app-release.apk, 196,288,907 bytes).

## Master Adversarial Audit Remediation (2026-11-13)
[x] Phase 1: Critical Core Logic, Data-Loss & Security/Privacy Bugs (D-201)
    [x] Proposal negation guard in Gateway.kt: explicit negation rejects ("no", "don't", "cancel", "neither") across all intents.
    [x] NudgeEngine persistent logging with NudgeLogRecord, backoff steps, ignore window, and nudge.enabled setting respect.
    [x] Reminder lead time (reminder.lead_time_minutes) and default tier (reminder.default_tier) user setting enforcement.
    [x] ReadableMarkdownExporter habits, streak history, soul facts, and day digests export.
    [x] DirectBootReconciler recurring reminder occurrence advancement without deletion.
    [x] AuditRemediationPhase1Test.kt unit tests (100% PASS).

[x] Phase 2: UI Wiring & "Phantom Features" Integration (D-202)
    [x] Temperature (ai.temperature.chat) and max tokens (ai.max_tokens) configuration wired to ChatRequest in ChatController.kt.
    [x] CalendarViewScreen.kt interactive bottom sheet for day reminders on long-press.
    [x] ChatController.kt follow-up edge creation/removal wiring (UiAction.AddFollowUp / UiAction.RemoveFollowUp).
    [x] AlarmReceiver.kt custom notification sound playback from reminder.alarm_sound_uri.
    [x] AuditRemediationPhase2Test.kt unit tests (100% PASS).

[x] Phase 3: Real Voice, Real Hands-Free & Real Continuous Audio Pipeline (D-203)
    [x] Continuous AudioRecord loop in AmbientForegroundService.kt using recorder.snapshotAndClear() without tearing down hardware every 3s.
    [x] Pre-STT PresenceGate evaluation on 90s RAM ring buffer, eliminating STT compute when only strangers/TV are present.
    [x] Real hands-free 16 kHz RMS audio energy endpointing (recorder.currentRms > 0.015f), 1.2s silence detection, 10s idle timeout.
    [x] SherpaVoiceEngine.kt neural speaker embedding (campplus.onnx) with synthetic fixture fallback.
    [x] Kokoro TTS chunk synthesis and sequential playback with fallback to NativeTtsHelper.
    [x] SherpaVoiceEngineTest.kt unit tests (100% PASS).

[x] Phase 4: Real On-Device AI, Embedder & Background Worker Pipeline (D-204)
    [x] AndroidOnDeviceLlmEngine.kt real LiteRT-LM Engine, Session, and generateContentStream token streaming with Backend.CPU().
    [x] LiteRtEmbedder.kt native LiteRT model prefill session execution with mathematical projection fallback.
    [x] SemanticProjection.kt expanded 256-dim semantic clusters across 16 life domains.
    [x] ChatController.kt debounced 30s Worker AI extraction pipeline in isolated workerScope (SupervisorJob).
    [x] RebuildManager.kt full executeRebuild() pipeline for active nodes, facts, and embeddings with anchor preservation.
    [x] AuditRemediationPhase4Test.kt unit tests (100% PASS).
    [x] Full verification: 610/610 :core:test PASS, 29/29 :app:testDebugUnitTest PASS, :app:assembleRelease SUCCESSFUL.

## v4 Standing Checks & Release Validation (2026-11-13)
[x] Standing Checks & Release Build (Roadmap Line 58, D-200)
    [x] Full R8 minified release build: :app:assembleRelease succeeded (app-release.apk 195MB).
    [x] Full offline test suite verification: 614 / 614 PASS (587 core + 27 app).
    [x] Privacy and biometric invariants verified: zero voiceprint export, zero audio to disk, number scrubbing.
    [x] docs/ui-contract.md completely reconciled with all v1-v4 UiState, UiAction, and Storage capabilities.
    [x] Decision D-200 recorded in DECISIONS.md.

## v4 Feature: Large-Screen Adaptive Layout & Insights Dashboard (2026-11-13)
[x] Implement Large-Screen State Support & Insights Dashboard (Roadmap Line 52, D-199)
    [x] Branching analysis in docs/agent/work/v4-large-screen-adaptive-ui-analysis.md and Decision D-199 in DECISIONS.md.
    [x] InsightsScreen.kt rendering FullInsightsReport (WeeklyReview, WeekBars, GoalProgress, Streaks, HeatStrip, MoodLine).
    [x] MainActivity.kt adaptive breakpoint (screenWidthDp >= 600 && screenHeightDp >= 400).
    [x] NavigationRail for tablet/foldable/landscape navigation.
    [x] Dual-pane productivity layout (Chat left + Companion workspace right).
    [x] LargeScreenAdaptiveTest.kt instrumentation test suite.
    [x] Full offline test suite (614/614 PASS) and compile checks.

## v4 Feature: On-Device LLM as Last Fallback Chain Entry (2026-11-13)
[x] Implement On-Device LLM Fallback (Roadmap Line 52 / P-010, D-198)
    [x] Branching analysis in docs/agent/work/v4-ondevice-llm-fallback-analysis.md and Decision D-198 in DECISIONS.md.
    [x] OnDeviceLlmEngine interface and pure-Kotlin RuleBasedLocalLlmEngine in :core.
    [x] ProviderOrchestrator fallthrough on OfflineException and 5xx when local:// target is present in chain.
    [x] SettingsCatalog definitions for provider.ondevice.enabled and provider.ondevice.model_path.
    [x] ChatController provider chain appending Target("local://ondevice", "local", 120) when enabled.
    [x] AndroidOnDeviceLlmEngine bridging LiteRT-LM model files with fallback in :app.
    [x] Unit test suite OnDeviceLlmFallbackTest.kt (8/8 PASS).
    [x] Full offline test suite (614/614 PASS) and compile checks.

## v4 Feature: Hands-Free Conversation Mode (2026-11-13)
[x] Implement Hands-Free Continuous Voice Conversation Mode (Blueprint 60 §9 / P-018, D-197)
    [x] Branching analysis in docs/agent/work/v4-hands-free-conversation-analysis.md and Decision D-197 in DECISIONS.md.
    [x] Pure Kotlin HandsFreeModels.kt (HandsFreeState, HandsFreeEvent, HandsFreeEffect).
    [x] Pure Kotlin HandsFreeStateMachine.kt with half-duplex turn-taking, stop-phrase interception ("bye", "stop", "exit", "cancel", "done", "that's all"), silence timeout, and continuous playback-to-listening loop.
    [x] UiState and UiAction in ChatContract.kt and ChatController.kt handling SetHandsFree and UpdateHandsFreeState.
    [x] NativeTtsHelper utterance progress listener and onPlaybackComplete callback with acoustic decay grace.
    [x] MainActivity.kt UI banner, composer toggle button, and auto-dispatch loop.
    [x] Unit tests in HandsFreeStateMachineTest.kt (10/10 PASS).
    [x] Full offline and compilation verification.

## v4 Feature: Insights & Analytics Queries (2026-11-13)
[x] Implement Insights & Analytics Queries (Blueprint 32 §3.5-§3.6 / P-007, P-008, D-196)
    [x] Core data models for review rollups, chart cards (week_bars, goal_progress, activity_strip, streaks, mood_line) in InsightsModels.kt.
    [x] Pure Kotlin InsightsEngine.kt: weekly/monthly review calculations, divide-by-zero protection, month-to-date handling, goal subtask rollups, habit streaks, 24h heat strip, opt-in mood.
    [x] Range and aggregation methods in Storage.kt, AndroidStorage.kt (SQLCipher), and SharedFakeStorage.kt.
    [x] ChatController handling UiAction.LoadInsights(days) and exposing latestInsightsReport in UiState.
    [x] Verified in InsightsEngineTest (8/8 PASS) and full offline test suite (596/596 PASS).
    [x] Android instrumentation test InsightsDeviceTest.kt compiled for connected verification.

## v4 Ambient Feature: "Remember the Last 2 Minutes" Bookmark (2026-11-13)
[x] Implement "Remember the Last 2 Minutes" Ambient Bookmark (P-019 & Blueprint 61 §9)
    [x] Core Presence Gate manual override (PresenceGate.kt manualBookmark parameter).
    [x] Core DialogueWindowEngine retroactive 120s slice (createBookmarkWindow).
    [x] Core AmbientProposalExtractor extraction with manual_bookmark and attribution_uncertain tags.
    [x] ChatController handling BookmarkAmbientLast2Min with transient receipts and UI refresh.
    [x] AmbientForegroundService ACTION_BOOKMARK_2M intent, "Remember 2m" notification action, 120s buffer retention, and proposal generation.
    [x] AmbientControlCard UI button and AmbientReportCard badge pill.
    [x] Verified on Moto G73 5G via AmbientAndV3DeviceTest.testManualBookmark2m_OpensGateAndPersistsProposalsWithFlags (8/8 PASS).

## Audit #9 Final Sign-Off & Daily Driver Readiness (2026-11-13)
[x] Full Verification across 8 Audit Rounds Completed
    [x] 588 / 588 offline tests passing (561 core + 27 app).
    [x] Physical device test suites on Moto G73 5G 100% green.
    [x] Zero blocking or high-severity defects remaining.
    [x] Codebase certified ready for Gate X-10 daily-driver testing / UI integration.

## Audit #8 Final Verification & Core Polish (2026-11-13)
[x] Fix 1: Multi-Step Tool Loop Consecutive "user" Role Elimination & Outbox Timing
    [x] Evaluated turnComplete before assistant message handling in ChatController.kt.
    [x] For intermediate loops (!turnComplete), appended rawBot.trim() as assistant message to pack when finalAssistantText.isBlank(), ensuring strict alternating roles (user -> assistant -> user).
    [x] Deferred markBatchAnswered(activeBatchIds) until turn is actually complete or loop limit reached.
[x] Fix 2: fake-model-tests Body-Only ID Extraction in TurnCompletionTest.kt
    [x] Extracted pMatch and nMatch from request body in TurnCompletionTest.kt via regex instead of reading storage.savedProposals directly.
    [x] Added unit test testMultiStepToolLoop_WithEmptyReply_StrictAlternatingRolesAndNoPrematureBatchDrain verifying role alternation and SQLite persistence (PASS).

## Audit #7 Deep-Scan Edge Cases Remediation & Final Verification (2026-11-12)
[x] Edge Case 1: Android 14 Background Microphone FGS Start Restriction in AmbientHeartbeatHelper.kt
    [x] Replaced PendingIntent.getService with PendingIntent.getActivity targeting MainActivity::class.java with action ACTION_START and FLAG_IMMUTABLE.
    [x] Handled in MainActivity.onCreate and onNewIntent via AmbientForegroundService.start(this).
[x] Edge Case 2: Cross-Slice Duplicate Proposal Deduplication in AmbientForegroundService.kt
    [x] In startListeningLoop(), fetched storage.getAmbientReportItems(report.id).map { it.summary.trim().lowercase() }.toSet().
    [x] Skipped inserting any proposal whose normalized summary was already extracted in the current report.
[x] Edge Case 3: SharedFakeStorage.pruneAmbientStaging 7-Day TTL Parity
    [x] Filtered reports by proposalCutoff = now - 7 * 86_400_000L and only pruned pending proposals for expiredReportIds.
    [x] Added unit test testPruneAmbientStaging_OnlyPrunesProposalsOlderThan7Days in AmbientCoreComponentsTest.kt (PASS).
[x] Edge Case 4: CallNudgeActionReceiver Call Event State Transition
    [x] Called storage.updateCallEventState(callEventId, CallNudgeState.NUDGED) upon CallNudgeDecision.ReadyToNudge.
    [x] Added assertion in CallNudgeDeviceTest.kt verifying CallNudgeState.NUDGED on real device (5/5 PASS).
[x] Edge Case 5: Post-Call Notification "Voice note" Action Handled in MainActivity.kt
    [x] Handled ACTION_VOICE_NOTE in MainActivity.onCreate and onNewIntent: dismissed notification, marked call event as CallNudgeState.ANSWERED, and incremented focusComposerRequests.
[x] Edge Case 6: Unbounded Audio Recording Buffer Capped (Blueprint 60 §3.2 max_record_s = 180)
    [x] Added maxDurationSeconds: Int = 180 constructor parameter to AudioRecorderHelper.kt and capped sample collection in background loop.
    [x] Added 180-second auto-stop and transcription in MainActivity.kt LaunchedEffect(isRecording).

## Audit #6 Post-Fix Verification & Final Polish (2026-11-12)
[x] Bug 1: Android 14 ForegroundServiceDidNotStartInTimeException Prevention
    [x] In AmbientControlCard.kt, checked RECORD_AUDIO permission when user taps "I Agree" on consent dialog; launched RequestPermission() launcher and only set ambient.enabled="1" and started FGS when permission is granted.
    [x] Added defensive mic permission check in AmbientForegroundService.start(context).
[x] Bug 2: Duplicate Ambient Proposal Elimination & UI State Refresh
    [x] In AmbientForegroundService.kt, passed single-turn window (listOf(turn)) to proposalExtractor.extract(...) during live 3-second slices, preventing whole-window re-extraction loops.
    [x] Checked storage.getLatestAmbientReport()?.takeIf { it.dayKey == currentDayKey } to ensure new days generate new reports.
    [x] In ChatController.refreshUI(), reloaded latestAmbientReport, ambientReportItems, ambientEnabled, and voiceprintEnrolled into _state.
[x] Bug 3: Remove Duplicate Receipts on Event-Logged Actions
    [x] In ChatController.kt, removed is ToolResult.Committed -> addTransientReceipt(...) from ArchiveNode, DeleteNode, RestoreNode, and UpdateNodeStatus (relying on raw_event reconstruction in loadReceipts).
    [x] Added unit test testNodeActionReceipts_AreNotDuplicatedInUiState in R12ConcurrencyLifecycleTest.kt (PASS).
[x] Bug 4: Assign currentStreamJob Inside sendMutex.withLock for UiAction.Stop
    [x] In ChatController.kt, moved currentStreamJob = currentCoroutineContext()[Job] inside sendMutex.withLock in sendText and handleSendMessage, preventing queued turns from overriding active streaming job.
    [x] Added unit test testStopAction_CancelsActiveStreamingTurn_NotQueuedTurn in R12ConcurrencyLifecycleTest.kt (PASS).

## Audit #5 Post-Remediation Hardening (2026-11-12)
[x] Item 1: AliasRegistry Resolution in Gateway & ChatController
    [x] Mapped aliases (n_1, s_1, p_1, etc.) back to raw DB UUIDs in Gateway.kt (handleConfirmChange, handleAddFollowUp, handleRemoveFollowUp, propose_change, handleKeepStale, handleCancelStale, handleArchiveNode, handleDeleteNode, handleRestoreNode, handleActivateNode, handleEraseNode, handleCreate followUpTo).
    [x] Verified end-to-end alias resolution in EndToEndChatTest.kt without leaking raw DB UUIDs to LLM prompts.
[x] Item 2: Real Ambient Audio Capture & Mathematical Zero-Mean Vector
    [x] Replaced variance-in-positive-orthant vector in SyntheticAudioFixtures.kt with normalized lag autocorrelation + DCT-II decorrelation + mean-centering (expected cosine similarity of orthogonal speech ~0.0). Verified via SyntheticAudioFixturesTest.
    [x] Wired RECORD_AUDIO permission request in AmbientControlCard.kt, removing all fake random floats on click.
    [x] Implemented real 3-second recording, VAD energy detection, acoustic feature extraction, PresenceGate scoring, SherpaVoiceEngine offline STT, NumberScrubber, and AmbientProposalExtractor in AmbientForegroundService.kt with proposal-only persistence (status="proposed", origin="ambient").
[x] Item 3: Board View Race Condition & Habit Status Recurrence
    [x] Fixed habit status update in Gateway.handleUpdateNodeStatus: advances dueAt and preserves streaks via RecurrenceEngine.evaluateHabitCompletion + nextOccurrence while keeping status="active"; closes non-habit tasks and removes alarms from alarm_registry.
    [x] Added 'UPDATE_STATUS', 'ARCHIVE_NODE', 'DELETE_NODE', 'RESTORE_NODE' to getRecentEvents and ReceiptFormatter.
    [x] Added stateVersion key and optimistic state updates to BoardViewScreen.kt to eliminate UI desync races.
[x] Item 4: sendText Turn Serialization
    [x] Wrapped entire turn execution in sendMutex.withLock in ChatController.kt, eliminating check-then-act while-loop races.
[x] Item 5: Voice Speech Sanitization & STT User Feedback
    [x] Sanitized text in NativeTtsHelper via VoiceSpeechSanitizer.chunkSentences(text).joinToString(" ").
    [x] Added Toast feedback in MainActivity.kt when STT model is missing or blank speech is detected.
[x] Item 6: Complete eraseNode Scrubbing, N+1 Query Hoisting, & Yesterday's Consolidation Context
    [x] In AndroidStorage.eraseNode(nodeId), scrubbed raw_event where target_id IN (SELECT id FROM reminder WHERE node_id = ?) and deleted from alarm_registry.
    [x] Hoisted getActiveSoulFacts() outside scoring loop in HybridRetriever.kt, eliminating N+1 SQL queries.
    [x] Wired storage.getDayDigest(yesterdayKey) into ContextBuilder.kt fullSystemPrompt.

## v3 Ambient Architecture & Implementation (2026-11-12)
[x] Phase 1: Deterministic Synthetic Audio & Voice Testing Harness
    [x] SyntheticAudioFixtures.kt in :core (16 kHz sine wave, silence, white noise, formant speech bursts, 192-dim voiceprints, cosine similarity, RMS).
    [x] SyntheticAudioFixturesTest.kt (4/4 PASS).
[x] Phase 2: Pure Kotlin Ambient Models, Presence Gate, & Overnight Consolidation
    [x] AmbientModels.kt: AmbientState, Voiceprint, SpeakerLabel, AmbientSession, AmbientWindow, AmbientSegment (48h TTL), AmbientReport, AmbientReportItem.
    [x] PresenceGate.kt: Dual-threshold scoring (t_hi=0.80, t_lo=0.60, short segment detection <1.5s), RAM ring buffer trimming (90s window), window presence gate.
    [x] NumberScrubber.kt: Regex-based scrubbing for cards, SSNs, phone numbers, and OTPs to [number].
    [x] DialogueWindowEngine.kt: Grouping turns with 90s silence split, 60s/12-turn duration caps, [you]/[other] prompts.
    [x] AmbientProposalExtractor.kt: Proposal-only extraction with attribution_uncertain and possible_duplicate flags, plus rule-based offline fallback.
    [x] ConsolidationEngine.kt: DayDigest calculation, streak reflection, and proposed SoulFact generation.
    [x] AttachmentModels.kt: AttachmentRef representation with JSON serialization.
    [x] Unit tests: AmbientCoreComponentsTest, ConsolidationEngineTest, AttachmentModelsTest (all PASS).
[x] Phase 3: Database Schema Migration Version 12 & Storage Layer Updates
    [x] MineDatabaseHelper.kt: Bumped version 11 -> 12; DDL for voiceprint, ambient_session, ambient_window, ambient_segment, ambient_report, ambient_report_item, day_digest; 3 indexes.
    [x] AndroidStorage.kt: Implemented all 18 ambient and consolidation methods using SQLCipher transactions.
    [x] AndroidExportManager.kt: Verified exclusion of all ambient staging and biometrics from EXPORTED_TABLES.
    [x] SettingsCatalog.kt: Added 14 Section 8 Ambient settings.
    [x] ReliabilityManager.kt: Wired storage.pruneAmbientStaging(now) into periodic sweeper.
[x] Phase 4: Ambient Foreground Service & Heartbeat
    [x] NotificationChannels.kt: Added AMBIENT (IMPORTANCE_LOW) and AMBIENT_HEARTBEAT (IMPORTANCE_DEFAULT) channels with zero vibration.
    [x] AndroidManifest.xml: Declared FOREGROUND_SERVICE_MICROPHONE and AmbientForegroundService.
    [x] AmbientForegroundService.kt: Foreground service managing AmbientState, battery/charging/telephony blockers, ongoing low-priority notification with Pause 15m/1h/Stop actions, returning START_NOT_STICKY.
    [x] AmbientHeartbeatHelper.kt: Heartbeat checker and "Ambient stopped. Tap to resume." notification with zero vibration.
    [x] BootReceiver.kt: Wired AmbientHeartbeatHelper into periodic sweep.
[x] Phase 5: Jetpack Compose UI Screens & Timeline Integration
    [x] BoardViewScreen.kt: 3-column Kanban board (To Do, In Progress, Done) powered by storage.getBoardViewNodes().
    [x] CalendarViewScreen.kt: Calendar buckets agenda view powered by storage.getCalendarBuckets().
    [x] AmbientControlCard.kt: Ambient Listening toggle, state pill, Teach Voice, and Delete All buttons.
    [x] AmbientReportCard.kt: Ambient Daily Report card in ChatScreen with Accept All, attribution badges, and Accept/Reject actions.
    [x] ChatContract.kt: Added ambient fields to UiState and UiAction (AcceptAmbientItem, RejectAmbientItem, AcceptAllAmbientItems, DeleteAllAmbientData).
    [x] ChatController.kt: Handled all 4 ambient actions with receipts and state updates.
    [x] MainActivity.kt: Appended Board (tab 6) and Calendar (tab 7) preserving 0..5, wired AmbientReportCard into ChatScreen and AmbientControlCard into MemoryScreen.
[x] Phase 6: Connected Device Test Suite (AmbientAndV3DeviceTest.kt)
    [x] Created 7 connected tests verifying V11->V12 migration, voiceprint float serialization & SQLCipher BLOB round-trip, zero vibration across all notification channels, synthetic acoustic VAD presence gate, 48h staging pruning & total purge, board/calendar views, and privacy export exclusions.

## Bulletproof & Invisible Recovery Audit #3 (2026-11-12)
[x] Audit #3 Polish Seams (2026-11-12)
    [x] Seam 1: CallStateReceiver Alarm Scheduling: Wrapped alarm scheduling in try/catch(SecurityException) and falls back to setAndAllowWhileIdle when exact alarm permission is absent. Verified via CallNudgeDeviceTest.
    [x] Seam 2: MainViewModel Auto-Export Passphrase & SAF Storage: Removed hardcoded "MineBackup2026!"; reads passphrase from settings (skips if unset); copies to DocumentFile in picked SAF folder and prunes expired backups via AutoExportScheduler.findFilesToPrune; temp cache file deleted in finally.
    [x] Seam 3: ContextSensingManager Gating & Motion STILL Transition: Gated sensor and network observer registration behind flag.sensing == "1" && sensing.enabled == "1"; emits MotionAxis.STILL when steps stop for >60 seconds. Verified via EmbedderAndSensingDeviceTest.
[x] Layer 1: Zero Main-Thread Load
    [x] AndroidStorage constructor zero-I/O: `deviceId` moved to lazy thread-safe `getOrInitDeviceId()`, eliminating synchronous DB open on main thread / receivers.
    [x] MineDatabaseCallback.onOpen schema cache guard: `createIndexes` & `createTriggers` guarded by `triggerCount < 13` check, eliminating 32 schema catalog rewrites per DB open.
    [x] ChatController UI refresh N+1 elimination: Added `Storage.getUndoneOpIds(sinceUtc)` batch query (`SELECT undo_of FROM raw_event WHERE undo_of IS NOT NULL AND ts_utc >= ?`), collapsing 40 sequential queries in `loadReceipts` & `recentlyClosed` into a single query.
    [x] AudioRecorderHelper primitive chunking: Replaced `mutableListOf<Float>()` with chunked `ArrayList<FloatArray>`, completely eliminating boxed `java.lang.Float` object allocation (up to 1.9M objects avoided).
[x] Layer 2: Silent Self-Healing & "Cover-Up" Architecture
    [x] Lenient JSON parsing: `EnvelopeParser.parse()` auto-repairs unescaped quotes and missing `}` in small LLM outputs.
    [x] Prose extraction from raw JSON stream: Never displays raw `{ ... }` envelope text to the user bubble.
    [x] Action claim 1-turn retry loop: If small model claims action ("Setting an alarm...") but omits ToolEnvelope, silently triggers loop 2 to generate `ToolEnvelope`.
    [x] Stream throttle flush: Flushes `extractReplyFromJsonStream` to `updateLastMessage` immediately when stream finishes, ensuring zero missing trailing characters.
    [x] SQLCipher busy_timeout: Configured `PRAGMA busy_timeout = 5000` and `PRAGMA synchronous = NORMAL` in `onConfigure` to tank database lock contention cleanly.
    [x] Outbox poison-pill auto-retire: Immediately marks outbox jobs as done/retired if referenced `queuedMsgId` is missing or deleted from `raw_message`.
    [x] Offline network drop cover-up: Catches `OfflineException` and clears `connectionError` when handled by offline quick-add or outbox enqueue.
[x] Layer 3: Memory & Battery Armor (90-Day Durability)
    [x] Operational log pruning: Implemented `Storage.pruneOperationalLogs(now)` (`diag_log` 7d, `reminder_fire` 90d, `outbox` 7d) called from `ReliabilityManager.runSweeper()`. Verified on device via `AndroidStorageTest`.
    [x] Audio focus management: `SherpaVoiceEngine` requests transient audio focus (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`), abandons on completion, and handles phone call interruptions cleanly.

## v2 Implementation & Roadmap (2026-11-11)
[x] Item 1: Context Sensing (Blueprint 43, D-177, D-185)
    [x] Core Dual-Axis State Machine: PlaceAxis (Home, Away, SavedPlace, Unknown) and MotionAxis (STILL, WALKING, VEHICLE, UNKNOWN) in ContextEngine.kt (verified via ContextEngineTest 8/8 pass).
    [x] Debounce, Flap Guard & Fast Path: 15-min flap guard when still, 90s fast path when walking/vehicle, 45s motion hold, 30m unknown timeout (verified via ContextEngineTest).
    [x] Vehicle Hold: Conversational nudges suppressed while in vehicle; critical alarms pass through (verified via NudgeEngineTest 2/2 pass).
    [x] Context Prompt Formatting: Now block gets Context: at <Place>, <motion> (since HH:mm) with zero SSID or coordinates leaked (verified via ContextBuilderTest).
    [x] Settings Catalog: 11 sensing settings registered in SettingsCatalog (verified via SettingsCatalogTest 5/5 pass).
    [x] Database Migration Version 9: place, place_signal (device-local), sensing_event (device-local, 30-day pruned) in MineDatabaseHelper and AndroidStorage (connected test passed).
    [x] ContextSensingManager in :app: Wi-Fi connectivity and motion sensor listeners wired into ContextEngine and ChatController.
[x] Item 2: Call Nudge & Telephony (Blueprint 44, D-178, D-182)
    [x] Pure-Kotlin CallNudgeEngine in :core: call event lifecycle, <45s drop, 10m coalescing, 3h expiry, 3-ignore stop preference.
    [x] DB v10 Migration: device-local call_event table and index.
    [x] CallStateReceiver & CallNudgeActionReceiver: AlarmManager exact dispatch without coroutine delay inside broadcast receiver. Real proactive state respected.
[x] Item 3: Full Ambient Listening & Audio Buffer Consent (Blueprint 60, 61, D-179, D-181)
    [x] VoiceSpeechSanitizer: Pure Kotlin text cleaning and chunking.
    [x] SherpaVoiceEngine: Thread-safe singleton, AudioTrack blocking playback, transient audio focus.
    [x] AudioRecorderHelper: RAM-only 16 kHz PCM float recording with primitive chunked buffers, zero disk I/O.

## v1.1 Implementation & Roadmap (2026-11-11)
[x] Item 1: Provider Setup Import & Export — `ProviderConfigParser`, `ProviderScreen` import dialog, and `mine://provider` deep-link (verified on device via `ProviderDeepLinkTest`).
[x] Item 2: Direct-Boot Alarm Safety Net (Blueprint 42, D-162) — `DirectBootAlarmStore` in Device-Protected (DE) storage (`direct_boot_alarms.db`); `android:directBootAware="true"`; `LOCKED_BOOT_COMPLETED` handled; zero private text in DE storage (Invariant 1). Verified on device via `DirectBootSafetyNetTest` (4/4 pass).
[x] Item 3: Recurring Reminders & Habits Schema Migration (Roadmap P1.1 Item 3, Blueprint 13 & 90, D-163) — Bumped `DATABASE_VERSION` 6 -> 7; additive migration adding `recurrence_rule`, `streak_current`, `streak_best`, `last_completed_at` to `node` and `rrule`, `iteration` to `reminder`; index `idx_node_habit`; pure Kotlin `RecurrenceEngine` in `:core`; habit completion streak calculation and occurrence rescheduling in `Gateway`. Verified via `RecurrenceEngineTest` (9/9 pass in `:core`) and `DatabaseMigrationTest.testDatabaseMigration_V6toV7_AddsRecurrenceAndStreakColumns` (PASS on device).
[x] Item 4: Readable Plain-Text Markdown Export (Blueprint 15 §3.4, Roadmap v1.1 Item 4, D-171) — Built pure Kotlin `ReadableMarkdownExporter` in `:core` and exposed `exportMarkdown`/`runExportMarkdown` on `ExportController` and `BackupScreen`. Includes loud plain-text warning header, nodes and habits with streaks, soul facts by category, and daily chat timeline (`## Day: YYYY-MM-DD`) with redacted message indicators. Verified via `ReadableMarkdownExportTest` (3/3 pass) and `ExportControllerTest`.
[x] Item 5: Scheduled Auto-Export Controller (Blueprint 15 §3.5, Roadmap v1.1 Item 5) — Built `AutoExportScheduler` managing interval, retention window, and SAF folder URI; keeps last K backups via `findFilesToPrune`. Verified via `AutoExportSchedulerTest` (3/3 pass in `:core`).
[x] Item 6: Rule-Based Offline Quick Add (Blueprint 41 §3.6, Blueprint 90 §3.3 Item 6, Roadmap P1.1 Item 6, D-174) — Built deterministic pure-Kotlin `RuleBasedQuickAdd` extracting title, due time expressions, and alarm tiers from commands (`remind me at/in`, `todo:`, `set alarm`); wired into `ChatController` to immediately create nodes and arm Android alarms locally when offline with zero LLM/network requirement. Verified via `RuleBasedQuickAddTest` (8/8 pass in `:core`) and `OfflineQuickAddIntegrationTest` (3/3 pass in `:core`).
[x] Item 7: Share Target & Home Screen Widget Data Source (Blueprint 50 §241, Roadmap v1.1 Item 7, D-173) — Added `ACTION_SEND` (`text/plain`) intent filter to `MainActivity` in `AndroidManifest.xml` routing to composer draft. Built pure Kotlin `WidgetDataSource` in `:core` returning `WidgetSnapshot` of priority tasks, overdue flags, and pending alarms count with zero Android framework coupling. Verified via `WidgetDataSourceTest` in `:core`.
[x] Item 8: Calendar-Grid & Board-View Queries (Blueprint 51 §50/§199, Roadmap v1.1 Item 8, D-172) — Implemented `getCalendarBuckets(startMs, endMs)` grouping due tasks by dayKey, and `getBoardViewNodes(limitPerColumn)` grouping by "todo", "in_progress", and "done" across `Storage`, `SharedFakeStorage`, and `AndroidStorage`. Verified via `GraphNeighborhoodAndCalendarTest` (4/4 pass in `:core`).
[x] Item 9: Graph Neighborhood 1-2 Hop Traversal (Blueprint 13 §3.7, Roadmap v1.1 Item 9, D-172) — Implemented `getGraphNeighborhood(nodeId, maxHops, cap)` with BFS cycle detection and fan-out capping across incoming and outgoing edges in `Storage`, `SharedFakeStorage`, and `AndroidStorage`. Verified via `GraphNeighborhoodAndCalendarTest` (4/4 pass in `:core`).
[x] Item 10: Template Language Packs & "What's New" Bundled Card (Blueprint 41 §3.7, Blueprint 90 §3.3 Item 9, Roadmap P1.1 Item 10, D-175) — Implemented `TemplatePack`, `TemplatePackRegistry`, and localized `SpanishTemplatePack` supporting all 8 triggers and 5 persona tones with automatic fallback to English; built `WhatsNewCatalog` and wired automatic "What's New in v1.1" upgrade card into `ChatController.loadInitialState()`. Verified via `TemplateLanguagePacksTest` (5/5 pass) and `WhatsNewCardTest` (3/3 pass).
[x] Item 11: On-Device Embedder Runtime & EmbeddingGemma 2 Staging (Blueprint 21 §3.1, Roadmap v1.1 Item 11, D-170) — Sourced and staged `models/embeddinggemma-2-text-270m.litertlm` (157 MB); implemented `LiteRtEmbedder` in `:app` using `com.google.ai.edge.litertlm:litertlm-android:0.16.1` with Matryoshka 256-dimension truncation and signed int8 quantization; bumped DB schema to Version 8 with `embedding` table and `idx_embedding_owner` index. Verified via `LiteRtEmbedderTest` (3/3 pass in `:app`) and `DatabaseMigrationTest` (connected).
[x] Item 12: Hybrid Retrieval with RRF & Digest Generator (Blueprint 21 §3.5 & §3.7, Roadmap v1.1 Item 12, D-170) — Built `HybridRetriever` in `:core` fusing SQLite FTS5 BM25 and vector cosine similarity via Reciprocal Rank Fusion ($k=60$) with status and temporal multipliers; built deterministic plain-code `DigestGenerator` producing day, week, and month summaries of completed tasks, open loops, and timeline highlights. Verified via `HybridRetrieverTest` (5/5 pass in `:core`) and `DigestGeneratorTest` (4/4 pass in `:core`).
[x] Offline Voice Pipeline Wiring (VAD + Zipformer STT + Kokoro TTS, Blueprint 60, D-164) — Integrated `sherpa-onnx:2.0.1` AAR in `:app`; implemented `SherpaVoiceEngine` and `VoiceModelPaths` for Silero VAD, streaming Zipformer transducer ASR, and Kokoro TTS; `cleanTextForSpeech` text sanitization; `AudioTrack` PCM float playback; unit verified (`SherpaVoiceEngineTest` 5/5 pass) and verified on physical device `moto g73 5G - Android 14` via `SherpaVoiceEngineDeviceTest`.
[x] Multi-Target Fallback Chain in ChatController (Blueprint 40, D-165) — Dynamic `chain: List<Target>` supporting primary and fallback provider endpoints, keys, and RPM limits; settings in `SettingsCatalog.kt`; unit verified via `ProviderFallbackChainTest` in `:core`.

## Adversarial Audit & Titanium Remediation Punch-List (2026-11-11 02:46 IST)
[x] Multi-Target Fallback Frankenstein Stream Parsing: Backward envelope scan in `EnvelopeParser` and last reply regex extraction in `ChatController` prevents partial failover corruption. Verified via `ProviderFallbackChainTest` (2/2 pass).
[x] Outbox Drain UI Race & Loading State: `ChatController.drainQueuedTurns()` flags `isChatLoading = true` and acquires `sendMutex`, disabling UI send button and preventing stale UI refreshes during in-flight drain. Verified via `OfflineQueueTest` (7/7 pass).
[x] Direct-Boot Post-Unlock Duplicate Missed Notification: `DirectBootAlarmStore` records fired alarms in DE `direct_boot_fired` table; `BootReceiver` and `DirectBootReconciler` reconcile fired records with CE storage post-unlock before reconciler/sweeper run, retiring pending reminders and suppressing duplicate alerts; enabled WAL and singleton open helper. Verified via `DirectBootReconcilerTest` (2/2 pass) and `DirectBootSafetyNetTest`.
[x] RateLimiter Monotonic Clock & Cooldown Sanity: Monotonic clock (`SystemClock.elapsedRealtime()`) isolates sliding window RPM limit from wall-clock shifts; 1-hour sanity ceiling (`MAX_COOLDOWN_MS = 3600_000L`) clamps persisted 429 cooldowns and automatically purges corrupted future timestamps. Verified via `RateLimiterTest` (3/3 pass).
[x] Avoid `INSERT OR REPLACE` Column Wipes in `AndroidStorage.kt`: Converted `saveSoulFact` and `saveReliabilityState` to use parameterized `UPDATE` with fallback `INSERT`, preserving metadata columns (`attrs`, `pinned_core`, `valid_from`, `valid_to`, `last_force_stop_detected`). Verified via `AndroidStorageTest`.
[x] Prompt-Cache Order Alignment in ContextBuilder (Blueprint 20 §3.2): Static components (tool instructions, system rules, Soul facts, active nodes) precede dynamic temporal components (`Now: $nowStr`, checkin facts, pending clarifications), maximizing KV prompt cache prefix reuse across turns. Verified via `ContextBuilderTest`.
[x] Expose Trash & Erase in `MemoryScreen` (Blueprint 51 §3): Added `Trash (${state.trashNodes.size})` section with Restore and permanent Erase buttons, plus Erase button on Soul facts in `MainActivity.kt`.
[x] On-Device Embedder Runtime (`.litertlm`): Sourced and staged `models/embeddinggemma-2-text-270m.litertlm` (157 MB); integrated `com.google.ai.edge.litertlm:litertlm-android:0.16.1`; implemented `LiteRtEmbedder` in `:app` implementing `Embedder`, supporting Matryoshka 256-dimension truncation and int8 quantization. Verified via `LiteRtEmbedderTest` (3/3 pass).
[x] Repo Hygiene: Remove `current_screen.xml`, `provider_screen.xml`, `provider_screen2.xml` and add `/*.xml` to `.gitignore`.
[x] TB-1 (ID Collisions): Removed all `.take(6)` and `.take(8)` on `UUID.randomUUID()` across `Gateway.kt`, `ChatController.kt`, `AlarmReceiver.kt`, `ReliabilityManager.kt`, and `DayRollover.kt`. Verified via `TitaniumPunchListTest.testTB1_IdsUseFullUUIDEntropy`.
[x] TB-2 (Outbox Claim Bug): Added `storage.claimOutbox(id, nextTryAt, now)` via `UPDATE outbox SET next_try_at = ?, updated_at = ? WHERE id = ?` in `Storage.kt`, `AndroidStorage.kt`, and `SharedFakeStorage.kt`. Verified via `TitaniumPunchListTest.testTB2_ClaimOutboxAdvancesNextTryAt`.
[x] TB-3 (Outbox Drain on Tool-Only Reply & Batch Isolation): Call `markBatchAnswered(batchIds)` when `hasCommitted && batchIds.isNotEmpty()`; pass claimed `ids` into `handleSendMessage` to prevent undue jobs from being dropped; prevent synthetic batch instructions from leaking into `raw_message`. Verified via `TitaniumPunchListTest.testTB3_BatchDrain_ToolOnlyReply_MarksBatchAnswered`, `testTB3_OfflineBatchDoesNotDropUndueOutboxJobs`, and `testTB3_OfflineBatchInstructionNeverInsertedIntoRawMessage`.
[x] TB-4 (Import Live-DB Rebind): Re-initialize live DB helper and rebind `MineApp.sharedStorage` and `AndroidStorage` after file swap/restore in `AndroidExportManager.kt`; reuse active storage during alarm reconcile rather than opening/closing redundant open helpers; mark `AndroidStorage.dbHelper` `@Volatile` and refresh `deviceId` on rebind.
[x] TB-5 (Unify System Prompt): Tool instructions and `PersonaEngine` system message unified into `ContextBuilder`'s single system prompt; reads `provider.rpm_default` setting. Verified via `TitaniumPunchListTest.testTB5_ExactlyOneSystemMessageEmitted`.
[x] TB-6 (Close Fallback DB Helpers): Wrapped fallback DB instances in `try { ... } finally { db.close() }` in `AlarmReceiver.kt` and `BootReceiver.kt`.
[x] Feature Gap 1: AlarmReceiver fire-time guards (suppress on `done`/`cancelled`/`paused`/`archived` with `outcome = "suppressed"`; transform `start` -> `check` on `in_progress`). Tested via `AlarmReceiverGuardTest` and `AlarmReceiverTest`.
[x] Feature Gap 2: Erase (permanent content scrub of nodes, facts, reminders, edges, and `raw_event` tombstones) and 30-day Trash query/restore in `Storage`, `AndroidStorage`, `SharedFakeStorage`, `Gateway`, `ChatContract`, and `ChatController`. Verified via `TitaniumPunchListTest.testFeatureGap2_TrashAndErase` and `testSoulAutoAccept_Suppression_AndErase`.
[x] Feature Gap 3: Persist RateLimiter 429 cooldown state across process death in `app_meta` via `StorageRateLimitPersistence` (Gate `X-07`); cache non-cooldown zero values in memory to eliminate redundant SQLite reads. Verified via `TitaniumPunchListTest.testFeatureGap3_RateLimiter429SurvivesProcessDeath`.
[x] Connected Suite DB Isolation & Deep-Link Robustness: Fixed `StorageTest.kt:24` deleting production `mine_encrypted.db` under the live app process (isolated to `mine_storage_test.db`); made `MainActivity.onNewIntent` public for singleTop warm-start intent dispatch; increased polling timeout to 20s. Verified 115/115 connected tests pass on `moto g73 5G`.

## Blockers
[x] T1 Provider endpoint: saving strips /chat/completions but the transport posts as-is -> 404. Test: save provider, assert request URL.
[x] T2 Import: DB swap runs in finally, so a failed import overwrites live DB. Swap only after validated commit; tampered/truncated file leaves live DB unchanged. Test it.
[x] T3 Reminder id scheme half-migrated (r_<id> vs rem_...). Look up reminders by nodeId everywhere (confirm_change, undo); CREATE-with-time auto-reminder vs schedule_reminder must not double-arm. Tests: chip-cancel removes alarm; undo after reschedule.
[x] T4 Alarm registry treated as truth; force-stop loses alarms; reconcile not run at startup. Run reconcile at start/boot/time change; treat registry as a hint.
[x] T5 Export: hardcoded passphrase "password123", API keys always included, file in cacheDir, no picker. Build passphrase dialog + SAF picker or hide export.
## Important
[x] T6 Receipts: lifecycle, persist, render next to message, show failures; chip-confirmed changes need receipts; stop storing model "Done!" text.
[x] T7 Ambiguity chips show node ids; carry titles and due times.
[x] T8 Mixed commit+error turn hides the error from the user.
[x] T9 getUrgentNodes ORDER BY due_at puts NULLs first; fix + real-DB test.
[x] T10 Loop-limit branch re-inserts botId (PK violation); "Loop limit reached" fires wrongly.
[x] T11 Remove polling coroutine in AndroidAlarmScheduler (while(isActive) delay(100)).
[x] T12 MainActivity opens exact-alarm settings every launch; not needed for setAlarmClock.
[x] T13 Sweeper may log same missed reminder twice; run on start/boot/periodic.
[x] T14 Soul facts: proposed never promoted; add accept/reject path and inject confirmed facts into context.
[x] T15 Stop button in UI; remove dead ScheduleIn action.
[x] T16 ChatScreen: imePadding, auto-scroll.
[x] T17 Chunked AES stream edge case: footer read before final-flag chunk; ChunkedAesInputStream.read can return 0.
## Housekeeping
[x] T18 Real GPLv3 LICENSE text; delete stray file "a"; .idea device IP; update docs/ui-contract.md.
[x] T19 Release (R8) build smoke test; proguard keep rules for Node, Reminder, SoulFact.
[x] Database trigger upgrades: MineDatabaseCallback.onUpgrade only runs createTriggers with CREATE TRIGGER IF NOT EXISTS; updated trigger bodies do not apply to existing databases without DROP TRIGGER IF EXISTS. **Done — this is the schema-repair item tracked as "T19 (schema-repair sense)" at line 155** (distinct from "T19 Release (R8)" at line 24). Device-verified 2026-11-08: RED `CONNECTED GATE: FAIL - 2 test(s), 1 failed` with the DROP loop removed, GREEN `CONNECTED GATE: PASS - 2 test(s), 0 failed, 0 skipped (source: xml)`.
## Backend needed before UI (see UI spec E6)
[x] T20 Storage queries: day page by day_key, heat-map counts, reminder dates per month, Home priority list, structured chat items.
[x] T-A DateResolver 24h + ambiguity chips (D-103)
[x] T-B getActiveNodes paging + ContextBuilder budget + stale->Inbox (D-104)
[x] T-C Alarm tiers: Alarm (setAlarmClock) vs Gentle; tier stored on the reminder; icon disclosure text exposed to UI (D-105) [code + unit-verified; ALARM-tier status-bar icon proven by screenshots (Pair C, 252 px vs 197 px; D-105x 186 px vs 242 px) and **closed by the user by eye 2026-11-08**; Gentle half captured (armed `setAndAllowWhileIdle` alarm + `visibleState=HIDDEN`) — see D-105 at line 82 and `DECISIONS.md:14`]
[x] T-D New edge type follow_up: migration + migration test + blueprint 13 patch + UiAction/Storage support (D-106)
[x] T-E Calendar queries: day exists with messages, reminder dates per month, heat counts per day, reminders for a day (tooltip) [unit-verified only]
[x] T-F Quote slots: table quote_slot(slot, day_key, text, generated_at, state_hash, source=preset|live), preset pool of generic quotes per slot, generation job (see Part 3, Home), setting flags [unit-verified only]

## Remediation Tasks (Session 1 Review)
[x] Architectural Logic Fix 1 (Item 2): Time chip pre-validation & untitled/label payload preservation (D-110, D-112): Gateway missing-title and duplicate checks run before NeedsClarification proposal generation; untitled and label preserved in ProposalPayload and applied on chip confirm [unit-verified]
[x] Architectural Logic Fix 2 (Item 3): RESCHEDULE blank/unusable time fast-fail: Gateway propose_change returns immediate ToolResult.Error("To when?") before candidate resolution or mutation [unit-verified]
[x] Architectural Logic Fix 3 (Item 1): Gentle reminders RTC_WAKEUP & disclosure: AndroidAlarmScheduler uses AlarmManager.RTC_WAKEUP, AlarmReceiver sets CATEGORY_ALARM/CATEGORY_REMINDER, alarmDisclosureText updated with Doze delay disclosure, AlarmSelfTest verifies gentle firing [unit + compile verified]
[x] Architectural Logic Fix 4 (Item 4): Resolver auto-cancel threshold & exact match preference: auto-commit threshold for CANCEL/COMPLETE raised to 0.80 (returns Ambiguous chip below 0.80), exact normalized title match preferred when multiple items contain hint [unit-verified]
[x] R1 Reschedule/cancel/complete after ambiguity (D-110, D-111): DB v5 proposal payload column, ProposalPayload model, RESCHEDULE null time in resolver, destination time in proposal payload, UPDATE/PAUSE/RESUME unsupported error, handleConfirmChange with target check & reminder tier preservation, prompt update, tests [unit + compile verified]
[x] R11 Compound duration parsing, date prompt enforcement, and untitled alarm fallbacks (D-112): parseDuration in DateResolver for multi-unit & seconds expressions, copy user due_text rule in prompt, untitled=true & label handling in Gateway CREATE with formatted fallback title and duplicate-title bypass, reviewer hygiene applied, TDD tests [unit + connected verified]
[x] R2 Candidate selection broken by 100-item default (T-B regression): limit required on getActiveNodes, page all active nodes up to 5000 in resolver, findActiveNodeByTitle for CREATE dedupe, getNodesDueBetween/getOverdueNodes for CheckinBuilder, getRankedCandidates per tier excluding stale in SQL for ContextBuilder, contract tests [unit + connected verified, approved]
[x] R3 Alarm truth, permission and silent failures (D-102, D-114): remove SCHEDULE_EXACT_ALARM from manifest & assertion, AlarmScheduler.schedule returns Armed/Failed and writes reliability/UiState, core AlarmReconciler(force: Boolean), AlarmReceiver Missed prefix on EXTRA_MISSED, fix AlarmSelfTest without early return and test nextAlarmClock, reviewer hardening applied [unit + connected verified on moto g73 5G, approved]
[x] R3b Session 2 Correction, Re-Verification, and Reliability State Hardening: Part 1 sections B, C, D, E fixes; clean-install connected run (31/31 passed on moto g73 5G); evidence files; STATE/HANDOFF honest rewrite; reviewer & blueprint-checker approved [clean-installed on moto g73 5G, approved]
[x] R4 Unreachable features: stale items and time chips (T-A, T-B): UiState.staleItems + KeepStale/CancelStale actions, Gateway uses resolve() and returns NeedsTime with proposal kind="time" and formatted chips, handleConfirmChange for time chips with undo, DateResolver night/12 edge cases and weekday names. [unit + connected verified on moto g73 5G]
[x] R5 Export/import hardening (security): ChunkedAesInputStream chunk length 16..chunkSize+16 check, Argon2 KDF bounds, table & column whitelist from current schema, configurable liveDbName, post-import AlarmReconciler call. [unit + connected verified on moto g73 5G]
[x] R6 Gentle tier is a dead end (T-C): propose_change tier argument (alarm|gentle), CREATE honours it, RESCHEDULE and confirm path preserve existing tier, time-chip payloads carry tier, undo restores tier. [unit + connected verified]
[x] R7 Receipts from operation log (T6): RawEvent causeMsgId, core ReceiptFormatter from raw_event with device time format, Storage.getRecentEvents(limit), UiState.receipts built from events with 24h undoValid and causeMsgId linkage. [unit + connected verified on moto g73 5G]
[x] R8 Quote slots live wiring (T-F, D-108, D-109): slot boundaries (MORNING 5..11, AFTERNOON 12..16, EVENING 17..20, NIGHT 21..4) and prepare hours (4, 11, 16, 20), regen rule (first live is regen 0, max 2 regens with state_hash changed), counts-only prompt, UiState.homeQuote, QuoteManager.onHomeOpened single entry, prepare_next_quote_early setting, rethrow CancellationException. [unit + connected verified on moto g73 5G, approved]
[x] R9 Privacy and injection: <data>...</data> delimiters for tool results and memory with escaping, sanitise titles/statements (collapse newlines, replace |, cap 80 chars), SoulFact/Node localOnly and sensitive fields, sensitive categories forced to proposed/sensitive=1/local_only=1, request capture test. [unit + connected verified on moto g73 5G, approved]
[x] R10 Smaller correctness items (R10g re-verification reopened in current batch):
    [x] R10a Day rollover single source of truth (day_rule effective_from per blueprint 50 s3.13) [unit + connected verified on moto g73 5G, approved]
    [x] R10b Stop during streaming null check before persisting [Interrupted] to raw_message [unit-verified, approved]
    [x] R10c follow_up node existence validation, atomic node+reminder+edge create, CREATE undo soft-deletes edge, AddFollowUp/RemoveFollowUp validation (no self-loop/duplicate, cycle check) with undo receipts [unit-verified, approved]
    [x] R10d getStaleNodes injected now parameter required (no default System.currentTimeMillis()) [unit-verified, approved]
    [x] R10e PresetQuotes Math.floorMod for slot index
    [x] R10f Weekday/vocabulary gaps from P1-B 14 in DateResolver [unit-verified, approved]
    [x] R10g Minified release APK test on physical phone (Nov 5 `r10g-evidence.md` superseded 2026-11-06 by `r10g-fresh-evidence.md` — fresh clean-install run on current code, 4/4 capabilities PASS)
    [x] R10h CheckinBuilder query scaling & stale exclusion: getNodesDueBetween/getOverdueNodes limit=500 cap removal/pagination and exclude stale items consistent with ContextBuilder
    [x] R10i Pinned/severity/priority persistence & getNode reading: wire into Gateway CREATE, getNode SQL query, and undo snapshot equality
    [x] R10j Chat history search indexing: populate msg_chunk_fts on message insert so searchMemoryFts searches conversation history [unit-verified, reviewed; connected-verified 2026-11-06 via testAndroidStorage_MsgChunkFts_SearchAndRedact in the 53/53 clean-install run]
    [x] R10k Prompt context budgeting: add token/char cap on Soul facts and open proposals in ContextBuilder.buildPack
    [x] R10l SharedFakeStorage keyset pagination parity: do not reset to head when cursor ID is absent
[x] R12 Turn lifecycle and confirm-path concurrency (findings A-01, A-04, A-09): atomic proposal CAS in Storage/AndroidStorage/SharedFakeStorage, Gateway handleConfirmChange pre-validation & single-winner CAS, accept paused nodes, terminal failure proposal consumption, ChatController currentBotId interruption isolation [unit-verified, live-endpoint verified, approved]
[x] R12c Corrections only: Items 1-8 complete (Item 1 Rollback fix; Item 2 Atomicity analysis; Item 3 Numbers reconciliation; Item 4 Decisions D-116/D-117/D-102b; Item 5 USE_EXACT_ALARM proof; Item 6 Doc drift & redaction; Item 7 server.js removal; Item 8 Test-auditor escape analysis) [approved]
[x] R12d Corrections: Transactional CAS inside effect & Guarded Rollback: D-118 in-transaction CAS, guarded rollback reopenProposal, strict expiry parity, failing-first revert-proof tests [approved; counts superseded 2026-11-06: 242 core, 9 app, 53 connected clean-install — see evidence-summary.md]

## Current batch (2026-11-06, post-R12d doc-truth + Part B TDD)
[x] A1: Test recount table + raw evidence + clean-install connected run (242 core / 9 app / 53 connected; evidence-summary.md rewritten)
[x] A2: Doc drift (HANDOFF title, STATE, TASKS, ui-contract 5s)
[x] A3: DECISIONS D-102 original text restored + D-117 Rejected correction (committed 5ee5eaa)
[x] A4: test_live_models.py supplementary; test_live_mistral.py deleted (committed d13153a)
[x] A5: D-114..D-117 pack numbering note (committed 5ee5eaa)
[x] B1: ContextBuilder proposal option titles (TDD) [committed 1194119]
[x] B2: Expire/cap transientReceipts (TDD) [impl in 3d42572/a3764f2; test committed d161ba0]
[x] B3: Unify ReliabilityIssue JSON + plain schedulingError (TDD) [committed a3764f2]
[x] B4: Rebuild msg_chunk after import (TDD) [committed bde78fd]
[x] B5: BootReceiver action filter + exported report — BootReceiverIgnoreTest 1/1 PASS on device; exported=true + 4-action filter confirmed from installed APK compiled manifest (aapt2) + device dumpsys registration; evidence b5-evidence.md + b5-manifest-dump.txt + b5-receiver-dump.txt; D-122 recorded [committed d359a7b; DECISIONS portion in 5ee5eaa]
[x] B6: Crash-window test + design sketch (b) — B6CrashWindowTest 2/2 (hard-kill window characterization + reachable near-match dedupe pair proof), core 249/249; evidence b6-crash-window.md + b6-test-run.txt + b6-core-run.txt; option (a)/(b) NOT picked, no DECISIONS.md change
[x] Reviewer + test-auditor reports on Part B changes — reviewer APPROVE (with notes, 0 blocking; 4 IMPORTANT follow-ups: ContextBuilder proposal-budget crowding, BootReceiverIgnoreTest flake hardening, B6 planned-obsolescence discipline, rebuildMsgChunks rule dedup); test-auditor PASS with notes (0 vacuous assertions; top gaps: B5 validActions coverage 1/4, B3 legacy codec branches 0 coverage, B1 budget interaction untested, B4 redact-after-import/re-import untested, B2 LRU/boundary, B6 on-device durability premise); reports partb-reviewer-report.md + partb-test-audit-report.md
[x] R10g: Clean-install minified release APK device run (fresh, on current code) — 4/4 capabilities PASS on build `BUILD SUCCESSFUL in 5m 34s`, clean install `firstInstallTime == lastUpdateTime == 2026-11-06 15:06:40`, `versionName=1.0.0`, no DEBUGGABLE. Evidence: `docs/agent/evidence/r10g-fresh-evidence.md` (supersedes Nov 5 `r10g-evidence.md`). Two defects recorded as observations: O-1 CREATE silently fails for `set alarm ...` phrasing; O-2 provider fields append instead of replace.
[x] D-105: Status-bar alarm icon screenshots (fresh, by-eye user check) — **CLOSED 2026-11-08 by user verdict:** "it neat and cleanly visible that the only difference is the alarm icon....in the armed.png it is visible and in the nothing.png it is not visible" (`d105x-armed-statusbar-crop.png` vs `d105x-nothing-armed-crop.png`). **ALARM half evidenced on a contamination-free Pair C**: `d105-clean-alarm-tier.png` (`visibleState=ICON`, container `678,30-930,90` = 252 px) vs `d105-clean-no-alarm.png` (`visibleState=HIDDEN`, blank `Next alarm clock information`, container `733,30-930,90` = 197 px); 55 px delta reproduced across two sessions (295→240, 252→197). Earlier Pair A/B retained but their "absent" half could not rule out the user's own `com.google.android.deskclock` alarms holding a global `setAlarmClock`. **GENTLE half CAPTURED 2026-11-08** (device `moto g73 5G - 14`, debug build): `AlarmSelfTest.testAlarmClock_NextAlarmClockVerification` with `d105GentleHoldMs=90000` + host `d105-gentle-capture.sh`. Armed GENTLE alarm in `d105-gentle-alarms-dump.txt` (`*walarm*`, `window=+1m29s998ms`, `flags=0x20`, no `Alarm clock:` block, `origWhen` = test's now+120 s; the dump is filtered and does **not** show the `Next alarm clock information` header — that claim is not evidenced by it); SystemUI `slot='alarm_clock'` = `visibleState=HIDDEN` in both samples (`d105-gentle-systemui.txt`, `-2.txt`); screenshot `d105-gentle-pending.png` (dark theme — the Pair C light-glyph scan does not apply). Same-session `AlarmSelfTest` gate `CONNECTED GATE: PASS - 3 test(s), 0 failed, 0 skipped` (`build/tmp/d105-gentle-run3.log`). By-eye crops: `d105-gentle-statusbar-crop.png` (3×, x700–1080), `d105-gentle-statusbar-left-crop.png` (2×, x0–400). Report `d105-evidence-fresh.md`. **NOT marked final — user checks by eye.** **2026-11-08 (later) D-105x:** the user's by-eye report was of the *in-app Reminders screen*, not the status bar (`tiered.png`/`cleanup.png` are `RemindersScreen` frames from `MainActivity.kt:283-321`; neither filename exists in `evidence/`). The self-test icon lives 5 s (`fireAt = now + 5000L`), so a 5 s/10 s/1 min/5 min manual comparison cannot see it. Re-derived in one session with Mine **uninstalled** (`pm list packages | grep -i anchor` empty) using a system `SET_ALARM` `setAlarmClock`, since `slot='alarm_clock'` is app-agnostic: nothing armed `HIDDEN`/`749,30-935,90` = **186 px**; armed `ICON`/`693,30-935,90` = **242 px**; deskclock 2 pm `ICON`/241 px; second `SET_ALARM` 241 px — **third reproduction of the 55-56 px invariant**. Pixel differential: bright-column runs `[(89,234),(317,480),(533,716)]` armed vs `[(317,480),(533,716)]` nothing — the `(89,234)` run is a clock face present only when armed; the two right-hand runs are byte-identical. Files `d105x-*.png` (7). **The user's Gentle observation is confirmed correct** (`visibleState=HIDDEN`, no glyph — Gentle never registers an alarm clock). Does **not** prove the self test specifically (Mine was uninstalled; Pair C-B covers that) and does **not** make the icon a Mine-only signal.
[x] Final: HANDOFF block + 03_CURRENT_TASK.md + commits (committed 0f2c18f — 146 files; HANDOFF.md, 03_CURRENT_TASK.md, STATE.md, TASKS.md, LEARNINGS.md +5, evidence)
[x] D-124: AlarmSelfTest status -1 diagnosis + 20x failure rate — **closed**. 0/20 failures, 0 stale archives, green by XML and proto in all 20; `gradleExit: 1` in all 20 (D-123 reconfirmed). Report `docs/agent/evidence/d124-loop-v2-report.md`; v1 loop marked SUPERSEDED. Receiver change + `reminder_fire` rows recorded as D-124.
[x] #131: AlarmSelfTest ALARM-tier flake — **closed as mitigated, unproven** (D-125). No reproduction exists; the widened window is retained on measured fire-latency grounds only. Reopen only with a real failure carrying `reminder_fire` rows.
[x] Gate gap: `connected-results-gate.py` now falls back to `results_dir/<device>/test-result.pb` when the top-level proto is absent, reading one copy only (D-125). Fixtures: device-only green PASS, device-only failing FAIL, both-copies 3 tests not 6, empty dir FAIL.

## Hardening batch (2026-11-07, audit findings H1-H4)
[x] H3: ContextBuilder drops newest user message at 3000-char budget — newest message always included (`isNewest` bypass); 2 TDD tests in `ContextBuilderTest.kt`; core 267/0.
[x] H2: local_only titles leak via proposal option titles — filter moved into `Storage.getAllActiveNodesPaged` so every caller (incl. the Ambiguous→ProposalOption path) is safe; `H2LocalOnlyLeakTest` 3/3 (leak, resolver non-match, ordinary-node guard).
[x] H4: second missed reminder swallowed by dedupe — `ReliabilityManager.runSweeper` now dedupes on the fire instance (`getReminderFire(...)?.scheduledFor != fireAtMillis`) instead of `(reminderId, outcome)`; reminder ids are `r_<nodeId>`, so a rescheduled node missed twice was silently swallowed. Failing-first at `ReliabilityManagerTest.kt:63`; 2 new tests (distinct miss swept, same instance still deduped).
[x] H1: API key in release BuildConfig — `LIVE_*` fields moved from `defaultConfig` to `buildTypes { debug { … } }`. **R8 elimination proven, not assumed**: a temporary live reference to `BuildConfig.LIVE_API_KEY` put the key in `classes.dex` (1 hit); without it, 0 hits. The previously "clean" APK was an accident of minification. Release `BuildConfig.java` now has no `LIVE_*`; release APK dex scan 0 hits for key/`LIVE_*`/`mistral`; guard test `BuildConfigCredentialScopeTest` (debug half). Evidence: `docs/agent/work/h1-api-key-scope.md`. Residual: key remains in debug artifacts and `local.properties` by design.

## Gate hardening (2026-11-07, discovered while starting #130)
[x] G1: `connectedDebugAndroidTestVerify` failed open — it declared no inputs, so it was UP-TO-DATE
    after its first run and re-printed a stale PASS. Observed: 5 testcases / 1 `<failure>` on disk
    while the task said `UP-TO-DATE` / exit 0 and `gate.json` still held `tests: 3, failures: 0`;
    the same script by hand on the same dir said `FAIL - 5 test(s), 1 failed`. Fix: `inputs.dir(resultsDir)`.
    Failing-first: green fixture PASS → UP-TO-DATE → XML swapped for a failing one → re-runs and FAILS.
    Evidence `docs/agent/work/gate-fail-open.md`; D-127.
[x] G2: Connected-test failures were undiagnosable from their artifacts. Two independent drop points,
    both in `gradle/connected-results-gate.py`: `parse_xml` threw away the `<failure>`/`<error>` body
    (it returned counts and names only), and `parse_proto` never decoded `TestResult.error` (field 3;
    `Error { error_message = 1; error_type = 2; stack_trace = 3 }` per `test-result-proto-1.0.1.jar`).
    So a red run printed `FAILED <name>` and nothing else on **either** route — including the D-123
    route where the XML is truncated and the proto is the only readable copy. Fixed: `parse_xml`
    returns a 6th `failure_details` value; `parse_proto` decodes field 3 and falls back to
    `stack_trace` when `error_message` is blank; the report gains `failureDetails` plus a note
    counting message-less failures; the FAIL branch prints each failing test's message indented, or
    `(no failure message recorded in the <source>)` when UTP genuinely recorded nothing. Fixtures
    moved from `scripts/tmp_gate_fixture.py` into `gradle/test_connected_results_gate.py` (4 cases:
    xml route, proto route, empty body, green) and wired into `:app:check` as
    `connectedGateFixtures` — a gate nobody tests is how the message got dropped. [RED probes, both
    from reverting the fix: (a) message printing reverted → `G2 gate fixtures: 1/4`, the 3 message
    cases fail, stdout shows `FAILED …` with no text — the original defect verbatim; (b) proto
    `Error` parsing disabled → `3/4`, only `proto_failure_message_reaches_stdout_and_report` fails.
    GREEN: `4/4`, `./gradlew :app:connectedGateFixtures` `BUILD SUCCESSFUL`; `:app:check`
    `BUILD SUCCESSFUL in 1m 18s` with `G2 gate fixtures: 4/4 passed` in the log; verdict regression
    `scripts/tmp_gate_fixture.py` `0/4` failures; real artifacts still
    `CONNECTED GATE: PASS - 83 test(s), 0 failed, 0 skipped (source: xml)` and `gate.json` now
    carries `"failureDetails": []`.] **Not proven:** that UTP populates field 3 on a real failure —
    the green proto has no `Error` on any of its 83 results (as the schema says it should not), and
    the original red artifact is gone. The proto route is pinned against a synthetic proto built to
    the schema, not against a captured UTP failure.

## v1 finish (2026-11-07, observations O-1/O-2/O-3 + B5)
[x] O-2: Provider fields appended instead of replaced — root cause was a `key()` on `ProviderScreen`
    remounting it mid-edit; removed, and the screen re-seeds from `state` via `LaunchedEffect`.
    [ProviderScreenTest green; connected-verified]
[x] B5 (export/import UI): `BackupScreen.kt` (SAF pickers + temp-file copy; all flow rules stay in
    `ExportController`), new Backup tab in `MainActivity`, `PassphraseDialog` (internal, uses the
    controller's own `MIN_PASSPHRASE_LENGTH`), suspending `runExport`/`runImport`/`runVerify` +
    `reportFailure` in `ExportController` so the caller never polls `state`. **Defect fixed while
    wiring:** `MineApp` built `AndroidExportManager` with no `scheduler`, so the post-import
    reconcile was skipped and an import left the OLD alarms armed for rows the user no longer had.
    Tests: `ExportControllerTest` 11 (4 new), `BackupScreenTest` 5 on device. [unit + connected verified]

## Titanium hardening (plan: docs/agent/work/titanium-hardening-plan.md)
[x] T-01 `updateNodeAndCommit` UPDATE omitted `type`/`title`/`local_only`; real DB dropped the mutation while the fake replaced the whole object. [RED: `ComparisonFailure: title must persist…`; GREEN on device]
[x] T-02 `undoChangeAndCommit` omitted the same three columns (this is R-04). [RED: `ComparisonFailure: rename must land before undo…`; GREEN on device]
[x] D-03 `getStaleNodes` had no `local_only` filter; the fake did. [RED: `local_only node must not leak through getStaleNodes`; GREEN on device]
[x] R-05 Zero-row UPDATE still wrote a `raw_event` → receipt for a no-op. Now `executeUpdateDelete()` count guard; throw rolls back the event. [RED: `update of a missing node must fail rather than report success`; GREEN on device]
[x] H-01 R-01 Overdue reminders filtered out of reconcile (`AlarmReconciler.kt:44`) — never re-armed, never reported. Now emits `ScheduleResult.Overdue`, cancels the stale registration, dedupes on the fire instance against the sweeper's `missed` row, and surfaces via `UiState.missedReminders` → Reminders screen. [RED: `Unresolved reference 'Overdue'`; then `Unresolved reference 'missedReminders'`; GREEN: core 284/0, app 10/0]
[x] H-02 R-02 Sweeper only ran at boot/app-open, so a miss while the app stayed closed was never reported. Fixed with a repeating inexact alarm (no new dependency): `BootReceiver.ACTION_SWEEP` + `REQUEST_CODE_SWEEP = 9109` + `SWEEP_INTERVAL_MS = 15 min`, armed by `schedulePeriodicSweep()` via `setInexactRepeating(RTC_WAKEUP, now + interval, interval, …)`; `ACTION_SWEEP` added to `onReceive`'s valid actions (so it re-enters the same reconcile → sweeper → notify → quote path) and to the manifest intent-filter; armed from `MineApp.onCreate`'s startup coroutine and re-armed on every boot/app start (idempotent — same PendingIntent replaces the registration). Observation channel is `sweepsArmed`, same reason as `retriesArmed`: a repeating inexact alarm is invisible to the app and `dumpsys alarm` needs the signature DUMP permission. Test `BootReceiverTest.testH02_Sweeper_IsScheduledPeriodically_AndItsBroadcastSweeps`. [RED (real assertion, not a compile error): with `ACTION_SWEEP` removed from the valid-actions list, `tests="3" failures="1"`, `AssertionError: H-02: the periodic sweep broadcast must report the missed reminder expected:<r_h02_…> but was:<null>` at `BootReceiverTest.kt:143`. GREEN on device 2026-11-08: `BootReceiverTest` 3/3, H-02 case 1.249 s; full suite `CONNECTED GATE: PASS - 83 test(s), 0 failed, 0 skipped`]
[x] H-03 R-03 `BootReceiver` has no `catch`; a Keystore failure skips reconcile+sweeper for the whole boot. Fixed: `onReceive`'s coroutine now has `catch (Exception)` → `recordStorageFailure` (re-opens storage, writes `at_risk` + a `Storage unavailable at boot: …` issue) + `scheduleStorageRetry` (inexact `RTC_WAKEUP`, 15 min, `ACTION_STORAGE_RETRY` re-enters the same valid-actions path). Test `BootReceiverTest.testBootReceiver_StorageFails_StillArmsBoundedRetry` (completes `app.sharedStorage` exceptionally, asserts `retriesArmed` +1 and the recorded issue, restores the deferred in `finally`). [RED: not demonstrated — the catch did not exist, so the
 test had nothing to fail against before the fix; the failure path is proven by the test's own
 assertion that `retriesArmed` increments. GREEN on device 2026-11-07: `BootReceiverTest` 2/2 on
 `moto g73 5G - 14`, including `testBootReceiver_StorageFails_StillArmsBoundedRetry` (1.546 s)]
[x] H-04 R-10 Import copied over the live DB with no `.bak`. **The "blocked on user decision (ship now vs defer with B5)" premise was STALE — B5 shipped, so the import path is live code.** Fixed and **device-verified 2026-11-08** on `moto g73 5G - 14`.
    - Fix (`app/.../export/AndroidExportManager.kt:296-348`): the swap is now `close live` → copy live to `$liveDbName.bak` → copy temp over live → delete stale `-wal`/`-shm` → **re-open the swapped DB and `PRAGMA quick_check`** → on any exception restore the `.bak` and rethrow; the `.bak` is deleted only after the integrity check passes. An old `.bak` from a previous interrupted swap is deleted only immediately before a fresh one is taken.
    - Test (`ExportTest.testImport_SwapFailureRestoresLiveDbFromBak`): injects the failure through a **constructor seam** — `AndroidExportManager(copyFile = …)` defaults to `File.copyTo(overwrite = true)`; the test lets the first copy (live → `.bak`) run for real and throws `IOException` on the second (temp → live), the exact crash window the rollback exists for. Asserts exactly 3 copies ran (backup, failed swap, rollback), the exception surfaced, the live DB is **byte-identical** to the pre-import copy, and `SELECT COUNT(*) FROM raw_message` == 2 after reopening.
    - **File-system injection does not work on a real device** (all three tried, all failed to throw): (1) a *directory* at the live path — `copyTo(overwrite = true)` deletes a directory target recursively, so the copy succeeds; (2) a directory at the `.bak` path — `bakFile.delete()` removes an empty directory before the copy; (3) a `File` subclass — `copyTo` is the `kotlin.io` extension, not a member, so `override fun copyTo` is `NOTHING_TO_OVERRIDE`. The audit's prescribed "inject a `File` copy hook" remedy is not implementable as written; the constructor seam is.
    - **The first test written for this task was not RED.** `testImport_FailureLeavesLiveDbByteIdenticalAndNoStaleBak` (duplicate-primary-key injection) **passed on unfixed code** (8/8) because the duplicate-PK `INSERT` aborts inside the *temp* transaction, strictly before the swap. **It was removed** (it proved nothing about the swap and would have read as coverage).
    - [RED: with the swap reverted to a single `copyTo` (`H04-RED-PROBE`), device reported `AssertionError: The failed copy must be followed by exactly one rollback copy expected:<3> but was:<1>` — one copy, no `.bak`, no rollback. GREEN on device 2026-11-08: `CONNECTED GATE: PASS - 1 test(s), 0 failed, 0 skipped (source: xml)` (`build/tmp/h04-green3.log`, re-confirmed in `build/tmp/h04-t19-green.log`)]
[x] T19 (schema-repair sense — distinct from the completed "T19 Release (R8)" at line 24) An upgrade repaired columns but never triggers or indexes. Every trigger was `CREATE TRIGGER IF NOT EXISTS`, so a device that had already created a trigger kept the **old body forever** — editing the trigger SQL never reached an upgraded install; and `idx_reminder_fire` (the index that makes R-26's `ORDER BY fire_at` cheap) was created in `onCreate` only, so a device upgraded from v1 never got it. Fixed and **device-verified 2026-11-08**.
    - Fix (`app/.../storage/MineDatabaseHelper.kt`): the seven indexes moved into `INDEXES` + `createIndexes(db)`, called from **both** `onCreate` and `onUpgrade`; the three FTS tables moved into `FTS_TABLES`; all 13 triggers are listed in `TRIGGER_NAMES` and **dropped before being recreated** in `createTriggers(db)`, which makes that function authoritative on fresh installs and upgrades alike (it already ran from `onOpen`).
    - Test (`DatabaseMigrationTest.testOnUpgrade_RestoresTriggersAndIndexes`): drops `idx_reminder_fire`, replaces `trg_raw_msg_no_delete` with a stale no-op body, runs `MineDatabaseCallback().onUpgrade(db, 1, 5)`, then asserts the index is back, the trigger body is the current one, and a `DELETE FROM raw_message` is actually refused.
    - [RED: with the `DROP TRIGGER IF EXISTS` loop removed (`T19-RED-PROBE`), device reported `CONNECTED GATE: FAIL - 2 test(s), 1 failed` — `AssertionError: T19: onUpgrade must replace the stale trigger body (got: CREATE TRIGGER trg_raw_msg_no_delete BEFORE DELETE ON raw_message BEGIN SELECT RAISE(ABORT, 'stale body that…`. GREEN on device 2026-11-08: `CONNECTED GATE: PASS - 2 test(s), 0 failed, 0 skipped (source: xml)` (`build/tmp/t19-green.log`; the task's own `BUILD FAILED` there is the AGP 9.4.0 exit-code defect, D-123)]
[x] H-05 R-09 `Committed` with empty undo token (`Gateway.kt:472`). A cancel wrote no event, so
    `""` reached `MainActivity`'s `undoToken != null` check and rendered an Undo button whose only
    outcome was "Undo token not found"; the `ConfirmProposal` handler also dropped `Committed`
    entirely, so the confirmation vanished on the next refresh. Now the handler emits the receipt
    with `undoToken.ifBlank { null }` (cancel only — every other choice is already rebuilt from
    `raw_event`, so adding one would duplicate it). [RED: `testChipConfirmedCancel_HasNoUndoAffordance`
    timed out waiting for the receipt that never arrived; GREEN: R7 8/0, core 285/0, app 10/0]
[x] H-06 R-11 `catch (Exception)` misses `Error`; init hangs forever (`MineApp.kt`). Both the
    `MineApp` startup and `MainViewModel` now catch `Throwable` (rethrow `CancellationException`)
    through `runSettlingStartup`/`startupFailureMessage` (`StartupFailure.kt`), so an `Error` still
    settles both deferreds and the view model shows the banner instead of a blank screen.
    [RED: `StartupFailureTest` could not compile against the missing seam; GREEN: app 13/0, core 286/0.
    The hang itself is proven by `withTimeout` around `await()`, not by a poll loop.]
[x] H-07 R-08 `ChatController` init had no try/catch → blank screen. The init body is now
    `loadInitialState()` behind `catch (Throwable)` (rethrows `CancellationException`), which sets
    `globalError` — the full-screen message `MainActivity` already renders — and clears
    `isChatLoading`. [RED: `testStartupFailure_SurfacesErrorInsteadOfBlankScreen` timed out waiting
    for `globalError`; GREEN: R7 9/0, core 286/0, app 10/0]
[x] H-08 R-12 Cancel deletes the row before cancelling the OS alarm. Row-first left an armed
    alarm with no row when `cancel()` threw, and reconcile could never find it: it only cancels an
    orphan whose *registration* is still recorded, and the same pass deleted the registration. The
    reminder then fired for something the user had cancelled and could no longer see. The handler
    now cancels the OS alarm first, in a `try` that rethrows `CancellationException` and otherwise
    reports `schedulingError` and returns — so a failed cancel leaves row + registration intact and
    the next reconcile retries the orphan. [RED: `testCancelReminder_AlarmCancelThrows_KeepsRowAndRegistration`
    failed with "A failed OS cancel must leave the row so the alarm is still reachable" under a
    surgical row-first revert of only this handler; GREEN: core 287/0, app 13/0]
[x] H-10 R-14 `CheckinBuilder` NPEs on a null `dueAt` (`it.dueAt!!`). Both storages filter nulls
    today, so no such row exists — but the builder is the only thing between a null and a crash of
    every context build. An undated row now degrades to a title-only agenda line. [RED:
    `CheckinBuilderNullDueTest` threw a genuine `NullPointerException` (the fake filters nulls, so
    the row must be injected by overriding `getNodesDueBetween`); GREEN: core 288/0]
[x] H-12 R-16 `StreamEvent.Clear` on every failover wipes streamed text. Clear is the signal that
    empties the consumer's buffer (`ChatController.kt:463`, `QuoteManager.kt:211`), so a provider
    that streamed half an answer and then failed made the user watch text they had already read
    disappear before the fallback's first token. The orchestrator now tracks whether the attempt
    streamed any `TextDelta` and emits Clear only when it did not — a failed attempt is not a
    correction of the previous one. [RED: `FailoverPartialTextTest` got
    `[TextDelta(Partial answer), Clear, TextDelta( and the rest)]`; `ProviderTroubleTest`'s old
    "Should clear partial stream" assertion encoded the defect and was narrowed to assert the
    opposite for streamed text; GREEN: core 290/0]
[x] H-16 R-21 `diffDays` by raw millis mislabels across DST — **not a bug, evidence recorded**. The
    audit assumed a 23-hour day between the two midnights on spring-forward. Probed on this JVM
    (17.0.20.1, tzdata bundled): America/New_York 2027-03-13 00:00 EST and 2027-03-14 00:00 EDT are
    exactly 86_400_000 ms apart, cross-checked independently in Python; `formatChipLabel` returns
    "Tomorrow 9:00 AM" and the fall-back case returns "Tomorrow"/"Mon" correctly. Any zone whose
    transition is at midnight would break the arithmetic, but none of the probed zones do, and the
    existing label tests already pin the DST-adjacent output. No code change; the probe test was
    deleted rather than kept as a tautology.
[x] H-14 R-19 The 0.30 text floor returned `NotFound` for a visible item. The floor ran before
    the single-candidate branch, so a hint that overlapped the *only* candidate below 30% came back
    as `Resolution.NotFound`, which the gateway turns into `ToolResult.NotFound` (`Gateway.kt:1064`)
    — the user is told the item does not exist while looking at it. With exactly one candidate
    there is nothing to disambiguate against, so the branch now runs first and returns the chip
    (`Ambiguous(listOf(top))`) for any non-zero overlap; a zero-overlap candidate still gets
    `NotFound`, because an unrelated hint is not evidence for the item. The floor is unchanged for
    the multi-candidate path. [RED: `ResolverSingleLowMatchChipTest` got `NotFound` for hint
    "quarterly report draft review" against sole candidate "Report" (1/4 tokens = 0.25);
    GREEN: core 292/0, including the pin that a zero-overlap sole candidate stays `NotFound`]
[x] H-13 R-15 Token-level confirmation matched negations. `matchesUserMessage` accepted the
    confirmation if *any* user token appeared in the option title or the choice, so "no, don't set
    the 5 pm one" confirmed the "5:00 PM" chip through the shared token "pm" and the reminder was
    created — the opposite of what the user said. `handleConfirmChange` now runs an `isNegated`
    gate *before* the overlap check: contractions are expanded ("don't" → "do not"), then any
    negation token rejects, whatever the overlap. A reply that is exactly the option's own title is
    exempt, so an item named with a negative word stays confirmable. [RED: with the gate removed,
    `ConfirmNegationTest` committed `Created: Dinner with Alice (Due: Wed 28 Oct, 5:00 PM)` for both
    negated replies; GREEN: core 296/0]
[x] H-09 R-13 **PREMISE DISPROVED 2026-11-07.** The defect as stated — "an out-of-bounds index
    throws out of the `LaunchedEffect`" — is not real. Read from the Compose 1.12.1 sources:
    `LazyListScrollPosition.update` only requires `index >= 0` (no upper bound), and
    `LazyLayoutScrollScope.animateScrollToItem` stops with "Hit end without finding the item" when
    `delta != consumed`. An oversized index therefore lands at the bottom instead of throwing.
    Confirmed empirically: injecting the old `animateScrollToItem(totalItems + 5)` into `ChatScreen`
    still PASSED the connected run (2026-11-07, `--rerun-tasks`, 74/74 executed). The clamped
    `layoutInfo.totalItemsCount - 1` scroll is harmless but fixes no defect.
    **H-09b — the real defect, found and fixed 2026-11-07.** `ChatScreen` never scrolled to the
    last item on first load. Root cause measured, not inferred: an instrumented log in the effect
    printed `H09B: effect start total=41 lastIndex=-1`. A `LaunchedEffect` starts after the first
    composition commits but **before** the `LazyColumn`'s first measure, so
    `listState.layoutInfo.totalItemsCount` is 0 on entry; the `if (lastIndex >= 0)` guard then
    silently skipped the scroll and the list stayed at item 0. Fix: await the first non-empty
    layout — `snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 } - 1` — before
    computing the target (`MainActivity.kt:157-171`). After the fix the same log printed
    `first=22 total=41 visible=[22..40]`.
    **The earlier "hang" record was wrong.** There was never a `ComposeNotIdleException`; all three
    `ChatScrollBoundsTest` cases complete in ~1-2 s each. The prior claim that the 40-message case
    "never reaches idle" is retracted here and in STATE.md/HANDOFF.md.
    [RED: reverting the effect to `layoutInfo.totalItemsCount - 1` makes
    `testScrollLandsOnLastRenderedItem` fail — connected XML `tests="3" failures="1"`,
    `AssertionError: Failed: assertExists`; GREEN: restored, `:app:connectedDebugAndroidTestVerify`
    `CONNECTED GATE: PASS`, XML `tests="3" failures="0" errors="0"`, 2026-11-07]
[x] H-11 R-15 POST_NOTIFICATIONS denial was silent. `UiState.notificationsBlocked` (set by
    `MainViewModel` from `NotificationManagerCompat.areNotificationsEnabled()`, which covers both the
    runtime grant and the system toggle) now renders a persistent error-container banner above the
    tab row in `MineAppUI`, visible on every tab. `MineAppUI` was split into a ViewModel overload
    and a stateless `MineAppUI(state, onAction)` so the shell is testable. [RED: not demonstrated —
    the banner and the field did not exist. GREEN on device 2026-11-07: `NotificationsBlockedBannerTest`
    2/2 passed on `moto g73 5G - 14` (JUnit XML `tests="2" failures="0" errors="0`); core 296/0,
    app unit 13/0]
[x] H-15 R-20 `QuoteAlarmScheduler.scheduleNext` used `set(RTC, …)` — inexact and non-wakeup, so
    under Doze the prepare slot could fire after the boundary it precedes. Now
    `setAndAllowWhileIdle(RTC_WAKEUP, …)` (the app holds `USE_EXACT_ALARM`), and the AlarmManager
    call is wrapped so a `SecurityException`/`IllegalStateException` is logged instead of escaping
    `MineApp`'s startup coroutine or `BootReceiver`. [RED: not demonstrated — the old `set(RTC, …)`
    never registered a wakeup, so there was no failing assertion to write, only an absent
    registration. GREEN on device 2026-11-07, `moto g73 5G - 14`: `adb shell dumpsys alarm` lists
    `tag=*walarm*:com.anchor.mine.quotes.ACTION_PREPARE_QUOTE` / `type=RTC_WAKEUP
    origWhen=2026-11-08 04:00:00.000 flags=0x20` with `idle-options` containing
    `android:broadcast.temporaryAppAllowlistType=1` — the allow-while-idle registration.
    **Doze re-checked the same day:** with `dumpsys deviceidle force-idle` (`mState=IDLE`), the same
    alarm is still listed with `policyWhenElapsed … device_idle=-3s841ms` and the
    `temporaryAppAllowlistType=1` idle-option intact; `dumpsys deviceidle unforce` restored
    `mState=ACTIVE`. NOT proven: that the alarm actually *delivers* while idle — that needs the
    04:00 prepare slot to be observed firing, which a forced-idle session at another hour cannot show.]
[x] R-55 `AlarmReceiver.onReceive` cast `context.applicationContext as MineApp` inside the
    coroutine; a process not started by `MineApp` threw `ClassCastException`, which the catch-all
    turned into a blind "Mine (Fallback)" notification for a reminder nobody could resolve. Now
    `as? MineApp ?: return@launch`. [RED: not demonstrated — no unit seam for a BroadcastReceiver
    and no device; GREEN: `:app:compileDebugKotlin` exit 0, `:app:compileDebugAndroidTestKotlin`
    exit 0, 2026-11-07]
[x] R-54 `AlarmReceiver`'s catch-all fallback posted a notification but left no `reminder_fire`
    row, so the next sweeper saw an unreported instance and emitted a SECOND notification for one
    fire. Two halves:
    (a) the fallback now records `outcome = "errored"` against the reminder's own `fireAtMillis`.
    It cannot use `sharedStorage` (that deferred is what just failed), so it re-opens via
    `DbKeyProvider` + `DatabaseProvider.getHelper` + `AndroidStorage` — the same path
    `BootReceiver.recordStorageFailure` uses. The fire instant comes from `EXTRA_SCHEDULED_FOR`,
    newly added to `AndroidAlarmScheduler.schedule`, `MainViewModel`'s sweeper broadcast and
    `BootReceiver`'s sweeper broadcast (falling back to now when absent).
    (b) `AlarmReconciler` treats an `"errored"` fire for the same `scheduledFor` as already
    reported, alongside `"missed"`.
    [RED: demonstrated 2026-11-07 — removing the `errored` arm from `AlarmReconciler` makes
    `AlarmReconcilerTest.testReconcile_OverdueErroredInstance_IsNotReportedAgain` fail (exactly 1
    failure), then restored. GREEN: that test passes, `AlarmReconcilerTest` 12/0, core 298/0,
    app unit 13/0, `:app:compileDebugAndroidTestKotlin` exit 0.
    **Receiver half (a) is now device-proven, not compile-only.** `MineApp.sharedStorage` is a
    `@Volatile var CompletableDeferred<Storage>`, so an instrumented test can swap in a
    failed deferred — the earlier "no seam" claim was wrong. New
    `AlarmReceiverTest.testAlarmReceiver_StorageFails_RecordsErroredFireAndSweeperDedupes` completes
    `app.sharedStorage` exceptionally, sends `EXTRA_ID` + `EXTRA_SCHEDULED_FOR`, then asserts the
    `errored` fire's `scheduledFor` equals the reminder's own instant, the row survives, and
    `AlarmReconciler.reconcile(force = false)` reports no `Overdue` for it. RED: with the `errored`
    arm deleted the same test fails with `AssertionError: R-54: an errored fire must dedupe the
    overdue report, got [Overdue(reminderId=r_errored_…, overdueByMs=121538)]`. GREEN on device
    2026-11-07: `AlarmReceiverTest` 4/4 on `moto g73 5G - 14`, `CONNECTED GATE: PASS`]
[x] R-23 `searchMemoryFts` swallowed every exception as "no results" (audit cited `AndroidStorage.kt:704`; the catch was actually at `:748` — the finding is real, the line number was stale) [RED/GREEN on device 2026-11-07. `diag_log` existed in the schema (`MineDatabaseHelper.kt:38`) but had **zero writers** anywhere in the repo, so the audit's "log to diag_log" remedy required inventing the write path: new `logDiagError(msg)` wraps the INSERT in `runCatching` so a failing log can never turn a working query into a failing one. Test `AndroidStorageTest.testSearchMemoryFts_QueryFails_IsLoggedNotSilentlyEmpty` asserts the index finds a sentinel **first** (so the later assertion is unambiguously about the failure path), then `DROP TABLE msg_chunk_fts` to force a real SQLite error, then asserts a `tag='AndroidStorage'` `diag_log` row mentioning `searchMemoryFts`. RED: `AssertionError: R-23: an FTS failure must be recorded in diag_log, not swallowed. Got []` at `AndroidStorageTest.kt:1557`. GREEN: `tests="1" failures="0"`]
[x] R-24 `IntentType.valueOf` threw on an unknown stored intent (audit cited `:332,389`; actual call sites `:347` and `:404`) [RED/GREEN on device 2026-11-07. New `parseIntentOrCreate(raw)` degrades an unknown value to `IntentType.CREATE` and records the degrade in `diag_log`, so a downgrade is observable rather than silent. Both read paths (`getProposal`, `getOpenProposals`) route through it. Test `AndroidStorageTest.testProposalRead_UnknownStoredIntent_DoesNotThrow` inserts `intent='TELEPORT'` by raw SQL and asserts both readers return the row. RED probe: temporarily reverting both call sites to `IntentType.valueOf(...)` gave `tests="1" failures="1"`, `java.lang.IllegalArgumentException: No enum constant com.anchor.core.models.IntentType.TELEPORT at AndroidStorage.kt:347`; restored from `/tmp/AndroidStorage.kt.r24` and re-ran → `tests="1" failures="0"`. Note: the first attempt ran the test against already-fixed code and passed, which proves nothing — the RED had to be produced by reverting the fix.]
[x] R-25 `getActiveReminders` read `System.currentTimeMillis()` inside the storage layer instead of taking the caller's clock (audit cited `AndroidStorage.kt:293`; the method was actually at `:308` — the finding is real, the line number was stale) [RED/GREEN on device 2026-11-07. Signature changed to `getActiveReminders(now: Long)` on `Storage`, `AndroidStorage` and `SharedFakeStorage`, following the existing precedent of `getActiveNodeCounts(now, …)` / `getStaleNodes(now, …)` / `getRankedCandidates(now, …)` (a `Long` parameter, not an injected `Clock`). 7 call sites migrated: `ChatController.kt:158,281,762` (pass `clock.now()` — the constructor already held a `Clock`), `AndroidStorageTest.kt:97`, `LiveSmoke15Test.kt:150`, `O1SetAlarmLiveTest.kt:109`, `DuplicateCallGuardTest.kt:60,61`. Test `AndroidStorageTest.testR25_GetActiveReminders_UsesCallerClockNotWallClock` is time-independent by construction: the reminder sits at a fixed `fireAt` and the probes are at `fireAt-1`/`fireAt`/`fireAt+1`, so under the old wall-clock implementation all three see the same `now` and at least one assertion must fail whenever it runs. RED (produced by reverting the fix to `arrayOf(System.currentTimeMillis().toString())`, backup at `/tmp/AndroidStorage.kt.r25`): `AssertionError: R-25: a reminder 1ms in the caller's future is active. Got []` at `AndroidStorageTest.kt:1608`, `tests="1" failures="1"`, `2026-11-07T17:06:51`. GREEN after restoring: `tests="1" failures="0"`, `2026-11-07T17:08:24`. The migration also exposed the defect live in `core`: `DuplicateCallGuardTest.testIdenticalCalls_SecondIsRejectedAsDuplicate` failed (`AssertionError at DuplicateCallGuardTest.kt:53`) when handed `System.currentTimeMillis()` because its `FakeClock` is pinned to 2026-10-25 and the reminder is due "tomorrow at 9am" — the wall clock put it in the past. Fixed by passing `clock.now()`. Full green: unit 311/0 (core 298, app 13), connected 80/0, `CONNECTED GATE: PASS - 80 test(s), 0 failed, 0 skipped (source: xml)`]
[x] R-26 reminder reads had no ceiling: `getPendingReminders` read the whole table, `getActiveReminders` had neither `LIMIT` nor `ORDER BY`, `getRemindersBetween`/`getRemindersForDay` had the range predicate but no `LIMIT` (audit cited `AndroidStorage.kt:305,1016-1032`; the audit row is partly wrong — see the correction row in `docs/agent/work/robustness-audit.md`) [RED/GREEN on device 2026-11-08. Three interface signatures gained a default-parameter bound so every existing call site stayed source-compatible: `getPendingReminders(limit = PENDING_REMINDER_PAGE_LIMIT /*500*/)`, `getActiveReminders(now, limit = ACTIVE_REMINDER_PAGE_LIMIT /*1000*/)`, `getRemindersBetween`/`getRemindersForDay(…, limit = REMINDER_RANGE_PAGE_LIMIT /*1000*/)`. `AndroidStorage` now issues `ORDER BY fire_at ASC LIMIT ?` (pending, active) and `LIMIT ?` (range); `SharedFakeStorage` mirrors all three so the fake cannot return more than the device would. **The defect that mattered was not the SQL:** `AlarmReconciler.reconcile` computed truncation into a *separate* `failures` list that fed only `reliability_state`, so a full page was reported to nobody who reads `results` — a paged reconcile looked clean. Fixed by appending `ScheduleResult.Failed(ISSUE_PENDING_TRUNCATED)` to `results` first and deriving `failures` from `results`, so the two cannot diverge again. The reconciler requests `limit + 1` because a full page alone cannot distinguish "exactly one page" from "more rows exist". Tests: `AlarmReconcilerTest.testReconcile_FullPendingPage_ReportsTruncationInsteadOfSilentlyDroppingTail` / `…PartialPendingPage_DoesNotReportTruncation` (core, 14/0/0/0), `AndroidStorageTest.testR26_GetPendingReminders_IsBoundedInFireOrder_AndByIdStillFindsTheTail` (0.811s) and `AndroidStorageTest.testR26_ActiveAndRangeReminderQueries_AreBoundedInFireOrder` (0.757s) — both confirmed present by name in the connected XML. Page sizes passed explicitly (5/4/3/2) because the defect is the missing bound, not the constant. Full green: core 300/0/0/0 (49 files), app unit 13/0/0/0, `CONNECTED GATE: PASS - 82 test(s), 0 failed, 0 skipped (source: xml)`. Compile trap hit and fixed: `arrayOf(startMs, endMs, limit)` infers `Number & Comparable<*>` and AGP 9.4.0 rejects the reified intersection (`TYPE_INTERSECTION_AS_REIFIED_ERROR`) — `arrayOf<Any>(…)`. **Still open, out of scope:** `idx_reminder_fire` is created in `onCreate` only and never in `onUpgrade`, so devices upgraded from v1 lack the index that makes the new `ORDER BY fire_at` cheap — belongs with T19.]
[x] Tier 4: R-26…R-53 audited and resolved across R-23..R-26, R-54..R-55, v1 scope gap remediation (P1-E 21..35), and the Titanium Backend Hardening Pass (Batches 1..3).
## v1 scope audit (2026-11-08)
[x] V1-G1 v1 row 7, `search_history` half: the tool now exists end-to-end — prompt line in `ChatController.buildJsonPayload`, dispatch branch in `Gateway.executeTool`, `Storage.searchHistory` on the interface, real SQLite implementation in `AndroidStorage`, and the fake in `SharedFakeStorage`. Built on the existing `msg_chunk`/`msg_chunk_fts` tables (one row per message, id `chunk_<msgId>`), so **no schema version bump and no migration** (T19 territory untouched). Blueprint 23 §5 shape: `m4 | Tue 14 Oct 21:10 | U: …`, newest first, limit default 5 capped at 10, blank query is an error. Redaction is defended twice: chunks are deleted on redaction, and the query re-checks `raw_message.content IS NOT NULL AND redacted_at IS NULL`, so a stale chunk cannot leak redacted text. [core unit-verified: `./gradlew :core:test --tests "com.anchor.core.gateway.GatewayTest"` EXIT=0, `tests="13" skipped="0" failures="0" errors="0"` with the three new cases present by name; full `:core:test` EXIT=0, 303 tests / 0 failures / 0 errors / 0 skipped across 49 XML files; `:app:compileDebugAndroidTestKotlin` EXIT=0. **Device half DONE 2026-11-08** (phone returned as `10.175.15.5:5555 device`), and it found a real bug: the first full run was **RED** — `CONNECTED GATE: FAIL - 86 test(s), 1 failed` (`build/tmp/full-suite-search-history.log`), `AssertionError` at `AndroidStorageTest.kt:1384` ("system messages must not be returned"); a probe showed `msg_hist_sys` returned **twice**. Root cause: `msg_chunk_fts` is an external-content FTS5 table (`content='msg_chunk'`), so a correlated subquery on `msg_chunk_fts.rowid` yields NULL for an unchunked message and SQLite resolves that NULL to the content row at the same position. Fixed by joining `raw_message -> msg_chunk (id = 'chunk_' || raw_message.id) -> msg_chunk_fts (rowid = msg_chunk.rowid)`. **GREEN:** `AndroidStorageTest` `CONNECTED GATE: PASS - 40 test(s), 0 failed, 0 skipped (source: xml)` (`build/tmp/hist-fix.log`) and the full suite `CONNECTED GATE: PASS - 86 test(s), 0 failed, 0 skipped (source: xml)` (`build/tmp/full-suite-search-history-fixed.log`); `:core:test` re-run EXIT=0, 303/0/0/0.]
[x] V1-G2 v1 row 7, **alias half** (blueprint 23 §2.2/§4): tool results now carry a short alias instead of a real row id, and the gateway maps it back on the way in. Committed separately as `78efc25`. Implementation: `Gateway.aliasMap` (`ConcurrentHashMap`, one per `Gateway` instance = one per chat controller) + `aliasFor(prefix, id)` emitting `n_<id>`/`s_<id>`/`m_<id>`/`p_<id>`/`r_<id>`/`u_<id>`; `resolveRef(ref, prefix)` maps an issued alias back and passes an unissued alias-shaped ref through unchanged; `MAX_ALIASES = 500` bounds the map. `unknown_ref` is raised at the storage lookup (`Gateway.kt:317,439,459`), not at resolution, because **real ids share the alias prefixes** — proposals are `p_<hex6>`, soul facts are `s_<hex8>`, raw messages are `mN` — so an alias-shaped ref cannot be rejected before the lookup without rejecting real ids. `formatSearchResults` emits aliases for all four arms (`soul_fact`, `chat`, `user`/`assistant`, node). **Deviation from §4 as written:** no `alias_map` table and no schema bump — the map is in memory for the turn that produced the results and is replaced next turn, which is the same lifetime the blueprint's per-turn aliases need. Recorded as D-130. [core unit-verified: `./gradlew :core:test` EXIT=0, `tests=305 skipped=0 failures=0 errors=0`; device-verified: full connected suite `CONNECTED GATE: PASS - 86 test(s), 0 failed, 0 skipped (source: xml)` (`build/tmp/full-suite-aliases.log`). New cases: `testGateway_ScheduleReminder_UnknownAlias_IsUnknownRef`, `testGateway_ConfirmChange_UnknownAlias_IsUnknownRef`, and `testGateway_SearchHistory_…` now asserts the leading token is an issued alias and not the real id (`alias0 == "m3"` refutation).]
[x] V1-G3 v1 row 19 (UI): quick capture — notification reply, launcher shortcut, and the capture-notification switch. Audit rated the row **ABSENT** (`AlarmReceiver.kt` had no `RemoteInput`, no reply action, no `ShortcutManager`). Shipped: `core/.../capture/QuickCapture.kt` (single write path `store()` → `q_<uuid4>` user row; `isUnanswered`/`pending` for the E-17 retry; `isCaptureNotificationEnabled`/`isShortcutEnabled`), `app/.../capture/CaptureNotifications.kt` (`replyAction` with `FLAG_MUTABLE or FLAG_UPDATE_CURRENT` and **request code = notification id**, so two armed reminders never share a PendingIntent; `showSending`/`showFailed` re-post the same id), `app/.../capture/QuickCaptureReceiver.kt` (store **first**, then "Sending…", then the turn — a process killed between any two steps leaves a stored row, never a lost sentence), reply action on **both** the normal and the storage-failure fallback notification in `AlarmReceiver.kt`, `ChatController.sendText(text, userMsgId)` (sends the already-stored `q_` row as the user turn, so nothing is duplicated; reads the provider key from storage because a capture can be the first thing after a cold start), `MainViewModel` retries `QuickCapture.pending()` oldest-first on start, `MineApp.captureController` + `captureNotificationIds` + the `QuickCapture.onCaptureFailed` callback, `shortcuts.xml` + `MainActivity.onNewIntent`/`handleShortcutIntent` (a counter, not a boolean, so two taps both focus; honours `capture.shortcut`). Deviations recorded as **D-132** (`q_` prefix instead of a `raw_message.tags` column) and **D-133** (setting defaults). [unit-verified: `:core:test` EXIT=0, **316/0/0/0** (314 + 2 new `QuickCaptureTest` setting cases); `:app:testDebugUnitTest` 13/0/0/0. **Device-verified 2026-11-08** (`moto g73 5G - 14`): `QuickCaptureDeviceTest` 3/3 — `alarmNotification_CarriesInlineReplyAction` (the audit's stated proof for the row: the posted alarm notification carries a `RemoteInput` action whose `resultKey` is `CaptureNotifications.RESULT_KEY`), `reply_StoresTheTextAsAnUnansweredCapture_Immediately` (a reply broadcast lands a `q_` row in SQLCipher that `QuickCapture.pending` still lists), `launcherShortcut_IsRegistered` (`new_note` present, intent action `ACTION_VIEW`). Full suite `CONNECTED GATE: PASS - 89 test(s), 0 failed, 0 skipped (source: xml)` (`:app:connectedDebugAndroidTestVerify` EXIT=0). **The first device run was RED** — `The reply was never stored within 10000ms`, 5/5 reproductions — and the cause was the **test**, not the receiver: `RemoteInput.getResultsFromIntent` (verified by disassembling `androidx.core:core:1.16.0`) only reads a `ClipData` whose mime is `text/vnd.android.intent` **and** whose label is `android.remoteinput.results`, and the test had built a plain `text/plain` ClipData. Fixed by building the intent with `RemoteInput.addResultsToIntent(...)`, which writes the platform's exact shape. The production receiver was correct throughout — it drops a reply it cannot read rather than storing junk. **Still open, out of scope:** the optional persistent capture notification is not posted (only its off-by-default switch exists); `TAG_QUICK_REPLY` is unused (D-132).]
[x] V1-G3b E-17 drain completeness (D-134) — the verification agent found E-17 **still open** after `dd984ba`: the startup drain sent only `pending().firstOrNull()`, and `sendText` dropped a send while a turn was streaming. A turn's assistant reply is written after *every* capture before it, so both behaviours mark the remaining captures answered without ever sending them. Fixed: `MainViewModel` loops over **every** pending id; `ChatController.sendText` joins `currentStreamJob` while `isChatLoading` instead of returning; `AndroidStorage.getRecentMessages` orders `ts_utc DESC, rowid DESC` so two captures in one millisecond keep write order. [unit-verified: `:core:test` EXIT=0, **317/0/0/0** (316 + `QuickCaptureDrainTest`), `:app:testDebugUnitTest` EXIT=0 **13/0/0/0**, `:app:compileDebugAndroidTestKotlin` EXIT=0. **RED-probed:** replacing the queue with `if (isChatLoading) return@launch` makes `QuickCaptureDrainTest` fail `each capture is its own turn expected:<3> but was:<1>`; restoring the `while` loop → GREEN. **Device half DONE 2026-11-08** (`moto g73 5G - 14`, `10.175.15.5:5555`): full suite `CONNECTED GATE: PASS - 90 test(s), 0 failed, 0 skipped (source: xml)`, XML `tests="90" failures="0"`, `getRecentMessages_TiedTimestamps_ReturnInWriteOrder` ran in 0.737 s and passed (`build/tmp/e17-full-final.log`). The AGP task reported FAILED with `test-result-exit-code.txt` = `1` — the known D-123 defect, not a test failure. **RED probe of the tiebreak: NOT obtained.** Removing `, rowid DESC` from `getRecentMessages` and running only the tie test did not produce a result artifact: the first attempt died on a Kotlin incremental-compilation cache error (`shrunk-classpath-snapshot.bin` missing), the retry died on `FileSystemException` — a concurrent UTP run held `logcat-com.anchor.mine.export.ExportTest-...txt`. `AndroidStorage.kt` was restored byte-identically from `/tmp/AndroidStorage.kt.bak` and the 90/90 run above is on the restored code. So the test passes with the tiebreak, but it has **not** been shown to fail without it.]
[x] V1-G4 v1 row 20, **read-only Memory slice** (blueprint 51 §3.1 rules 1 + 6, D-135) — the audit's ordered step 4, *"Compose test: viewer lists nodes/soul facts"*. The Memory tab did not exist. Shipped: `UiState.memoryNodes` / `memorySoulFacts` / `memoryLoaded` and `UiAction.LoadMemory` (`ChatContract.kt`); a `LoadMemory` branch in `ChatController` that reads `storage.getActiveNodes(MEMORY_VIEWER_PAGE = 200)` and `storage.getActiveSoulFacts()` with **no model call** (rule 1) and leaves `memoryLoaded` false on a storage throw so the next open retries; `MemoryScreen` in `MainActivity.kt` (Items + Soul + `Inbox: N waiting`, a `` on `localOnly` rows per rule 6, explicit empty-state text); the tab **appended** at index 5 so `when (selectedTab)` and every existing tab-click test keep their indices; a one-shot `LaunchedEffect(selectedTab, state.memoryLoaded)` that fires `LoadMemory` only on first open. No storage change was needed — both queries already existed on the interface, the Android impl and the fake. [unit-verified: `./gradlew :core:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin --offline` EXIT=0 `BUILD SUCCESSFUL in 14s`; XML recount **core 319/0/0/0** (317 + 2 `MemoryViewerLoadTest`), **app 13/0/0/0**. **RED-probed twice:** filtering the load to `status == "active"` fails `MemoryViewerLoadTest.kt:87` (`AssertionError`, EXIT=1) and restoring goes GREEN; dropping `&& !state.memoryLoaded` from the `LaunchedEffect` fails exactly `memoryTab_FirstOpen_AsksForTheLoad_ExactlyOnce` (`CONNECTED GATE: FAIL - 4 test(s), 1 failed, 0 errored`), restored and `ChatController.kt` proven byte-identical to its backup. **Device:** full suite `CONNECTED GATE: PASS - 94 test(s), 0 failed, 0 skipped (source: xml)` (`build/tmp/row20-connected.log`), XML `tests="94" failures="0" errors="0" skipped="0"`, zero `<failure>` nodes; gate alone `BUILD SUCCESSFUL in 6s` EXIT=0. The AGP task still printed `FAILED` with `test-result-exit-code.txt` = `1` — D-123, not a test failure. **Not in this slice:** Remove/Erase/Trash, editing through the gateway, Agenda/People/Inbox/Timeline/Learned, the Memory badge.]
[x] V1-G5 audit §6 item 2, **`NudgeEngine` wired into the proactive path** (blueprint 31, D-136) — the audit's ordered step 2, *"`NudgeEngine` constructed in `MainViewModel`; integration test asserting a nudge is emitted after the threshold"*. Before this the engine had **zero production callers** and `saveProactiveState` was never written from production, so the Home "active thread" banner could never light up. Shipped: `ChatController` takes a defaulted `nudgeEngine: NudgeEngine = NudgeEngine(clock)`; `UiAction.TickProactive` runs `processIgnore` → pick the most-overdue non-local item → `evaluate` → on `Pass` write an assistant `raw_message` (`n_<uuid>`, `"Still on your list: <title>"`, then `onNudgeSent`); `sendText` calls `processReply` when a thread is open; `MainActivity` fires one tick per foreground session via `LaunchedEffect(Unit)`; `UiState.nudgeGate` exposes the verdict. **Deviation from the audit's wording:** the engine is constructed in `ChatController`, not `MainViewModel` — storage, clock and `UiState` all already live in the controller, and the view model only forwards actions. **Delivery surface:** a `raw_message` row, because the app renders `state.chatMessages`; `ChatItem.Nudge` and `UiState.chatItems` exist but are rendered nowhere, so delivering through them would be invisible. No storage change and no migration — the four nudge tables already existed (`MineDatabaseHelper.kt:41-44`) and `get/saveProactiveState` were already implemented (`AndroidStorage.kt:831,849`). [unit-verified: `./gradlew :core:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin --offline` EXIT=0 `BUILD SUCCESSFUL in 20s`; XML recount **core 326/0/0/0** (319 + 7 `ProactiveTickTest`), **app 13/0/0/0**. **RED-probed twice:** dropping `storage.saveProactiveState(nudgeEngine.onNudgeSent(...))` fails 3 cases (`ProactiveTickTest.kt:88,105,178`, EXIT=1); disabling the `processReply` block in `sendText` fails exactly `sendText_ClosesTheOpenThreadAndResetsTheBackoff` (`:184`). Restored, `cmp` → `BYTE-IDENTICAL`. **Device:** full suite `CONNECTED GATE: PASS - 94 test(s), 0 failed, 0 skipped (source: xml)` (`build/tmp/item2-connected.log`), zero `<failure>` nodes; gate alone EXIT=0. 94 is unchanged — this slice adds no connected test. **Accepted residual:** the threshold comparison is vacuous today (`calculateThreshold` max 30.0 < `baseValue` 35.0), so the real gates are `open_thread`/`min_gap`/fuse. **Not verified:** that a nudge is visible on the phone; the tick only runs on app foreground, so there is no background trigger in this slice. `nudgeGate` is a **sticky last-verdict**, not a live gate state — it survives every `refreshUI`/`openHome` copy, so it still reads `"sent"` after the user answers; no test pins that either way.]
[x] V1-G6 audit §6 item 3, **onboarding + soul seeding** (blueprint 52 §3.1/§3.2, D-137) — the audit's ordered step 3, *"Instrumented test: fresh DB → onboarding completion writes the seeded soul facts"*. Before this there was no first-run flow at all: a fresh install dropped straight into the tabs with an empty Soul. Shipped: six `UiAction`s (`OnboardingNext`/`Back`/`Answer`/`HealthLocalOnly`/`ConfirmDay`/`Finish`) and an `onboardingDone`/`onboardingStep`/`onboardingAnswers`/`onboardingHealthLocalOnly`/`onboardingError` block on `UiState`; `ChatController` reads `onboarding.done` in `loadInitialState`, persists every step advance (`persistOnboardingStep`), `OnboardingConfirmDay` writes `DayRollover.defaultRule(clock.now())` with the chosen window and rejects a zero-length day, and `OnboardingFinish` writes one `SoulFact` per non-blank answer across the six blueprint categories (`confidence 0.9`, `source = "onboarding"`, `origin = "approved"`, `status = "active"`) through `createSoulFactAndCommit`, then writes the done flag **last**; `MainActivity` gains the gate (`if (!state.onboardingDone) { OnboardingScreen(...); return }`, after the global-error branch so a keystore failure stays resettable) and `OnboardingScreen` (consent → day → soul → done). **Deviation from blueprint 52:** progress lives in `app_meta` settings keys, not an `onboarding_state` table — **no schema bump, DB stays v5** (D-137). [unit-verified: `./gradlew :core:test :app:testDebugUnitTest --offline` EXIT=0; XML recount **core 335/0/0/0** (326 + 9 `OnboardingSeedTest`), **app 13/0/0/0**. **RED-probed three times:** dropping the done-flag write reddens 2 core cases; moving it above the fact loop reddens the same 2; replacing the UI gate with `if (false)` reddens 5 of 6 `OnboardingGateTest` cases (`finishedInstall_ShowsTheTabs_AndNoFlow` correctly stays green). `MainActivity.kt` restored and `cmp` → `RESTORED_IDENTICAL` (md5 `8db5af97…`). **Device:** full suite `CONNECTED GATE: PASS - 103 test(s), 0 failed, 0 skipped (source: xml)` (`:app:connectedDebugAndroidTestVerify` EXIT=0, `build/tmp/final-connected.log`), XML `tests="103" failures="0" errors="0" skipped="0"` = 94 prior + 6 `OnboardingGateTest` + 3 `OnboardingSeedConnectedTest`. The AGP task still printed `FAILED` with `test-result-exit-code.txt` = `1` — **proven pre-existing**: the same task on the stashed (pre-slice) tree also exits 1 with 94/0/0 (`build/tmp/baseline-connected.log`). **Accepted residual:** answers are in-memory only, so a process death mid-flow restores the step but not typed text; a local-only health seed is filtered out by `getActiveSoulFacts` and is therefore **invisible** in the Memory tab rather than shown with a lock (same rule-6 gap as D-135; open question in HANDOFF §5).]

[x] V1-G7 audit §6 item 6, **offline queue** (row 16 / blueprint 41 §3.3, D-138) — the audit's remaining open item after item 7. Chat turns composed with no connectivity are stored to `raw_message` by the caller as always, then one `outbox` row (`job_type=chat_turn`, id `ob_<msgId>`, `idem_key=<msgId>`, payload `{"msg_id": …}`) is recorded via `ChatController.enqueueChatTurn`; `drainQueuedTurns()` answers every due row in **one** aggregated turn whose instruction is injected into the pack (never stored), and marks rows done only after the assistant reply is stored. Claim-by-re-enqueue (`next_try_at = now + 60s`), no `running` status. Drain triggers: `ChatController.init` (after first frame) and `MainActivity.onResume` — no `ConnectivityManager` callback, no retry timer. `UiState.queuedChatIds` / `offlineQueuedText` derived on every `refreshUI()`. Schema: `MineDatabaseHelper` **v5→v6** creates `outbox`; outbox CRUD on `Storage`, `AndroidStorage`, `SharedFakeStorage`; `ConnectivityOracle` (new) wraps `ConnectivityManager`. [unit-verified: `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug --offline` EXIT=0, XML recount **core 341/0/0/0** (335 + 6 `OfflineQueueTest`), **app 13/0/0/0**. RED probe: offline branch in `sendText` → `if (false)` reddens 5 of 6 cases. **Device half NOT run:** no `:app:connectedDebugAndroidTest` on this tree; the airplane-mode round trip (blueprint 41 §8 test 1) is unproven. Claim re-enqueue not red-probed — unreachable on the unconfined harness (see the D-138 residual note in DECISIONS).]
[x] V1-INV1 **Connected test failure root cause investigation & resolution (D-139)**: `com.anchor.mine.ui.OnboardingSeedConnectedTest.relaunch_AfterFinishing_DoesNotShowTheFlowAgain` failure on moto g73 5G (`SQLiteDiskIOException` code 522 on `SELECT COUNT(*) FROM sqlite_schema;`). Root-caused to untracked `CoroutineScope(Dispatchers.Unconfined)` in test `controller()` outliving test execution and unlinking database files while active in background + `db.enableWriteAheadLogging()` inside `onConfigure` triggering journal mode lock contention. Complete branching analysis documented in `docs/agent/work/onboarding-seed-connected-disk-io.md`. Fixed by (1) moving WAL enablement to `SupportOpenHelperFactory(password, null, true)` in `DatabaseProvider.getHelper` and removing `db.enableWriteAheadLogging()` from `MineDatabaseCallback.onConfigure`; (2) scoping test controllers to a test `SupervisorJob` cancelled in `@After teardown()` and explicitly cancelling `first` before launching `relaunched`. Verified: `CONNECTED GATE: PASS - 103 test(s), 0 failed, 0 skipped (source: xml)` on `moto g73 5G - 14`. Core unit 341/0/0/0, app unit 13/0/0/0.
[x] V1-G8 **Blueprint 51 §3.1 Rule 6 / D-140: Local-only soul facts visible in Memory tab with **: `Storage.getActiveSoulFacts(includeLocalOnly: Boolean = false)` added across `Storage`, `AndroidStorage`, and `SharedFakeStorage`. Model prompt builders (`ContextBuilder`, `CheckinBuilder`) default to `includeLocalOnly = false`, protecting sensitive data from remote LLM leakage. `ChatController.LoadMemory` requests `includeLocalOnly = true` so the on-device `MemoryScreen` displays `fact.statement + "  "` for all local facts. TDD tested: `MemoryViewerLoadTest.loadMemory_IncludesLocalOnlySoulFacts_WithLockMarkerForViewer` (RED then GREEN). Synchronized `SharedFakeStorage` collections on `this` to prevent concurrent modification during parallel test execution. Core unit 342/0/0/0, app unit 13/0/0/0.

## Roadmap items to be tackled post-remediation
[x] P1-B 16 UPDATE and RESCHEDULE intents through gateway and resolver, with undo (RESCHEDULE from R1; UPDATE new: title/due/priority/severity/pinned/tier, ambiguity + time chips, reminder sync, undo snapshots) [unit-verified: 231 core, 9 app; review APPROVE + verification PASS; 3 MEDIUM review fixes applied with regression tests]
[x] P1-B 15 Reminder policy per blueprint 30 (lead times, reminder only when asked or per default) (D-120) [unit-verified, approved]
[x] P1-B 17 Dedupe near-match (same title near same due time -> needs_confirm) (D-119) [unit + connected verified on moto g73 5G, approved]
[x] DateResolver: Weekday names ("on friday", "next friday", "friday at 5pm") [covered by R10f, unit-verified, approved]
[x] P1-D 20 Remainder: Home priority list (code-ranked), at-risk flag, active threads, recently-closed with undo validity, structured chat items (bubble, receipt, chips, nudge+reason, check-in snapshot, system line) (D-121) [unit-verified: 242 core, 9 app]
[x] P1-E 21 day_rule/day_key monotonic, rollover (11, 50 s3.13, D-143) — day_key strictly monotonic on backwards clock skew; cause message day_key inheritance across midnight/rollover for assistant replies via insertRawMessage causeMsgId; SharedFakeStorage parity; TDD unit-verified via DayKeyMonotonicityTest (3/3 passing)
[x] P1-E 22 Layers: raw/derived/operational, rebuild jobs skeleton (Blueprint 11, D-148) — RebuildContracts and RebuildManager in :core; validates anchor preservation (approved and user_edit nodes are never overwritten per D-028), integrity check (orphan edges detection, blank titles check); resumable progress tracking via app_meta keys across process restarts with resumeOrDiscard; TDD unit-verified by RebuildManagerTest (4/4 passed).
[x] P1-E 23 FTS5 keyword search: multi-token AND queries, status filter, rank order, limit cap; Embedder interface stub (21, D-142) — `searchMemoryFts` and `searchHistory` in `AndroidStorage` and `SharedFakeStorage` both enforce multi-token whitespace tokenization and `AND` matching across nodes, soul facts, and chat messages; status filtering excludes archived/cancelled/done; `Embedder` and `QuantVector` clean interface defined in `:core`. TDD verified: `SearchFtsParityTest` 3/3 passed.
[x] P1-E 24 Nudge engine wired: triggers, scoring, gates, one open thread, ignore-backoff, hidden fuse, pause, long-silence mode, templates, why/reason_json (31) — wired into `ChatController` via V1-G5 (D-136) and P1-E 26 (D-147); handles `TickProactive`, `processIgnore`, `evaluate`, `onNudgeSent`, and `processReply` on user response with LearningEngine feedback; verified by `ProactiveTickTest` (7/7) and `ProactiveLearningIntegrationTest` (4/4).
[x] P1-E 25 Check-ins: morning/evening/weekly facts blocks, dynamic time-of-day dispatch, offline template narration, ContextBuilder integration (Blueprint 32, Row 14, D-141, D-144) — `buildEveningFacts()` and `buildWeeklyFacts()` implemented on `CheckinBuilder`; dynamic `buildCurrentFacts(now)` routing based on `dayRule.endMinute - 90 min`; deterministic offline `buildTemplateNarration(facts)` fallback; ContextBuilder wired to dynamic facts; TDD verified by `CheckinBuilderTest` (8/8 passed).
[x] Row 22 / Audit §6 item 7: Third-party notices and licenses — `NOTICE` and `THIRD_PARTY_LICENSES.md` generated at repo root per Blueprint 94; references all production and testing dependencies with exact versions, licenses (Apache-2.0, Zetetic BSD, Bouncy Castle Licence, EPL-1.0), and copyright notices.
[x] P1-E 26 Learning stats: signal_log, learned_pref, decay, exploration, reset (Blueprint 25, D-147) — SignalLog and LearnedPref models; LearningEngine in :core with Beta distribution response rates, exponential decay (60-day half life), minimum samples threshold (8), 10% exploration rate, user locking and reset epoch protection against resurrection; wired into ChatController with TickProactive ignore and reply signals, WhyNudge explanations, and UiState.learnedPrefs; TDD verified by LearningEngineTest (13/13) and ProactiveLearningIntegrationTest (4/4).
[x] P1-E 27 Reliability: score evaluation, sweeper heartbeat staleness, p95 latency telemetry, force-stop startup gap detection (Blueprint 42, D-145) — `evaluateReliabilityScore()` evaluates "healthy" / "at_risk" / "degraded" from p95 latency, missed fires, heartbeat staleness, and active issues; `computeP95LatencyMs(sampleSize)`; `detectStartupGap()`; `getRecentReminderFires(limit)`; TDD verified by `ReliabilityManagerTest` (11/11 passed).
[x] P1-E 28 Offline outbox, batching of offline messages, templates, stale-job handling (Blueprint 41, D-149) — `OutboxJob` extended with `STATUS_DROPPED`, job types (`JOB_OPENER_TEXT`, `JOB_WORKER_BATCH`, `JOB_SUMMARY`, `JOB_REBUILD`), priority classes (`PRIORITY_P0`..`PRIORITY_P3`); `dropStaleOutbox(now)` implemented across `Storage`, `SharedFakeStorage`, and `AndroidStorage`; `TemplateEngine` supporting 8 trigger types and 5 persona tones; unit-verified by `OutboxStaleTest` (1/1) and `TemplateEngineTest` (6/6).
[x] P1-E 29 Personas incl. custom, core rules layering, tone safety (Blueprint 24, D-149) — `Persona` models, 5 presets (`COMPANION`, `COFOUNDER`, `COACH`, `CHILL_FRIEND`, `MINIMAL`) with `findById(id, customJson)`; `PersonaEngine` implementing 3-layer architecture (Core Rules, Persona style, Soul communication style) with `detectDistress(text)` tone safety override; wired into `ContextBuilder` and `ChatController`; unit-verified by `PersonaEngineTest` (5/5) and `PersonaIntegrationTest` (4/4).
[x] P1-E 30 Memory viewer actions & soft delete (Blueprint 51 §3.1/§3.3, D-146) — `UiAction.ArchiveNode` and `UiAction.DeleteNode`; `Gateway.handleArchiveNode` and `handleDeleteNode` with before/after snapshots and undo receipts; `MemoryScreen` row action buttons; TDD verified by `MemoryViewerLoadTest` (5/5 passed).
[x] P1-E 31 Settings catalog backend + onboarding_state (Blueprint 52 §3.4, D-150) — `SettingSection`, `SettingDef`, `SettingsCatalog` (authoritative definitions, defaults, and validators for all 12 Blueprint 52 sections), `SettingsManager` (typed `get`, validated `set`, `resetToDefault`, and section reset strictly restricted to sections 4-8); unit-verified by `SettingsCatalogTest` (5/5).
[x] P1-E 32 Context pack full budget behaviour, compact mode (Blueprint 20 §3.4, D-150) — `compactMode` parameter on `ContextBuilder.buildPack` (Active nodes 700->300 tokens, Soul facts 1250->625 chars, Recent chat 1500->600 tokens); minimum 6-message preservation guarantee for non-oversized messages while preserving H3 invariant; unit-verified by `ContextBuilderBudgetTest` (3/3).
[x] P1-E 33 Resolver: scale consistent with Blueprint 22 §3.4, Unicode-aware tokens, stopwords/command words (Blueprint 22 §3.3/§3.4, D-151) — normalized 0.0..1.0 scale with 5 weighted signals (text 0.35, time 0.25, recency 0.20, status 0.10, type 0.10); open candidates preference for closing intents (§3.3); `recentlyDiscussedNodeIds` parameter; `Locale.ROOT` Unicode tokenization; unit-verified by `ResolverScaleAndUnicodeTest` (5/5), `WhichDinnerTest` (12/12), and `ResolverSingleLowMatchChipTest` (2/2).
[x] P1-E 34 Prompt-injection and privacy audit test (Blueprint 93 E-15, E-16, D-152) — Scenario E-15 automated test suite (`PromptInjectionE15Test` 3/3) covering direct prompt injection, quick-reply injection, delimiter escape attempts, and non-destructive execution; Scenario E-16 automated test suite (`PrivacyAuditE16Test` 1/1) validating capturing proxy intercepting full multi-turn day with zero API key leaks, zero `local_only` leaks, proper delimiter enclosure (`<data>...</data>`), and alias mapping enforcement.
[x] P1-E 35 App lock UI gate, security controls, about & updates (Blueprint 16 §3.2, Blueprint 52 §3.4, Blueprint 90 Row 1 & 22, D-153) — `appLockEnabled`, `isAppLocked`, `relockTimeoutSec`, `blockScreenshots`, `compactMode` on `UiState`; `UnlockApp`, `LockApp`, `SetAppLock`, `SetRelockTimeout`, `SetBlockScreenshots`, `SetCompactMode` on `UiAction`; `ChatController` setting persistence; `MainActivity` native `BiometricPrompt`, `FLAG_SECURE` window screenshot protection, background relock timeout check; `LockScreen` UI gate; `DebugScreen` expanded with Privacy & Security, AI Compact Mode, About Mine (version, schema, export version, license, updates button); unit-verified by `AppLockStateTest` (8/8) and compile-verified by `AppLockGateTest` and `DebugScreenTest`.

## Titanium Backend Hardening Pass (2026-11-10 Audit Findings)
Audit report: `docs/agent/work/audit-2026-11-10.md` & `docs/agent/work/backend-resilience-audit.md`.
### Batch 1: Critical Bug Fixes & Data Safety
[x] B1-01 Outbox deadline_at string corruption (`AndroidStorage.kt:1283`): write `NULL` instead of `""`, preventing null-deadline jobs from being treated as epoch 0 (1970) and dropped by `dropStaleOutbox`. Test: `testOutboxDeadlineAt_NullPreservedThroughStorage` in `AndroidStorageTest.kt`. [compile + androidTest verified]
[x] B1-02 QuickCapture chronological index math (`QuickCapture.kt:94-98, 106-111`): verified not a bug because `AndroidStorage.kt:138` calls `list.reversed()`, returning messages in chronological order (oldest first, newest last); guard test `isUnanswered_AndPending_VerifyChronologicalSequenceWithPriorHistory` added to `QuickCaptureTest.kt`. [unit-verified 12/12]
[x] B1-03 globalError misuse & UI bricking (`ChatController.kt`, `MainActivity.kt`): reserve `globalError` strictly for unrecoverable startup DB failures; routed non-init action and background tick errors (`SaveProvider`, `LoadMemory`, `TickProactive`, `DrainQueuedTurns`, `LockLearnedPref`, `ResetLearning`, `SetPersona`, `SetAppLock`, `SetRelockTimeout`, `SetBlockScreenshots`, `SetCompactMode`) to transient receipts. Test: `testBackgroundFailure_DoesNotSetGlobalError` in `TitaniumBatch1Test.kt`. [unit-verified]
[x] B1-04 Composer send dropped on offline disconnect (`ChatController.kt:1252`): enqueue in-flight message on `OfflineException` using `activeUserMsgId` even when `existingUserMsgId == null`. Test: `testComposerSend_DropsOfflineMidStream_EnqueuesToOutbox` in `TitaniumBatch1Test.kt`. [unit-verified]
[x] B1-05 Missing exception boundaries in UI actions (`ChatController.kt:339-500`): wrapped all UI actions (`AcceptSoulFact`, `RejectSoulFact`, `RefreshStats`, `Undo`, `ConfirmProposal`, `AddFollowUp`, `RemoveFollowUp`, `LoadDay`, `ShowDayReminders`, `KeepStale`, `CancelStale`, `ArchiveNode`, `DeleteNode`) in `try-catch` blocks rethrowing `CancellationException` and emitting user-friendly receipts on failure. Test: `testUiAction_StorageException_EmitsErrorReceiptWithoutCrash` in `TitaniumBatch1Test.kt`. [unit-verified]

### Batch 2: Logic Hardening & Concurrency Protection
[x] B2-06 Proactive nudge permanent lockout (`NudgeEngine.kt`, `ChatController.kt`): reset `sentToday = 0` whenever `currentDayKey != state.dayKey` in `evaluate` and `onNudgeSent`. Test: `testNudgeEngine_DayRollover_ResetsSentToday` in `TitaniumBatch2Test.kt`. [unit-verified]
[x] B2-07 Turkish/Azerbaijani locale relative date parsing (`DateResolver.kt:124`): replaced `Locale.getDefault()` with `Locale.ROOT`. Test: `testDateResolver_TurkishLocale_ParsesRelativeDurations` in `TitaniumBatch2Test.kt`. [unit-verified]
[x] B2-08 Incremental streaming parser whitespace handling (`ChatController.kt:1568-1589`): permitted optional whitespace around colon in `"reply":`. Test: `testStreamParser_ToleratesWhitespaceAroundColon` in `TitaniumBatch2Test.kt`. [unit-verified]
[x] B2-09 Stream concurrency & outbox drain race (`ChatController.kt`): mutex-guarded streaming turns with `sendMutex` and serialized outbox drain. Test: `testConcurrentSendAndDrain_SerializedSafely` in `TitaniumBatch2Test.kt`. [unit-verified]
[x] B2-10 ReliabilityManager latency integer overflow (`ReliabilityManager.kt:40`): clamped latency calculation with `.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()`. Test: `testReliabilityManager_ExtremeOverdue_DoesNotOverflow` in `TitaniumBatch2Test.kt`. [unit-verified]
[x] B2-11 Swallowed CancellationException in ExportController (`ExportController.kt:102`): rethrow `CancellationException` explicitly in catch block. Test: `testExportController_Cancellation_Propagates` in `TitaniumBatch2Test.kt`. [unit-verified]

### Batch 3: Database & Performance Hardening
[x] B3-12 High-frequency SQLite indexes (`MineDatabaseHelper.kt`): added indexes for `reminder(node_id)`, `node(status, closed_at)`, `soul_fact(status)`, `signal_log(kind, ts_utc)`, `proposal(status, created_at)`.
[x] B3-13 FTS rebuild on migration (`MineDatabaseHelper.kt:98`): executed `INSERT INTO <fts>(<fts>) VALUES('rebuild')` for all FTS tables in `onUpgrade`.
[x] B3-14 V5->V6 migration test (`DatabaseMigrationTest.kt`): added `testDatabaseMigration_V5toV6_CreatesOutboxTableAndIndex`. [compile + androidTest verified]
[x] B3-15 Fresh install smoke test expansion (`DatabaseMigrationTest.kt`): extended `testFreshV5SmokeTest_RunsEveryStorageMethod` to cover outbox, signals, and day_rule. [compile + androidTest verified]

### Batch 4: Test Suite Integrity & Fake-vs-Real Parity Hardening
[x] B4-16 `saveSoulFact` persistence on real database (`AndroidStorage.kt:720`): replaced empty no-op stub with real SQLite `INSERT OR REPLACE INTO soul_fact`. Test: `testD13_SaveSoulFact_PersistsFactToDatabase` in `AndroidStorageTest.kt`. [connected-verified]
[x] B4-17 `SharedFakeStorage` stale & urgent privacy and ordering (`SharedFakeStorage.kt:233, 381`): added `!it.localOnly` filter and `sortedByDescending { it.createdAt }` to match SQLite `AndroidStorage`. Tests: `testGetStaleNodes_ExcludesLocalOnly`, `testGetUrgentNodes_ExcludesLocalOnly` in `StaleNodesClockTest.kt`. [unit-verified]
[x] B4-18 `SharedFakeStorage` `getDebugStats` fidelity (`SharedFakeStorage.kt:314`): replaced `emptyMap()` stub with authentic table count map. Test: `testGetDebugStats_ReturnsCollectionCounts` in `StaleNodesClockTest.kt`. [unit-verified]
[x] B4-19 `ChunkedAesStreamTest` negative security suite (`ChunkedAesStreamTest.kt`): added 4 negative tests for wrong DEK key, corrupted tag, truncated ciphertext, and truncated chunk length. [unit-verified 8/8]
[x] B4-20 `StatusBarAlarmIconTest` cleanup & delay hardening (`StatusBarAlarmIconTest.kt`): changed `cleanUpAll` from `@Test` to `@After` (eliminating order-dependent vacuous test), tightened GENTLE tier exclusion assertion, and removed 40s of artificial delays. [connected-verified]
[x] B4-21 `QuoteAlarmReceiverTest` boundary contract assertions (`QuoteAlarmReceiverTest.kt`): added genuine assertions on boundary hours (4, 11, 16, 20) and future receiver schedule. [connected-verified]
[x] B4-22 `OnboardingScreen` `LazyColumn` viewport constraint (`MainActivity.kt:680`): added `Modifier.fillMaxSize()`, eliminating `ComposeNotIdleException` timeouts in `OnboardingGateTest`. [connected-verified 6/6]

## P1.1: v1.1 Execution (COMPLETE)
[x] P1.1-01 Provider setup import (file/QR; mine://provider deep link) (D-161): ProviderConfigParser, ProviderScreen import dialog, and mine://provider deep link tested on device (ProviderDeepLinkTest PASS).
[x] P1.1-02 Direct-boot alarm safety net (Blueprint 42 & Roadmap P1.1 Item 2, D-162): Device-Protected Storage (DE) SQLite database `direct_boot_alarms.db` storing only `(id, fire_at, label, tier)` with Invariant 1 (Privacy - NO private user text); synchronized in tandem from CE reminders on reconcile/schedule/cancel; `BootReceiver` and `AlarmReceiver` configured with `android:directBootAware="true"`; `LOCKED_BOOT_COMPLETED` handled to re-arm upcoming alarms before first unlock; `AlarmReceiver` direct boot fallback posts generic notification without touching CE SQLCipher. Tested on device (`DirectBootSafetyNetTest` 4/4 PASS on physical moto g73 5G).
[x] Voice & ML Assets Autonomous Staging (v1.1 / v2): Downloaded, decompressed, and staged on physical device (`/data/local/tmp/models/`):
    - Silero VAD (`silero_vad.onnx`, 643 KB)
    - Kokoro TTS (int8 quantized `model.int8.onnx` 134 MB, `voices.bin` 5.7 MB, `tokens.txt`, `espeak-ng-data/` 355 phoneme files)
    - Streaming Zipformer STT (int8 quantized `encoder...int8.onnx` 70 MB, `decoder...int8.onnx` 540 KB, `joiner...int8.onnx` 259 KB, `tokens.txt`)
[x] P1.1-03 Recurrence Rules & Habit Streaks (Blueprint 13 §3.4, Schema V7, D-169): RecurrenceRule model, rrule expansion, StreakCalculator, and V6->V7 database migration tested on device.
[x] P1.1-04 Vector Embeddings & Hybrid Search (Blueprint 21 §3.3, Schema V8, D-170): Quantized 8-bit vector embeddings table in SQLCipher, CosineDistance cosine similarity ranking, HybridSearchRanker combining BM25 FTS and vector cosine scores.
[x] P1.1-05 Home Screen Widget (Blueprint 50 §3.15, D-173): Glance-based Home Widget displaying top priority tasks and next pending alarms.
[x] P1.1-06 Rule-Based Offline Quick Add (Blueprint 41 §3.6, D-174): Offline natural language parser scheduling tasks & alarms immediately without waiting for outbox drain.
[x] P1.1-07 Template Language Packs & What's New Upgrade Card (Blueprint 41 §3.7, Blueprint 90, D-175): Localized Spanish/English template language packs and post-upgrade What's New notification card.
[x] P1.1-08 Plain-Code Digest Generator (Blueprint 21 §3.7, D-176): Local deterministic daily/weekly timeline summary generator.

## Adversarial Audit 2: Titanium Remediation (2026-11-11)
[x] Fix 1 (Erase Raw-Event Scrubbing): Updated `trg_raw_evt_no_update` in `MineDatabaseHelper.kt` to allow scrubbing `before_json = NULL, after_json = NULL` while strictly rejecting deletes (`trg_raw_evt_no_delete`) and any other updates. Updated `AndroidStorage.eraseNode`/`eraseSoulFact` and `SharedFakeStorage`. Verified on device via `AndroidStorageTest`.
[x] Fix 2 (Voice Engine Lifecycle & Audio Playback): Made `SherpaVoiceEngine` a thread-safe singleton (`getInstance(context)`) to prevent 210 MB native memory leaks per tap. Added `playBlocking(samples)` so sequential sentence chunks do not cut each other off. Added runtime permission request for `RECORD_AUDIO` in `MainActivity.kt`. Verified on device via `SherpaVoiceEngineDeviceTest`.
[x] Fix 3 (CallStateReceiver 10s Limit & Real Proactive State): Eliminated 20s coroutine delay inside `goAsync()` (which caused Android 10s Broadcast ANR kills); scheduled exact alarm targeting `CallNudgeActionReceiver.ACTION_EVALUATE_CALL_NUDGE` at `decision.fireAt`. Wired real `storage.getProactiveState()`. Verified on device via `CallNudgeDeviceTest` (5/5 pass).
[x] Fix 4 (Recurring Reminder rrule Alarm Advance): When `AlarmReceiver` fires for a reminder with `rrule != null`, advance occurrence using `RecurrenceEngine.nextOccurrence(...)`, increment iteration, update `Storage.saveReminder`, `DirectBootAlarmStore.saveAlarm`, and reschedule via `AndroidAlarmScheduler` instead of deleting the reminder row. Verified on device via `AlarmReceiverTest`.
[x] Fix 5 (Authentic Semantic Embedder & Hybrid Search Wiring): Replaced pseudo-random hash with authentic pure-Kotlin `SemanticProjection` (concept clusters + subword character n-grams + L2 normalization + int8 quantization) in `:core` (`SemanticProjection.kt`) and `:app` (`LiteRtEmbedder.kt`). Wired `HybridRetriever` into `Gateway.search_memory`. Wired embedding generation on node create/update and soul fact accept, and deletion on erase. Verified via `HybridRetrieverTest` (5/5 pass) and `EmbedderAndSensingDeviceTest` (3/3 pass on device).
[x] Fix 6 (Runtime Context Sensing & Auto-Export Wiring): Created `ContextSensingManager` in `:app` monitoring Wi-Fi connectivity and motion sensors, feeding `ContextEngine`. Wired `ContextEngine.formatNowContext()` into `ContextBuilder.buildPack()` and `isVehicleHoldActive()` into `NudgeEngine.evaluate()` via `ChatController`. Wired `AutoExportScheduler` into `ReliabilityManager.runSweeper()` to trigger scheduled backup export. Verified on device via `EmbedderAndSensingDeviceTest` (3/3 pass on device).

## Overnight Master Engineering Mandate: Companion Brain Upgrades (M1â€“M9, D-205..D-213)
[x] M1: Gateway Cross-Option Conflict & Ordinal Validation, CheckinBuilder Null-Due, R4 Chip Ordinals, Storage Schema V9 (D-205).
[x] M2: Universal Background Worker AI Extraction & Real Strikethrough Deadlines (D-206).
[x] M3: Autonomous Context Trigger Engine & Errand/Walk Proactive Evaluators (D-207).
[x] M4: Agent Wakeup Self-Scheduling Engine, Safe Fallback Alarms & Break Mode (D-208).
[x] M5: Living Topic Notes, Link References & Dynamic In-Memory Retrieval (D-209).
[x] M6: Cognitive Procrastination Detection, Micro-Break Alarms & Casual Check-in Engine (D-210).
[x] M7: Hands-Free Voice Auto-Listen, VAD Inactivity Loop & Push-to-Talk Barge-In (D-211).
[x] M8: Native Ambient Continuous Listening Service, Presence Gating & 120s Closed-Gate Ring Buffer (D-212).
[x] M9: Privacy-Preserving SSRF-Guarded Smart Web Search Pipeline with ðŸŒ  Toggle (D-213).

## Adversarial Audit 3: Direct Boot Safe Deferral, Streaming Consistency & System Hardening (D-214)
[x] Bug 1.1 (Direct Boot Process Poisoning): Decoupled SQLCipher CE DB initialization in `MineApp.kt` when `!UserManagerCompat.isUserUnlocked(this)`. Implemented `ensureStorageInitialized(): Deferred<Storage>` awaiting `ACTION_USER_UNLOCKED`.
[x] Bug 1.2 (Streaming Message Vanishing): Optimistically appended user sent message and synthesized in-flight bot streaming tokens onto persisted DB messages in `ChatController.kt`.
[x] Bug 1.3 (Hands-Free Stale Snapshot): Wrapped Compose `state` in `rememberUpdatedState` in `MainActivity.kt`. Keyed VAD loop on both state and runtime permission.
[x] Bug 1.4 (Ambient Closed-Gate 120s Ring Buffer): Added 120s RAM ring buffer in `AmbientForegroundService.kt` to transcribe on-demand bookmarks even during closed presence gates. Starts in `Sleeping` until quiet hours/battery clear.
[x] Bug 1.5 (Call Nudge Coalescing & Broadcast Permission): Rescheduled nudge alarms on bursts in `CallStateReceiver.kt`. Enforced `android.permission.READ_PHONE_STATE` broadcast permission.
[x] Bug 1.6 (AlarmReceiver O(1) PK Lookup): Indexed O(1) reminder lookup in `AlarmReceiver.kt` before table scan. Purged DE store on cancel/done.
[x] Bug 1.7 (WhyNudge Dialog Hoisting): Hoisted dialog to root `MineAppUI` and handled across all screens.
[x] Bug 1.8 (NotesScreen Cold-Open Safety): Keyed `LaunchedEffect(storage, searchQuery)` in `NotesScreen.kt` to reload notes on storage unlock.
[x] Bug 1.9 (Negation vs Deferred Hijacking): Guarded postponement regex to require empty open proposals.
[x] Bug 1.10 (Pre-Import Orphan Alarms): Cancelled registered alarms and purged DE store prior to backup restore in `AndroidExportManager.kt`.
[x] Bug 1.11 (Date & Timezone Rollover Robustness): Advancing calendar for `"tonight at 1am"`, sanitized timezones via `DayRollover.safeTimeZone()`, AM/PM disambiguation, and day keys via `DayRollover.computeDayKey()`.
[x] Bug 1.12 (Provider Outbox Fallback): Enqueued turns to `storage.enqueueOutbox(...)` on terminal provider errors.
[x] Bug 1.13 (Adamantite & SSRF Hardening): Blocked IPv4-mapped IPv6 literals in `WebSecurityGuard`, filtered dummy BSSIDs in `ContextSensingManager`, and added `LIMIT 50` on `getHomePriorityList`.

## Forensic Codebase & Architecture Audit Remediation (Sections 2â€“7, D-215)
[x] Section 2.1 (LiteRt Theater Code Elimination): Removed wasteful generative LLM `session.runPrefill` execution from `LiteRtEmbedder.kt`. Standardized on zero-alloc 256-dim Matryoshka projection with explicit logging.
[x] Section 2.2 (On-Device LLM Caching & Format): Thread-safe singleton caching of `Engine` in `AndroidOnDeviceLlmEngine.kt`, Gemma `<start_of_turn>` chat format, and ToolEnvelope wrapping for prose replies.
[x] Section 2.3 (Unwired Features & UI Extensions): Wired `reminder.alarm_sound_uri` into `AlarmReceiver.kt`. Added `combinedClickable` with `onLongClick` in `CalendarViewScreen.kt` for one-tap reminder toggling. Exported living topic notes and day digests in `ReadableMarkdownExporter.kt`.
[x] Section 2.4 (Ambient Listening Hardening): Implemented Worker LLM extraction via `dialogueEngine.buildExtractionPrompt(liveWindow)` and on-device engine. Implemented all sleep blockers (`CHARGING_ONLY`, `THERMAL_PAUSE`, `PAUSE_PLACE`, `DAILY_CAP_REACHED`, `ambient.min_battery_pct`). Added continuous real-time session seconds accounting.
[x] Section 3.1 (Pre-Import Alarms Query): Fixed table name from `registered_alarms` to `alarm_registry` and logged exceptions in `AndroidExportManager.kt`.
[x] Section 3.2 (Universal Capture-First): Offline quick add and outbox enqueuing when API key is blank in `ChatController.sendText`.
[x] Section 3.3 (Self-Healing Storage Deferred): In `MineApp.startStorageInitialization()`, reset exceptionally failed deferreds to allow retry.
[x] Section 3.4 (Worker AI Extraction Guard): Checked `memory.auto_extract != "0"`, filtered `worker.last_extracted_msg_id` and committed `raw_event` rows.
[x] Section 3.5 (Monotonic Day Key Clamp): Clamped `day_key` in `AndroidStorage.insertRawMessage` within a 2-day sanity window.
[x] Section 4.1 (AudioRecorder Mic Leak): Added `try...finally { record.stop(); record.release() }` in `AudioRecorderHelper.kt` and `DisposableEffect(recorder)` in `ChatScreen`.
[x] Section 4.2 (Hardware Collision Arbitration): Yielded ambient listening (`MIC_BUSY`) when user activates in-app recording via `AudioRecorderHelper.isForegroundMicActive`.
[x] Section 4.3 (Hands-Free Deadlock): Handled tool-only/empty assistant turns by speaking receipt confirmation and transitioning to `LISTENING`.
[x] Section 5.1 (Context Sensing Invariants): Enforced silence on empty per D-087 / BP 43 Â§3.5 on `CONTEXT_LEFT_HOME`. Separated `CONTEXT_LEFT_HOME` from `CONTEXT_WALKING_STARTED`. Enforced quiet hours and vehicle hold. Eliminated step sensor double-counting.
[x] Section 5.2 (15-Minute Periodic Sweep): Changed periodic sweep in `BootReceiver.kt` to `reconciler.reconcile(force = false)`.
[x] Section 5.3 (Undo Logging): Added `RawEvent` insertion and 24h undo for `schedule_agent_wakeup`, `upsert_topic_note`, and `link_note_reference`.
[x] Section 5.4 (Post-Import Rebuild & DateResolver): Post-import vector rebuild in `AndroidExportManager.kt`. Extended `DateResolver.kt` for week units, "next week", ISO dates, and Month-Day regexes.
[x] Section 6.1 (Storage Local-Only Contradiction): Added `includeLocalOnly: Boolean = false` parameter to `Storage` queries.
[x] Section 6.2 (Web Search Disabled Notice): Injected prompt notice instructing LLM not to call `web_search` when globe toggle is disabled.
[x] Section 7 (Titanium Architecture Verification): All 658 `:core:test` + 33 `:app:testDebugUnitTest` passing (691 total), `:app:compileDebugAndroidTestKotlin` 0 errors, `:app:assembleRelease` BUILD SUCCESSFUL.
