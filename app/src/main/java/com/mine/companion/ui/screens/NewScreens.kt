// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.mine.companion.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anchor.core.ambient.VoiceEnrollment
import com.anchor.core.ambient.VoiceMatch
import com.anchor.core.notifications.AppScope
import com.anchor.core.ui.ProfileFields
import com.anchor.core.ui.UiAction
import com.anchor.core.voice.ModelAssetKind
import com.anchor.core.voice.ModelCatalog
import com.mine.companion.store.MineAction
import com.mine.companion.store.ScreenId
import com.mine.companion.store.mineDispatch
import com.mine.companion.store.mineSelect
import com.mine.companion.ui.fx.AgentState
import com.mine.companion.ui.fx.Orb
import com.mine.companion.ui.icons.MineIcon
import com.mine.companion.ui.icons.Phosphor
import com.mine.companion.ui.primitives.GroupRow
import com.mine.companion.ui.primitives.GroupedSurface
import com.mine.companion.ui.primitives.MineField
import com.mine.companion.ui.primitives.Pressable
import com.mine.companion.ui.primitives.tap
import com.mine.companion.ui.theme.Hex
import com.mine.companion.ui.theme.Mine
import com.mine.companion.ui.theme.MineMotion
import com.mine.companion.ui.theme.MineType
import com.mine.companion.ui.theme.Txt
import com.mine.companion.ui.theme.mineText
import com.mine.companion.ui.theme.w

/* ============================== S42 Teach Mine your voice ============================== */

/**
 * Voice enrolment: read five short sentences in a quiet place. Each clip is checked for level,
 * noise and clipping, its x-vector is compared with the others, and the verdict says whether
 * Mine can now tell you from other people. Part of full setup; also reachable from Listening.
 */
