// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.voice

/**
 * Every downloadable on-device model (blueprint 60 §3.4): what it is, where it comes from, how
 * big it is, its licence, and where it lives under `files/models/`. Weights are never bundled
 * (D-078); the user downloads them after seeing size and terms.
 *
 * Integrity: for Hugging Face sources the expected SHA-256 of every large file is read at
 * download time from the repository's tree API (Git LFS object id) and checked after the
 * download; small text files are checked by size. [Source.Direct] files carry a pinned SHA-256.
 */
object ModelCatalog {

    sealed interface Source {
        /** Files from a Hugging Face model repo, selected by [include] (prefix or exact path). */
        data class HuggingFace(val repo: String, val revision: String = "main", val include: List<String>, val rename: Map<String, String> = emptyMap()) : Source
        /** One file at a fixed URL with a pinned checksum. */
        data class Direct(val url: String, val sha256: String, val sizeBytes: Long, val fileName: String) : Source

        /**
         * One file chosen from a Hugging Face repo at download time, because its file names change
         * between uploads. Candidates end with [extension] and are at most [maxBytes]; files built
         * for one chip (NPU builds) are skipped. The first [prefer] pattern a name contains wins
         * (earlier is better); ties go to the smaller file. The pick is saved as [saveAs].
         */
        /**
         * Files listed by a JSON manifest at [baseUrl] + [manifest]: its `files` object maps each
         * file name to `{sha256, bytes}`, and every listed file is checked against it. [optional]
         * files are fetched when present (no checksum; a 404 is fine).
         */
        data class Manifest(val baseUrl: String, val manifest: String, val optional: List<String> = emptyList()) : Source

        data class HuggingFacePick(
            val repo: String,
            val revision: String = "main",
            val extension: String = ".litertlm",
            val maxBytes: Long,
            val prefer: List<String> = LLM_PREFERENCE,
            val saveAs: String = LLM_FILE,
        ) : Source
    }

    /** A file in a repo listing, as the picker sees it. */
    data class RepoFile(val path: String, val size: Long)

    /** Chip-specific builds (Qualcomm/MediaTek/Tensor NPUs, web) that won't run on an ordinary CPU/GPU. */
    private val CHIP_SPECIFIC = Regex("""(?i)(_sm\d{4}|_mt\d{4}|qualcomm|mediatek|_npu|_tpu|tensor_g\d|_web\b|_web\.)""")

    /**
     * Chooses the file to download for [src] from a repo listing, or null when nothing fits.
     * Pure, so it is tested without the network.
     */
    fun pick(src: Source.HuggingFacePick, files: List<RepoFile>): RepoFile? {
        val ext = src.extension.lowercase()
        val candidates = files.filter { f ->
            val name = f.path.substringAfterLast('/')
            name.lowercase().endsWith(ext) && f.size in 1..src.maxBytes && !CHIP_SPECIFIC.containsMatchIn(name)
        }
        if (candidates.isEmpty()) return null
        fun rank(f: RepoFile): Int {
            val name = f.path.substringAfterLast('/').lowercase()
            val i = src.prefer.indexOfFirst { name.contains(it.lowercase()) }
            return if (i < 0) src.prefer.size else i
        }
        return candidates.minWith(compareBy<RepoFile>({ rank(it) }, { it.size }, { it.path }))
    }

    /** How Mine talks to a local chat model. */
    enum class LlmFamily { QWEN_CHATML, DEEPSEEK_R1, PHI4, GEMMA }

    data class LlmSpec(
        val family: LlmFamily,
        /** The KV-cache size the picked build was exported with (`ekv4096` = 4096 tokens). */
        val contextTokens: Int = 4096,
        /** Below this much RAM the model may be closed by Android mid-reply. */
        val recommendedRamGb: Int,
        /** True when the model writes `<think>…</think>` before its answer. */
        val thinks: Boolean = false,
    )

