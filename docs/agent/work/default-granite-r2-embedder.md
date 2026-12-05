# Branching Analysis: Granite R2 Default Embedder (Retiring EmbeddingGemma 2)

Date: 2026-12-06
Scope: Remove Google `EmbeddingGemma 2` (`LiteRtEmbedder`, `embeddinggemma-2-text-270m.litertlm`, license/comments/tests) and make IBM Granite Embedding R2 (`EMBED_GRANITE_SMALL_R2` primary, `EMBED_GRANITE_R2` high-quality sibling) the default embedder across `:core`, `:app`, backup rebuild, model lifecycle, and real hardware verification.

## 1. Goal & Invariant

- **Goal**:
  1. Remove all `EmbeddingGemma 2` runtime/fallback classes, comments, licenses, and device-staging artifacts while retaining `com.google.ai.edge.litertlm:litertlm-android:0.16.1` strictly for on-device Chat LLMs (`AndroidOnDeviceLlmEngine`).
  2. Establish IBM Granite Embedding R2 (`ModelCatalog.DEFAULT_EMBEDDER = EMBED_GRANITE_SMALL_R2`, `ModelCatalog.DEFAULT_EMBEDDER_CHAIN = [EMBED_GRANITE_SMALL_R2, EMBED_GRANITE_R2]`) as the single canonical default embedder across `ModelCatalog`, `AppGraph` startup/restore sync (`syncEmbedderFromStorage`), `MineStore` deletion fallback, and `AndroidExportManager` post-import embedding rebuild.
  3. Keep pure-Kotlin `SemanticProjectionEmbedder` (`hash-projection-v1`, 256-dim) as the zero-weight offline fallback when no Granite R2 (or user-selected) ONNX pack is installed on-device yet, preserving D-078 (no ~54.6 MB model weights bundled inside the APK).
  4. Verify real on-device ONNX Runtime inference of `EMBED_GRANITE_SMALL_R2` (including external weights `model_quantized.onnx_data`, `ByteBpe` + `TemplateProcessing` tokenization, `CLS` pooling, and 384-d quantization) on `moto g73 5G` (`ZD2229P46Y`).
- **Invariants**:
  - Vector namespace isolation: `SwitchableEmbedder.version` (`embed-granite-small-r2-384-v1` vs `hash-projection-v1` vs `embed-minilm-l6-384-v1`) is stored per row in `embedding` and checked by `HybridRetriever`, `AppGraph.KEY_REINDEX_DONE`, and `AndroidExportManager`; incompatible vector spaces are never mixed in cosine similarity.
  - D-078 compliance: APK does not bundle `.onnx` / `.onnx_data` weights.
  - Preserved user choice: if the user explicitly selected `embed-minilm-l6` or `embed-bge-small-en` in `KEY_ACTIVE_EMBEDDER` and it is installed, startup respects that choice; Granite R2 is auto-selected whenever `KEY_ACTIVE_EMBEDDER` is unset/blank (or after deleting the active model when another Granite R2 model is available).
  - Non-destructive local storage: encrypted DB `mine_encrypted.db` on Moto G73 (`ZD2229P46Y`) is never wiped or reset.

## 2. Hypotheses Table

