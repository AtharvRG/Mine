// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine

import android.app.Application
import com.anchor.core.context.ContextBuilder
import com.anchor.core.gateway.Gateway
import com.anchor.core.nudge.CheckinBuilder
import com.anchor.core.provider.ProviderOrchestrator
import com.anchor.core.provider.RateLimiter
import com.anchor.core.provider.StorageRateLimitPersistence
import com.anchor.core.reliability.ReliabilityManager
import com.anchor.core.resolver.Resolver
import com.anchor.core.retrieval.HybridRetriever
import com.anchor.core.storage.Storage
import com.anchor.core.storage.getAllActiveNodesPaged
import com.anchor.core.time.DateResolver
import com.anchor.core.time.SystemClock
import com.anchor.core.ui.ChatController
import com.anchor.mine.alarms.AndroidAlarmScheduler
import com.anchor.mine.provider.AndroidHttpTransport
import com.anchor.mine.provider.AndroidOnDeviceLlmEngine
import com.anchor.mine.provider.ConnectivityOracle
import com.anchor.mine.retrieval.SemanticProjectionEmbedder
import com.anchor.mine.search.SafeWebSearchEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/**
 * P1-01 (Patch C): Singleton Application Process Graph.
 *
 * Guarantees exactly one ChatController, Gateway, Orchestrator, and Retriever per process.
 * Survives Activity rotations and recreations without rebuilding state or duplicating controllers.
 */