    enum class Pooling { CLS, MEAN }
    enum class TokenizerKind { WORDPIECE, BYTE_BPE }

    data class EmbedSpec(
        val onnxFile: String,
        val dim: Int,
        val pooling: Pooling,
        val tokenizer: TokenizerKind,
        val queryPrefix: String = "",
        val documentPrefix: String = "",
        val maxTokens: Int = 512,
    )

    data class Entry(
        val id: String,
        val kind: ModelAssetKind,
        val name: String,
        val summary: String,
        val approxBytes: Long,
        val license: String,
        val licenseUrl: String,
        /** Folder under `files/models/`. Must match what the loader expects (see VoiceModelPaths). */
        val installDir: String,
        val source: Source,
        /** Files that must exist (relative to [installDir]) for the model to count as installed. */
        val requiredFiles: List<String>,
        val embed: EmbedSpec? = null,
        /** Shown in the app wherever this model's output is used, when its licence asks for it. */
        val attribution: String? = null,
        /** Where [attribution] links to. */
        val attributionUrl: String? = null,
        /** False when Mine can't run this model on Android yet: listed so the user knows why. */
        val runnable: Boolean = true,
        val note: String? = null,
        val recommended: Boolean = false,
        val llm: LlmSpec? = null,
        /** Shown instead of the download button when [runnable] is false. */
        val unavailableLabel: String = "Can't run on Android yet",
    )

    // ---- speech --------------------------------------------------------------------------------

    val SILERO_VAD = Entry(
        id = "vad-silero", kind = ModelAssetKind.VAD, name = "Silero VAD",
        summary = "Finds where speech starts and stops. Needed for clean listening and voice enrolment.",
        approxBytes = 643_854, license = "MIT", licenseUrl = "https://github.com/snakers4/silero-vad/blob/master/LICENSE",
        installDir = "vad",
        source = Source.Direct(
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
            sha256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
            sizeBytes = 643_854, fileName = "silero_vad.onnx",
        ),
        requiredFiles = listOf("silero_vad.onnx"),
        recommended = true,
    )

    val SPEAKER_CAMPPLUS = Entry(
        id = "speaker-campplus-en", kind = ModelAssetKind.SPEAKER, name = "CAM++ speaker model (English)",
        summary = "Turns a voice into an x-vector so Mine can tell you from everyone else.",
        approxBytes = 29_600_000, license = "Apache-2.0", licenseUrl = "https://github.com/modelscope/3D-Speaker/blob/main/LICENSE",
        installDir = "speaker",
        source = Source.HuggingFace(
            "csukuangfj/speaker-embedding-models",
            include = listOf("3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx"),
            rename = mapOf("3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx" to "campplus.onnx"),
        ),
        requiredFiles = listOf("campplus.onnx"),
        recommended = true,
    )

    val STT_ZIPFORMER_EN = Entry(
        id = "stt-zipformer-en", kind = ModelAssetKind.STT, name = "Zipformer speech-to-text (English)",
        summary = "Private, offline transcription for voice chat and listening.",
        approxBytes = 72_660_000, license = "Apache-2.0", licenseUrl = "https://github.com/k2-fsa/icefall/blob/master/LICENSE",
        installDir = "stt/zipformer",
        source = Source.HuggingFace(
            "csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26",
            include = listOf(
                "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
                "decoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
                "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
                "tokens.txt",
            ),
        ),
        requiredFiles = listOf(
            "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
            "decoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
            "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
            "tokens.txt",
        ),
        recommended = true,
    )

    // ---- text to speech --------------------------------------------------------------------------