@Composable
fun S42VoiceEnrollment() {
    val dispatch = mineDispatch()
    val en = mineSelect { it.platform.enrollment }
    val p = mineSelect { it.platform }
    val devMode = mineSelect { it.devMode }
    val onboarding = mineSelect { !it.onboardingDone }
    val count = VoiceEnrollment.RECOMMENDED_CLIPS
    val recording = en.phase == "recording"
    val analysing = en.phase == "analysing"
    val done = en.phase == "done"
    val prompt = VoiceEnrollment.PROMPTS[en.prompt.coerceIn(0, VoiceEnrollment.PROMPTS.lastIndex)]

    LaunchedEffect(Unit) { if (en.phase == "idle" && en.clips.isEmpty()) dispatch(MineAction.EnrollReset) }

    val fast = mineSelect { it.onboardingFastPath }
    fun next() = dispatch(MineAction.Navigate(when { !onboarding -> ScreenId.S36; fast -> ScreenId.S13; else -> ScreenId.S10 }))

    SettingsPage(
        "Teach Mine your voice",
        "So Mine can tell you apart from everyone else when it listens. Takes about a minute.",
        onBack = { dispatch(MineAction.GoBack) },
    ) {
        StatusCard(
            "Find a quiet place first",
            "No TV, music or people talking. Hold the phone about a hand's length away and read each sentence clearly, at your normal volume.",
            Tone.Warn, Phosphor.Info,
        )
        if (!p.speakerModelInstalled || !p.vadInstalled) {
            Spacer(Modifier.height(10.dp))
            StatusCard(
                "Install the voice models for the best result",
                buildString {
                    if (!p.speakerModelInstalled) append("The speaker model makes real voiceprints (x-vectors). ")
                    if (!p.vadInstalled) append("Silero VAD trims silence. ")
                    append("Without them Mine uses a rough fallback.")
                },
                Tone.Neutral, Phosphor.Download, "Models", { dispatch(MineAction.Navigate(ScreenId.S44)) },
            )
        }
        Spacer(Modifier.height(18.dp))

        // The orb breathes with your voice while recording.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val scale = 1f + (if (recording) en.level * 0.18f else 0f)
            Box(Modifier.size(150.dp).graphicsLayer { scaleX = scale; scaleY = scale }, contentAlignment = Alignment.Center) {
                Orb(
                    colors = Color(0xFF38BDF8) to Color(0xFF1D4ED8),
                    agentState = when { recording -> AgentState.Listening; analysing -> AgentState.Thinking; else -> null },
                    modifier = Modifier.size(150.dp).clip(CircleShape),
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // Progress dots: one per clip, green when good, amber when it needs another take.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            for (i in 0 until count) {
                val c = en.clips.firstOrNull { it.index == i }
                val color = when {
                    c == null -> Mine.Surface3
                    c.ok -> Mine.Settled
                    else -> Mine.Accent
                }
                Box(Modifier.padding(horizontal = 4.dp).size(if (i == en.prompt && !done) 12.dp else 9.dp).background(color, CircleShape))
            }
        }
        Spacer(Modifier.height(16.dp))

        if (!done) {
            GroupedSurface {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt("Sentence ${en.prompt + 1} of $count", MineType.Caption.w(600), Mine.Ink3)
                    Txt("“$prompt”", serifHeading(22f, 1.35f), Mine.Ink1)
                    when {
                        recording -> Txt("Listening… it stops by itself when you finish.", MineType.Footnote, Mine.Accent)
                        analysing -> Txt("Checking that clip…", MineType.Footnote, Mine.Ink3)
                        else -> en.clips.firstOrNull { it.index == en.prompt && !it.ok }?.let { c ->
                            Txt(c.issues.joinToString(" "), MineType.Footnote, Mine.Accent)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            CapsuleButton(
                if (recording) "Stop" else if (en.clips.any { it.index == en.prompt }) "Read it again" else "Start reading",
                busy = analysing,
            ) { if (recording) dispatch(MineAction.EnrollStop) else dispatch(MineAction.EnrollRecord(en.prompt)) }
        } else {
            val good = en.verdict == "good"
            val ok = en.verdict == "okay"
            val overallBand = VoiceMatch.bandFor(en.consistency, en.tLo, en.tHi)
            StatusCard(
                en.verdictTitle ?: "Done",
                buildString {
                    append("Consistency across clips: ${overallBand.label.lowercase()}.")
                    if (!en.neural) append(" (Rough fallback model.)")
                    if (devMode) {
                        append("  [cos=${"%.3f".format(java.util.Locale.ROOT, en.consistency)}, tLo=${"%.2f".format(java.util.Locale.ROOT, en.tLo)}, tHi=${"%.2f".format(java.util.Locale.ROOT, en.tHi)}]")
                    }
                },
                if (good) Tone.Good else if (ok) Tone.Warn else Tone.Bad,
                if (good) Phosphor.Check else Phosphor.Warning,
            )
            if (en.advice.isNotEmpty()) {
                Section("What would help") {
                    en.advice.forEachIndexed { i, a -> GroupRow(a, divider = i < en.advice.lastIndex) }
                }
            }
            Section("Your clips") {
                en.clips.forEachIndexed { i, c ->
                    val baseDetail = if (c.ok) {
                        c.similarity?.let { sim -> VoiceMatch.bandFor(sim, en.tLo, en.tHi).label } ?: "Clean"
                    } else c.issues.joinToString(" ")
                    val fullDetail = if (devMode) {
                        val metrics = buildList {
                            c.similarity?.let { add("cos=${"%.3f".format(java.util.Locale.ROOT, it)}") }
                            if (c.speechMs > 0L) add("${c.speechMs}ms")
                            c.snrDb?.let { add("SNR=${it.toInt()}dB") }
                        }.joinToString(" · ")
                        if (metrics.isNotEmpty()) "$baseDetail · $metrics" else baseDetail
                    } else baseDetail
                    GroupRow(
                        title = "Sentence ${c.index + 1}",
                        detail = fullDetail,
                        divider = i < en.clips.lastIndex,
                        trailing = {
                            Txt("Redo", MineType.Footnote.w(600), Mine.Accent, Modifier.tap { dispatch(MineAction.EnrollRedo(c.index)) }.padding(8.dp))
                        },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            if (en.saved) {
                CapsuleButton(if (onboarding) "Continue" else "Done") { next() }
            } else {
                CapsuleButton("Save my voice", enabled = good || ok) { dispatch(MineAction.EnrollSave) }
                Spacer(Modifier.height(8.dp))
                CapsuleButton("Start over", primary = false) { dispatch(MineAction.EnrollReset) }
            }
        }
        if (onboarding && !en.saved) {
            Spacer(Modifier.height(8.dp))
            CapsuleButton("Skip for now", primary = false) { next() }
        }
        val enrolled = mineSelect { it.engine.voiceprintEnrolled }
        if (en.saved || (enrolled && !recording && !analysing && en.clips.isEmpty())) {
            VoiceCheckSection()
            VoiceInConversationSection(p.speakerModelInstalled)
        }
        SectionFooter("Recordings stay in memory only and are discarded after each clip. Only your averaged voiceprint is saved, encrypted on this phone, and it is never exported or sent anywhere.")
    }
}

/**
 * "Check it's you": say any sentence and see whether Mine recognises it, against the same
 * thresholds listening uses. "Let someone else try" checks the other side: their voice
 * should not match.
 */
@Composable
private fun VoiceCheckSection() {
    val dispatch = mineDispatch()
    val vc = mineSelect { it.platform.voiceCheck }
    val devMode = mineSelect { it.devMode }
    val recording = vc.phase == "recording"
    val analysing = vc.phase == "analysing"
    Section("Check it's you", footer = "Nothing is saved: each try is scored in memory and thrown away.") {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt(
                when {
                    recording && vc.other -> "Listening to the other voice\u2026 any sentence."
                    recording -> "Listening\u2026 say any sentence, like you normally talk."
                    analysing -> "Comparing with your voiceprint\u2026"
                    vc.last != null -> vc.last.title
                    else -> "Say anything and see if Mine knows it's you."
                },
                MineType.Callout.w(600), Mine.Ink1,
            )
            if (recording) {
                val lvl by androidx.compose.animation.core.animateFloatAsState(vc.level, androidx.compose.animation.core.tween(90), label = "vcLevel")
                Box(Modifier.fillMaxWidth().height(4.dp).background(Mine.Ink1.copy(alpha = 0.08f), CircleShape)) {
                    Box(Modifier.fillMaxWidth(lvl.coerceIn(0.02f, 1f)).height(4.dp).background(Mine.Accent, CircleShape))
                }
            }
            vc.last?.takeIf { it.counted && !recording }?.let { t ->
                MatchMeter(
                    score = t.score,
                    tLo = vc.tLo,
                    tHi = vc.tHi,
                    other = t.other,
                    bandLabel = t.band.ifBlank { VoiceMatch.bandFor(t.score, vc.tLo, vc.tHi).label },
                    devDetail = if (devMode) {
                        val modelLabel = if (VoiceMatch.family(t.modelTag) == VoiceMatch.Family.NEURAL) "CAM++" else "DSP"
                        "cos=${"%.3f".format(java.util.Locale.ROOT, t.score)} · lo=${"%.2f".format(java.util.Locale.ROOT, vc.tLo)} · hi=${"%.2f".format(java.util.Locale.ROOT, vc.tHi)} · ${t.speechMs}ms · $modelLabel"
                    } else null,
                )
            }
            vc.advice?.takeIf { !recording && !analysing }?.let { Txt(it, MineType.Footnote, Mine.Ink3) }
            vc.problem?.let { Txt(it, MineType.Footnote, Mine.Urgent) }
            if (vc.tries.isNotEmpty() && !recording) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    vc.tries.forEach { t ->
                        val c = when {
                            !t.counted -> Mine.Surface3
                            t.other -> if (t.verdict == "not_you") Mine.Settled else Mine.Urgent
                            else -> if (t.verdict == "not_you") Mine.Urgent else Mine.Settled
                        }
                        Box(Modifier.size(if (t.other) 8.dp else 10.dp).background(c, CircleShape))
                    }
                    Txt("${vc.tries.count { !it.other }} yours \u00B7 ${vc.tries.count { it.other }} other", MineType.Caption, Mine.Ink3, Modifier.padding(start = 4.dp))
                }
            }
            vc.summary?.let { Txt(it, MineType.Footnote.w(600), Mine.Ink2) }
            if (vc.needsReenrol) {
                CapsuleButton("Record my voice again", primary = false) { dispatch(MineAction.EnrollReset) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CapsuleButton(
                    if (recording && !vc.other) "Stop" else "Try my voice",
                    Modifier.weight(1f), busy = analysing, enabled = !(recording && vc.other),
                ) { if (recording) dispatch(MineAction.VoiceCheckStop) else dispatch(MineAction.VoiceCheckRecord(other = false)) }
                CapsuleButton(
                    if (recording && vc.other) "Stop" else "Someone else",
                    Modifier.weight(1f), primary = false, busy = analysing, enabled = !(recording && !vc.other),
                ) { if (recording) dispatch(MineAction.VoiceCheckStop) else dispatch(MineAction.VoiceCheckRecord(other = true)) }
            }
        }
    }
}

/** Qualitative 4-band meter showing where this utterance landed relative to calibrated thresholds. */
@Composable
private fun MatchMeter(
    score: Float,
    tLo: Float,
    tHi: Float,
    other: Boolean,
    bandLabel: String,
    devDetail: String? = null,
) {
    val target = VoiceMatch.meterPosition(score, tLo, tHi)
    val shown = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(score) { shown.animateTo(target, androidx.compose.animation.core.tween(620, easing = com.mine.companion.ui.theme.MineMotion.EaseOutQuint)) }
    val band = VoiceMatch.bandFor(score, tLo, tHi)
    val good = if (other) band == VoiceMatch.Band.NOT_YOU else band == VoiceMatch.Band.STRONG || band == VoiceMatch.Band.GOOD
    val toneColor = when {
        good -> Mine.Settled
        !other && band == VoiceMatch.Band.DOUBTFUL -> Mine.Accent
        else -> Mine.Urgent
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
            val w = maxWidth
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(4.dp).background(Mine.Ink1.copy(alpha = 0.08f), CircleShape))
            Box(
                Modifier.align(Alignment.CenterStart).fillMaxWidth(shown.value.coerceAtLeast(0.02f)).height(4.dp)
                    .background(toneColor, CircleShape),
            )
            listOf(tLo, tHi, VoiceMatch.strongThreshold(tHi)).forEach { t ->
                Box(Modifier.align(Alignment.CenterStart).padding(start = w * VoiceMatch.meterPosition(t, tLo, tHi)).size(width = 2.dp, height = 14.dp).background(Mine.Ink3.copy(alpha = 0.6f), CircleShape))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Txt(bandLabel, MineType.Caption.w(600), toneColor)
            Txt("Not you · Doubtful · Good · Strong", MineType.Caption, Mine.Ink3)
        }
        if (!devDetail.isNullOrBlank()) {
            Txt(devDetail, MineType.Caption, Mine.Ink3)
        }
    }
}

/**
 * Ambient listening always checks the voice. This turns the same check on for voice
 * conversations, so a TV or someone nearby can't talk to Mine as you.
 */
@Composable
private fun VoiceInConversationSection(speakerModel: Boolean) {
    val dispatch = mineDispatch()
    val on = mineSelect { it.engine.profile.prefs[KEY_VERIFY_SPEAKER] == "1" }
    Section(
        "In voice conversations",
        footer = buildString {
            append("Ambient listening always uses your voiceprint. With this on, voice chat only answers you: other voices are ignored, and short replies like \u201Cyes\u201D always get through. ")
            append("Works with Mine's offline speech model; Android's own recogniser doesn't share the audio.")
            if (!speakerModel) append(" Install the speaker model in Models for this to be reliable.")
        },
    ) {
        SwitchRow("Only respond to my voice", if (on) "Other voices are ignored" else "Anyone's voice is answered", on, divider = false) {
            dispatch(MineAction.Engine(UiAction.SetPref(KEY_VERIFY_SPEAKER, if (it) "1" else "0")))
        }
    }
}

/** Setting: voice conversations check the speaker against the voiceprint. */
internal const val KEY_VERIFY_SPEAKER = "voice.verify_speaker"

/* ============================ S43 What Mine can read ============================ */

/**
 * Every app on the phone and what Mine does with its notifications, before any arrive:
 * "Read" (always), "Default" (follows the scope above), "Muted" (never). Plus the rules that no
 * setting can change.
 */
@Composable
fun S43NotificationSources() {
    val dispatch = mineDispatch()
    val s = mineSelect { it.engine.notificationReading }
    val apps = mineSelect { it.platform.installedApps }
    val recent = mineSelect { it.platform.recentApps }
    var q by rememberSaveable { mutableStateOf("") }
    val all = remember(apps, recent) { (apps + recent).toList().sortedBy { it.second.lowercase() } }
    val shown = all.filter { q.isBlank() || it.second.contains(q.trim(), ignoreCase = true) }

    SettingsPage("What Mine can read", "Choose, app by app, which notifications Mine may read aloud while it listens.") {
        if (s.independent) Section(footer = "“Without listening” is on: only apps set to Read are read, into your Inbox. Everything else is ignored.") {
            GroupRow("Reading ${s.allowedPackages.size} app${if (s.allowedPackages.size == 1) "" else "s"}", divider = false)
        }
        Section("Which apps", footer = when (s.scope) {
            AppScope.MESSAGES -> "Chats and missed calls from any app, plus apps you set to Always read."
            AppScope.ALL -> "Every app's normal and urgent notifications, except muted apps."
            AppScope.ALLOWLIST -> "Only apps you set to Always read."
        }) {
            ChoiceRow(null, listOf(AppScope.MESSAGES, AppScope.ALL, AppScope.ALLOWLIST), s.scope, {
                when (it) { AppScope.MESSAGES -> "Messages"; AppScope.ALL -> "All apps"; AppScope.ALLOWLIST -> "Only chosen" }
            }, divider = false) { dispatch(MineAction.SetNotificationReading(s.copy(scope = it))) }
        }
        Section("Never read, whatever you choose") {
            listOf(
                "Mine's own notifications",
                "Calls, alarms, timers and stopwatches",
                "Music and media controls, navigation, downloads and progress bars",
                "Ongoing and silent notifications, group summaries",
                "Verification codes, card numbers and other long numbers (removed before reading)",
                "Promotions — unless you set that app to Always read",
            ).forEachIndexed { i, t -> GroupRow(t, divider = i < 5) }
        }
        SectionHeader("Apps (${all.size})")
        GroupedSurface {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MineIcon(Phosphor.Search, 16.dp, Mine.Ink3)
                MineField(q, { q = it }, MineType.Callout, Mine.Ink1, Modifier.fillMaxWidth(), placeholder = "Find an app")
            }
        }
        Spacer(Modifier.height(10.dp))
        if (all.isEmpty()) {
            GroupedSurface { GroupRow("Loading apps…", divider = false) }
        } else GroupedSurface {
            shown.forEachIndexed { i, (pkg, label) ->
                val state = when (pkg) {
                    in s.blockedPackages -> "Muted"
                    in s.allowedPackages -> "Always read"
                    else -> "Default"
                }
                val effective = when {
                    state == "Muted" -> "Never read"
                    state == "Always read" -> "Read"
                    s.scope == AppScope.ALLOWLIST || s.independent -> "Not read"
                    s.scope == AppScope.MESSAGES -> "Chats only"
                    else -> "Read"
                }
                GroupRow(
                    title = label,
                    detail = effective,
                    divider = i < shown.lastIndex,
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("Default", "Always read", "Muted").forEach { opt ->
                                val on = opt == state
                                Txt(
                                    when (opt) { "Always read" -> "Read"; else -> opt }, MineType.Caption.w(600),
                                    if (on) Mine.Canvas else Mine.Ink2,
                                    Modifier
                                        .background(if (on) (if (opt == "Muted") Mine.Urgent else Mine.Ink1) else Mine.Surface2, CircleShape)
                                        .tap {
                                            val next = when (opt) {
                                                "Always read" -> s.copy(allowedPackages = s.allowedPackages + pkg, blockedPackages = s.blockedPackages - pkg)
                                                "Muted" -> s.copy(allowedPackages = s.allowedPackages - pkg, blockedPackages = s.blockedPackages + pkg)
                                                else -> s.copy(allowedPackages = s.allowedPackages - pkg, blockedPackages = s.blockedPackages - pkg)
                                            }
                                            dispatch(MineAction.SetNotificationReading(next))
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                )
                            }
                        }
                    },
                )
            }
        }
        SectionFooter("Mine reads only with Android's notification access, and only while ambient listening is on unless “Without listening” is set. Nothing it reads is stored: the “Heard” list lives in memory until you close the app. Suggestions wait in your Inbox.")
    }
}

/* ================================ S44 On-device models ================================ */

/** Download, choose and delete the models Mine runs on this phone. */
@Composable
fun S44Models() {
    val dispatch = mineDispatch()
    val models = mineSelect { it.platform.models }
    val prefs = mineSelect { it.engine.profile.prefs }
    val activeEmbedder = prefs[ModelCatalog.KEY_ACTIVE_EMBEDDER]
    val activeTts = prefs[ModelCatalog.KEY_ACTIVE_TTS]
    val mobile = prefs[ModelCatalog.KEY_ALLOW_MOBILE_DATA] == "1"

    SettingsPage("Models", "Everything here runs on your phone. Downloaded once, after you see the size and licence; never bundled.") {
        Section(footer = "Large downloads use Wi-Fi unless you allow mobile data. Each file is checked against its published SHA-256 before it's used.") {
            SwitchRow("Allow mobile data", null, mobile, divider = false) {
                dispatch(MineAction.Engine(UiAction.SetPref(ModelCatalog.KEY_ALLOW_MOBILE_DATA, if (it) "1" else "0")))
            }
        }
        ModelGroup("Search memory (embeddings)", "The model that finds things by meaning. Switching re-indexes your memory on the phone.",
            ModelCatalog.ALL.filter { it.kind == ModelAssetKind.EMBED }, models, activeEmbedder, dispatch)
        val reindex = mineSelect { it.platform.reindex }
        if (reindex != null) ReindexBar(reindex)
        prefs["ui.models.embedder_error"]?.takeIf { it.isNotBlank() }?.let {
            Txt(it, MineType.Caption, Mine.Urgent, Modifier.padding(horizontal = 32.dp))
        }
        ModelGroup("Voice (text to speech)", "Mine's spoken voice. Android's voice is used when none is installed.",
            ModelCatalog.ALL.filter { it.kind == ModelAssetKind.TTS }, models, activeTts, dispatch)
        ModelGroup("Listening & speech", "Needed for private voice chat, ambient listening and knowing your voice.",
            ModelCatalog.ALL.filter { it.kind == ModelAssetKind.VAD || it.kind == ModelAssetKind.SPEAKER || it.kind == ModelAssetKind.STT }, models, null, dispatch)
        Section("Chat") {
            val active = prefs[ModelCatalog.KEY_ACTIVE_LLM]?.let { ModelCatalog.byId(it) }?.takeIf { models[it.id]?.state == "ready" }
            NavRow("On-device AI", active?.name ?: "Download a backup model", divider = false) { dispatch(MineAction.Navigate(ScreenId.S39)) }
        }
    }
}

/** A slim, softly animated bar while search memory is being re-indexed for a new model. */
@Composable
private fun ReindexBar(r: com.mine.companion.store.ReindexUi) {
    val shown by androidx.compose.animation.core.animateFloatAsState(
        targetValue = r.fraction,
        animationSpec = androidx.compose.animation.core.tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "reindex",
    )
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 4.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
    ) {
        Txt("Re-indexing your memory \u00B7 ${r.done} of ${r.total}", MineType.Caption, Mine.Ink3)
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxWidth().height(3.dp)
                .background(Mine.Ink1.copy(alpha = 0.08f), androidx.compose.foundation.shape.CircleShape),
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxWidth(shown).height(3.dp)
                    .background(Mine.Ink1.copy(alpha = 0.72f), androidx.compose.foundation.shape.CircleShape),
            )
        }
        Txt("Search uses keywords for anything not done yet. This keeps going if you leave.", MineType.Caption, Mine.Ink3.copy(alpha = 0.8f))
    }
}

