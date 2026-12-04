// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.mine.companion.store

import androidx.compose.runtime.Immutable
import com.anchor.core.notifications.HeardNotification

/** Everything the UI needs from the device itself, refreshed by [MineStore]. */
@Immutable
data class PlatformSnapshot(
    val micGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    /** Notification access (listener) granted in system settings. */
    val notificationAccess: Boolean = false,
    val listenerConnected: Boolean = false,
    val heard: List<HeardNotification> = emptyList(),
    val heardPendingCatchUp: Int = 0,
    /** Apps that posted recently (package → label), for the per-app picker. */
    val recentApps: Map<String, String> = emptyMap(),
    val voice: VoiceUi = VoiceUi(),
    /** Id of the message being read aloud right now, if any. */
    val speakingId: String? = null,
    val offlineSttInstalled: Boolean = false,
    val offlineTtsInstalled: Boolean = false,
    val systemSttAvailable: Boolean = false,
    val backup: BackupUi = BackupUi(),
    val is24Hour: Boolean = true,
    val lowPower: Boolean = false,
    /** "At home · still", "Away · walking"; null when place sensing is off or unknown. */
    val contextLabel: String? = null,
    /** Text handed to Mine from the share sheet, waiting in the composer. */
    val composerPrefill: String? = null,
    /** Increments when something (the launcher shortcut, a share) asks for the composer. */
    val composerFocusTick: Int = 0,
    /** What the ambient pipeline is doing: STT route, warnings, live speaker score. No content. */
    val ambientPipeline: com.anchor.mine.ambient.AmbientStatusBus.Pipeline = com.anchor.mine.ambient.AmbientStatusBus.Pipeline(),
    /** Neural speaker model installed (real x-vectors) vs the signal-processing fallback. */
    val speakerModelInstalled: Boolean = false,
    /** Silero VAD installed. */
    val vadInstalled: Boolean = false,
    /** Launchable apps (package → label) for the notification-sources picker. Loaded on demand. */
    val installedApps: Map<String, String> = emptyMap(),
    /** The message the composer is replying to (WhatsApp-style quote), if any. */
    val replyTo: ReplyDraft? = null,
    /** Model manager: every catalog entry's install state, keyed by catalog id. */
    val models: Map<String, ModelUi> = emptyMap(),
    /** Voice enrolment in progress or finished. */
    val enrollment: EnrollmentUi = EnrollmentUi(),
    /** Search memory re-index after a model switch; null when none is running. */
    val reindex: ReindexUi? = null,
    /** "Check it's you" voice test. */
    val voiceCheck: VoiceCheckUi = VoiceCheckUi(),
    /** Saved places and their Wi-Fi networks (Settings → Places). */
    val places: List<PlaceUi> = emptyList(),
    /** The network the phone is on now ("Airtel_5G"), or null. */
    val wifiNow: String? = null,
    /** Why Mine can't see the network right now, in plain words; null when it can. */
    val wifiProblem: String? = null,
    val locationGranted: Boolean = false,
    /** Which saved place the current network belongs to, if any. */
    val wifiNowPlaceId: String? = null,
    /** Android won't stop Mine in the background (battery optimisation off for Mine). */
    val batteryUnrestricted: Boolean = true,
    /** Developer graph: items and links (loaded on demand). */
    val graph: GraphUi = GraphUi(),
    /** Developer DB inspector. */
    val devTables: List<Pair<String, Long>> = emptyList(),
    val devTable: String? = null,
    val devRows: List<Map<String, String?>> = emptyList(),
    val devOffset: Int = 0,
    /** Message whose Changes sheet is open, if any. */
    val changesSheetFor: String? = null,
    /** One-time modal changelog shown after an app update installs. */
    val updateChangelogPopup: UpdateChangelogUi? = null,
    /** Cached release notes for the currently installed build, for Settings -> Updates offline fallback. */
    val installedChangelog: String? = null,
)