    val TTS_KOKORO = Entry(
        id = "tts-kokoro-int8", kind = ModelAssetKind.TTS, name = "Kokoro (int8)",
        summary = "Natural voices, including British ones. About 185 MB.",
        approxBytes = 185_000_000, license = "Apache-2.0", licenseUrl = "https://huggingface.co/hexgrad/Kokoro-82M",
        installDir = "tts/kokoro",
        source = Source.HuggingFace(
            "csukuangfj/kokoro-int8-multi-lang-v1_1",
            include = listOf("model.int8.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-gb-en.txt", "espeak-ng-data/", "dict/"),
        ),
        requiredFiles = listOf("model.int8.onnx", "voices.bin", "tokens.txt", "espeak-ng-data"),
    )

    val TTS_KITTEN = Entry(
        id = "tts-kitten-nano", kind = ModelAssetKind.TTS, name = "Kitten TTS nano",
        summary = "Tiny and quick: about 34 MB with its pronunciation data.",
        approxBytes = 34_000_000, license = "Apache-2.0", licenseUrl = "https://huggingface.co/KittenML",
        installDir = "tts/kitten",
        source = Source.HuggingFace(
            "csukuangfj/kitten-nano-en-v0_2-fp16",
            include = listOf("model.fp16.onnx", "voices.bin", "tokens.txt", "espeak-ng-data/"),
        ),
        requiredFiles = listOf("model.fp16.onnx", "voices.bin", "tokens.txt", "espeak-ng-data"),
        recommended = true,
    )

    val TTS_UNDERDOG_WOOF = Entry(
        id = "tts-underdog-woof", kind = ModelAssetKind.TTS, name = "Underdog Woof",
        summary = "Expressive English voices, Juno and Mira. Runs on the phone, about 45 MB.",
        approxBytes = 45_000_000, license = "Underdog Non-Commercial 1.0",
        licenseUrl = "https://huggingface.co/ConwayResearch/Underdog-Woof",
        installDir = "tts/woof",
        // Converted to ONNX with woof-export/export_woof_onnx.py and hosted with its LICENSE, NOTICE and CHANGES.md.
        source = Source.Manifest(
            baseUrl = "https://github.com/AtharvRG/woof/raw/main/",
            manifest = "woof_config.json",
            optional = listOf("respell.tsv", "LICENSE", "NOTICE", "CHANGES.md"),
        ),
        requiredFiles = listOf("woof_config.json", "woof_prefix.onnx", "woof_step.onnx", "woof_decoder.onnx"),
        attribution = "Voice by Underdog Woof",
        attributionUrl = "https://underdog.ai",
        note = "Free for personal, non-commercial use with the credit \"Voice by Underdog Woof\". Commercial use needs a licence from Underdog.",
    )

    /** Which Woof voice speaks ("juno" or "mira"). */
    const val KEY_WOOF_VOICE = "voice.tts.woof_voice"

    // ---- embeddings (search memory) ----------------------------------------------------------------

    val EMBED_GRANITE_SMALL_R2 = Entry(
        id = "embed-granite-small-r2", kind = ModelAssetKind.EMBED, name = "IBM Granite Embedding small R2",
        summary = "47M parameters, 384 dimensions, English. Strong retrieval for its size. ~53 MB (int8).",
        approxBytes = 54_610_000, license = "Apache-2.0", licenseUrl = "https://huggingface.co/ibm-granite/granite-embedding-small-english-r2",
        installDir = "embed/granite-small-r2",
        source = Source.HuggingFace(
            "onnx-community/granite-embedding-small-english-r2-ONNX",
            include = listOf("onnx/model_quantized.onnx", "onnx/model_quantized.onnx_data", "tokenizer.json"),
            rename = mapOf("onnx/model_quantized.onnx" to "model.onnx", "onnx/model_quantized.onnx_data" to "model_quantized.onnx_data"),
        ),
        requiredFiles = listOf("model.onnx", "model_quantized.onnx_data", "tokenizer.json"),
        embed = EmbedSpec("model.onnx", dim = 384, pooling = Pooling.CLS, tokenizer = TokenizerKind.BYTE_BPE),
        recommended = true,
    )