/**
 * The on-device chat models (S39): download, use as the backup, delete. Sizes, licences and
 * warnings are shown before anything is downloaded; nothing downloads on its own.
 */
@Composable
internal fun OnDeviceModelSection(backupOn: Boolean) {
    val dispatch = mineDispatch()
    val models = mineSelect { it.platform.models }
    val prefs = mineSelect { it.engine.profile.prefs }
    val context = androidx.compose.ui.platform.LocalContext.current
    val ramGb = remember { com.anchor.mine.provider.OnDeviceModels.deviceRamGb(context) }
    // Re-read free space whenever a download or delete changes what's on disk.
    val onDisk = models.values.sumOf { it.bytesOnDisk }
    val freeBytes = remember(onDisk) { runCatching { context.filesDir.usableSpace }.getOrDefault(0L) }
    val entries = ModelCatalog.ALL.filter { it.kind == ModelAssetKind.LLM }
    val activeId = prefs[ModelCatalog.KEY_ACTIVE_LLM]?.takeIf { id -> models[id]?.state == "ready" }
        ?: entries.firstOrNull { models[it.id]?.state == "ready" }?.id
    val mobile = prefs[ModelCatalog.KEY_ALLOW_MOBILE_DATA] == "1"
    val footer = buildString {
        append(if (mobile) "Downloads may use mobile data. " else "Downloads wait for Wi-Fi (change this in Models). ")
        append("Each file is checked against its published SHA-256.")
        if (freeBytes > 0) append(" ${gbLabel(freeBytes)} free on this phone.")
    }
    Section("Models for this phone", footer = footer) {
        entries.forEachIndexed { i, e ->
            val m = models[e.id] ?: com.mine.companion.store.ModelUi()
            val spec = e.llm
            val isActive = activeId == e.id
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(e.name, MineType.Callout.w(600), Mine.Ink1, Modifier.weight(1f))
                    if (e.recommended && e.runnable) Txt("Recommended", MineType.Caption.w(600), Mine.Settled)
                    if (isActive && m.state == "ready") Txt(if (backupOn) "Backup" else "Chosen", MineType.Caption.w(600), Mine.Accent)
                }
                Txt(e.summary, MineType.Footnote, Mine.Ink2)
                if (e.approxBytes > 0) Txt("${gbLabel(e.approxBytes)} · ${e.license}", MineType.Caption, Mine.Ink3)
                if (e.runnable) {
                    e.note?.let { Txt(it, MineType.Caption, Mine.Accent) }
                    if (spec != null && ramGb != null && ramGb < spec.recommendedRamGb) {
                        Txt("This phone has about $ramGb GB of RAM; this model wants ${spec.recommendedRamGb} GB or more. Expect slow replies, and Android may stop it mid-reply.", MineType.Caption, Mine.Accent)
                    }
                    if (m.state != "ready" && freeBytes > 0 && e.approxBytes + 300_000_000 > freeBytes) {
                        Txt("Needs about ${gbLabel(e.approxBytes + 300_000_000)} free; there's ${gbLabel(freeBytes)}.", MineType.Caption, Mine.Urgent)
                    }
                } else e.note?.let { Txt(it, MineType.Caption, Mine.Ink3) }
                m.error?.takeIf { m.state == "failed" }?.let { Txt(it, MineType.Caption, Mine.Urgent) }
                if (m.state == "downloading") {
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Mine.Surface3, CircleShape)) {
                        Box(Modifier.fillMaxWidth(m.progress.coerceIn(0.02f, 1f)).height(4.dp).background(Mine.Accent, CircleShape))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        !e.runnable -> Txt(e.unavailableLabel, MineType.Caption.w(600), Mine.Ink3)
                        m.state == "downloading" -> SmallPill("Cancel ${(m.progress * 100).toInt()}%") { dispatch(MineAction.CancelModel(e.id)) }
                        m.state == "ready" -> {
                            if (!(isActive && backupOn)) SmallPill("Use as backup", primary = true) { dispatch(MineAction.UseOnDeviceModel(e.id)) }
                            SmallPill("Delete · ${gbLabel(m.bytesOnDisk)}") { dispatch(MineAction.DeleteModel(e.id)) }
                        }
                        else -> SmallPill(if (m.state == "failed") "Try again" else "Download · ${gbLabel(e.approxBytes)}", primary = true) { dispatch(MineAction.DownloadModel(e.id)) }
                    }
                }
            }
            if (i < entries.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(Mine.Hairline))
        }
    }
}

