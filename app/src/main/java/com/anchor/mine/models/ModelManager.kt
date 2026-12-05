// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.models

import android.content.Context
import com.anchor.core.voice.ModelAssetKind
import com.anchor.core.voice.ModelCatalog
import com.anchor.mine.voice.SherpaVoiceEngine
import com.mine.companion.store.ModelUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Downloads, verifies and deletes on-device models (blueprint 60 §3.4).
 *
 * - Files go to `files/models/<installDir>/` via a `.part` file, resumed with HTTP Range after
 *   a dropped connection.
 * - Every large file is checked against the SHA-256 Hugging Face publishes for it (the Git LFS
 *   object id, read from the repo's tree API at download time); a mismatch deletes the file and
 *   marks the model failed. Small text files are checked by size. Direct files use the pinned hash.
 * - A `.complete` marker is written last, so a half-downloaded model never counts as installed.
 * - Wi-Fi only unless the user allowed mobile data.
 */
class ModelManager(private val context: Context, private val scope: CoroutineScope) {

    private val root = File(context.filesDir, "models")
    private val jobs = ConcurrentHashMap<String, Job>()
    private val _state = MutableStateFlow<Map<String, ModelUi>>(emptyMap())
    val state: StateFlow<Map<String, ModelUi>> = _state.asStateFlow()
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var lastActiveEmbedder: String? = null
    @Volatile private var lastActiveTts: String? = null

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    init { refresh() }

    fun dirOf(e: ModelCatalog.Entry) = File(root, e.installDir)

    fun resolveInstalledDir(e: ModelCatalog.Entry): File? = resolveInstalledDir(context, e)

    fun isInstalled(e: ModelCatalog.Entry): Boolean = resolveInstalledDir(e) != null

    fun refresh(activeEmbedder: String? = lastActiveEmbedder, activeTts: String? = lastActiveTts) {
        lastActiveEmbedder = activeEmbedder
        lastActiveTts = activeTts
        val activeLlm = com.anchor.mine.provider.OnDeviceModels.activeId(context)
        _state.update { cur ->
            ModelCatalog.ALL.associate { e ->
                val prev = cur[e.id]
                val downloading = jobs[e.id]?.isActive == true
                val installedDir = resolveInstalledDir(e)
                e.id to ModelUi(
                    state = when {
                        downloading -> "downloading"
                        installedDir != null -> "ready"
                        prev?.state == "failed" -> "failed"
                        else -> "absent"
                    },
                    progress = if (downloading) prev?.progress ?: 0f else 0f,
                    bytesOnDisk = if (installedDir != null) sizeOf(installedDir) else 0L,
                    error = if (downloading) null else prev?.error,
                    active = e.id == activeEmbedder || e.id == activeTts || (e.kind == ModelAssetKind.LLM && e.id == activeLlm),
                )
            }
        }
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
        _state.update { it + (id to (it[id] ?: ModelUi()).copy(state = "absent", progress = 0f)) }
    }

    fun delete(id: String) {
        val e = ModelCatalog.byId(id) ?: return
        cancel(id)
        if (e.id == ModelCatalog.TTS_UNDERDOG_WOOF.id) com.anchor.mine.voice.woof.WoofTts.release()
        val internalDir = dirOf(e)
        internalDir.deleteRecursively()
        if (hasStagedFiles(e)) {
            internalDir.mkdirs()
            runCatching { File(internalDir, STAGED_HIDDEN_MARKER).createNewFile() }
        }
        if (e.kind.isVoice()) SherpaVoiceEngine.reload(context)
        refresh()
    }

    /** Starts a download. [onDone] runs after a verified install (reload engines, re-index). */
    fun download(id: String, allowMobileData: Boolean, onDone: (ModelCatalog.Entry) -> Unit = {}) {
        val e = ModelCatalog.byId(id) ?: return
        if (!e.runnable) return // listed for information only (see the entry's note)
        if (jobs[id]?.isActive == true) return
        if (!allowMobileData && isMetered()) {
            setFailed(id, "You're on mobile data. Connect to Wi-Fi, or allow mobile data for downloads.")
            return
        }
        jobs[id] = scope.launch(Dispatchers.IO) {
            _state.update { it + (id to ModelUi(state = "downloading", progress = 0f)) }
            try {
                val files = plan(e)
                val total = files.sumOf { it.size.coerceAtLeast(0L) }.coerceAtLeast(1L)
                var doneBytes = 0L
                val dir = dirOf(e).apply { mkdirs() }
                // Room for what's still to come plus a margin, so a big model never fills the phone.
                val still = files.sumOf { f -> (f.size.coerceAtLeast(0L) - existingBytes(File(dir, f.localPath))).coerceAtLeast(0L) }
                val free = root.usableSpace
                if (free in 1 until still + SPACE_MARGIN) {
                    throw IOException("Not enough space: this needs ${gb(still + SPACE_MARGIN)} free and the phone has ${gb(free)}.")
                }
                forgetPartsFromOtherFiles(dir, files)
                File(dir, MARKER).delete()
                for (f in files) {
                    if (!isActive) return@launch
                    val dest = File(dir, f.localPath)
                    dest.parentFile?.mkdirs()
                    if (!(f.size >= 0 && dest.exists() && dest.length() == f.size && (f.sha256 == null || sha256(dest) == f.sha256))) {
                        fetch(f, dest) { got -> setProgress(id, (doneBytes + got).toFloat() / total) }
                    }
                    doneBytes += f.size.coerceAtLeast(0L)
                    setProgress(id, doneBytes.toFloat() / total)
                }
                if (e.id == ModelCatalog.TTS_UNDERDOG_WOOF.id) {
                    // Refuse an export this build can't run, before it counts as installed.
                    runCatching { com.anchor.core.voice.woof.WoofConfig.parse(File(dir, com.anchor.core.voice.woof.WoofConfig.FILE).readText()) }
                        .onFailure { throw IOException(it.message ?: "woof_config.json can't be used") }
                }
                File(dir, MARKER).writeText("${e.id}\n${System.currentTimeMillis()}\n")
                File(dir, STAGED_HIDDEN_MARKER).delete()
                if (e.id == ModelCatalog.TTS_UNDERDOG_WOOF.id) com.anchor.mine.voice.woof.WoofTts.release()
                if (e.kind.isVoice()) SherpaVoiceEngine.reload(context)
                jobs.remove(id)
                refresh()
                onDone(e)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                jobs.remove(id)
                setFailed(id, plain(t))
            }
        }
    }

    // ---------------------------------------------------------------------------------------

    /** [size] < 0: unknown (small manifest or optional file), not size-checked. [optional]: a 404 skips it. */
    private data class PlannedFile(val url: String, val localPath: String, val size: Long, val sha256: String?, val remotePath: String? = null, val optional: Boolean = false)

    /** One file in a Hugging Face repo listing. */
    private data class TreeFile(val path: String, val size: Long, val sha256: String?)

    /** Resolves the catalog entry to concrete URLs, sizes and expected hashes. */
    private fun plan(e: ModelCatalog.Entry): List<PlannedFile> = when (val s = e.source) {
        is ModelCatalog.Source.Direct -> listOf(PlannedFile(s.url, s.fileName, s.sizeBytes, s.sha256))
        is ModelCatalog.Source.HuggingFace -> {
            val out = listTree(s.repo, s.revision)
                .filter { ModelCatalog.includes(s.include, it.path) }
                .map { PlannedFile(resolveUrl(s.repo, s.revision, it.path), ModelCatalog.localName(s, it.path), it.size, it.sha256) }
            val missing = s.include.filter { inc -> out.none { pf -> if (inc.endsWith("/")) true else ModelCatalog.localName(s, inc) == pf.localPath } && !inc.endsWith("/") }
            if (missing.isNotEmpty()) throw IOException("The model repository no longer has: ${missing.joinToString()}")
            out
        }
        is ModelCatalog.Source.Manifest -> {
            val req = Request.Builder().url(s.baseUrl + s.manifest).build()
            val text = http.newCall(req).execute().use { resp ->
                if (resp.code == 404) throw IOException("${e.name}'s files aren't published yet (no ${s.manifest} at ${s.baseUrl.removeSuffix("/")}).")
                if (!resp.isSuccessful) throw IOException("Couldn't read ${s.manifest} (HTTP ${resp.code})")
                resp.body?.string().orEmpty()
            }
            val files = runCatching { (json.parseToJsonElement(text).jsonObject["files"] as JsonObject) }.getOrNull()
                ?: throw IOException("${s.manifest} has no file list, so nothing can be checked. Re-run the export.")
            val listed = files.map { (name, v) ->
                val o = v.jsonObject
                val sha = o["sha256"]?.jsonPrimitive?.contentOrNull ?: throw IOException("$name has no checksum in ${s.manifest}")
                val size = o["bytes"]?.jsonPrimitive?.longOrNull ?: -1L
                require(!name.contains("..") && !name.startsWith("/")) { "Bad file name in ${s.manifest}" }
                PlannedFile(s.baseUrl + name, name, size, sha.lowercase())
            }
            // The manifest goes last, so a half-finished download never looks complete.
            listed + s.optional.filter { o -> listed.none { it.localPath == o } }.map { PlannedFile(s.baseUrl + it, it, -1L, null, optional = true) } +
                PlannedFile(s.baseUrl + s.manifest, s.manifest, -1L, null)
        }
        is ModelCatalog.Source.HuggingFacePick -> {
            val tree = listTree(s.repo, s.revision)
            val chosen = ModelCatalog.pick(s, tree.map { ModelCatalog.RepoFile(it.path, it.size) })
                ?: throw IOException("${e.name}: the repository has no ${s.extension} build under ${gb(s.maxBytes)} right now.")
            val f = tree.first { it.path == chosen.path }
            // Without a published checksum a multi-gigabyte file can't be trusted.
            if (f.sha256 == null) throw IOException("${e.name}: Hugging Face didn't publish a checksum for ${f.path.substringAfterLast('/')}, so Mine won't use it.")
            listOf(PlannedFile(resolveUrl(s.repo, s.revision, f.path), s.saveAs, f.size, f.sha256, remotePath = f.path))
        }
    }

    private fun resolveUrl(repo: String, revision: String, path: String): String {
        val enc = path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "https://huggingface.co/$repo/resolve/$revision/$enc"
    }

    /** Every file in [repo] at [revision], with sizes and (for LFS/Xet files) SHA-256. */
    private fun listTree(repo: String, revision: String): List<TreeFile> {
        val out = ArrayList<TreeFile>()
        var url: String? = "https://huggingface.co/api/models/$repo/tree/$revision?recursive=true"
        while (url != null) {
            val req = Request.Builder().url(url).header("accept", "application/json").build()
            val next = http.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) throw IOException("Hugging Face needs a sign-in for $repo, which Mine doesn't do.")
                if (!resp.isSuccessful) throw IOException("Hugging Face listing failed (HTTP ${resp.code})")
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonArray ?: throw IOException("Unexpected listing")
                for (item in arr) {
                    val o = item.jsonObject
                    if (o["type"]?.jsonPrimitive?.contentOrNull != "file") continue
                    val path = o["path"]?.jsonPrimitive?.contentOrNull ?: continue
                    val size = o["size"]?.jsonPrimitive?.longOrNull ?: continue
                    val lfs = o["lfs"] as? JsonObject
                    val sha = lfs?.get("oid")?.jsonPrimitive?.contentOrNull
                    out += TreeFile(path, lfs?.get("size")?.jsonPrimitive?.longOrNull ?: size, sha)
                }
                // Pagination: Link: <url>; rel="next"
                resp.header("link")?.let { Regex("""<([^>]+)>;\s*rel="next"""").find(it)?.groupValues?.get(1) }
            }
            url = next
        }
        return out
    }

    private fun existingBytes(dest: File): Long =
        if (dest.exists()) dest.length() else File(dest.path + ".part").let { if (it.exists()) it.length() else 0L }

    /**
     * A picked file's name can change between attempts (a new upload). A half-download of the
     * old pick must not be resumed into the new one, so each `.part` remembers where it came from.
     */
    private fun forgetPartsFromOtherFiles(dir: File, files: List<PlannedFile>) {
        for (f in files) {
            val remote = f.remotePath ?: continue
            val dest = File(dir, f.localPath)
            val origin = File(dest.path + ".source")
            val was = if (origin.exists()) runCatching { origin.readText().trim() }.getOrNull() else null
            if (was != remote) {
                File(dest.path + ".part").delete()
                if (was != null || !dest.exists()) dest.delete()
                origin.writeText(remote)
            }
        }
    }

    private fun fetch(f: PlannedFile, dest: File, onBytes: (Long) -> Unit) {
        val part = File(dest.path + ".part")
        var have = if (part.exists() && f.size >= 0) part.length() else 0L
        if (f.size < 0) part.delete()
        if (have > f.size) { part.delete(); have = 0 }
        val req = Request.Builder().url(f.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        http.newCall(req).execute().use { resp ->
            if (resp.code == 416) { part.delete(); throw IOException("Download restarted; try again") }
            if (f.optional && resp.code == 404) return
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} for ${dest.name}")
            val append = resp.code == 206
            if (!append) have = 0
            val body = resp.body ?: throw IOException("Empty response")
            java.io.FileOutputStream(part, append).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var got = have
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        if (got - lastReport > 512 * 1024) { onBytes(got); lastReport = got }
                    }
                }
            }
        }
        if (f.optional && !part.exists()) return
        if (f.size >= 0 && part.length() != f.size) throw IOException("${dest.name}: expected ${f.size} bytes, got ${part.length()}")
        if (f.sha256 != null) {
            val actual = sha256(part)
            if (!actual.equals(f.sha256, ignoreCase = true)) {
                part.delete()
                throw IOException("${dest.name} failed its checksum and was deleted")
            }
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) throw IOException("Couldn't move ${dest.name} into place")
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isMetered(): Boolean = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        cm.isActiveNetworkMetered
    } catch (_: Throwable) { false }

    private fun sizeOf(f: File): Long = if (f.isFile) f.length() else f.listFiles()?.sumOf { sizeOf(it) } ?: 0L

    private fun setProgress(id: String, p: Float) =
        _state.update { it + (id to (it[id] ?: ModelUi()).copy(state = "downloading", progress = p.coerceIn(0f, 1f))) }

    private fun setFailed(id: String, msg: String) =
        _state.update { it + (id to (it[id] ?: ModelUi()).copy(state = "failed", progress = 0f, error = msg)) }

    private fun gb(bytes: Long): String = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${(bytes + 500_000) / 1_000_000} MB"

    private fun ModelAssetKind.isVoice() = this != ModelAssetKind.EMBED && this != ModelAssetKind.LLM

    private fun plain(t: Throwable): String = when (t) {
        is java.net.UnknownHostException -> "No internet connection."
        is java.net.SocketTimeoutException -> "The download stalled. Try again — it resumes where it stopped."
        else -> t.message ?: t.javaClass.simpleName
    }

    companion object {
        const val MARKER = ".complete"
        private const val STAGED_HIDDEN_MARKER = ".staged_hidden"
        private val STAGED_MODELS_ROOT = File("/data/local/tmp/models")
        /** Kept free beyond the download itself. */
        private const val SPACE_MARGIN = 300L * 1024 * 1024

        private fun hasStagedFiles(e: ModelCatalog.Entry): Boolean {
            if (!com.anchor.mine.BuildConfig.DEBUG) return false
            val stagedDir = File(STAGED_MODELS_ROOT, e.installDir)
            return e.requiredFiles.all { File(stagedDir, it).exists() }
        }

        /**
         * Resolves the directory containing verified model files in internal storage, or
         * debug-staged `/data/local/tmp/models/<installDir>` in `BuildConfig.DEBUG`.
         */
        fun resolveInstalledDir(context: Context, e: ModelCatalog.Entry): File? {
            val internalDir = File(File(context.filesDir, "models"), e.installDir)
            val needsMarker = e.kind == ModelAssetKind.EMBED || e.kind == ModelAssetKind.LLM || e.source is ModelCatalog.Source.Manifest
            if (e.requiredFiles.all { File(internalDir, it).exists() } && (File(internalDir, MARKER).exists() || !needsMarker)) {
                return internalDir
            }
            if (!File(internalDir, STAGED_HIDDEN_MARKER).exists() && hasStagedFiles(e)) {
                return File(STAGED_MODELS_ROOT, e.installDir)
            }
            return null
        }
    }
}