    val EMBED_GRANITE_R2 = Entry(
        id = "embed-granite-r2", kind = ModelAssetKind.EMBED, name = "IBM Granite Embedding R2",
        summary = "149M parameters, 768 dimensions, English. Best quality here, slower. ~160 MB (int8).",
        approxBytes = 160_850_000, license = "Apache-2.0", licenseUrl = "https://huggingface.co/ibm-granite/granite-embedding-english-r2",
        installDir = "embed/granite-r2",
        source = Source.HuggingFace(
            "onnx-community/granite-embedding-english-r2-ONNX",
            include = listOf("onnx/model_quantized.onnx", "onnx/model_quantized.onnx_data", "tokenizer.json"),
            rename = mapOf("onnx/model_quantized.onnx" to "model.onnx", "onnx/model_quantized.onnx_data" to "model_quantized.onnx_data"),
        ),
        requiredFiles = listOf("model.onnx", "model_quantized.onnx_data", "tokenizer.json"),
        embed = EmbedSpec("model.onnx", dim = 768, pooling = Pooling.CLS, tokenizer = TokenizerKind.BYTE_BPE),
    )

    val EMBED_MINILM = Entry(
        id = "embed-minilm-l6", kind = ModelAssetKind.EMBED, name = "all-MiniLM-L6-v2",
        summary = "The classic small embedder: 22M parameters, 384 dimensions, very fast. ~23 MB.",
        approxBytes = 23_500_000, license = "Apache-2.0", licenseUrl = "https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2",
        installDir = "embed/minilm-l6",
        source = Source.HuggingFace(
            "sentence-transformers/all-MiniLM-L6-v2",
            include = listOf("onnx/model_qint8_arm64.onnx", "tokenizer.json"),
            rename = mapOf("onnx/model_qint8_arm64.onnx" to "model.onnx"),
        ),
        requiredFiles = listOf("model.onnx", "tokenizer.json"),
        embed = EmbedSpec("model.onnx", dim = 384, pooling = Pooling.MEAN, tokenizer = TokenizerKind.WORDPIECE, maxTokens = 256),
    )

    val EMBED_BGE_SMALL = Entry(
        id = "embed-bge-small-en", kind = ModelAssetKind.EMBED, name = "BGE small English v1.5",
        summary = "33M parameters, 384 dimensions, good general retrieval. ~34 MB (int8).",
        approxBytes = 34_500_000, license = "MIT", licenseUrl = "https://huggingface.co/BAAI/bge-small-en-v1.5",
        installDir = "embed/bge-small-en",
        source = Source.HuggingFace(
            "Xenova/bge-small-en-v1.5",
            include = listOf("onnx/model_quantized.onnx", "tokenizer.json"),
            rename = mapOf("onnx/model_quantized.onnx" to "model.onnx"),
        ),
        requiredFiles = listOf("model.onnx", "tokenizer.json"),
        embed = EmbedSpec(
            "model.onnx", dim = 384, pooling = Pooling.CLS, tokenizer = TokenizerKind.WORDPIECE,
            queryPrefix = "Represent this sentence for searching relevant passages: ",
        ),
    )

    // ---- on-device chat (last backup, LiteRT-LM) ---------------------------------------------------

    /** Preferred builds, best first: int8 with the 4096-token cache, then the 1280 one, then any int8. */
    val LLM_PREFERENCE = listOf("q8_ekv4096", "q8_ekv1280", "q8")
    /** Every on-device chat model is saved under this name, whatever the repo called it. */
    const val LLM_FILE = "model.litertlm"