private fun gbLabel(bytes: Long): String = if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else mb(bytes)

@Composable
private fun ModelGroup(
    title: String,
    footer: String,
    entries: List<ModelCatalog.Entry>,
    models: Map<String, com.mine.companion.store.ModelUi>,
    activeId: String?,
    dispatch: (MineAction) -> Unit,
) {
    Section(title, footer = footer) {
        entries.forEachIndexed { i, e ->
            val m = models[e.id] ?: com.mine.companion.store.ModelUi()
            val chooseable = e.kind == ModelAssetKind.EMBED || e.kind == ModelAssetKind.TTS
            val isActive = activeId == e.id
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(e.name, MineType.Callout.w(600), Mine.Ink1, Modifier.weight(1f))
                    if (e.recommended) Txt("Recommended", MineType.Caption.w(600), Mine.Settled)
                    if (isActive) Txt("In use", MineType.Caption.w(600), Mine.Accent)
                }
                Txt(e.summary, MineType.Footnote, Mine.Ink2)
                Txt("${mb(e.approxBytes)} · ${e.license}", MineType.Caption, Mine.Ink3)
                val note = e.note
                if (!e.runnable && note != null) Txt(note, MineType.Caption, Mine.Accent)
                e.attribution?.let { credit ->
                    val url = e.attributionUrl
                    if (url != null) {
                        val uri = androidx.compose.ui.platform.LocalUriHandler.current
                        Txt("$credit · ${url.removePrefix("https://")}", MineType.Caption.w(500), Mine.Accent,
                            Modifier.tap { runCatching { uri.openUri(url) } })
                    } else Txt(credit, MineType.Caption.w(500), Mine.Ink3)
                }
                if (e.id == com.anchor.mine.voice.woof.WoofTts.ID && m.state == "ready") WoofVoicePicker(isActive, dispatch)
                m.error?.takeIf { m.state == "failed" }?.let { Txt(it, MineType.Caption, Mine.Urgent) }
                if (m.state == "downloading") {
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Mine.Surface3, CircleShape)) {
                        Box(Modifier.fillMaxWidth(m.progress.coerceIn(0.02f, 1f)).height(4.dp).background(Mine.Accent, CircleShape))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        !e.runnable -> Txt("Can't run on Android yet", MineType.Caption.w(600), Mine.Ink3)
                        m.state == "downloading" -> SmallPill("Cancel ${(m.progress * 100).toInt()}%") { dispatch(MineAction.CancelModel(e.id)) }
                        m.state == "ready" -> {
                            if (chooseable && !isActive) SmallPill("Use this", primary = true) { dispatch(MineAction.ActivateModel(e.id)) }
                            SmallPill("Delete · ${mb(m.bytesOnDisk)}") { dispatch(MineAction.DeleteModel(e.id)) }
                        }
                        else -> SmallPill(if (m.state == "failed") "Try again" else "Download", primary = true) { dispatch(MineAction.DownloadModel(e.id)) }
                    }
                }
            }
            if (i < entries.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(Mine.Hairline))
        }
    }
}