class AppGraph(
    val application: Application,
    val storage: Storage,
    val appScope: CoroutineScope
) {
    val clock = SystemClock()
    val is24HourFormat = { android.text.format.DateFormat.is24HourFormat(application) }
    val dateResolver = DateResolver(clock, is24HourFormat)

    val rateLimiter = RateLimiter(
        clock = { System.currentTimeMillis() },
        persistence = StorageRateLimitPersistence(storage),
        monotonicClock = { android.os.SystemClock.elapsedRealtime() }
    )

    val onDeviceEngine = AndroidOnDeviceLlmEngine(application)
    val orchestrator = ProviderOrchestrator(
        limiter = rateLimiter,
        transport = AndroidHttpTransport(),
        onDeviceEngine = onDeviceEngine
    )

    /** The embedding model picked in Settings → Models (default: Granite R2), or built-in projection until installed. */
    val embedder = com.anchor.mine.retrieval.SwitchableEmbedder(SemanticProjectionEmbedder())
    val modelManager = com.anchor.mine.models.ModelManager(application, appScope)

    /** Re-index in progress: how far along, for the Models screen. Null when none is running. */
    data class ReindexProgress(val done: Int, val total: Int, val version: String)

    val reindexProgress = kotlinx.coroutines.flow.MutableStateFlow<ReindexProgress?>(null)
    private val reindexLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var reindexJob: kotlinx.coroutines.Job? = null

    /**
     * Starts the re-index for the active model in the process scope, so leaving the screen never
     * stops it half-way. Runs are serialised by [reindexLock].
     */
    fun startReindex(): kotlinx.coroutines.Job {
        // A run for an older model stops by itself once it sees the switch; this one waits on the
        // lock, then indexes the new model. A second call for the same model just finds it done.
        return appScope.launch(Dispatchers.IO) {
            runCatching { reindexEmbeddings() }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else com.anchor.core.devlog.DevLog.event("job", "Re-index stopped", it.message) }
        }.also { reindexJob = it }
    }

    /**
     * Switches the embedder. Returns false when the model is missing or would not load; the
     * previous model then stays in use and [SwitchableEmbedder.lastError] says why.
     */
    suspend fun activateEmbedder(id: String?): Boolean {
        if (id.isNullOrBlank()) return embedder.use(null, null)
        val entry = com.anchor.core.voice.ModelCatalog.byId(id)?.takeIf { it.embed != null }
            ?: return false
        val dir = modelManager.resolveInstalledDir(entry) ?: return false
        return embedder.use(entry, dir)
    }

    suspend fun syncEmbedderFromStorage() {
        val chosen = storage.getSetting(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_EMBEDDER)?.trim()
        if (!chosen.isNullOrBlank()) {
            if (activateEmbedder(chosen)) {
                clearEmbedderError(chosen)
            } else {
                val fallbackDefault = com.anchor.core.voice.ModelCatalog.selectDefaultEmbedder(null) { modelManager.isInstalled(it) }
                if (fallbackDefault != null && fallbackDefault.id != chosen && activateEmbedder(fallbackDefault.id)) {
                    persistActiveEmbedder(fallbackDefault.id)
                    com.anchor.core.devlog.DevLog.event("job", "Search model fallback", "Using ${fallbackDefault.id} instead of $chosen")
                } else {
                    val err = embedder.lastError ?: "The chosen search model is missing. Download it again in Models."
                    storage.saveSetting("ui.models.embedder_error", err)
                    chatController.onAction(com.anchor.core.ui.UiAction.SetPref("ui.models.embedder_error", err))
                    // Keep projection active without retaining an error blocker on SwitchableEmbedder.
                    embedder.use(null, null)
                }
            }
        } else {
            val defaultEntry = com.anchor.core.voice.ModelCatalog.selectDefaultEmbedder(null) { modelManager.isInstalled(it) }
            if (defaultEntry != null && activateEmbedder(defaultEntry.id)) {
                persistActiveEmbedder(defaultEntry.id)
            } else {
                embedder.use(null, null)
                clearEmbedderError(null)
            }
        }
        // A re-index that was cut short (app killed, phone restarted) carries on from where it
        // stopped; on a fresh install or an upgrade this fills in anything never embedded.
        if (storage.getSetting(KEY_REINDEX_DONE) != embedder.version) startReindex()
    }

    private suspend fun persistActiveEmbedder(id: String) {
        storage.saveSetting(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_EMBEDDER, id)
        chatController.onAction(com.anchor.core.ui.UiAction.SetPref(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_EMBEDDER, id))
        clearEmbedderError(id)
    }

    private suspend fun clearEmbedderError(activeEmbedderId: String?) {
        storage.saveSetting("ui.models.embedder_error", "")
        chatController.onAction(com.anchor.core.ui.UiAction.SetPref("ui.models.embedder_error", ""))
        modelManager.refresh(
            activeEmbedder = activeEmbedderId,
            activeTts = storage.getSetting(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS)
        )
    }

    /**
     * Writes vectors for every open item and Soul fact with the active embedder. Run after a
     * switch: until it finishes, search falls back to keywords for anything not yet embedded.
     *
     * Resumable: items that already have a vector from this model are skipped, so a re-index cut
     * short picks up where it stopped. When every item is done, vectors from older models are
     * deleted (they can never be searched again) and the model is recorded as fully indexed.
     */
    suspend fun reindexEmbeddings(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }) = reindexLock.withLock {
        // Vectors are written under the version that made them, read once here, so a model that
        // gets disabled half-way can't leave a mix of versions under one label.
        val version = embedder.version
        storage.saveSetting(KEY_REINDEX_TARGET, version)
        // Private items are never embedded (the Gateway skips them too).
        val nodes = storage.getAllActiveNodesPaged().filter { !it.localOnly }
        val facts = storage.getActiveSoulFacts(includeLocalOnly = true)
        val haveNodes = storage.embeddedOwnerIds("node", version)
        val haveFacts = storage.embeddedOwnerIds("soul_fact", version)
        val todoNodes = nodes.filter { it.id !in haveNodes }
        val todoFacts = facts.filter { it.id !in haveFacts }
        val total = nodes.size + facts.size
        var done = total - todoNodes.size - todoFacts.size
        fun report() {
            onProgress(done, total)
            reindexProgress.value = if (done < total) ReindexProgress(done, total, version) else null
        }
        report()
        // Items the model couldn't embed this time; while any remain the pass isn't complete.
        var missed = 0
        val batchSize = 8
        try {
            for (batch in todoNodes.chunked(batchSize)) {
                if (embedder.version != version) return@withLock
                val vecs = embedder.embed(batch.map { it.title }, com.anchor.core.retrieval.Embedder.Kind.DOCUMENT)
                for (i in batch.indices) {
                    val v = vecs.getOrNull(i)
                    if (v != null && embedder.version == version) storage.saveEmbedding("node", batch[i].id, version, v) else missed++
                    done++
                }
                report()
            }
            for (batch in todoFacts.chunked(batchSize)) {
                if (embedder.version != version) return@withLock
                val vecs = embedder.embed(batch.map { it.statement }, com.anchor.core.retrieval.Embedder.Kind.DOCUMENT)
                for (i in batch.indices) {
                    val v = vecs.getOrNull(i)
                    if (v != null && embedder.version == version) storage.saveEmbedding("soul_fact", batch[i].id, version, v) else missed++
                    done++
                }
                report()
            }
            // Only a clean, complete pass under the same model marks it done and clears the old.
            if (missed == 0 && embedder.version == version && embedder.lastError == null) {
                storage.saveSetting(KEY_REINDEX_DONE, version)
                val removed = storage.deleteEmbeddingsExcept(version)
                if (removed > 0) com.anchor.core.devlog.DevLog.event("job", "Old search vectors removed", "$removed from earlier models")
            }
        } finally {
            reindexProgress.value = null
        }
    }

    val hybridRetriever = HybridRetriever(storage, embedder, clock, dateResolver)
    val scheduler = AndroidAlarmScheduler(application)
    val webSearchEngine = SafeWebSearchEngine()
    val gateway = Gateway(
        storage = storage,
        resolver = Resolver(),
        dateResolver = dateResolver,
        clock = clock,
        hybridRetriever = hybridRetriever,
        embedder = embedder,
        alarmScheduler = scheduler,
        webSearchEngine = webSearchEngine
    )

    val checkinBuilder = CheckinBuilder(storage, clock, dateResolver)
    val contextBuilder = ContextBuilder(storage, clock, dateResolver, checkinBuilder)
    val connectivity = ConnectivityOracle(application)

    val chatController: ChatController = ChatController(
        storage = storage,
        orchestrator = orchestrator,
        contextBuilder = contextBuilder,
        gateway = gateway,
        alarmScheduler = scheduler,
        coroutineScope = appScope,
        defaultDispatcher = Dispatchers.Default,
        clock = clock,
        rateLimiter = rateLimiter,
        dateResolver = dateResolver,
        networkCheck = { connectivity.isOnline() },
        embedder = embedder,
        contextEngine = (application as? MineApp)?.contextEngine
    ).apply {
        onBackgroundReplyCompleted = { reply ->
            if (com.anchor.mine.lifecycle.AppVisibilityTracker.isAppInBackground) {
                com.anchor.mine.notifications.ChatReplyNotifier.notify(application, reply)
            }
        }
        onContextSensingChanged = {
            (application as? MineApp)?.contextSensingManager?.checkAndApplySettings()
        }
        onPostCallNudgesChanged = { enabled ->
            com.anchor.mine.nudge.CallStateReceiver.setCallReceiverEnabled(application, enabled)
        }
    }

    /** Phase 7: the graph around what the user says goes into chat context (hybrid search when the embedder is loaded). */
    val graphContext = com.anchor.core.graph.GraphContext(storage, clock, search = { q, n -> hybridRetriever.search(q, n) })
        .also { contextBuilder.graphContext = it }

    /** Phase 7: closed roots, the weekly gardener and learning from answers, all through the gateway. */
    val graphReasoner = com.anchor.core.graph.GraphReasoner(storage, clock, com.anchor.core.graph.GatewayGraphActions(gateway, storage, clock))
        .also { chatController.graphReasoner = it }

    val reliabilityManager: ReliabilityManager = ReliabilityManager(
        storage = storage,
        clock = clock,
        onAutoExportTriggered = {
            val app = application as? MineApp
            val uriStr = storage.getSetting(com.anchor.core.export.AutoExportScheduler.KEY_FOLDER_URI) ?: storage.getSetting("backup.auto_uri")
            val passphrase = com.anchor.mine.export.BackupPassphraseVault.getPassphrase(application)
                ?: storage.getSetting("export.passphrase")
                ?: storage.getSetting("backup.passphrase")
            if (!uriStr.isNullOrBlank() && !passphrase.isNullOrBlank() && app != null) {
                app.applicationScope.launch(Dispatchers.IO) {
                    val tempFile = java.io.File(application.cacheDir, "auto_backup_${clock.now()}.mnex")
                    try {
                        val exportMgr = app.sharedExportManager.await()
                        exportMgr.exportTo(tempFile, passphrase, includeApiKeys = false, includeEmbeddings = false)
                        val treeUri = android.net.Uri.parse(uriStr)
                        val docFolder = androidx.documentfile.provider.DocumentFile.fromTreeUri(application, treeUri)
                        if (docFolder != null && docFolder.canWrite()) {
                            val fileName = "mine_backup_${clock.now()}.mnex"
                            val newDoc = docFolder.createFile("application/octet-stream", fileName)
                            if (newDoc != null) {
                                application.contentResolver.openOutputStream(newDoc.uri)?.use { outStream ->
                                    tempFile.inputStream().use { inStream -> inStream.copyTo(outStream) }
                                }
                                reliabilityManager.autoExportScheduler.recordExportSuccess(clock.now())

                                // P1-9: Prune excess backups in SAF folder to retention limit (5 files)
                                val existingFiles = docFolder.listFiles()
                                    .filter { it.name?.endsWith(".mnex") == true }
                                    .map { Pair(it, it.lastModified()) }
                                val toPrune = com.anchor.core.export.AutoExportScheduler.findFilesToPrune(existingFiles, retentionCount = 5)
                                for ((fileToPrune, _) in toPrune) {
                                    try {
                                        fileToPrune.delete()
                                    } catch (_: Exception) {}
                                }
                            }
                        }
                    } catch (t: Throwable) {
                        android.util.Log.w("AppGraph", "Auto-export failed: ${t.message}", t)
                    } finally {
                        tempFile.delete()
                    }
                }
            }
        }
    )

    init {
        // Load the active (default: Granite R2) embedder off the main thread once chatController exists.
        appScope.launch(Dispatchers.IO) { syncEmbedderFromStorage() }

        // P1-16: Drain offline turn queue immediately upon network reconnection
        try {
            val cm = application.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            if (cm != null) {
                var reconnectJob: kotlinx.coroutines.Job? = null
                cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: android.net.Network) {
                        reconnectJob?.cancel()
                        reconnectJob = appScope.launch {
                            kotlinx.coroutines.delay(2000L) // 2s debounce
                            chatController.onAction(com.anchor.core.ui.UiAction.RetryNow)
                        }
                    }
                })
            }
        } catch (t: Throwable) {
            android.util.Log.w("AppGraph", "Failed to register network callback: ${t.message}")
        }

        // A fresh chat every day: when the user's day turns over (at their day-start time) the
        // open chat re-reads storage and shows the new, empty day. Woken right at the boundary,
        // and at least once a minute so a changed clock, timezone or day window is caught too.
        appScope.launch(Dispatchers.Default) {
            var lastKey: String? = null
            while (true) {
                val wait = runCatching {
                    val now = clock.now()
                    val rule = storage.getEffectiveDayRule(now)
                    val key = com.anchor.core.time.DayRollover.computeDayKey(now, rule)
                    if (lastKey != null && key != lastKey) chatController.onAction(com.anchor.core.ui.UiAction.ExternalMessagesChanged)
                    lastKey = key
                    (com.anchor.core.time.DayRollover.getNextRollover(now, rule) - now + 1_000L).coerceIn(5_000L, 60_000L)
                }.getOrDefault(60_000L)
                kotlinx.coroutines.delay(wait)
            }
        }
    }

    companion object {
        /** Model version a re-index was last started for. */
        const val KEY_REINDEX_TARGET = "embed.reindex.target"
        /** Model version whose re-index finished; differs from the active one while one is due. */
        const val KEY_REINDEX_DONE = "embed.reindex.done"
    }
}