    val LLM_QWEN_1_5B = Entry(
        id = "llm-qwen2.5-1.5b", kind = ModelAssetKind.LLM, name = "Qwen2.5 1.5B Instruct",
        summary = "The best all-round backup for this phone: quick, follows instructions, about 1.6 GB.",
        approxBytes = 1_600_000_000, license = "Apache-2.0", licenseUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct/blob/main/LICENSE",
        installDir = "llm/qwen2.5-1.5b",
        source = Source.HuggingFacePick("litert-community/Qwen2.5-1.5B-Instruct", maxBytes = 2_200_000_000),
        requiredFiles = listOf(LLM_FILE),
        llm = LlmSpec(LlmFamily.QWEN_CHATML, recommendedRamGb = 6),
        recommended = true,
    )

    val LLM_DEEPSEEK_R1_1_5B = Entry(
        id = "llm-deepseek-r1-qwen-1.5b", kind = ModelAssetKind.LLM, name = "DeepSeek R1 Distill (Qwen 1.5B)",
        summary = "Thinks before it answers: better at reasoning, slower to reply. About 1.8 GB.",
        approxBytes = 1_830_000_000, license = "MIT", licenseUrl = "https://huggingface.co/deepseek-ai/DeepSeek-R1-Distill-Qwen-1.5B",
        installDir = "llm/deepseek-r1-1.5b",
        source = Source.HuggingFacePick("litert-community/DeepSeek-R1-Distill-Qwen-1.5B", maxBytes = 2_500_000_000),
        requiredFiles = listOf(LLM_FILE),
        llm = LlmSpec(LlmFamily.DEEPSEEK_R1, recommendedRamGb = 6, thinks = true),
    )

    val LLM_PHI4_MINI = Entry(
        id = "llm-phi-4-mini", kind = ModelAssetKind.LLM, name = "Phi-4 mini instruct",
        summary = "The smartest one here, and much the biggest.",
        approxBytes = 3_910_000_000, license = "MIT", licenseUrl = "https://huggingface.co/microsoft/Phi-4-mini-instruct",
        installDir = "llm/phi-4-mini",
        source = Source.HuggingFacePick("litert-community/Phi-4-mini-instruct", maxBytes = 4_500_000_000),
        requiredFiles = listOf(LLM_FILE),
        llm = LlmSpec(LlmFamily.PHI4, recommendedRamGb = 12),
        note = "About 4 GB to download and store. On an 8 GB phone it is slow, and Android may close it mid-reply when other apps are open.",
    )

    val LLM_QWEN_0_5B = Entry(
        id = "llm-qwen2.5-0.5b", kind = ModelAssetKind.LLM, name = "Qwen2.5 0.5B Instruct",
        summary = "Tiny and fast (about 550 MB), but simple answers only.",
        approxBytes = 550_000_000, license = "Apache-2.0", licenseUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct",
        installDir = "llm/qwen2.5-0.5b",
        source = Source.HuggingFacePick("litert-community/Qwen2.5-0.5B-Instruct", maxBytes = 1_000_000_000),
        requiredFiles = listOf(LLM_FILE),
        llm = LlmSpec(LlmFamily.QWEN_CHATML, recommendedRamGb = 4),
        runnable = false,
        unavailableLabel = "No LiteRT-LM build yet",
        note = "Its repository only has .task and .tflite files so far, and Mine's on-device runtime needs a .litertlm file. " +
            "It will be offered here once one is published.",
    )

    val LLM_GEMMA = Entry(
        id = "llm-gemma3-1b", kind = ModelAssetKind.LLM, name = "Gemma 3 1B",
        summary = "Google's small model.",
        approxBytes = 600_000_000, license = "Gemma Terms of Use", licenseUrl = "https://ai.google.dev/gemma/terms",
        installDir = "llm/gemma3-1b",
        source = Source.HuggingFacePick("litert-community/Gemma3-1B-IT", maxBytes = 1_500_000_000),
        requiredFiles = listOf(LLM_FILE),
        llm = LlmSpec(LlmFamily.GEMMA, recommendedRamGb = 4),
        runnable = false,
        unavailableLabel = "Needs a Hugging Face sign-in",
        note = "Gemma is gated: Hugging Face only gives the file to a signed-in account that accepted Google's terms, " +
            "and Mine doesn't sign in to Hugging Face. A model copied by hand to files/models/gemma-2b-it.litertlm is still used.",
    )