/**
 * Phase 8: "request reasoning" for one model. Shown only for NIM Nemotron models Mine knows how
 * to switch; Default sends the request untouched.
 */
@Composable
internal fun ReasoningPicker(model: String) {
    val style = remember(model) { com.anchor.core.provider.ReasoningControl.styleFor(model) }
    if (style == com.anchor.core.provider.ReasoningControl.Style.NONE || model.isBlank()) return
    val dispatch = mineDispatch()
    val key = com.anchor.core.provider.ReasoningControl.key(model)
    val stored = com.anchor.core.provider.ReasoningControl.Mode.fromWire(mineSelect { it.engine.profile.prefs[key] })
    // A model that isn't saved yet isn't read back, so keep the tap locally too.
    var current by remember(key, stored) { mutableStateOf(stored) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("Thinking", MineType.Callout.w(600), Mine.Ink1, Modifier.weight(1f))
            listOf(
                com.anchor.core.provider.ReasoningControl.Mode.DEFAULT to "Default",
                com.anchor.core.provider.ReasoningControl.Mode.ON to "On",
                com.anchor.core.provider.ReasoningControl.Mode.OFF to "Off",
            ).forEach { (mode, label) ->
                SmallPill(label, primary = current == mode) { current = mode; dispatch(MineAction.Engine(UiAction.SetPref(key, mode.wire))) }
            }
        }
        Txt(
            when (current) {
                com.anchor.core.provider.ReasoningControl.Mode.ON -> "Asks this model to reason first: better on hard questions, slower, and uses more tokens."
                com.anchor.core.provider.ReasoningControl.Mode.OFF -> "Asks this model to answer straight away: faster and cheaper."
                else -> "The model decides. Applies to chat replies only; background work is left as is."
            },
            MineType.Caption, Mine.Ink3,
        )
    }
}

