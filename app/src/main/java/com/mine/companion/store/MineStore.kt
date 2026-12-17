// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.mine.companion.store

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anchor.core.ambient.AmbientSleepReason as EngineSleepReason
import com.anchor.core.ambient.AmbientState as EngineAmbientState
import com.anchor.core.export.ExportController
import com.anchor.core.export.MIN_PASSPHRASE_LENGTH
import com.anchor.core.ui.UiAction
import com.anchor.core.ui.UiState
import com.anchor.mine.AppGraph
import com.anchor.mine.MineApp
import com.anchor.mine.ambient.AmbientForegroundService
import com.anchor.mine.ambient.AmbientStatusBus
import com.anchor.mine.notifications.NotificationReader
import com.anchor.mine.startupFailureMessage
import com.anchor.mine.voice.Speaker
import com.anchor.mine.voice.VoiceModelPaths
import com.anchor.mine.voice.VoiceSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The bridge between the companion UI and the engine.
 *
 * One StateFlow feeds every screen. It is the reducer's UI state (navigation, sheets, toasts)
 * merged with the engine's live state (mapped by [EngineMapper]) and the device's state
 * (permissions, voice, notification reading). Actions run through the pure reducer first, so
 * taps feel instant, and then through [effect], which does the real work in the engine.
 *
 * Nothing here blocks the main thread: engine calls launch on the engine's own scope, mapping
 * runs on a background dispatcher, and only the final state hops to the UI.
 */
class MineStore(application: Application) : AndroidViewModel(application) {

    private val app get() = getApplication<Application>()
    private val _state = MutableStateFlow(MineSeed.initial)
    val state: StateFlow<MineUiState> = _state.asStateFlow()

    private val _permissionRequests = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** The Activity collects this and shows the system permission prompt. */
    val permissionRequests: SharedFlow<String> = _permissionRequests.asSharedFlow()

    private val mapper = EngineMapper()
    private var graph: AppGraph? = null
    private val pendingEngine = ConcurrentLinkedQueue<UiAction>()
    private var toastJob: Job? = null
    private var nameJob: Job? = null
    private var lastResultSeq = 0L
    private var hydrated = false
    private var startVoiceAfterMic = false
    private var startAmbientAfterMic = false
    private var exportController: ExportController? = null

    /** Optimistic guesses kept until the engine catches up (or a few seconds pass). */
    private val itemStatusOverlay = ConcurrentHashMap<String, Pair<ItemStatus, Long>>()
    private val removedReminderOverlay = ConcurrentHashMap<String, Long>()
    private val platform = MutableStateFlow(PlatformSnapshot())

    init {
        Speaker.init(application)
        viewModelScope.launch { boot() }
    }

    // =======================================================================================
    // Boot
    // =======================================================================================