    val LLM_GRANITE = Entry(
        id = "llm-granite", kind = ModelAssetKind.LLM, name = "IBM Granite",
        summary = "IBM's small instruct models.",
        approxBytes = 0, license = "Apache-2.0", licenseUrl = "https://huggingface.co/ibm-granite",
        installDir = "llm/granite",
        source = Source.HuggingFacePick("ibm-granite/granite-3.3-2b-instruct", maxBytes = 1),
        requiredFiles = listOf(LLM_FILE),
        llm = LlmSpec(LlmFamily.QWEN_CHATML, recommendedRamGb = 6),
        runnable = false,
        unavailableLabel = "No LiteRT-LM build",
        note = "There is no LiteRT-LM (.litertlm) build of Granite, so Mine can't run it on the phone.",
    )

    val ALL: List<Entry> = listOf(
        SILERO_VAD, SPEAKER_CAMPPLUS, STT_ZIPFORMER_EN,
        TTS_KITTEN, TTS_KOKORO, TTS_UNDERDOG_WOOF,
        EMBED_GRANITE_SMALL_R2, EMBED_GRANITE_R2, EMBED_MINILM, EMBED_BGE_SMALL,
        LLM_QWEN_1_5B, LLM_DEEPSEEK_R1_1_5B, LLM_PHI4_MINI, LLM_QWEN_0_5B, LLM_GEMMA, LLM_GRANITE,
    )

    /** Default on-device search embedder family (D-078: downloaded/staged on demand, never bundled). */
    val DEFAULT_EMBEDDER: Entry = EMBED_GRANITE_SMALL_R2
    val DEFAULT_EMBEDDER_CHAIN: List<Entry> = listOf(EMBED_GRANITE_SMALL_R2, EMBED_GRANITE_R2)

    fun byId(id: String): Entry? = ALL.firstOrNull { it.id == id }

    /**
     * Picks which downloaded/staged embedder to activate: honors [chosenId] when it refers to an
     * installed embedder, otherwise selects the first installed Granite R2 model from
     * [DEFAULT_EMBEDDER_CHAIN], or null when only the built-in semantic projection is available.
     */
    fun selectDefaultEmbedder(chosenId: String?, isInstalled: (Entry) -> Boolean): Entry? {
        val explicit = chosenId?.trim()?.takeIf { it.isNotEmpty() }?.let { byId(it) }?.takeIf { it.embed != null }
        if (explicit != null && isInstalled(explicit)) return explicit
        return DEFAULT_EMBEDDER_CHAIN.firstOrNull(isInstalled)
    }

    /** Settings: which embedder and which TTS engine are active. */
    const val KEY_ACTIVE_EMBEDDER = "ui.models.embedder"
    const val KEY_ACTIVE_TTS = "voice.tts.engine"
    /** Which on-device chat model the backup uses (a catalog id; empty = none). */
    const val KEY_ACTIVE_LLM = "provider.ondevice.model"
    /** "1" = downloads may use mobile data (default: Wi-Fi only, blueprint 60 §5). */
    const val KEY_ALLOW_MOBILE_DATA = "voice.models.mobile_data"

    /** True when [path] (repo-relative) is selected by [include] entries (exact file or "dir/" prefix). */
    fun includes(include: List<String>, path: String): Boolean =
        include.any { inc -> if (inc.endsWith("/")) path.startsWith(inc) else path == inc }

    /** Where a repo file lands inside the model's folder. */
    fun localName(src: Source.HuggingFace, path: String): String = src.rename[path] ?: path

    /** Embedding vectors from different models must never be compared: each model has its own version tag. */
    fun embedVersion(entry: Entry): String = "${entry.id}-${entry.embed?.dim ?: 0}-v1"
}