| ID | Hypothesis | Prediction if True | How Tested | Outcome |
|---|---|---|---|---|
| H1 | `LiteRtEmbedder` never runs `.litertlm` embeddings; removing it breaks nothing except its own callers & tests | Only `AppGraph`, `AndroidExportManager`, `LiteRtEmbedderTest`, and `EmbedderAndSensingDeviceTest` import/call `LiteRtEmbedder` | `git grep -n "LiteRtEmbedder"` across entire repo | Confirmed (4 code/test files + Gradle/ProGuard/license comments) |
| H2 | `AppGraph` does not auto-activate `EMBED_GRANITE_SMALL_R2` when `KEY_ACTIVE_EMBEDDER` is blank, even when files are present on disk | `AppGraph.init` checks `if (!chosen.isNullOrBlank())`, leaving `SwitchableEmbedder` stuck on fallback `hash-projection-v1` | Read `AppGraph.kt:72-84` | Confirmed |
| H3 | `AndroidExportManager.importDatabase` hardcodes `LiteRtEmbedder(context)` for post-import rebuild instead of using active/installed Granite R2 | Even with Granite R2 installed, restoring a backup rebuilds embeddings with `hash-projection-v1` | Read `AndroidExportManager.kt:504-513` | Confirmed |
| H4 | `OnnxEmbedder` + `HfTokenizer` on Android handles `EMBED_GRANITE_SMALL_R2` (`onnx/model_quantized.onnx` -> `model.onnx`, external `model_quantized.onnx_data`, ModernBERT `ByteBpe`, `Pooling.CLS`, 384-d) end-to-end on Moto G73 | `OnnxEmbedder(ModelCatalog.EMBED_GRANITE_SMALL_R2, dir)` loads session via filesystem path (finding `model_quantized.onnx_data`), produces 384-d vectors with semantic separation and `<10s` latency | Stage HF files to `/data/local/tmp/models/embed/granite-small-r2`, run Python ORT baseline, and run connected test on `ZD2229P46Y` | Confirmed (`48-60ms` on Moto G73; `simRelated=0.7970` > `simUnrelated=0.7269`, `qHealth=0.8878` > `qTax=0.7572`, matching float32 reference `0.8886`/`0.7637`) |
| H5 | `ModelCatalog` + `ModelManager` + `MineStore` lack an explicit `DEFAULT_EMBEDDER_CHAIN` and `/data/local/tmp/models` debug staging lookup (unlike `VoiceModelPaths`) | Debug device runs with staged Granite R2 files under `/data/local/tmp/models/embed/granite-small-r2` cannot auto-activate in `AppGraph` unless `ModelManager` resolves debug-staged dirs cleanly | Read `ModelManager.kt:64-72` & `VoiceModelPaths.kt:61-78` | Confirmed |

## 3. Mandatory Nine Angles

1. **Architecture / Module Boundaries**:
   - `:core` owns `ModelCatalog.DEFAULT_EMBEDDER`, `ModelCatalog.DEFAULT_EMBEDDER_CHAIN`, and pure selection helper `ModelCatalog.selectDefaultEmbedder(...)` (zero Android imports, fully JVM-unit-testable).
   - `:app` owns `SemanticProjectionEmbedder` (renamed clean replacement for `LiteRtEmbedder`, keeping `"hash-projection-v1"` so offline pre-download vectors keep working cleanly), `OnnxEmbedder`, `SwitchableEmbedder`, `ModelManager`, `AppGraph`, `MineStore`, and `AndroidExportManager`.
2. **Startup & Default Auto-Activation (`AppGraph` / `ModelManager`)**:
   - `ModelManager.resolveInstalledDir(entry)` checks `files/models/<installDir>` (requiring `.complete` when `needsMarker` is true) first, and only in `BuildConfig.DEBUG` falls back to `/data/local/tmp/models/<installDir>` when `entry.requiredFiles` all exist — mirroring `VoiceModelPaths.resolve(context)`. Wait: `isInstalled(entry)` checks `resolveInstalledDir(entry) != null` so `S44Models` and `AppGraph.activateEmbedder(id)` behave consistently for both user-downloaded and dev-staged models; `delete(id)` deletes `dirOf(entry)` safely (`deleteRecursively` on internal storage; no crash if staged under read-only `/data/local/tmp` though `/data/local/tmp` is shell-owned). Even cleaner: distinguish `isDeletable(entry)` if needed, or note in `ModelManager` that `isInstalled` reflects usable availability (`resolveInstalledDir(entry) != null`). Wait: if a real user never has `/data/local/tmp/models` or runs a release build (`BuildConfig.DEBUG == false`), `/data/local/tmp` is never consulted!
   - When `AppGraph.init` runs: read `KEY_ACTIVE_EMBEDDER` (`chosen`). If non-blank: try `activateEmbedder(chosen)`; only set `ui.models.embedder_error` when `chosen` fails to load or is missing (unless `chosen` is blank). If `chosen` is null/blank: ask `modelManager.resolveDefaultEmbedder()` -> `ModelCatalog.DEFAULT_EMBEDDER_CHAIN` (`embed-granite-small-r2`, then `embed-granite-r2`); if found and `activateEmbedder(defaultEntry.id)` succeeds, persist `KEY_ACTIVE_EMBEDDER = defaultEntry.id` and `ui.models.embedder_error = ""`. Note: if neither Granite R2 pack is installed on first boot (expected for normal release installs before user clicks Download per D-078), `AppGraph` silently stays on `SemanticProjectionEmbedder` with zero error banner!