    private suspend fun boot() {
        refreshPlatform()
        val g = try {
            val mineApp = app as MineApp
            withTimeout(30_000) { mineApp.ensureAppGraphInitialized().await() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _state.update { it.copy(bootError = startupFailureMessage(e), isHydrating = false) }
            return
        }
        graph = g
        while (true) g.chatController.onAction(pendingEngine.poll() ?: break)

        val chat = g.chatController
        chat.onAction(UiAction.OpenHome)
        chat.onAction(UiAction.LoadMemory)
        chat.onAction(UiAction.TickProactive)
        chat.onAction(UiAction.DrainQueuedTurns)

        viewModelScope.launch(Dispatchers.IO) { recoverMissedAndCaptures(g) }
        // First start of a new version: one-time migrations, post-update changelog modal, and daily update check.
        viewModelScope.launch(Dispatchers.IO) {
            val migrated = runCatching { com.anchor.mine.update.AppMigrations.run(g.storage) }.getOrDefault(false)
            val currentCode = com.anchor.mine.update.UpdateManager.currentCode
            val currentName = com.anchor.mine.update.UpdateManager.currentName
            val cachedInstalled = runCatching {
                g.storage.getSetting(com.anchor.mine.update.UpdateManager.changelogKey(currentCode))
            }.getOrNull()
            if (!cachedInstalled.isNullOrBlank()) {
                platform.update { it.copy(installedChangelog = cachedInstalled) }
            }
            val popupPending = migrated ||
                g.storage.getSetting(com.anchor.mine.update.UpdateManager.KEY_POST_UPDATE_CODE) == currentCode.toString()
            val onboardingDone = g.storage.getSetting("onboarding.done") in setOf("1", "true")
            if (popupPending && onboardingDone) {
                platform.update {
                    it.copy(
                        updateChangelogPopup = UpdateChangelogUi(
                            versionName = currentName,
                            versionCode = currentCode,
                            notes = cachedInstalled.orEmpty(),
                            loading = cachedInstalled.isNullOrBlank(),
                        )
                    )
                }
                if (cachedInstalled.isNullOrBlank()) {
                    val resolved = runCatching {
                        com.anchor.mine.update.UpdateManager.resolveChangelogForVersion(g.storage, currentCode, currentName)
                    }.getOrNull()
                    platform.update { st ->
                        val cur = st.updateChangelogPopup
                        if (cur != null && cur.versionCode == currentCode) {
                            st.copy(
                                installedChangelog = resolved ?: st.installedChangelog,
                                updateChangelogPopup = cur.copy(
                                    notes = resolved.orEmpty().ifBlank { "Updated to Mine $currentName." },
                                    loading = false,
                                ),
                            )
                        } else st
                    }
                }
            }
            delay(4_000) // after the first frames, never competing with startup
            val st = com.anchor.mine.update.UpdateManager.check(g.storage)
            if (cachedInstalled.isNullOrBlank()) {
                val refreshed = runCatching {
                    g.storage.getSetting(com.anchor.mine.update.UpdateManager.changelogKey(currentCode))
                }.getOrNull()
                if (!refreshed.isNullOrBlank()) {
                    platform.update { it.copy(installedChangelog = refreshed) }
                }
            }
            st.available?.let { showToast("Mine ${it.versionName} is available — Settings → Updates") }
        }
        viewModelScope.launch { collect(g) }
        viewModelScope.launch { platformTicker() }
    }

    /** Fires the missed-reminder sweeper and sends captures stored while the app was dead. */
    private suspend fun recoverMissedAndCaptures(g: AppGraph) {
        runCatching {
            g.reliabilityManager.runSweeper().forEach { missed ->
                app.sendBroadcast(Intent(app, com.anchor.mine.alarms.AlarmReceiver::class.java).apply {
                    putExtra("EXTRA_ID", missed.id)
                    putExtra("EXTRA_TEXT", missed.text)
                    putExtra("EXTRA_TIER", missed.tier.name)
                    putExtra("EXTRA_MISSED", true)
                    putExtra("EXTRA_SCHEDULED_FOR", missed.fireAtMillis)
                })
            }
        }
        runCatching {
            for (captureId in com.anchor.core.capture.QuickCapture.pending(g.storage)) {
                val text = g.storage.getRawMessage(captureId)
                if (!text.isNullOrBlank()) g.chatController.sendText(text, captureId)
            }
        }
    }

    private suspend fun collect(g: AppGraph) {
        // Extras the companion UI shows live: ambient pipeline status, voice enrolment, model downloads.
        val extras = combine(
            AmbientStatusBus.pipeline,
            com.anchor.mine.voice.VoiceEnrollmentSession.ui,
            g.modelManager.state,
            g.reindexProgress,
            com.anchor.mine.voice.VoiceCheckSession.ui,
        ) { p, en, m, r, vc -> PlatformExtras(p, en, m, r?.let { ReindexUi(it.done, it.total) }, vc) }
        val plat = combine(platform, extras) { pl, x ->
            pl.copy(ambientPipeline = x.pipeline, enrollment = x.enrollment, models = x.models, reindex = x.reindex, voiceCheck = x.voiceCheck)
        }
        val device = combine(
            AmbientStatusBus.state,
            VoiceSession.ui,
            NotificationReader.status,
            Speaker.speakingId,
            plat,
        ) { ambient, voice, reader, speakingId, plat -> Device(ambient, voice, reader, speakingId, plat) }

        // Messages written outside a turn (wake-ups, place triggers, call nudges) appear at once.
        viewModelScope.launch { com.anchor.core.ui.ChatEvents.external.collect { engine(UiAction.ExternalMessagesChanged) } }

        combine(g.chatController.state, device) { engine, dev -> engine to dev }
            .conflate()
            .flowOn(Dispatchers.Default)
            .collect { (engine, dev) ->
                _state.update { prev -> merge(prev, engine, dev) }
                onEngineSideEffects(engine, dev)
            }
    }

    private data class Device(
        val ambient: EngineAmbientState,
        val voice: VoiceSession.Ui,
        val reader: NotificationReader.Status,
        val speakingId: String?,
        val platform: PlatformSnapshot,
    )

    // =======================================================================================
    // Merge: engine + device → UI state
    // =======================================================================================

    private fun merge(prev: MineUiState, e: UiState, d: Device): MineUiState {
        val now = System.currentTimeMillis()
        val slices = mapper.map(e, now, d.platform.is24Hour, prev.selectedPastDate.takeIf { it.isNotBlank() })

        // Optimistic overlays: drop each once the engine agrees or it has aged out.
        val items = slices.items.mapNotNull { item ->
            val o = itemStatusOverlay[item.id]
            when {
                o == null -> item
                o.first == item.status || now - o.second > OVERLAY_TTL_MS -> { itemStatusOverlay.remove(item.id); item }
                o.first == ItemStatus.trashed || o.first == ItemStatus.archived -> null
                else -> item.copy(status = o.first)
            }
        }
        removedReminderOverlay.entries.removeIf { now - it.value > OVERLAY_TTL_MS }
        val reminders = slices.reminders.filter { !removedReminderOverlay.containsKey(it.id) }

        val profile = e.profile
        val voicePhase = when (d.voice.phase) {
            VoiceSession.Phase.IDLE -> VoicePhase.idle
            VoiceSession.Phase.LISTENING -> VoicePhase.listening
            VoiceSession.Phase.THINKING -> VoicePhase.thinking
            VoiceSession.Phase.SPEAKING -> VoicePhase.speaking
            VoiceSession.Phase.PAUSED -> VoicePhase.paused
        }
        val ambientEnabled = profile.prefs["ambient.enabled"] == "1" || e.ambientEnabled
        val uiAmbient = toUiAmbient(d.ambient, ambientEnabled)

        val past = if (slices.pastDayMessages.isNotEmpty()) prev.pastDayMessages + slices.pastDayMessages else prev.pastDayMessages
        val loaded = e.initialLoadComplete || e.globalError != null

        return prev.copy(
            engine = e,
            bootError = e.globalError ?: prev.bootError,
            isHydrating = !loaded,
            items = items,
            recentlyClosedIds = slices.recentlyClosedIds,
            reminders = reminders,
            todayMessages = slices.todayMessages,
            todayBridge = slices.todayBridge,
            pastDayMessages = past,
            livingNotes = slices.livingNotes,
            soulFacts = slices.soulFacts,
            agentWakeups = slices.agentWakeups,
            inboxItems = slices.inboxItems,
            statusChip = slices.statusChip,
            reliability = slices.reliability,
            chatBusy = e.isChatLoading,
            chatError = slices.chatError,
            queuedChatCount = e.queuedChatIds.size,
            providerCooldownUntil = e.providerCooldownExpiry?.takeIf { it > now },
            userName = if (prev.currentScreen == ScreenId.S04) prev.userName else profile.name,
            selectedLanguages = profile.languages,
            dayStart = minuteLabel(profile.dayStartMinute),
            dayEnd = minuteLabel(profile.dayEndMinute),
            persona = personaFromEngine(e.activePersonaId),
            personaId = e.activePersonaId,
            procrastinationMode = runCatching { ProcrastinationMode.valueOf(e.procrastinationMode) }.getOrDefault(ProcrastinationMode.gentle),
            breakMinutesLeft = profile.breakUntilMs?.let { (((it - now) + 59_999) / 60_000).toInt().coerceAtLeast(1) },
            nudgesPausedUntil = profile.nudgesPausedUntilMs?.let { "until ${mapper.timeOnly(it, d.platform.is24Hour)}" },
            reasoningEnabled = profile.pref("chat.reasoning", true),
            contextSensing5GGuard = e.contextSensingEnabled,
            callNudgeEnabled = e.postCallNudgesEnabled,
            voiceRepliesEnabled = profile.pref("voice.replies", false),
            ambientListeningPaused = !ambientEnabled || uiAmbient is AmbientState.Off ||
                (uiAmbient is AmbientState.Sleeping && uiAmbient.reason == AmbientSleepReason.user_paused),
            ambientState = uiAmbient,
            smartWebSearchEnabled = e.webSearchEnabled,
            handsFreeActive = voicePhase != VoicePhase.idle,
            handsFreeState = when (voicePhase) {
                VoicePhase.listening -> HandsFreeState.LISTENING
                VoicePhase.thinking -> HandsFreeState.PROCESSING
                VoicePhase.speaking -> HandsFreeState.SPEAKING
                else -> HandsFreeState.IDLE
            },
            soulAutoMode = e.soulAutoAcceptMode,
            reducedMotion = profile.pref("ui.reduced_motion", false),
            devMode = profile.pref("ui.dev_mode", false),
            consentAccepted = if (!e.onboardingDone) prev.consentAccepted else true,
            onboardingDone = e.onboardingDone,
            platform = d.platform.copy(
                notificationAccess = d.reader.accessGranted,
                listenerConnected = d.reader.listenerConnected,
                heard = d.reader.feed,
                heardPendingCatchUp = d.reader.pendingCatchUp,
                recentApps = d.reader.recentApps,
                voice = VoiceUi(voicePhase, d.voice.heard, d.voice.reply, d.voice.problem, d.voice.notice),
                speakingId = d.speakingId,
            ),
        )
    }

    @Suppress("UNUSED_PARAMETER")
    private fun toUiAmbient(s: EngineAmbientState, enabled: Boolean): AmbientState = when (s) {
        is EngineAmbientState.Off -> AmbientState.Off
        is EngineAmbientState.Listening -> AmbientState.Listening
        is EngineAmbientState.Processing -> AmbientState.Processing
        is EngineAmbientState.Sleeping -> AmbientState.Sleeping(
            when (s.reason) {
                EngineSleepReason.USER_PAUSED -> AmbientSleepReason.user_paused
                EngineSleepReason.OUTSIDE_WINDOW -> AmbientSleepReason.outside_window
                EngineSleepReason.BATTERY_LOW -> AmbientSleepReason.battery_low
                EngineSleepReason.THERMAL_PAUSE -> AmbientSleepReason.thermal_pause
                EngineSleepReason.CHARGING_ONLY -> AmbientSleepReason.charging_only
                EngineSleepReason.MIC_BUSY -> AmbientSleepReason.mic_busy
                EngineSleepReason.PAUSE_PLACE -> AmbientSleepReason.pause_place
                EngineSleepReason.NO_STT -> AmbientSleepReason.no_stt
                EngineSleepReason.DAILY_CAP_REACHED -> AmbientSleepReason.daily_cap_reached
            }
        )
    }

    /** Runs after each merge: toasts for action results, notification-reader preferences, hydration. */
    private fun onEngineSideEffects(e: UiState, d: Device) {
        if (!hydrated && e.initialLoadComplete) {
            hydrated = true
            onFirstLoad(e)
        }
        NotificationReader.updateFromEngine(
            e.notificationReading, e.hideNotificationContent,
            e.profile.dayStartMinute, e.profile.dayEndMinute, app,
        )
        com.anchor.core.devlog.DevLog.enabled = e.profile.prefs["ui.dev_mode"] == "1"
        // The on-device model choice lives in settings (so backups carry it) and is mirrored for the engine.
        if (e.initialLoadComplete) {
            val llm = e.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_LLM].orEmpty()
            if (llm != mirroredLlm) {
                mirroredLlm = llm
                com.anchor.mine.provider.OnDeviceModels.setActive(app, llm.ifBlank { null })
            }
        }
        val tts = e.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS]?.ifBlank { null }
        com.anchor.mine.voice.woof.WoofTts.voice = e.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_WOOF_VOICE]?.ifBlank { null } ?: "juno"
        if (tts == com.anchor.mine.voice.woof.WoofTts.ID) com.anchor.mine.voice.woof.WoofTts.prewarm(app)
        if (tts != com.anchor.mine.voice.SherpaVoiceEngine.preferredTts) {
            // Leaving Woof: give its memory back.
            if (com.anchor.mine.voice.SherpaVoiceEngine.preferredTts == com.anchor.mine.voice.woof.WoofTts.ID) com.anchor.mine.voice.woof.WoofTts.release()
            com.anchor.mine.voice.SherpaVoiceEngine.preferredTts = tts
            com.anchor.mine.voice.SherpaVoiceEngine.reload(app)
        } else if (!voicePrewarmed) {
            // Load voice models once, in the background, so the first spoken reply is instant.
            voicePrewarmed = true
            com.anchor.mine.voice.SherpaVoiceEngine.prewarm(app)
        }
        val r = e.lastActionResult
        if (r != null && r.seq > lastResultSeq) {
            lastResultSeq = r.seq
            if (r.message.isNotBlank()) {
                showToast(r.message, r.undoToken?.let { MineAction.Undo(it) })
            }
        }
    }

    private fun onFirstLoad(e: UiState) {
        // A fresh install goes to the welcome flow; everyone else lands on Home.
        if (!e.onboardingDone && _state.value.currentScreen == ScreenId.S14) {
            _state.update { it.copy(currentScreen = ScreenId.S02, screenHistory = listOf(ScreenId.S02)) }
        }
        // Ambient listening was on last time: bring the service back while we are in the foreground.
        if ((e.profile.prefs["ambient.enabled"] == "1" || e.ambientEnabled) && !AmbientStatusBus.isRunning && hasMic()) {
            runCatching { AmbientForegroundService.start(app) }
        }
    }

    // =======================================================================================
    // Dispatch
    // =======================================================================================

    fun dispatch(action: MineAction) {
        val before = _state.value
        val undo = if (action == MineAction.RunToastUndo) before.toastUndo else null
        _state.update { mineReducer(it, action) }
        effect(action, before)
        if (undo != null) dispatch(undo)
        val after = _state.value
        if (after.toastMessage != before.toastMessage || after.toastUndo != before.toastUndo) scheduleToastDismiss(after)
    }

    private fun engine(a: UiAction) {
        val g = graph
        if (g == null) pendingEngine.add(a) else g.chatController.onAction(a)
    }

    private fun showToast(message: String, undo: MineAction? = null) {
        _state.update { it.copy(toastMessage = message, toastUndo = undo) }
        scheduleToastDismiss(_state.value)
    }

    /** Toasts with an Undo stay longer: the user needs time to reach for it. */
    private fun scheduleToastDismiss(s: MineUiState) {
        toastJob?.cancel()
        if (s.toastMessage == null) return
        val hold = if (s.toastUndo != null) 5_000L else 2_600L
        toastJob = viewModelScope.launch {
            delay(hold)
            _state.update { it.copy(toastMessage = null, toastUndo = null) }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun effect(action: MineAction, before: MineUiState) {
        when (action) {
            is MineAction.Navigate -> when (action.screen) {
                ScreenId.S20 -> {
                    engine(UiAction.LoadMemory)
                    graph?.let { com.anchor.mine.profile.AboutYouSession.ensureLoaded(it, viewModelScope) }
                }
                ScreenId.S22, ScreenId.S29 -> engine(UiAction.LoadMemory)
                ScreenId.S43 -> dispatch(MineAction.LoadInstalledApps)
                ScreenId.S34 -> dispatch(MineAction.RefreshPlaces)
                ScreenId.S44, ScreenId.S39 -> graph?.let { g ->
                    val prefs = before.engine.profile.prefs
                    viewModelScope.launch(Dispatchers.IO) {
                        g.modelManager.refresh(activeEmbedder = g.embedder.activeId, activeTts = prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS])
                    }
                } ?: Unit
                ScreenId.S14 -> engine(UiAction.OpenHome)
                ScreenId.S40 -> engine(UiAction.LoadInsights(7))
                ScreenId.S30 -> engine(UiAction.RefreshStats)
                else -> Unit
            }

            is MineAction.SelectPastDate -> {
                val date = runCatching { LocalDate.parse(action.date) }.getOrNull()
                if (date != null) {
                    val label = mapper.pastDayLabel(date)
                    _state.update { it.copy(selectedPastDate = label) }
                    val start = date.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                    engine(UiAction.LoadDay(date.toString()))
                    engine(UiAction.ShowDayReminders(date.toString(), start, start + 86_400_000L))
                }
            }

            is MineAction.CompleteItem -> {
                itemStatusOverlay[action.itemId] = ItemStatus.done to System.currentTimeMillis()
                engine(UiAction.CompleteNode(action.itemId, tag = "complete"))
            }
            is MineAction.UndoCompleteItem -> {
                val token = before.engine.recentlyClosed.firstOrNull { it.node.id == action.itemId }?.undoToken
                itemStatusOverlay[action.itemId] = ItemStatus.todo to System.currentTimeMillis()
                if (token != null) engine(UiAction.Undo(token)) else engine(UiAction.UpdateNodeStatus(action.itemId, "active"))
            }
            is MineAction.RescheduleItem -> engine(UiAction.RescheduleNode(action.itemId, naturalWhen(action.newDue), tag = "reschedule"))
            is MineAction.UndoRescheduleItem -> {
                val r = before.engine.lastActionResult
                if (r != null && r.tag == "reschedule" && r.targetId == action.itemId && r.undoToken != null) engine(UiAction.Undo(r.undoToken!!))
                else showToast("Nothing to undo for this item")
            }
            is MineAction.UpdateItemStatus -> {
                itemStatusOverlay[action.itemId] = action.status to System.currentTimeMillis()
                when (action.status) {
                    ItemStatus.done -> engine(UiAction.CompleteNode(action.itemId, tag = "complete"))
                    ItemStatus.todo -> engine(UiAction.UpdateNodeStatus(action.itemId, "active"))
                    ItemStatus.in_progress -> engine(UiAction.UpdateNodeStatus(action.itemId, "in_progress"))
                    ItemStatus.paused -> engine(UiAction.UpdateNodeStatus(action.itemId, "paused"))
                    ItemStatus.archived -> engine(UiAction.ArchiveNode(action.itemId))
                    ItemStatus.trashed -> engine(UiAction.DeleteNode(action.itemId))
                }
            }
            is MineAction.ToggleItemLocalOnly -> {
                val cur = before.items.find { it.id == action.itemId }?.localOnly ?: false
                engine(UiAction.SetNodeLocalOnly(action.itemId, !cur))
            }
            is MineAction.QuickAddOfflineItem -> if (action.rawText.isNotBlank()) engine(UiAction.QuickAdd(action.rawText, tag = "quickadd"))

            is MineAction.TogglePinNote -> {
                val n = before.livingNotes.find { it.id == action.noteId }
                if (n != null && (n.pinned || before.livingNotes.count { it.pinned } < 3)) engine(UiAction.TogglePinTopicNote(action.noteId))
            }
            is MineAction.ToggleNoteAccessMode -> {
                val n = before.livingNotes.find { it.id == action.noteId } ?: return
                val next = if (n.accessMode == NoteAccessMode.read_only) "read_write" else "read_only"
                engine(UiAction.SetNoteReferenceMode(action.noteId, next))
            }
            is MineAction.AddNoteBullet -> if (action.bullet.isNotBlank()) engine(UiAction.AddTopicNoteBullet(action.noteId, action.bullet.trim()))
            is MineAction.CreateLivingNote -> if (action.title.isNotBlank()) {
                val bullets = action.firstBullet.lines().map { it.trim() }.filter { it.isNotEmpty() }
                engine(UiAction.CreateTopicNote(action.title.trim(), bullets, pinned = before.livingNotes.count { it.pinned } < 3))
            }

            is MineAction.ResolveAmbiguity -> {
                val prompt = before.todayMessages.firstOrNull { it.id == action.messageId }?.ambiguityPrompt
                    ?: before.inboxItems.firstOrNull { it.id == action.messageId }?.let { inb -> AmbiguityPrompt("", null, inb.choices, inb.id.removePrefix("p:")) }
                val pid = prompt?.proposalId
                if (pid != null) engine(UiAction.ConfirmProposal(pid, action.optionId))
            }
            is MineAction.UndoReceipt -> {
                val token = receiptsOf(before, action.messageId).firstOrNull { it.id == action.receiptId }?.undoToken
                if (token != null) engine(UiAction.Undo(token, cascade = action.cascade)) else showToast("This change can't be undone")
            }
            is MineAction.UndoAllReceipts -> {
                // Newest first, so links go before the items they join and nothing is left dangling.
                val tokens = receiptsOf(before, action.messageId).filter { it.undone != true }.mapNotNull { it.undoToken }.reversed()
                if (tokens.isEmpty()) showToast("Nothing here can be undone") else tokens.forEach { engine(UiAction.Undo(it)) }
            }
            is MineAction.RememberMessage -> {
                engine(UiAction.RememberMessage(action.messageId))
            }
            is MineAction.OpenChanges -> platform.update { it.copy(changesSheetFor = action.messageId) }
            MineAction.RequestBatteryExemption -> requestBatteryExemption()
            MineAction.LoadGraph -> viewModelScope.launch(Dispatchers.IO) {
                val st = graph?.storage ?: return@launch
                // Open items plus anything closed in the last 30 days, so finished branches still show.
                val open = runCatching { st.getActiveNodes(400) }.getOrDefault(emptyList())
                val closed = runCatching { st.getNodesClosedBetween(System.currentTimeMillis() - 30L * 86_400_000, System.currentTimeMillis()) }.getOrDefault(emptyList())
                val edges = runCatching { st.getAllEdges(2_000) }.getOrDefault(emptyList())
                val nodes = (open + closed).distinctBy { it.id }
                val ids = nodes.map { it.id }.toMutableSet()
                // Edges can point at nodes outside the loaded set (older, archived): fetch those too.
                val missing = edges.flatMap { listOf(it.srcId, it.dstId) }.filter { it !in ids }.distinct().take(200)
                val extra = missing.mapNotNull { id -> runCatching { st.getNode(id) }.getOrNull() }
                val all = nodes + extra
                platform.update {
                    it.copy(graph = GraphUi(
                        nodes = all.map { n -> GraphNodeUi(n.id, n.title, n.type, n.status, n.body) },
                        edges = edges.filter { e -> all.any { it.id == e.srcId } && all.any { it.id == e.dstId } }
                            .map { e -> GraphEdgeUi(e.id, e.srcId, e.dstId, e.type) },
                        loadedAt = System.currentTimeMillis(),
                    ))
                }
            }
            MineAction.LoadDbTables -> viewModelScope.launch(Dispatchers.IO) {
                val st = graph?.storage ?: return@launch
                platform.update { it.copy(devTables = runCatching { st.devTables() }.getOrDefault(emptyList())) }
            }
            is MineAction.LoadDbRows -> viewModelScope.launch(Dispatchers.IO) {
                val st = graph?.storage ?: return@launch
                val rows = runCatching { st.devRows(action.table, 50, action.offset) }.getOrDefault(emptyList())
                platform.update { it.copy(devTable = action.table, devRows = rows, devOffset = action.offset) }
            }
            MineAction.CheckUpdates -> viewModelScope.launch {
                val st = graph?.storage ?: return@launch showToast("Mine is still starting up")
                val r = com.anchor.mine.update.UpdateManager.check(st, force = true)
                val cached = runCatching {
                    st.getSetting(com.anchor.mine.update.UpdateManager.changelogKey(com.anchor.mine.update.UpdateManager.currentCode))
                }.getOrNull()
                if (!cached.isNullOrBlank()) platform.update { it.copy(installedChangelog = cached) }
                if (r.error == null && r.available == null) showToast("You're on the newest version")
            }
            MineAction.DownloadUpdate -> viewModelScope.launch {
                val rel = com.anchor.mine.update.UpdateManager.state.value.available ?: return@launch
                com.anchor.mine.update.UpdateManager.download(app, rel, graph?.storage)?.let { showToast(it) }
            }
            MineAction.InstallUpdate -> com.anchor.mine.update.UpdateManager.install(app)?.let { showToast(it) }
            MineAction.SkipUpdate -> viewModelScope.launch {
                val st = graph?.storage ?: return@launch
                val rel = com.anchor.mine.update.UpdateManager.state.value.available ?: return@launch
                com.anchor.mine.update.UpdateManager.skip(st, rel)
                showToast("Skipped ${rel.versionName}. You'll hear about the next one.")
            }
            MineAction.DismissUpdateChangelog -> dismissUpdateChangelog(openUpdates = false)
            MineAction.OpenUpdatesFromChangelog -> dismissUpdateChangelog(openUpdates = true)
            is MineAction.SendChatMessage -> if (action.text.isNotBlank()) {
                Speaker.stopNotifications()
                val reply = before.platform.replyTo?.messageId
                platform.update { it.copy(replyTo = null) }
                engine(UiAction.SendText(action.text.trim(), replyToId = reply))
            }
            is MineAction.SetReplyTo -> platform.update { it.copy(replyTo = action.draft, composerFocusTick = if (action.draft != null) it.composerFocusTick + 1 else it.composerFocusTick) }
            is MineAction.TalkAbout -> {
                val m = action.message
                platform.update {
                    it.copy(
                        replyTo = ReplyDraft(m.id, m.sender, m.text.take(160), action.dayLabel),
                        composerFocusTick = it.composerFocusTick + 1,
                    )
                }
                _state.update { it.copy(currentScreen = ScreenId.S15, screenHistory = (it.screenHistory + ScreenId.S15).takeLast(12), activeModal = null, navDirection = 1) }
            }
            MineAction.RefreshAmbient -> AmbientForegroundService.refresh(app)
            MineAction.ConsumePrefill -> consumePrefill()
            is MineAction.SaveWhisperKeys -> {
                val keys = com.anchor.core.provider.KeyPool.sanitize(action.keys)
                engine(UiAction.SetPref(AmbientForegroundService.KEY_NIM_KEYS, com.anchor.core.provider.KeyPool.encode(keys)))
                showToast(if (keys.isEmpty()) "Whisper keys removed" else "${keys.size} NVIDIA key${if (keys.size == 1) "" else "s"} saved for Whisper")
                viewModelScope.launch { delay(400); AmbientForegroundService.refresh(app) }
            }
            MineAction.LoadInstalledApps -> viewModelScope.launch(Dispatchers.IO) {
                val apps = runCatching { com.anchor.mine.notifications.InstalledApps.launchable(app) }.getOrDefault(emptyMap())
                platform.update { it.copy(installedApps = apps) }
            }
            is MineAction.DownloadModel -> {
                val g = graph ?: return showToast("Mine is still starting up")
                val mobile = before.engine.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ALLOW_MOBILE_DATA] == "1"
                g.modelManager.download(action.id, mobile) { entry -> onModelInstalled(g, entry) }
            }
            is MineAction.CancelModel -> graph?.modelManager?.cancel(action.id)
            is MineAction.DeleteModel -> {
                val g = graph ?: return
                val e = com.anchor.core.voice.ModelCatalog.byId(action.id)
                viewModelScope.launch(Dispatchers.IO) {
                    // Stop using it before its files go, so no call is reading a deleted model.
                    val activePref = _state.value.engine.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_EMBEDDER]?.trim()
                    val wasActiveEmbedder = e?.embed != null && (g.embedder.activeId == e.id || activePref == e.id)
                    if (wasActiveEmbedder) {
                        g.activateEmbedder(null)
                    }
                    if (e?.kind == com.anchor.core.voice.ModelAssetKind.LLM) {
                        // Close the runtime first (it waits for a reply in progress), so nothing reads a deleted file.
                        com.anchor.mine.provider.AndroidOnDeviceLlmEngine.release()
                        if (_state.value.engine.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_LLM] == e.id) {
                            engine(UiAction.SetPref(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_LLM, ""))
                            com.anchor.mine.provider.OnDeviceModels.setActive(app, null)
                            mirroredLlm = ""
                        }
                    }
                    if (e?.kind == com.anchor.core.voice.ModelAssetKind.TTS &&
                        _state.value.engine.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS] == e.id) {
                        engine(UiAction.SetPref(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS, ""))
                        com.anchor.mine.voice.SherpaVoiceEngine.preferredTts = null
                        com.anchor.mine.voice.SherpaVoiceEngine.reload(app)
                    }
                    g.modelManager.delete(action.id)
                    if (wasActiveEmbedder) {
                        val fallbackDefault = com.anchor.core.voice.ModelCatalog.selectDefaultEmbedder(null) {
                            it.id != action.id && g.modelManager.isInstalled(it)
                        }
                        if (fallbackDefault != null && g.activateEmbedder(fallbackDefault.id)) {
                            engine(UiAction.SetPref(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_EMBEDDER, fallbackDefault.id))
                            engine(UiAction.SetPref("ui.models.embedder_error", ""))
                        } else {
                            val err = if (fallbackDefault != null) g.embedder.lastError.orEmpty() else ""
                            g.activateEmbedder(null)
                            engine(UiAction.SetPref(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_EMBEDDER, ""))
                            engine(UiAction.SetPref("ui.models.embedder_error", err))
                        }
                        g.startReindex()
                    }
                    refreshPlatform()
                    showToast("Deleted")
                }
            }
            is MineAction.ActivateModel -> activateModel(action.id)
            is MineAction.UseOnDeviceModel -> {
                if (!before.engine.onDeviceFallbackEnabled) engine(UiAction.SetOnDeviceFallback(true))
                activateModel(action.id, backupOn = true)
            }
            MineAction.RefreshPlaces -> viewModelScope.launch(Dispatchers.IO) { refreshPlaces() }
            is MineAction.AddCurrentWifi -> addCurrentWifi(action.kind, action.label)
            is MineAction.RemovePlaceWifi -> viewModelScope.launch(Dispatchers.IO) {
                (app as? MineApp)?.contextSensingManager?.removeWifi(action.placeId, action.ssid, action.bssid)
                refreshPlaces()
            }
            is MineAction.RenamePlace -> viewModelScope.launch(Dispatchers.IO) {
                (app as? MineApp)?.contextSensingManager?.renamePlace(action.placeId, action.label)
                refreshPlaces()
            }
            is MineAction.DeletePlace -> viewModelScope.launch(Dispatchers.IO) {
                (app as? MineApp)?.contextSensingManager?.deletePlace(action.placeId)
                refreshPlaces()
                showToast("Place removed")
            }
            is MineAction.EnrollRecord -> {
                if (!hasMic()) { _permissionRequests.tryEmit(Manifest.permission.RECORD_AUDIO); return }
                com.anchor.mine.voice.VoiceEnrollmentSession.record(app, viewModelScope, action.index)
            }
            MineAction.EnrollStop -> com.anchor.mine.voice.VoiceEnrollmentSession.stop()
            is MineAction.VoiceCheckRecord -> {
                if (!hasMic()) { _permissionRequests.tryEmit(Manifest.permission.RECORD_AUDIO); return }
                val g = graph ?: return showToast("Mine is still starting up")
                com.anchor.mine.voice.VoiceCheckSession.record(app, viewModelScope, g.storage, action.other)
            }
            MineAction.VoiceCheckStop -> com.anchor.mine.voice.VoiceCheckSession.stop()
            MineAction.VoiceCheckReset -> com.anchor.mine.voice.VoiceCheckSession.reset()
            is MineAction.EnrollRedo -> com.anchor.mine.voice.VoiceEnrollmentSession.redo(action.index)
            MineAction.EnrollReset -> com.anchor.mine.voice.VoiceEnrollmentSession.reset()
            MineAction.EnrollSave -> viewModelScope.launch(Dispatchers.IO) {
                val g = graph ?: return@launch showToast("Mine is still starting up")
                val outcome = com.anchor.mine.voice.VoiceEnrollmentSession.saveWithError(g.storage)
                showToast(
                    if (outcome.ok) "Voice saved. Try \u201CCheck it's you\u201D below."
                    else (outcome.error ?: "Record the clips again first")
                )
                if (outcome.ok) {
                    com.anchor.mine.voice.VoiceCheckSession.reset()
                    engine(UiAction.LoadMemory)
                    AmbientForegroundService.refresh(app)
                }
            }
            is MineAction.AboutYouSend -> graph?.let { com.anchor.mine.profile.AboutYouSession.send(it, viewModelScope, action.text) }
            MineAction.AboutYouSuggest -> graph?.let { com.anchor.mine.profile.AboutYouSession.cook(it, viewModelScope) }
            MineAction.AboutYouReset -> graph?.let { com.anchor.mine.profile.AboutYouSession.reset(it, viewModelScope) }

            is MineAction.AddReminder -> engine(
                UiAction.CreateReminder(
                    title = action.title,
                    whenText = naturalWhen(action.time),
                    gentle = action.tier == AlarmTierUi.GENTLE,
                    leaveHome = action.triggerType == TriggerType.leave_home,
                    fallbackWhenText = if (action.triggerType == TriggerType.leave_home) naturalWhen(action.time).ifBlank { null } else null,
                    tag = "reminder",
                )
            )
            is MineAction.SnoozeReminder -> engine(UiAction.SnoozeReminder(action.reminderId, action.minutes, tag = "snooze"))
            is MineAction.CancelReminder -> {
                removedReminderOverlay[action.reminderId] = System.currentTimeMillis()
                engine(UiAction.CancelReminderUndoable(action.reminderId, tag = "cancel-reminder"))
            }

            is MineAction.ResolveInboxItem -> resolveInbox(action.inboxId, action.accept, before)
            is MineAction.ToggleSoulLocalOnly -> {
                val cur = before.soulFacts.find { it.id == action.soulId }?.localOnly ?: false
                engine(UiAction.SetSoulFactLocalOnly(action.soulId, !cur))
                engine(UiAction.LoadMemory)
            }

            is MineAction.SetPersona -> engine(UiAction.SetPersona(personaToEngine(action.persona)))
            is MineAction.SetProcrastinationMode -> engine(UiAction.SetProcrastinationMode(action.mode.name))
            is MineAction.PauseNudges -> engine(UiAction.PauseNudges(pauseUntil(action.until), tag = "pause-nudges"))
            is MineAction.StartBreak -> engine(UiAction.StartBreak(action.minutes, tag = "break"))
            MineAction.EndBreak -> engine(UiAction.EndBreak(tag = "break"))

            is MineAction.ToggleSetting -> toggle(action.key, before)

            is MineAction.SetUserName -> {
                nameJob?.cancel()
                nameJob = viewModelScope.launch {
                    delay(450)
                    engine(UiAction.SetUserName(action.name, tag = "silent"))
                }
            }
            is MineAction.ToggleLanguage -> engine(UiAction.SetLanguages(_state.value.selectedLanguages, tag = "silent"))
            is MineAction.SetConsent -> engine(UiAction.SetPref("consent.accepted", if (action.accepted) "1" else "0"))
            is MineAction.SetOnboardingFastPath -> Unit
            is MineAction.SetDayBounds -> {
                val s = parseMinute(action.start)
                val e = parseMinute(action.end)
                if (s != null && e != null) engine(UiAction.SetDayWindow(s, e, tag = "silent"))
            }
            is MineAction.SetDayWindow -> engine(UiAction.SetDayWindow(action.startMinute, action.endMinute, tag = "silent"))
            MineAction.FinishOnboarding -> {
                engine(UiAction.SetPref("consent.accepted", "1"))
                engine(UiAction.OnboardingFinish)
                _state.update { it.copy(currentScreen = ScreenId.S14, screenHistory = listOf(ScreenId.S14), navDirection = 1) }
            }

            is MineAction.Engine -> when (val a = action.action) {
                is UiAction.SetCurrentWifiAsHome -> addCurrentWifi("home", "Home")
                is UiAction.BookmarkAmbientLast2Min -> {
                    if (AmbientStatusBus.isRunning) AmbientForegroundService.bookmark(app)
                    else showToast("Turn on listening first")
                    engine(a)
                }
                is UiAction.ConfirmResetDatabase -> if (a.confirm) viewModelScope.launch(Dispatchers.IO) {
                    runCatching { (app as MineApp).resetDatabase() }
                        .onFailure { showToast("Couldn't reset: ${it.message ?: "unknown error"}") }
                }
                is UiAction.PromptResetDatabase -> Unit
                else -> engine(a)
            }
            MineAction.RetryFailedMessage -> engine(UiAction.RetryLastMessage)
            MineAction.DismissChatError -> engine(UiAction.DismissConnectionError)
            MineAction.StopReply -> engine(UiAction.Stop)
            is MineAction.SpeakMessage -> VoiceSession.speakMessage(app, action.messageId, action.text)
            MineAction.StartVoice -> startVoice()
            MineAction.StopVoice -> VoiceSession.stop()
            MineAction.PauseVoice -> VoiceSession.pause()
            MineAction.ResumeVoice -> VoiceSession.resume()
            is MineAction.Undo -> {
                engine(UiAction.Undo(action.token))
                showToast(action.confirmation)
            }

            is MineAction.SetNotificationReading -> {
                engine(UiAction.SaveNotificationReading(action.settings, tag = "notif"))
                if (action.settings.enabled && !NotificationReader.hasAccess(app)) openNotificationAccess()
            }
            MineAction.OpenNotificationAccess -> openNotificationAccess()
            MineAction.ClearHeardFeed -> NotificationReader.clearFeed(app)
            MineAction.TestNotificationVoice -> NotificationReader.speakSample(app)
            is MineAction.SaveHeardSuggestion -> {
                val s = before.platform.heard.firstOrNull { it.id == action.heardId }?.suggestion
                if (s != null) engine(UiAction.SaveNotificationSuggestion(s, tag = "suggestion"))
            }

            is MineAction.RequestPermission -> _permissionRequests.tryEmit(action.permission)
            MineAction.RefreshPlatform -> viewModelScope.launch { refreshPlatform() }
            is MineAction.SetAmbientListening -> setAmbient(action.on)

            is MineAction.ExportBackup -> backupExport(action.uri, action.passphrase, action.includeKeys)
            is MineAction.ImportBackup -> backupImport(action.uri, action.passphrase, action.verifyOnly)
            is MineAction.ExportMarkdown -> backupMarkdown(action.uri)
            is MineAction.SetAutoBackupFolder -> autoBackup(action.uri, action.passphrase)

            else -> Unit
        }
    }

    private fun toggle(key: SettingKey, before: MineUiState) {
        val next = !before.setting(key)
        when (key) {
            SettingKey.reasoningEnabled -> engine(UiAction.SetPref("chat.reasoning", if (next) "1" else "0"))
            SettingKey.contextSensing5GGuard -> {
                if (next && !granted(Manifest.permission.ACCESS_FINE_LOCATION)) _permissionRequests.tryEmit(Manifest.permission.ACCESS_FINE_LOCATION)
                if (next && !granted(Manifest.permission.ACTIVITY_RECOGNITION)) _permissionRequests.tryEmit(Manifest.permission.ACTIVITY_RECOGNITION)
                engine(UiAction.SetContextSensing(next))
                (app as? MineApp)?.contextSensingManager?.checkAndApplySettings()
            }
            SettingKey.callNudgeEnabled -> {
                if (next && !granted(Manifest.permission.READ_PHONE_STATE)) _permissionRequests.tryEmit(Manifest.permission.READ_PHONE_STATE)
                engine(UiAction.SetPostCallNudges(next))
            }
            SettingKey.voiceRepliesEnabled -> engine(UiAction.SetPref("voice.replies", if (next) "1" else "0"))
            SettingKey.ambientListeningPaused -> setAmbient(on = before.ambientListeningPaused)
            SettingKey.smartWebSearchEnabled -> engine(UiAction.SetWebSearch(next))
            SettingKey.handsFreeActive -> if (next) startVoice() else VoiceSession.stop()
            SettingKey.soulAutoMode -> engine(UiAction.SetSoulAutoAcceptMode(next))
            SettingKey.reducedMotion -> engine(UiAction.SetPref("ui.reduced_motion", if (next) "1" else "0"))
            SettingKey.devMode -> engine(UiAction.SetPref("ui.dev_mode", if (next) "1" else "0"))
        }
    }

    private fun resolveInbox(id: String, accept: Boolean, before: MineUiState) {
        val raw = id.substringAfter(':')
        when {
            id.startsWith("p:") -> {
                val choice = if (accept) before.inboxItems.firstOrNull { it.id == id }?.choices?.firstOrNull()?.id ?: "cancel" else "cancel"
                engine(UiAction.ConfirmProposal(raw, choice))
            }
            id.startsWith("s:") -> engine(if (accept) UiAction.AcceptSoulFact(raw) else UiAction.RejectSoulFact(raw))
            id.startsWith("a:") -> engine(if (accept) UiAction.AcceptAmbientItem(raw) else UiAction.RejectAmbientItem(raw))
            id.startsWith("st:") -> engine(if (accept) UiAction.KeepStale(raw) else UiAction.CancelStale(raw))
            id.startsWith("g:") -> engine(UiAction.ResolveGraphSuggestion(raw, accept))
        }
        showToast(if (accept) "Done" else "Dismissed")
    }

    // =======================================================================================
    // Voice, ambient, notification access
    // =======================================================================================

    private fun startVoice() {
        val g = graph ?: return showToast("Mine is still starting up")
        if (!hasMic()) {
            startVoiceAfterMic = true
            _permissionRequests.tryEmit(Manifest.permission.RECORD_AUDIO)
            return
        }
        Speaker.stopNotifications()
        VoiceSession.start(app, g.chatController)
    }

    private fun setAmbient(on: Boolean) {
        if (on) {
            if (!hasMic()) {
                startAmbientAfterMic = true
                _permissionRequests.tryEmit(Manifest.permission.RECORD_AUDIO)
                return
            }
            engine(UiAction.SetPref("ambient.enabled", "1"))
            runCatching { AmbientForegroundService.start(app) }.onFailure { showToast("Couldn't start listening: ${it.message ?: "unknown error"}") }
            val st = _state.value
            if (!st.engine.voiceprintEnrolled && st.engine.profile.prefs["ambient.voice_warned"] != "1") {
                // First time without a voiceprint: say plainly what that means.
                engine(UiAction.SetPref("ambient.voice_warned", "1"))
                showToast("Mine doesn't know your voice yet, so it may mistake others for you. Teach it in Listening → Your voice.")
            }
            if (!batteryUnrestricted() && st.engine.profile.prefs["ambient.battery_asked"] != "1") {
                engine(UiAction.SetPref("ambient.battery_asked", "1"))
                requestBatteryExemption()
            }
        } else {
            engine(UiAction.SetPref("ambient.enabled", "0"))
            AmbientForegroundService.stop(app)
            Speaker.stopNotifications()
        }
    }

    private fun batteryUnrestricted(): Boolean =
        (app.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager)?.isIgnoringBatteryOptimizations(app.packageName) == true

    /** Motorola stops background services aggressively; this keeps listening and alarms alive. */
    private fun requestBatteryExemption() {
        runCatching {
            @android.annotation.SuppressLint("BatteryLife")
            val i = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:${app.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(i)
        }.onFailure {
            runCatching { app.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    private fun openNotificationAccess() {
        runCatching { app.startActivity(NotificationReader.accessSettingsIntent(app)) }
            .onFailure {
                runCatching {
                    app.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
    }

    /** Called by the Activity after a permission prompt is answered. */
    fun onPermissionResult(permission: String, granted: Boolean) {
        viewModelScope.launch { refreshPlatform() }
        if (permission == Manifest.permission.ACCESS_FINE_LOCATION) {
            if (granted) (app as? MineApp)?.contextSensingManager?.checkAndApplySettings()
            viewModelScope.launch(Dispatchers.IO) { refreshPlaces() }
            val pending = pendingWifiAdd
            pendingWifiAdd = null
            if (granted && pending != null) addCurrentWifi(pending.first, pending.second)
        }
        if (permission == Manifest.permission.RECORD_AUDIO) {
            if (granted && startVoiceAfterMic) startVoice()
            if (granted && startAmbientAfterMic) setAmbient(true)
            if (!granted && (startVoiceAfterMic || startAmbientAfterMic)) showToast("Microphone access is needed for that")
            startVoiceAfterMic = false
            startAmbientAfterMic = false
        }
    }

    /** Called from the Activity's onResume: the user may have changed permissions in Settings. */
    fun onResume() {
        viewModelScope.launch { refreshPlatform() }
        NotificationReader.refreshAccess(app)
        engine(UiAction.DrainQueuedTurns)
    }

    fun onExternalText(text: String) {
        platform.update { it.copy(composerPrefill = text, composerFocusTick = it.composerFocusTick + 1) }
        _state.update { it.copy(currentScreen = ScreenId.S15, screenHistory = (it.screenHistory + ScreenId.S15).takeLast(12), activeModal = null) }
    }

    fun onFocusComposer() {
        platform.update { it.copy(composerFocusTick = it.composerFocusTick + 1) }
        _state.update { it.copy(currentScreen = ScreenId.S15, screenHistory = (it.screenHistory + ScreenId.S15).takeLast(12), activeModal = null) }
    }

    fun consumePrefill() = platform.update { it.copy(composerPrefill = null) }

    private fun dismissUpdateChangelog(openUpdates: Boolean) {
        platform.update { it.copy(updateChangelogPopup = null) }
        val st = graph?.storage
        if (st != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching {
                    st.saveSetting(com.anchor.mine.update.UpdateManager.KEY_POST_UPDATE_CODE, "")
                    st.saveSetting(com.anchor.mine.update.UpdateManager.KEY_CHANGELOG_UNSEEN, "0")
                }
            }
        }
        if (openUpdates) {
            _state.update {
                it.copy(
                    currentScreen = ScreenId.S46,
                    screenHistory = (it.screenHistory + ScreenId.S46).takeLast(12),
                    activeModal = null,
                    navDirection = 1,
                )
            }
        }
    }

    private suspend fun platformTicker() {
        while (true) {
            delay(30_000)
            refreshPlatform()
        }
    }

    /** Last known "away from home" reading, to notice the moment the user leaves. */
    @Volatile private var wasAway: Boolean? = null

    private suspend fun refreshPlatform() = withContext(Dispatchers.IO) {
        runCatching {
            val st = (app as? MineApp)?.contextEngine?.getState()
            val away = st?.place is com.anchor.core.sensing.PlaceAxis.Away
            if (wasAway == false && away && _state.value.items.any { it.triggerType == TriggerType.leave_home && it.status != ItemStatus.done }) {
                _state.update { it.copy(walkNotificationVisible = true) }
            }
            if (st != null) wasAway = away
        }
        val paths = runCatching { VoiceModelPaths.resolve(app) }.getOrNull()
        val ctxLabel = runCatching {
            val st = (app as? MineApp)?.contextEngine?.getState()
            if (st == null || !(_state.value.contextSensing5GGuard)) null
            else {
                val place = when (val p = st.place) {
                    is com.anchor.core.sensing.PlaceAxis.Home -> "At home"
                    is com.anchor.core.sensing.PlaceAxis.Away -> "Away"
                    is com.anchor.core.sensing.PlaceAxis.SavedPlace -> "At ${p.label}"
                    else -> null
                }
                val motion = when (st.motion) {
                    com.anchor.core.sensing.MotionAxis.STILL -> "still"
                    com.anchor.core.sensing.MotionAxis.WALKING -> "walking"
                    com.anchor.core.sensing.MotionAxis.VEHICLE -> "on the move"
                    else -> null
                }
                listOfNotNull(place, motion).joinToString(" · ").ifBlank { null }
            }
        }.getOrNull()
        platform.update {
            it.copy(
                micGranted = hasMic(),
                notificationsGranted = NotificationManagerCompat.from(app).areNotificationsEnabled(),
                offlineSttInstalled = paths?.sttComplete == true,
                offlineTtsInstalled = paths?.anyTtsComplete == true,
                speakerModelInstalled = paths?.speakerPresent == true,
                vadInstalled = paths?.vadPresent == true,
                systemSttAvailable = android.speech.SpeechRecognizer.isRecognitionAvailable(app),
                is24Hour = android.text.format.DateFormat.is24HourFormat(app),
                lowPower = (app.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager)?.isPowerSaveMode == true,
                batteryUnrestricted = batteryUnrestricted(),
                contextLabel = ctxLabel,
            )
        }
    }

    /** After a verified download: pick it up right away (first embedder / TTS becomes active). */
    private fun onModelInstalled(g: AppGraph, entry: com.anchor.core.voice.ModelCatalog.Entry) {
        viewModelScope.launch { refreshPlatform() }
        AmbientForegroundService.refresh(app)
        val prefs = _state.value.engine.profile.prefs
        when {
            entry.embed != null &&
                (prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_EMBEDDER].isNullOrBlank() || g.embedder.activeId == null) -> activateModel(entry.id)
            entry.kind == com.anchor.core.voice.ModelAssetKind.TTS && prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS].isNullOrBlank() -> activateModel(entry.id)
            entry.kind == com.anchor.core.voice.ModelAssetKind.LLM &&
                prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_LLM].let { cur -> cur.isNullOrBlank() || com.anchor.core.voice.ModelCatalog.byId(cur)?.let { g.modelManager.isInstalled(it) } != true } ->
                activateModel(entry.id)
            else -> showToast("${entry.name} is ready")
        }
    }

    private fun activateModel(id: String, backupOn: Boolean = false) {
        val g = graph ?: return showToast("Mine is still starting up")
        val e = com.anchor.core.voice.ModelCatalog.byId(id) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            if (!g.modelManager.isInstalled(e)) return@launch showToast("Download it first")
            if (e.embed != null) {
                if (!g.activateEmbedder(id)) {
                    val why = g.embedder.lastError ?: "${e.name} wouldn't load on this phone"
                    engine(UiAction.SetPref("ui.models.embedder_error", why))
                    return@launch showToast(why)
                }
                engine(UiAction.SetPref(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_EMBEDDER, id))
                engine(UiAction.SetPref("ui.models.embedder_error", ""))
                showToast("Using ${e.name} — re-indexing your memory…")
                runCatching { g.startReindex().join() }
                    .onSuccess {
                        val err = g.embedder.lastError
                        if (g.embedder.activeId != id && err != null) {
                            engine(UiAction.SetPref(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_EMBEDDER, ""))
                            engine(UiAction.SetPref("ui.models.embedder_error", err))
                            showToast(err)
                        } else showToast("Search memory re-indexed with ${e.name}")
                    }
                    .onFailure { showToast("Re-indexing stopped: ${it.message ?: "unknown error"}") }
                g.modelManager.refresh(activeEmbedder = id, activeTts = _state.value.engine.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS])
            } else if (e.kind == com.anchor.core.voice.ModelAssetKind.LLM) {
                engine(UiAction.SetPref(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_LLM, id))
                com.anchor.mine.provider.OnDeviceModels.setActive(app, id)
                mirroredLlm = id
                // The next backup reply loads the new model; free the old one now.
                com.anchor.mine.provider.AndroidOnDeviceLlmEngine.release()
                g.modelManager.refresh(activeEmbedder = g.embedder.activeId, activeTts = _state.value.engine.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS])
                showToast(
                    if (backupOn || _state.value.engine.onDeviceFallbackEnabled) "${e.name} is now Mine's on-device backup"
                    else "${e.name} is ready. Turn on “On-device model” to use it as a backup."
                )
            } else if (e.kind == com.anchor.core.voice.ModelAssetKind.TTS) {
                engine(UiAction.SetPref(com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS, id))
                if (com.anchor.mine.voice.SherpaVoiceEngine.preferredTts == com.anchor.mine.voice.woof.WoofTts.ID && id != com.anchor.mine.voice.woof.WoofTts.ID) {
                    com.anchor.mine.voice.woof.WoofTts.release()
                }
                com.anchor.mine.voice.SherpaVoiceEngine.preferredTts = id
                com.anchor.mine.voice.SherpaVoiceEngine.reload(app)
                if (id == com.anchor.mine.voice.woof.WoofTts.ID) com.anchor.mine.voice.woof.WoofTts.prewarm(app)
                g.modelManager.refresh(activeEmbedder = g.embedder.activeId, activeTts = id)
                showToast("${e.name} is now Mine's voice")
            }
        }
    }

    /** Receipts on a message in today's chat or the day being viewed. */
    private fun receiptsOf(state: MineUiState, messageId: String): List<DeterministicReceipt> =
        (state.todayMessages.firstOrNull { it.id == messageId } ?: state.pastDayMessages.values.asSequence().flatten().firstOrNull { it.id == messageId })
            ?.receipts.orEmpty()

    @Volatile private var voicePrewarmed = false

    /** Last on-device model id written to the engine's mirror (null = not synced yet). */
    @Volatile private var mirroredLlm: String? = null

    /** A Wi-Fi save that waited for the location permission dialog. */
    @Volatile private var pendingWifiAdd: Pair<String, String>? = null

    private fun addCurrentWifi(kind: String, label: String) {
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            pendingWifiAdd = kind to label
            _permissionRequests.tryEmit(Manifest.permission.ACCESS_FINE_LOCATION)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val csm = (app as? MineApp)?.contextSensingManager
            val problem = if (csm == null) "Place sensing isn't ready yet. Try again in a moment." else csm.addCurrentWifi(kind, label)
            refreshPlaces()
            showToast(problem ?: "Saved ${platform.value.wifiNow ?: "this Wi-Fi"} to ${label.ifBlank { com.anchor.core.sensing.WifiNetworks.tagLabel(kind) }}")
        }
    }

    /** Re-reads saved places and the current network for the Places screen. */
    private suspend fun refreshPlaces() {
        val mineApp = app as? MineApp ?: return
        val storage = graph?.storage ?: return
        val pairs = runCatching { storage.getPlaceSignals() }.getOrDefault(emptyList())
        val bare = runCatching { storage.getPlaces() }.getOrDefault(emptyList())
        val places = bare.map { p ->
            val nets = com.anchor.core.sensing.WifiNetworks.parse(pairs.firstOrNull { it.first.id == p.id }?.second?.wifiJson)
            PlaceUi(p.id, p.kind, p.label, nets.map { WifiNetworkUi(it.ssid, it.bssid, it.display) })
        }.sortedBy { p -> com.anchor.core.sensing.WifiNetworks.TAGS.indexOf(p.kind).let { if (it < 0) 99 else it } }
        val reading = mineApp.contextSensingManager?.readWifi()
            ?: com.anchor.mine.sensing.WifiReader.read(app)
        val connected = reading as? com.anchor.mine.sensing.WifiReader.Reading.Connected
        val owner = connected?.let { c ->
            pairs.firstOrNull { (_, sig) -> com.anchor.core.sensing.WifiNetworks.matches(com.anchor.core.sensing.WifiNetworks.parse(sig.wifiJson), c.ssid, c.bssid) }?.first?.id
        }
        platform.update {
            it.copy(
                places = places,
                wifiNow = connected?.label,
                wifiProblem = com.anchor.mine.sensing.WifiReader.problem(reading),
                locationGranted = granted(Manifest.permission.ACCESS_FINE_LOCATION),
                wifiNowPlaceId = owner,
            )
        }
    }

    private fun hasMic() = granted(Manifest.permission.RECORD_AUDIO)
    private fun granted(p: String) = app.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    // =======================================================================================
    // Backup
    // =======================================================================================

    private suspend fun backupController(): ExportController? {
        exportController?.let { return it }
        val mineApp = app as? MineApp ?: return null
        val mgr = runCatching { withTimeout(10_000) { mineApp.sharedExportManager.await() } }.getOrNull() ?: return null
        return ExportController(mgr, viewModelScope).also { exportController = it }
    }

    private fun setBackup(busy: Boolean, message: String?, isError: Boolean = false) =
        platform.update { it.copy(backup = it.backup.copy(busy = busy, message = message, isError = isError)) }

    private fun backupExport(uri: Uri, passphrase: String, includeKeys: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        if (passphrase.length < MIN_PASSPHRASE_LENGTH) return@launch setBackup(false, "Use at least $MIN_PASSPHRASE_LENGTH characters.", true)
        val c = backupController() ?: return@launch setBackup(false, "Backup isn't ready yet. Try again in a moment.", true)
        setBackup(true, "Encrypting your backup…")
        val tmp = File.createTempFile("mine_export", ".mnex", app.cacheDir)
        try {
            if (c.runExport(tmp, passphrase, includeKeys)) {
                app.contentResolver.openOutputStream(uri, "wt")?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
                    ?: error("Couldn't open the file you picked")
                platform.update { it.copy(backup = BackupUi(false, c.state.value.result ?: "Backup saved.", false, System.currentTimeMillis())) }
            } else {
                setBackup(false, c.state.value.result ?: "Backup failed.", true)
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            setBackup(false, "The backup was made but couldn't be saved there: ${e.message ?: e.javaClass.simpleName}", true)
        } finally {
            tmp.delete()
        }
    }

    private fun backupImport(uri: Uri, passphrase: String, verifyOnly: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        val c = backupController() ?: return@launch setBackup(false, "Backup isn't ready yet. Try again in a moment.", true)
        setBackup(true, if (verifyOnly) "Checking the backup…" else "Restoring…")
        val tmp = File.createTempFile("mine_import", ".mnex", app.cacheDir)
        try {
            app.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                ?: error("Couldn't read the file you picked")
            val ok = if (verifyOnly) c.runVerify(tmp, passphrase) else c.runImport(tmp, passphrase)
            val msg = c.state.value.result ?: if (ok) "Done." else "That didn't work."
            setBackup(false, if (!ok && msg.contains("tag", true)) "Wrong passphrase, or the file is damaged." else msg, !ok)
            if (ok && !verifyOnly) {
                engine(UiAction.ReloadStorage)
                viewModelScope.launch(Dispatchers.IO) { graph?.syncEmbedderFromStorage() }
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            setBackup(false, "Couldn't read that backup: ${e.message ?: e.javaClass.simpleName}", true)
        } finally {
            tmp.delete()
        }
    }

    private fun backupMarkdown(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        val c = backupController() ?: return@launch setBackup(false, "Export isn't ready yet. Try again in a moment.", true)
        val storage = graph?.storage ?: return@launch setBackup(false, "Mine is still starting up.", true)
        setBackup(true, "Writing a readable copy…")
        val tmp = File.createTempFile("mine_export", ".md", app.cacheDir)
        try {
            if (c.runExportMarkdown(tmp, storage)) {
                app.contentResolver.openOutputStream(uri, "wt")?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
                setBackup(false, "Readable copy saved.")
            } else setBackup(false, c.state.value.result ?: "Export failed.", true)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            setBackup(false, "Couldn't save it there: ${e.message ?: e.javaClass.simpleName}", true)
        } finally {
            tmp.delete()
        }
    }

    private fun autoBackup(uri: Uri, passphrase: String) = viewModelScope.launch(Dispatchers.IO) {
        if (passphrase.length < MIN_PASSPHRASE_LENGTH) return@launch setBackup(false, "Use at least $MIN_PASSPHRASE_LENGTH characters.", true)
        runCatching {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        com.anchor.mine.export.BackupPassphraseVault.savePassphrase(app, passphrase)
        engine(UiAction.SetAutoBackupUri(uri.toString()))
        engine(UiAction.SetAutoBackup(true))
        setBackup(false, "Weekly backups will be saved to that folder.")
    }

    // =======================================================================================
    // Helpers
    // =======================================================================================

    companion object {
        private const val OVERLAY_TTL_MS = 5_000L
    }
}

/** What screens receive: a live State (never the raw value) plus dispatch. */
@Stable
class MineHandle(val state: State<MineUiState>, val dispatch: (MineAction) -> Unit)

val LocalMine = staticCompositionLocalOf<MineHandle> { error("MineHandle not provided") }

/**
 * Fine-grained subscription: the caller only recomposes when its selected slice
 * changes (structural equality on data classes), not on every store update.
 */
@Composable
fun <T> mineSelect(selector: (MineUiState) -> T): T {
    val handle = LocalMine.current
    val latest by rememberUpdatedState(selector)
    val derived = remember(handle) { derivedStateOf { latest(handle.state.value) } }
    return derived.value
}

@Composable
fun mineDispatch(): (MineAction) -> Unit = LocalMine.current.dispatch

/** The live extras folded into [PlatformSnapshot] (one value so `combine` stays typed). */
private data class PlatformExtras(
    val pipeline: com.anchor.mine.ambient.AmbientStatusBus.Pipeline,
    val enrollment: EnrollmentUi,
    val models: Map<String, ModelUi>,
    val reindex: ReindexUi?,
    val voiceCheck: VoiceCheckUi,
)