/** Juno or Mira; shown once Woof is downloaded. */
@Composable
private fun WoofVoicePicker(active: Boolean, dispatch: (MineAction) -> Unit) {
    val chosen = mineSelect { it.engine.profile.prefs[ModelCatalog.KEY_WOOF_VOICE] }?.ifBlank { null } ?: "juno"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt("Voice", MineType.Caption.w(600), Mine.Ink3)
        com.anchor.mine.voice.woof.WoofTts.VOICES.forEach { (id, label) ->
            SmallPill(label, primary = chosen == id) { dispatch(MineAction.Engine(UiAction.SetPref(ModelCatalog.KEY_WOOF_VOICE, id))) }
        }
    }
    if (active) com.anchor.mine.voice.woof.WoofTts.lastError?.let { Txt("Woof couldn't load, so Mine is using another voice: $it", MineType.Caption, Mine.Urgent) }
}

@Composable
private fun SmallPill(label: String, primary: Boolean = false, onClick: () -> Unit) {
    Pressable(
        onClick = onClick,
        feel = MineMotion.Press.Chip,
        modifier = Modifier.height(32.dp).background(if (primary) Mine.Ink1 else Mine.Surface2, CircleShape).padding(horizontal = 14.dp),
    ) { Txt(label, MineType.Footnote.w(600), if (primary) Mine.Canvas else Mine.Ink1) }
}