3. **Backup Export / Import Rebuild (`AndroidExportManager`)**:
   - Remove hardcoded `com.anchor.mine.retrieval.LiteRtEmbedder(context)` at `AndroidExportManager.kt:509`.
   - Accept optional `activeEmbedderProvider: (() -> com.anchor.core.retrieval.Embedder?)? = null` OR resolve directly after DB swap from `rebuildStorage.getSetting(ModelCatalog.KEY_ACTIVE_EMBEDDER)` and `ModelManager.resolveInstalledDir(context, ...)` (`DEFAULT_EMBEDDER_CHAIN` fallback):
     - If an explicit `activeEmbedderProvider` returns an already-loaded active `Embedder` (e.g., running `AppGraph.embedder` once initialized), use it without opening a duplicate ORT session! Wait: what if the imported DB contains a DIFFERENT `KEY_ACTIVE_EMBEDDER` preference than the running process's current in-memory `embedder`? Even better: resolve `targetEntry = ModelCatalog.selectDefaultEmbedder(importedChosen) { ModelManager.resolveDirStatic(context, it) != null }`; if running `activeEmbedderProvider` matches `targetEntry?.let { ModelCatalog.embedVersion(it) } ?: SemanticProjectionEmbedder.HASH_VERSION`, reuse it; otherwise open temporary `OnnxEmbedder(targetEntry, dir)` cleanly inside `use { rebuildManager.executeRebuild(plan, it) }` or fall back to `SemanticProjectionEmbedder()`. Also update `KEY_REINDEX_DONE` if the rebuild completed all active nodes & soul facts? Notice `RebuildManager` only embeds nodes (not `soul_fact`), so leaving `AppGraph.startReindex()` to finish soul facts or leaving `KEY_REINDEX_DONE` check intact preserves full correctness while immediately populating node vectors with Granite R2!
4. **Delete & Model-Switch Lifecycle (`MineStore`)**:
   - In `MineStore`: when `DeleteModel` deletes the currently active embedder (`e.embed != null && g.embedder.activeId == e.id`): instead of unconditionally dropping to projection (`activateEmbedder(null)`), try activating another installed Granite R2 model in `ModelCatalog.DEFAULT_EMBEDDER_CHAIN` (`firstOrNull { it.id != e.id && g.modelManager.isInstalled(it) }`). If found, activate it, save `KEY_ACTIVE_EMBEDDER = next.id`, clear error, and trigger `g.startReindex()`; otherwise clear `KEY_ACTIVE_EMBEDDER = ""`, `activateEmbedder(null)`, and trigger `g.startReindex()` so `SemanticProjectionEmbedder` re-indexes cleanly.
   - Wait: check `onModelInstalled` (`MineStore.kt:1047`): if a user currently has NO `KEY_ACTIVE_EMBEDDER` set (or is on fallback), installing any embedder (and Granite Small R2 is first/recommended in the list) calls `activateModel(entry.id)` automatically. What if the user has a non-Granite embedder? That keeps working.
5. **UI & Copy (`NewScreens.kt`, `Onboarding.kt`)**:
   - In `S44Models` / `ModelGroup`, keep visual layout unchanged. `ModelCatalog.EMBED_GRANITE_SMALL_R2` is already first in `ModelCatalog.ALL` under `ModelAssetKind.EMBED` and has `recommended = true` (`"Recommended"` badge, and `ModelCatalog.DEFAULT_EMBEDDER.id == e.id`). Adding a subtitle mention or `"Default"` / `"Recommended"`? Existing `"Recommended"` + `"In use"` badges already fit `Row` cleanly without risking narrow-screen ellipsis regressions in `LargeScreenAdaptiveTest`!
6. **External Weights, Tokenizer & ORT Runtime on Real ARM64 Device**:
   - `EMBED_GRANITE_SMALL_R2` has external tensor data `model_quantized.onnx_data` (~51.9 MB) referenced by protobuf `external_data` inside `model.onnx` (~599 KB).
   - `OnnxEmbedder` loads via `env.createSession(File(dir, spec.onnxFile).absolutePath, opts)` (line 45) — passing the file path (not `ByteArray`) lets ONNX Runtime locate `model_quantized.onnx_data` in the same directory!
   - `tokenizer.json` uses ModernBERT `BPE` + `NFC` + `ByteLevel(use_regex=true)` + `TemplateProcessing([CLS] $A [SEP])`; verified present in `HfTokenizer.kt` (`ByteBpe` + `TemplateProcessing`), must be proven end-to-end in `OnnxEmbedder` on Moto G73!