@Immutable
data class UpdateChangelogUi(
    val versionName: String,
    val versionCode: Int,
    val notes: String,
    val loading: Boolean = false,
)

@Immutable
data class VoiceCheckTryUi(
    /** Someone other than the user spoke this one. */
    val other: Boolean,
    val score: Float,
    /** VoiceMatch.Verdict name, lower case. */
    val verdict: String,
    val title: String,
    /** A real comparison happened (not too short, not missing a print). */
    val counted: Boolean,
    /** Qualitative band label (`Strong match`, `Good match`, `Doubtful match`, `Not you`). */
    val band: String = "",
    /** Qualitative band enum name (`strong`, `good`, `doubtful`, `not_you`). */
    val bandKey: String = "",
    val speechMs: Long = 0L,
    val modelTag: String = "",
)

@Immutable
data class VoiceCheckUi(
    /** idle | recording | analysing | done */
    val phase: String = "idle",
    val other: Boolean = false,
    val level: Float = 0f,
    val last: VoiceCheckTryUi? = null,
    val tries: List<VoiceCheckTryUi> = emptyList(),
    val tLo: Float = 0.60f,
    val tHi: Float = 0.72f,
    val reliable: Boolean = true,
    val advice: String? = null,
    /** How well the print separates the user from the other voice, once both were tried. */
    val summary: String? = null,
    val needsReenrol: Boolean = false,
    val problem: String? = null,
)

@Immutable
data class ReindexUi(val done: Int, val total: Int) {
    val fraction: Float get() = if (total <= 0) 1f else (done.toFloat() / total).coerceIn(0f, 1f)
}

@Immutable
data class WifiNetworkUi(val ssid: String?, val bssid: String?, val display: String)

@Immutable
data class PlaceUi(val id: String, val kind: String, val label: String, val networks: List<WifiNetworkUi>)

/** A quoted message above the composer. [dayLabel] is set when it comes from another day. */
@Immutable
data class ReplyDraft(val messageId: String, val sender: Sender, val preview: String, val dayLabel: String? = null)

@Immutable
data class ModelUi(
    val state: String = "absent", // absent | downloading | ready | failed
    val progress: Float = 0f,
    val bytesOnDisk: Long = 0L,
    val error: String? = null,
    val active: Boolean = false,
)

@Immutable
data class EnrollmentClipUi(
    val index: Int,
    val issues: List<String>,
    val ok: Boolean,
    val similarity: Float?,
    val speechMs: Long = 0L,
    val snrDb: Float? = null,
)

@Immutable
data class EnrollmentUi(
    /** idle | recording | analysing | done */
    val phase: String = "idle",
    /** Which prompt is being read (0-based). */
    val prompt: Int = 0,
    val level: Float = 0f,
    val clips: List<EnrollmentClipUi> = emptyList(),
    val verdict: String? = null,
    val verdictTitle: String? = null,
    val advice: List<String> = emptyList(),
    val consistency: Float = 0f,
    val tLo: Float = 0.60f,
    val tHi: Float = 0.72f,
    val neural: Boolean = false,
    val saved: Boolean = false,
)

enum class VoicePhase { idle, listening, thinking, speaking, paused }

@Immutable
data class VoiceUi(
    val phase: VoicePhase = VoicePhase.idle,
    val heard: String = "",
    val reply: String = "",
    val problem: String? = null,
    val notice: String? = null,
)

@Immutable
data class BackupUi(
    val busy: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    val lastExportAt: Long? = null,
)

@Immutable
data class GraphNodeUi(val id: String, val title: String, val type: String, val status: String, val body: String?)

@Immutable
data class GraphEdgeUi(val id: String, val src: String, val dst: String, val type: String)

@Immutable
data class GraphUi(val nodes: List<GraphNodeUi> = emptyList(), val edges: List<GraphEdgeUi> = emptyList(), val loadedAt: Long = 0L)