private fun mb(bytes: Long): String = if (bytes >= 1_000_000) "${(bytes + 500_000) / 1_000_000} MB" else "${(bytes + 500) / 1000} KB"

/* ============================ S45 A bit about you (onboarding) ============================ */

/**
 * Personal details, in quick and full setup alike. Everything is optional; each answer is a
 * `profile.*` setting and becomes an identity fact when setup finishes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun S45AboutYouDetails() {
    val dispatch = mineDispatch()
    val prefs = mineSelect { it.engine.profile.prefs }
    val fast = mineSelect { it.onboardingFastPath }
    val done = mineSelect { it.onboardingDone }
    val localOnly = prefs[ProfileFields.KEY_LOCAL_ONLY] == "1"

    LegacyScreen {
        TopStepNav("A bit about you") { dispatch(MineAction.GoBack) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Txt("Help Mine get the basics right", serifHeading(28f, 1.2f), Hex.Bone)
            Txt("All optional. You can change any of it later in About you.", mineText(13.5f), Hex.Mute, Modifier.padding(top = 6.dp, bottom = 14.dp))
            ProfileFields.ALL.forEach { f -> ProfileInput(f, prefs[f.key].orEmpty()) { v -> dispatch(MineAction.Engine(UiAction.SetPref(f.key, v.take(300)))) } }
            Row(
                Modifier.padding(top = 10.dp).tap { dispatch(MineAction.Engine(UiAction.SetPref(ProfileFields.KEY_LOCAL_ONLY, if (localOnly) "0" else "1"))) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                com.mine.companion.ui.primitives.NativeCheckbox(localOnly, { dispatch(MineAction.Engine(UiAction.SetPref(ProfileFields.KEY_LOCAL_ONLY, if (it) "1" else "0"))) }, accent = Hex.Gold)
                Txt("Keep these on this phone only (your AI won't see them)", mineText(13f), Hex.Mute)
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp)) {
            PrimaryButton("Continue") { dispatch(MineAction.Navigate(if (done) ScreenId.S20 else ScreenId.S05)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.ProfileInput(f: ProfileFields.Field, stored: String, onSave: (String) -> Unit) {
    Txt(f.label, mineText(13f, 500), Hex.Bone, Modifier.padding(top = 10.dp, bottom = 6.dp))
    when (f.kind) {
        ProfileFields.Kind.CHOICE -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            f.choices.forEach { c ->
                val on = stored == c
                Pressable(
                    onClick = { onSave(if (on) "" else c) },
                    feel = MineMotion.Press.Chip,
                    modifier = Modifier.height(34.dp).background(if (on) Hex.Cream else Hex.Field, CircleShape).padding(horizontal = 14.dp),
                ) { Txt(c, mineText(13f, 500), if (on) Hex.Jet else Hex.Bone) }
            }
        }
        else -> {
            var text by rememberSaveable(f.key) { mutableStateOf(stored) }
            val today = remember { java.time.LocalDate.now() }
            val dobBad = f.kind == ProfileFields.Kind.DATE && text.isNotBlank() && ProfileFields.parseDob(text, today) == null
            MineField(
                value = text,
                onValueChange = { text = it.take(300); if (f.kind != ProfileFields.Kind.DATE || ProfileFields.parseDob(it, today) != null || it.isBlank()) onSave(text) },
                style = mineText(15f),
                color = Hex.Bone,
                placeholder = f.placeholder,
                modifier = Modifier.fillMaxWidth().background(Hex.Field, R16).padding(horizontal = 16.dp, vertical = 13.dp),
            )
            if (dobBad) Txt("Try “14 March 1998” or “14/03/1998”.", mineText(12f), Hex.Gold, Modifier.padding(top = 4.dp))
            else if (f.kind == ProfileFields.Kind.DATE && text.isNotBlank()) {
                ProfileFields.parseDob(text, today)?.let { d -> Txt("Turns ${ProfileFields.ageOn(d, today) + 1} on ${d.dayOfMonth} ${d.month.name.lowercase().replaceFirstChar { it.uppercase() }}", mineText(12f), Hex.Mute, Modifier.padding(top = 4.dp)) }
            }
        }
    }
}

/* ==================================== About-you chat ==================================== */