7. **Concurrency, Release R8, & Memory**:
   - `OnnxEmbedder` is `Closeable` and `SwitchableEmbedder` retires old `Slot`s with `inFlight` reference counting (`closeIfIdle`). Opening an extra `OnnxEmbedder` during `AndroidExportManager.importDatabase` must always happen inside Kotlin `.use { ... }`.
   - ProGuard keeps `ai.onnxruntime.**` (`app/proguard-rules.pro:57`). Remove only the stale `(EmbeddingGemma 2)` text in comments/licenses (`app/build.gradle.kts:373`, `app/proguard-rules.pro:47`, `THIRD_PARTY_LICENSES.md:63`) without removing `litertlm-android` (required by chat LLMs).
8. **Backward Compatibility & Migrations**:
   - DB schema (`embedding` table) stores `model_version` string and arbitrary `ByteArray` + `scale` (`dim` 256 for projection or 384/768 for Granite R2). Zero SQL schema migration needed!
   - Removing `LiteRtEmbedder` requires checking `Embedder.kt` comment (`"egemma2-text-256-int8-v1"`), `SemanticProjectionEmbedder.kt` (`HASH_VERSION = "hash-projection-v1"` preserved for fallback continuity), and `SemanticProjection.kt` (`"task: search result | "` / `"task: search query | "` prefixes inside `SemanticProjectionEmbedder` and `PureKotlinEmbedder` must NOT break `SemanticProjection` tests).
9. **Test Strategy**:
   - `:core`: unit tests in `ModelCatalogEmbedderDefaultTest` (or `HfTokenizerTest`) asserting `DEFAULT_EMBEDDER == EMBED_GRANITE_SMALL_R2`, `DEFAULT_EMBEDDER_CHAIN == [EMBED_GRANITE_SMALL_R2, EMBED_GRANITE_R2]`, `selectDefaultEmbedder` honoring explicit installed choice, falling back cleanly to Granite Small R2 -> Granite R2 -> `null`.
   - `:app` JVM tests: replace `LiteRtEmbedderTest` with `SemanticProjectionEmbedderTest` (testing 256-dim `QuantVector`, query/doc asymmetry, determinism, zero `EmbeddingGemma 2` references) plus `EmbedderSelectionPolicyTest` / `AndroidExportManager` check if applicable.
   - `:app` Android device tests (`EmbedderAndSensingDeviceTest`): add `testOnnxEmbedder_GraniteSmallR2RealOrtInference_AndSwitchableLifecycle` verifying `/data/local/tmp/models/embed/granite-small-r2` external weights load, 384 dims, `<10s` inference, semantic similarity `doctor`/`physician` vs `tax audit`, and `SwitchableEmbedder` switch between Granite Small R2, MiniLM, and fallback; update existing fallback test from `LiteRtEmbedder` to `SemanticProjectionEmbedder`.
   - Cold-start verification on Moto G73 (`ZD2229P46Y`): launch debug app after staging `granite-small-r2`, verify via `logcat` / app state that Granite Small R2 activates smoothly alongside Sherpa-ONNX with zero `UnsatisfiedLinkError` or crash.

## 4. Evidence Log

- `git grep` confirmed `LiteRtEmbedder` exists only in `LiteRtEmbedder.kt`, `AppGraph.kt`, `AndroidExportManager.kt`, `LiteRtEmbedderTest.kt`, and `EmbedderAndSensingDeviceTest.kt`.
- Verified HF download `onnx-community/granite-embedding-small-english-r2-ONNX` in `models_staging/embed/granite-small-r2/`:
  - `model.onnx` (`598,902` B)
  - `model_quantized.onnx_data` (`51,885,568` B)
  - `tokenizer.json` (`2,128,614` B)
