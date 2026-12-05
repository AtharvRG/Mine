# Blueprint Patches

This file documents all proposed modifications to the upstream architecture blueprints in `D:\CnP\MDocs (Attempt 3)`.
Upstream blueprint files are strictly read-only; all deviations or additions must be recorded here with exact references, current text, proposed text, and rationale.

---

## Patch 1: Add `follow_up` Edge Type

- **Target File**: `13-nodes-edges-statuses.md`
- **Section**: `3.6 Edge types`
- **Architectural Decision**: `D-106`

### Current Text
```markdown
| Edge               | Meaning                                        | Direction                 | Effect in the app                                   |
| ------------------ | ---------------------------------------------- | ------------------------- | --------------------------------------------------- |
| `part_of`        | Sub-task of a goal or project                  | child to parent           | Progress rolls up                                   |
| `depends_on`     | Cannot proceed until the target is done        | dependent to prerequisite | Nudge the prerequisite, not the dependent           |
| `supports`       | Helps the target succeed                       | from to target            | Context for advice                                  |
| `conflicts_with` | Contradicts or collides with the target        | symmetric                 | Conflict nudge candidate                            |
| `elevates`       | Raises the importance or urgency of the target | from to target            | Priority boost                                      |
| `negates`        | Makes the target moot                          | from to target            | Proposes cancelling the target (never auto-cancels) |
| `supersedes`     | Newer replaces older                           | new to old                | Old becomes `superseded`                          |
| `involves`       | Mentions a person                              | node to person            | People lookup                                       |
| `at`            | Takes place at a place                         | node to place            | Sensing triggers (`43` 3.5)                 |
| `constrained_by` | Limited by a Soul fact                         | node to soul fact         | Warnings (for example sweets at a party)            |
| `relates_to`     | Weak generic link                              | from to target            | Retrieval only                                      |
```

### Proposed Text
```markdown
| Edge               | Meaning                                        | Direction                 | Effect in the app                                   |
| ------------------ | ---------------------------------------------- | ------------------------- | --------------------------------------------------- |
| `part_of`        | Sub-task of a goal or project                  | child to parent           | Progress rolls up                                   |
| `depends_on`     | Cannot proceed until the target is done        | dependent to prerequisite | Nudge the prerequisite, not the dependent           |
| `follow_up`      | Subsequent action or next step after a task   | prior to follow-up        | Sequenced follow-up execution and relationship link |
| `supports`       | Helps the target succeed                       | from to target            | Context for advice                                  |
| `conflicts_with` | Contradicts or collides with the target        | symmetric                 | Conflict nudge candidate                            |
| `elevates`       | Raises the importance or urgency of the target | from to target            | Priority boost                                      |
| `negates`        | Makes the target moot                          | from to target            | Proposes cancelling the target (never auto-cancels) |
| `supersedes`     | Newer replaces older                           | new to old                | Old becomes `superseded`                          |
| `involves`       | Mentions a person                              | node to person            | People lookup                                       |
| `at`            | Takes place at a place                         | node to place            | Sensing triggers (`43` 3.5)                 |
| `constrained_by` | Limited by a Soul fact                         | node to soul fact         | Warnings (for example sweets at a party)            |
| `relates_to`     | Weak generic link                              | from to target            | Retrieval only                                      |
```

### Rationale
Per Decision D-106, a dedicated `follow_up` edge type was introduced to link follow-up tasks arising from existing nodes. Overloading `depends_on` was rejected because follow-ups are sequential extensions rather than blocking prerequisites. Overloading `relates_to` was rejected because it lacks the semantic directionality needed for follow-up traversals and UI state wiring (`UiAction.AddFollowUp`, `UiAction.RemoveFollowUp`).

---

## Patch 2: Replace `EmbeddingGemma 2` Default Embedder with IBM Granite Embedding R2 (`D-229`)

- **Target File**: `21-retrieval-embeddings.md`
- **Section**: `3.1 The embedding model`
- **Architectural Decision**: `D-229` (preserving `D-078` zero-bundled-weights)

### Current Text (Excerpted Lines 21-41)
```markdown
### 3.1 The embedding model

- **EmbeddingGemma 2, text-only variant** (D-025). Runs on device through LiteRT. Output vectors are truncated with [...]
- Because all modalities share one embedding space, adding audio or image search later does not require
  re-embedding stored text.
- The model file is **downloaded on first run** (not bundled), checksum verified, stored in app-private storage.
[...]
interface Embedder {
    val version: String      // e.g. "egemma2-text-256-int8-v1"
    suspend fun embed(texts: List<String>, kind: Kind): List<QuantVector>   // Kind = QUERY | DOCUMENT
```

### Proposed Text
```markdown
### 3.1 The embedding model

- **IBM Granite Embedding R2 (`granite-embedding-small-english-r2-ONNX`, `EMBED_GRANITE_SMALL_R2` 384-d INT8 primary; `EMBED_GRANITE_R2` 768-d INT8 sibling fallback)** (D-229). Runs on device through ONNX Runtime (`OnnxEmbedder` / `OrtRuntime`), selected via `ModelCatalog.DEFAULT_EMBEDDER` and `ModelCatalog.selectDefaultEmbedder(...)`.
- When no ONNX embedding model is installed (e.g., before optional download or after deletion), `SemanticProjectionEmbedder` (`HASH_VERSION = "hash-projection-v1"`, `dim = 256`) provides a zero-weight deterministic offline fallback alongside FTS5 BM25 keyword search (preserving D-078).
- Model weights are **not bundled in the APK** (`app-debug.apk` carries `0` model weights); downloads are user-triggered via `ModelManager` with SHA-256 verification and `ModelCatalog` license metadata, or developer-staged in `BuildConfig.DEBUG` under `/data/local/tmp/models/`.
- On model activation, deletion, or encrypted backup restore (`AndroidExportManager` / `MineStore`), version stamps (`model_version`) trigger safe switch and rebuild via `SwitchableEmbedder` and `RebuildManager`.
[...]
interface Embedder {
    val version: String      // e.g. "embed-granite-small-r2-384-v1"
    suspend fun embed(texts: List<String>, kind: Kind): List<QuantVector>   // Kind = QUERY | DOCUMENT
```

### Rationale
Per Decision D-229, Google's `EmbeddingGemma 2` (`LiteRtEmbedder` / `embeddinggemma-2-text-270m.litertlm`) was retired in favor of Apache-2.0 licensed IBM Granite Embedding R2 via ONNX Runtime (`OnnxEmbedder`), keeping `litertlm-android` scoped exclusively to on-device chat LLMs (`AndroidOnDeviceLlmEngine`). Deterministic `SemanticProjectionEmbedder` cleanly fills the zero-weight pre-download gap while real ModernBERT CLS inference executes in ONNX Runtime when Granite R2 is installed or debug-staged.