/**
 * The small, isolated chat on the About you page: Mine interviews you to learn more. No voice,
 * no web, its own history. Facts it picks up arrive as proposals in your inbox (or straight into
 * Soul if you allowed auto-accept). "Cook a question" asks something new when you're stuck.
 */
@Composable
fun AboutYouChatCard() {
    val dispatch = mineDispatch()
    val ui by com.anchor.mine.profile.AboutYouSession.ui.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .background(Color.White.copy(alpha = 0.04f), R16)
            .border(1.dp, Color.White.copy(alpha = 0.08f), R16),
    ) {
        Row(
            Modifier.fillMaxWidth().tap { open = !open }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MineIcon(Phosphor.Sparkle, 16.dp, Hex.Sky)
            Column(Modifier.weight(1f)) {
                Txt("Tell Mine about you", mineText(14.5f, 600), Hex.Bone)
                Txt(if (ui.learned > 0) "${ui.learned} new thing${if (ui.learned == 1) "" else "s"} to review in your inbox" else "A short chat. Mine asks, you answer.", mineText(12f), Hex.Mute)
            }
            MineIcon(if (open) Phosphor.CaretDown else Phosphor.CaretRight, 16.dp, Hex.Mute)
        }
        if (open) {
            val scroll = rememberScrollState()
            LaunchedEffect(ui.turns.size) { scroll.animateScrollTo(scroll.maxValue) }
            Column(
                Modifier.fillMaxWidth().height(300.dp).verticalScroll(scroll).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ui.turns.forEach { t ->
                    val mine = t.role != "user"
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.Start else Arrangement.End) {
                        Txt(
                            t.text, mineText(13.5f, lineHeight = 1.5f), if (mine) Hex.Bone else Hex.Jet,
                            Modifier
                                .fillMaxWidth(0.85f)
                                .background(if (mine) Color.White.copy(alpha = 0.06f) else Hex.Cream, R12)
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        )
                    }
                }
                if (ui.busy) Txt("…", mineText(16f), Hex.Mute)
                ui.problem?.let { Txt(it, mineText(11.5f), Hex.Gold) }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).background(Hex.Field, R12).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    MineField(
                        value = draft, onValueChange = { draft = it.take(1000) },
                        style = mineText(14f), color = Hex.Bone, placeholder = "Say something about you…",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Pressable(
                    onClick = { if (draft.isNotBlank()) { dispatch(MineAction.AboutYouSend(draft)); draft = "" } },
                    enabled = draft.isNotBlank() && !ui.busy,
                    feel = MineMotion.Press.Icon,
                    label = "Send",
                    modifier = Modifier.size(40.dp).background(Hex.Cream, CircleShape),
                ) { MineIcon(Phosphor.Send, 14.dp, Hex.Jet) }
            }
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.background(Color.White.copy(alpha = 0.06f), CircleShape).tap(enabled = !ui.busy) { dispatch(MineAction.AboutYouSuggest) }.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MineIcon(Phosphor.Sparkle, 12.dp, Hex.Sky)
                    Txt("Cook a question", mineText(12.5f, 500), Hex.Bone)
                }
                Txt("Edit details", mineText(12.5f, 500), Hex.Sky, Modifier.tap { dispatch(MineAction.Navigate(ScreenId.S45)) }.padding(horizontal = 8.dp, vertical = 7.dp))
                Spacer(Modifier.weight(1f))
                Txt("Start over", mineText(12.5f), Hex.Mute, Modifier.tap { dispatch(MineAction.AboutYouReset) }.padding(horizontal = 8.dp, vertical = 7.dp))
            }
        }
    }
}