- Confirmed `core/src/main/java/com/anchor/core/voice/ModelCatalog.kt:228-255` already defines `EMBED_GRANITE_SMALL_R2` (`recommended = true`) and `EMBED_GRANITE_R2`.
- Confirmed `app/src/main/java/com/anchor/mine/voice/VoiceModelPaths.kt:67-69` already established the `BuildConfig.DEBUG` -> `/data/local/tmp/models` resolution convention in this codebase.
- Verified upstream HF `1_Pooling/config.json` (`pooling_mode_cls_token: true`) and Python `onnxruntime` float32 `sentence_embedding` parity against CLS pooling (`max_diff = 0.0`, `batch related=0.7885`, `unrelated=0.7265`, `q->health=0.8886`, `q->tax=0.7637`), explaining Granite R2's narrower anisotropic cosine range vs MiniLM and aligning hardware assertions cleanly.

## 5. Decision

- Implement Option A cleanly across `:core` and `:app`:
  - Add `ModelCatalog.DEFAULT_EMBEDDER`, `ModelCatalog.DEFAULT_EMBEDDER_CHAIN`, and `ModelCatalog.selectDefaultEmbedder(...)` (with trim + non-embed guard) in `:core`.
  - Replace `LiteRtEmbedder.kt` with `SemanticProjectionEmbedder.kt` (`HASH_VERSION = "hash-projection-v1"`), removing all `EmbeddingGemma 2` / `egemma2` / `LiteRtLmJni` code from embedding paths while leaving `litertlm-android` intact for Chat LLMs.
  - Add `ModelManager.resolveInstalledDir(context, entry)` (`files/models/...` with `.complete` marker, and `BuildConfig.DEBUG` `/data/local/tmp/models/...` using `.exists()` for file/dir `requiredFiles`, deleting `.staged_hidden` only after verified download completion), extract `AppGraph.syncEmbedderFromStorage()`, update `MineStore` delete + backup-import sync, and update `AndroidExportManager` post-import rebuild (clearing stale `KEY_REINDEX_DONE`, reusing matching `activeEmbedderProvider`, opening/closing scoped `transientRebuildHelper` when `postImportStorage == null`).
  - Remove stale `/data/local/tmp/models/embeddinggemma-2-text-270m.litertlm` from Moto G73, stage `/data/local/tmp/models/embed/granite-small-r2/`, and prove real ORT external-weights Granite R2 execution in `EmbedderAndSensingDeviceTest`, `ExportTest`, and the full connected suite.

## 6. Pre-Mortem (Top 3 Risks & Mitigations)

1. **External `.onnx_data` resolution or ModernBERT `ByteBpe` failure in `OnnxEmbedder` on Moto G73**:
   - *Risk*: `OrtSession` fails to open `model_quantized.onnx_data`, or Granite R2 produces flat/constant embeddings with `Pooling.CLS` + `HfTokenizer`.
   - *Mitigation*: Verified live on Moto G73 inside `EmbedderAndSensingDeviceTest` checking actual 384-d cosine separation (`simRelated >= 0.70f`, `simRelated > simUnrelated + 0.04f`, `simQueryHealth > simQueryTax + 0.10f`) and `48-60ms` latency, matching float32 Python ORT parity.
2. **Double ORT session, stale in-memory state, or helper leak during `AndroidExportManager.importDatabase`**:
   - *Risk*: Opening `OnnxEmbedder` during backup restore closes an active `AppGraph` session, leaves `AppGraph.embedder` mismatched after `ReloadStorage`, leaves stale `KEY_REINDEX_DONE` skipping imported `soul_fact`s, or re-opens closed `this.dbHelper`.
   - *Mitigation*: Inject `activeEmbedderProvider` (reused without closing if `targetVersion` matches; standalone `OnnxEmbedder` closed in `finally`), clear `KEY_REINDEX_DONE` on import, call `graph?.syncEmbedderFromStorage()` after `ReloadStorage` in `MineStore.backupImport`, and scope `transientRebuildHelper` in `try/finally` when `postImportStorage == null`.
3. **`isInstalled` on debug `/data/local/tmp/models` interfering with `DeleteModel` or release behavior**:
   - *Risk*: `DeleteModel` deletes internal files while `/data/local/tmp/models/...` remains present, failed/cancelled downloads delete `.staged_hidden` prematurely, directory `requiredFiles` fail `.isFile`, or release build reads `/data/local/tmp`.
   - *Mitigation*: Guard `/data/local/tmp/models` strictly behind `BuildConfig.DEBUG`, check `.exists()`, delete `.staged_hidden` only on verified download completion, and handle both `activeId` and persisted `KEY_ACTIVE_EMBEDDER` on delete.
