// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.mine.companion.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.mine.companion.ui.primitives.tap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anchor.core.notifications.AppScope
import com.anchor.core.notifications.ContentLevel
import com.anchor.core.notifications.SkipReason
import com.anchor.core.ui.UiAction
import com.mine.companion.store.AmbientSleepReason
import com.mine.companion.store.AmbientState
import com.mine.companion.store.ItemStatus
import com.mine.companion.store.MineAction
import com.mine.companion.store.ModalId
import com.mine.companion.store.ScreenId
import com.mine.companion.store.SettingKey
import com.mine.companion.store.mineDispatch
import com.mine.companion.store.mineSelect
import com.mine.companion.ui.icons.MineIcon
import com.mine.companion.ui.icons.Phosphor
import com.mine.companion.ui.modals.DateDialContent
import com.mine.companion.ui.modals.SideNavDrawerContent
import com.mine.companion.ui.modals.TogglePanelContent
import com.mine.companion.ui.primitives.GroupRow
import com.mine.companion.ui.primitives.GroupedSurface
import com.mine.companion.ui.primitives.MineField
import com.mine.companion.ui.primitives.Pressable
import com.mine.companion.ui.theme.Mine
import com.mine.companion.ui.theme.MineMotion
import com.mine.companion.ui.theme.MineType
import com.mine.companion.ui.theme.Shapes
import com.mine.companion.ui.theme.Txt
import com.mine.companion.ui.theme.num
import com.mine.companion.ui.theme.w
import java.text.DateFormat
import java.util.Date

/* ============================== S17 – S19 (standalone) ============================== */

@Composable
fun S17DateDial() = StandaloneSurface { DateDialContent(isStandaloneScreen = true) }

@Composable
fun S18TogglePanel() = StandaloneSurface { TogglePanelContent(isStandaloneScreen = true) }

@Composable
fun S19SideNav() = StandaloneSurface { SideNavDrawerContent(isStandaloneScreen = true) }

@Composable
private fun StandaloneSurface(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Mine.Surface0)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) { content() }
}

/* ================================== S25 Search ================================== */

private data class Hit(val kind: String, val title: String, val detail: String, val open: MineAction)

@Composable
fun S25Search() {
    val dispatch = mineDispatch()
    val items = mineSelect { it.items }
    val notes = mineSelect { it.livingNotes }
    val soul = mineSelect { it.soulFacts }
    val reminders = mineSelect { it.reminders }
    var q by rememberSaveable { mutableStateOf("") }
    val query = q.trim().lowercase()
    val hits = remember(query, items, notes, soul, reminders) {
        if (query.isEmpty()) emptyList()
        else buildList {
            items.filter { query in it.title.lowercase() }.forEach {
                add(Hit("Task", it.title, it.dueLabel, MineAction.OpenModal(ModalId.M04, itemId = it.id)))
            }
            notes.filter { n -> query in n.title.lowercase() || n.bullets.any { query in it.lowercase() } }.forEach { n ->
                add(Hit("Note", n.title, n.bullets.firstOrNull { query in it.lowercase() } ?: n.updatedAt, MineAction.OpenModal(ModalId.M07, noteId = n.id)))
            }
            soul.filter { query in it.text.lowercase() }.forEach { add(Hit("About you", it.text, it.category.label, MineAction.Navigate(ScreenId.S20))) }
            reminders.filter { query in it.title.lowercase() }.forEach { add(Hit("Reminder", it.title, it.time, MineAction.Navigate(ScreenId.S21))) }
        }.take(60)
    }
    SettingsPage("Search", "Tasks, notes, reminders and what Mine knows about you.") {
        Box(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(Mine.Surface2, Shapes.R14)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MineIcon(Phosphor.Search, 16.dp, Mine.Ink3)
                MineField(q, { q = it }, MineType.Callout, Mine.Ink1, Modifier.fillMaxWidth(), placeholder = "Search")
            }
        }
        when {
            query.isEmpty() -> EmptyHint(Phosphor.Search, "Start typing", "Results appear as you type. Everything is searched on this phone.")
            hits.isEmpty() -> EmptyHint(Phosphor.Search, "Nothing matches “$q”", "Try a shorter word, or ask Mine in chat — it can search past conversations too.")
            else -> Section(header = "${hits.size} result${if (hits.size == 1) "" else "s"}") {
                hits.forEachIndexed { i, h ->
                    GroupRow(
                        title = h.title,
                        detail = "${h.kind} · ${h.detail}",
                        divider = i < hits.lastIndex,
                        onClick = { dispatch(h.open) },
                        trailing = { MineIcon(Phosphor.CaretRight, 16.dp, Mine.Ink4) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(glyph: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MineIcon(glyph, 22.dp, Mine.Ink4)
        Txt(title, MineType.Callout.w(600), Mine.Ink1, textAlign = TextAlign.Center)
        Txt(body, MineType.Footnote, Mine.Ink3, textAlign = TextAlign.Center)
    }
}

/* ================================= S26 Settings ================================= */

@Composable
fun S26Settings() {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    val p = mineSelect { it.platform }
    val ambientPaused = mineSelect { it.ambientListeningPaused }
    val devMode = mineSelect { it.devMode }
    val name = mineSelect { it.userName }
    val providerDetail = when {
        e.providerKey.isNotBlank() -> providerName(e.providerEndpoint) + (e.providerModel.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
        e.onDeviceFallbackEnabled -> "On-device model only"
        else -> "Not connected"
    }
    SettingsPage("Settings", if (name.isNotBlank()) "Mine, set up for $name." else null, onBack = { dispatch(MineAction.Navigate(ScreenId.S14)) }) {
        if (e.providerKey.isBlank() && !e.onDeviceFallbackEnabled) {
            StatusCard(
                "Connect an AI provider", "Reminders and quick tasks already work. Chat needs a model.",
                Tone.Warn, Phosphor.Lightning, "Connect", { dispatch(MineAction.Navigate(ScreenId.S07)) },
            )
        }
        Section("Assistant") {
            NavRow("AI provider", providerDetail) { dispatch(MineAction.Navigate(ScreenId.S07)) }
            NavRow("Personality & focus", personaLabel(e.activePersonaId)) { dispatch(MineAction.Navigate(ScreenId.S18)) }
            NavRow("About you", "What Mine remembers") { dispatch(MineAction.Navigate(ScreenId.S20)) }
            NavRow("On-device AI", if (e.onDeviceFallbackEnabled) "Backup model on" else "Off", divider = false) { dispatch(MineAction.Navigate(ScreenId.S39)) }
        }
        Section("Listening & voice") {
            NavRow(
                "Listening & notifications",
                when {
                    ambientPaused -> "Off"
                    e.notificationReading.enabled -> "On · reading notifications"
                    else -> "On"
                },
            ) { dispatch(MineAction.Navigate(ScreenId.S36)) }
            NavRow("Voice", if (p.offlineSttInstalled || p.systemSttAvailable) "Hands-free ready" else "Needs a speech engine") { dispatch(MineAction.Navigate(ScreenId.S35)) }
            NavRow("Places", if (e.contextSensingEnabled) "On" else "Off") { dispatch(MineAction.Navigate(ScreenId.S34)) }
            NavRow("Models", "Search memory, voices, speech", divider = false) { dispatch(MineAction.Navigate(ScreenId.S44)) }
        }
        Section("Reliability & data") {
            NavRow(
                "Alarms & reminders",
                if (e.atRisk || !p.notificationsGranted) "Needs attention" else "Working",
                badge = if (e.atRisk || !p.notificationsGranted) "!" else null,
            ) { dispatch(MineAction.Navigate(ScreenId.S27)) }
            NavRow("Backup & restore", if (e.autoBackupEnabled) "Weekly backups on" else "Manual") { dispatch(MineAction.Navigate(ScreenId.S28)) }
            NavRow("Privacy & security", if (e.appLockEnabled) "App lock on" else "App lock off") { dispatch(MineAction.Navigate(ScreenId.S38)) }
            NavRow("Insights", "Your week at a glance", divider = !devMode) { dispatch(MineAction.Navigate(ScreenId.S40)) }
            if (devMode) NavRow("Diagnostics", "Engine state and self-tests") { dispatch(MineAction.Navigate(ScreenId.S30)) }
            if (devMode) NavRow("Developer tools", "AI calls, logs, graph, database", divider = false) { dispatch(MineAction.Navigate(ScreenId.S48)) }
        }
        val upd by com.anchor.mine.update.UpdateManager.state.collectAsState()
        val unseen = e.profile.prefs["ui.changelog_unseen"] == "1"
        Section("About") {
            NavRow(
                "Updates & what's new",
                upd.available?.let { "Mine ${it.versionName} is ready" } ?: "Mine ${com.anchor.mine.update.UpdateManager.currentName}",
                badge = if (upd.available != null) "1" else if (unseen) "new" else null,
                divider = false,
            ) { dispatch(MineAction.Navigate(ScreenId.S46)) }
        }
        Section(footer = "Mine keeps everything in an encrypted database on this phone. Only what you send in chat reaches your AI provider, minus anything marked “on this phone only”.") {
            SwitchRow("Developer mode", "Shows diagnostics", devMode, divider = false) { dispatch(MineAction.ToggleSetting(SettingKey.devMode)) }
        }
    }
}

private fun providerName(endpoint: String): String {
    val host = runCatching { java.net.URI(endpoint).host }.getOrNull()?.removePrefix("api.")?.removePrefix("www.") ?: return "Custom"
    return when {
        "openai" in host -> "OpenAI"
        "anthropic" in host -> "Anthropic"
        "openrouter" in host -> "OpenRouter"
        "mistral" in host -> "Mistral"
        "groq" in host -> "Groq"
        "googleapis" in host || "gemini" in host -> "Google"
        "deepseek" in host -> "DeepSeek"
        "together" in host -> "Together"
        "nvidia" in host -> "NVIDIA NIM"
        "localhost" in host || host.startsWith("192.168") || host.startsWith("10.") -> "Local server"
        else -> host
    }
}

private fun personaLabel(id: String) = when (id) {
    "cofounder" -> "Cofounder"
    "coach" -> "Coach"
    "chill_friend" -> "Chill friend"
    "minimal" -> "Minimal"
    "ultron" -> "Ultron"
    else -> "Companion"
}

/* ========================= S07 (settings form) AI provider ========================= */

private data class Preset(val name: String, val endpoint: String, val model: String, val rpm: Int? = null)

private const val NIM_ENDPOINT = "https://integrate.api.nvidia.com/v1/chat/completions"

private val Presets = listOf(
    Preset("OpenAI", "https://api.openai.com/v1/chat/completions", "gpt-4o-mini"),
    Preset("OpenRouter", "https://openrouter.ai/api/v1/chat/completions", "openai/gpt-4o-mini"),
    Preset("Mistral", "https://api.mistral.ai/v1/chat/completions", "mistral-small-latest"),
    Preset("Groq", "https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile"),
    // Free tier: 40 requests a minute per key. Model ids are listed on build.nvidia.com.
    Preset("NVIDIA NIM", NIM_ENDPOINT, "meta/llama-3.3-70b-instruct", rpm = 40),
)

internal fun isNimEndpoint(endpoint: String): Boolean =
    runCatching { java.net.URI(endpoint.trim()).host.orEmpty() }.getOrDefault("").endsWith("api.nvidia.com")

/** The provider form, shared by onboarding (with a Continue) and Settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProviderForm(onSaved: (() -> Unit)? = null) {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    val result = mineSelect { it.engine.lastActionResult?.takeIf { r -> r.tag == "provider-test" } }
    var endpoint by rememberSaveable(e.providerEndpoint) { mutableStateOf(e.providerEndpoint.ifBlank { Presets[0].endpoint }) }
    var model by rememberSaveable(e.providerModel) { mutableStateOf(e.providerModel.ifBlank { Presets[0].model }) }
    var key by rememberSaveable(e.providerKey) { mutableStateOf(e.providerKey) }
    // Extra keys for the same provider (KeyPool): rotated by load, a 429 benches one and the next takes over.
    var extraKeys by rememberSaveable(e.providerExtraKeys) { mutableStateOf(e.providerExtraKeys) }
    var rpm by rememberSaveable(e.providerRpm) { mutableStateOf(e.providerRpm) }
    val nim = isNimEndpoint(endpoint)
    var showPool by rememberSaveable { mutableStateOf(e.providerExtraKeys.isNotEmpty()) }
    var testing by remember { mutableStateOf(false) }
    var lastSeq by remember { mutableLongStateOf(result?.seq ?: 0L) }
    LaunchedEffect(result?.seq) { if (result != null && result.seq != lastSeq) testing = false }

    FlowRow(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Presets.forEach { pr ->
            val on = endpoint == pr.endpoint
            Pressable(
                onClick = { endpoint = pr.endpoint; model = pr.model; pr.rpm?.let { rpm = it } },
                feel = MineMotion.Press.Chip,
                modifier = Modifier.height(34.dp).background(if (on) Mine.Ink1 else Mine.Surface2, CircleShape).padding(horizontal = 14.dp),
            ) { Txt(pr.name, MineType.Footnote.w(600), if (on) Mine.Canvas else Mine.Ink1) }
        }
    }
    Section(footer = "Any OpenAI-compatible chat endpoint works. Your key is stored encrypted on this phone and sent only to this address.") {
        FieldRow("Address", endpoint, { endpoint = it }, "https://…/v1/chat/completions", keyboard = KeyboardType.Uri)
        FieldRow("Model", model, { model = it }, "gpt-4o-mini")
        FieldRow("API key", key, { key = it }, if (nim) "nvapi-…" else "sk-…", secret = true, divider = false)
    }
    // Saved straight away per model; it takes effect once the model itself is saved.
    if (com.anchor.core.provider.ReasoningControl.styleFor(model) != com.anchor.core.provider.ReasoningControl.Style.NONE) {
        Section { ReasoningPicker(model.trim()) }
    }
    if (nim || showPool || extraKeys.isNotEmpty()) {
        KeyPoolEditor(
            keys = extraKeys,
            onChange = { extraKeys = it },
            rpm = rpm,
            onRpm = { rpm = it },
            nim = nim,
        )
    } else {
        Spacer(Modifier.height(8.dp))
        Txt("Add more keys for this provider", MineType.Footnote.w(600), Mine.Accent, Modifier.padding(start = 4.dp).tap { showPool = true })
    }
    if (result != null && result.seq != lastSeq || testing) {
        Spacer(Modifier.height(12.dp))
        when {
            testing -> StatusCard("Testing…", "Sending a one-word request.", Tone.Neutral, Phosphor.Spinner)
            result != null && !result.isError -> StatusCard(result.message, "Streaming works. You're ready to chat.", Tone.Good, Phosphor.Check)
            result != null -> StatusCard("Couldn't connect", result.message, Tone.Bad, Phosphor.Warning)
        }
    }
    Spacer(Modifier.height(20.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CapsuleButton("Test connection", primary = false, busy = testing, enabled = endpoint.isNotBlank() && key.isNotBlank()) {
            testing = true
            lastSeq = result?.seq ?: lastSeq
            dispatch(MineAction.Engine(UiAction.TestProvider(endpoint, key, model)))
        }
        CapsuleButton(if (onSaved != null) "Save and continue" else "Save", enabled = endpoint.isNotBlank() && key.isNotBlank()) {
            dispatch(MineAction.Engine(UiAction.SaveProvider(endpoint, key, model, extraKeys = extraKeys, rpm = rpm)))
            val n = com.anchor.core.provider.KeyPool.sanitize(listOf(key) + extraKeys).size
            dispatch(MineAction.ShowToast(if (n > 1) "Provider saved · $n keys in rotation" else "Provider saved"))
            onSaved?.invoke()
        }
    }
}

/**
 * Up to nine more keys beside the main one. Mine spreads requests across them by load and
 * benches a key for a minute when it hits 429, so ten free-tier NIM keys act like one fast one.
 */
@Composable
private fun KeyPoolEditor(keys: List<String>, onChange: (List<String>) -> Unit, rpm: Int, onRpm: (Int) -> Unit, nim: Boolean) {
    val max = com.anchor.core.provider.KeyPool.MAX_KEYS - 1
    var draft by remember { mutableStateOf("") }
    Section(
        "More keys (${keys.size + 1} of ${max + 1})",
        footer = buildString {
            append("Each request goes to the least-busy key. A key that's rate-limited sits out for a minute and the next one answers — you won't notice.")
            if (nim) append(" NVIDIA's free tier allows 40 requests a minute per key; keys from the same NVIDIA account may share one limit.")
        },
    ) {
        keys.forEachIndexed { i, k ->
            GroupRow(
                title = com.anchor.core.provider.KeyPool.mask(k),
                detail = "Key ${i + 2}",
                divider = true,
                trailing = {
                    Box(Modifier.size(30.dp).tap { onChange(keys - k) }.semantics { contentDescription = "Remove key" }, contentAlignment = Alignment.Center) {
                        MineIcon(Phosphor.Close, 14.dp, Mine.Ink3)
                    }
                },
            )
        }
        if (keys.size < max) {
            FieldRow("Add key", draft, { draft = it.trim() }, if (nim) "nvapi-…" else "Another key", secret = true, divider = true)
            ActionRow("Add to rotation", Phosphor.Plus, enabled = draft.isNotBlank()) {
                onChange(com.anchor.core.provider.KeyPool.sanitize(keys + draft).take(max))
                draft = ""
            }
        }
        ChoiceRow("Requests per minute, per key", listOf(10, 20, 30, 40, 50), listOf(10, 20, 30, 40, 50).minBy { kotlin.math.abs(it - rpm) }, { "$it" }, divider = false) { onRpm(it) }
    }
}

@Composable
fun ProviderSettingsScreen() {
    val e = mineSelect { it.engine }
    val dispatch = mineDispatch()
    SettingsPage("AI provider", "Bring your own model. Mine works with any OpenAI-compatible API.") {
        ProviderForm()
        Section("If your provider is down", "Mine tries this second provider before giving up, then falls back to the on-device model if it's on.") {
            NavRow("Backup provider", if (e.fallbackKey.isNotBlank()) providerName(e.fallbackEndpoint) else "None", divider = false) {
                dispatch(MineAction.Navigate(ScreenId.S39))
            }
        }
        if (e.providerCooldownExpiry != null) {
            Section {
                ActionRow("Retry now", Phosphor.Refresh, divider = false) { dispatch(MineAction.Engine(UiAction.RetryNow)) }
            }
        }
    }
}

/* ============================ S27 Alarms & reliability ============================ */

@Composable
fun S27Reliability() {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    val notifs = mineSelect { it.platform.notificationsGranted }
    val healthy = !e.atRisk && notifs
    SettingsPage("Alarms & reminders", "Exact alarms wake your phone even in Doze, so reminders arrive on time.") {
        when {
            !notifs -> StatusCard(
                "Notifications are off for Mine", "Reminders will be silent until you allow notifications.",
                Tone.Bad, Phosphor.BellRinging, "Allow", { dispatch(MineAction.RequestPermission(android.Manifest.permission.POST_NOTIFICATIONS)) },
            )
            e.atRisk -> StatusCard("Some reminders may not ring", e.schedulingError ?: "Android refused to schedule an alarm.", Tone.Bad, Phosphor.Warning, "Check again", { dispatch(MineAction.Engine(UiAction.RunSelfTest)) })
            else -> StatusCard("Reminders are working", "Every pending alarm is registered with Android.", Tone.Good, Phosphor.Check)
        }
        Section("Test", "A test alarm rings in 5 seconds. Lock your phone to see it wake up.") {
            ValueRow("Last test", e.selfTestStatus.ifBlank { "Never" })
            ActionRow("Ring a test alarm", Phosphor.Alarm) { dispatch(MineAction.Engine(UiAction.RunSelfTest)) }
            ActionRow("Send a gentle test", Phosphor.Bell, divider = false) { dispatch(MineAction.Engine(UiAction.RunGentleSelfTest)) }
        }
        if (e.missedReminders.isNotEmpty()) {
            Section("Missed while your phone was off") {
                e.missedReminders.forEachIndexed { i, m ->
                    GroupRow(
                        title = m.text,
                        detail = "Was due ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(m.scheduledFor))}",
                        divider = i < e.missedReminders.lastIndex,
                    )
                }
            }
        }
        Section("How alarms work", footer = e.alarmDisclosureText) {
            ValueRow("Pending reminders", "${e.activeReminders.size}")
            ValueRow("Scheduling failures", "${e.schedulingFailedCount}", divider = false, valueColor = if (e.schedulingFailedCount > 0) Mine.Urgent else Mine.Ink3)
        }
    }
}

/* =============================== S28 Backup & restore =============================== */

private enum class BackupMode { Export, Restore, Verify, Auto }

@Composable
fun S28Backup() {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    val backup = mineSelect { it.platform.backup }
    var mode by remember { mutableStateOf<BackupMode?>(null) }
    var pass by remember { mutableStateOf("") }
    var includeKeys by remember { mutableStateOf(false) }
    val picked = remember { mutableStateOf<android.net.Uri?>(null) }

    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) { picked.value = uri; mode = BackupMode.Export }
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { picked.value = uri; if (mode == null) mode = BackupMode.Restore }
    }
    val markdownPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) dispatch(MineAction.ExportMarkdown(uri))
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { picked.value = uri; mode = BackupMode.Auto }
    }

    SettingsPage("Backup & restore", "Encrypted with Argon2id and AES-256. Only your passphrase can open it.") {
        backup.message?.let { msg ->
            StatusCard(
                if (backup.busy) "Working…" else if (backup.isError) "That didn't work" else "Done",
                msg, if (backup.busy) Tone.Neutral else if (backup.isError) Tone.Bad else Tone.Good,
                if (backup.isError) Phosphor.Warning else Phosphor.Check,
            )
        }
        val m = mode
        if (m != null && picked.value != null) {
            Section(
                when (m) {
                    BackupMode.Export -> "Choose a passphrase"
                    BackupMode.Auto -> "Passphrase for weekly backups"
                    BackupMode.Restore -> "Passphrase for this backup"
                    BackupMode.Verify -> "Passphrase for this backup"
                },
                footer = when (m) {
                    BackupMode.Export, BackupMode.Auto -> "At least 8 characters. Write it down: without it, the backup can't be opened — not even by us."
                    BackupMode.Restore -> "Restoring replaces everything on this phone with the backup."
                    BackupMode.Verify -> "Checks the file opens with this passphrase. Nothing on this phone changes."
                },
            ) {
                FieldRow("Passphrase", pass, { pass = it }, "At least 8 characters", secret = true, divider = m == BackupMode.Export)
                if (m == BackupMode.Export) SwitchRow("Include API keys", "Only if this file stays somewhere safe", includeKeys, divider = false) { includeKeys = it }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CapsuleButton("Cancel", Modifier.weight(1f), primary = false) { mode = null; pass = ""; picked.value = null }
                CapsuleButton(
                    when (m) { BackupMode.Export -> "Encrypt & save"; BackupMode.Restore -> "Restore"; BackupMode.Verify -> "Check"; BackupMode.Auto -> "Turn on" },
                    Modifier.weight(1f), enabled = pass.length >= 8 || m == BackupMode.Verify && pass.isNotEmpty(), busy = backup.busy,
                ) {
                    val uri = picked.value ?: return@CapsuleButton
                    when (m) {
                        BackupMode.Export -> dispatch(MineAction.ExportBackup(uri, pass, includeKeys))
                        BackupMode.Restore -> dispatch(MineAction.ImportBackup(uri, pass, verifyOnly = false))
                        BackupMode.Verify -> dispatch(MineAction.ImportBackup(uri, pass, verifyOnly = true))
                        BackupMode.Auto -> dispatch(MineAction.SetAutoBackupFolder(uri, pass))
                    }
                    mode = null; pass = ""; picked.value = null
                }
            }
        }
        Section("Back up") {
            ActionRow("Export encrypted backup", Phosphor.Download, enabled = !backup.busy) { exportPicker.launch("mine-backup-${java.time.LocalDate.now()}.mnex") }
            ActionRow("Export readable copy (Markdown)", Phosphor.Notebook, enabled = !backup.busy, divider = false) { markdownPicker.launch("mine-${java.time.LocalDate.now()}.md") }
        }
        Section("Restore") {
            ActionRow("Restore from a backup…", Phosphor.Upload, enabled = !backup.busy) { mode = BackupMode.Restore; importPicker.launch(arrayOf("*/*")) }
            ActionRow("Check a backup opens", Phosphor.Check, enabled = !backup.busy, divider = false) { mode = BackupMode.Verify; importPicker.launch(arrayOf("*/*")) }
        }
        Section("Automatic", footer = "Mine keeps the five most recent weekly backups in the folder you choose.") {
            SwitchRow("Weekly backups", if (e.autoBackupUri.isNotBlank()) "Saving to your chosen folder" else "Choose a folder to turn on", e.autoBackupEnabled, divider = false) { on ->
                if (on && e.autoBackupUri.isBlank()) folderPicker.launch(null)
                else dispatch(MineAction.Engine(UiAction.SetAutoBackup(on)))
            }
        }
    }
}

/* ================================= S29 Relations ================================= */

/** Items that share a living note are related; the note sits between them. */
@Composable
fun S29Graph() {
    val dispatch = mineDispatch()
    val items = mineSelect { it.items }
    val notes = mineSelect { it.livingNotes }
    val linked = remember(items, notes) {
        notes.mapNotNull { n ->
            val members = items.filter { it.linkedNoteId == n.id || it.id == n.linkedTaskId }
            if (members.isEmpty()) null else n to members
        }
    }
    SettingsPage("Connections", "How your tasks and living notes link together.") {
        if (linked.isEmpty()) {
            EmptyHint(Phosphor.Link, "No connections yet", "When you ask Mine to keep notes for a task, the link shows up here.")
        } else {
            linked.forEach { (note, members) ->
                Section(note.title) {
                    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                        drawRoundRect(Mine.Accent.copy(alpha = 0.25f), size = Size(size.width * 0.3f, 3.dp.toPx()), topLeft = Offset(16.dp.toPx(), size.height / 2f), cornerRadius = CornerRadius(2f))
                    }
                    GroupRow(
                        title = "Open note",
                        detail = "${note.bullets.size} point${if (note.bullets.size == 1) "" else "s"} · ${if (note.accessMode == com.mine.companion.store.NoteAccessMode.read_only) "Read only for Mine" else "Mine can update it"}",
                        divider = true,
                        onClick = { dispatch(MineAction.OpenModal(ModalId.M07, noteId = note.id)) },
                        trailing = { MineIcon(Phosphor.Notebook, 16.dp, Mine.Ink3) },
                    )
                    members.forEachIndexed { i, item ->
                        GroupRow(
                            title = item.title,
                            detail = item.dueLabel,
                            divider = i < members.lastIndex,
                            onClick = { dispatch(MineAction.OpenModal(ModalId.M04, itemId = item.id)) },
                            trailing = { MineIcon(Phosphor.CaretRight, 16.dp, Mine.Ink4) },
                        )
                    }
                }
            }
        }
    }
}

/* ================================= S30 Diagnostics ================================= */

@Composable
fun S30Debug() {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    val p = mineSelect { it.platform }
    var confirmReset by remember { mutableStateOf(false) }
    var deleteDraft by remember { mutableStateOf("") }
    SettingsPage("Diagnostics", "For troubleshooting. Nothing here leaves your phone.") {
        Section("Engine") {
            ValueRow("Proactive gate", e.nudgeGate ?: "Not run yet")
            ValueRow("Queued messages", "${e.queuedChatIds.size}")
            ValueRow("Open proposals", "${e.openProposals.size}")
            ValueRow("Self-test", e.selfTestStatus, divider = false)
        }
        Section("Device") {
            ValueRow("Microphone", if (p.micGranted) "Allowed" else "Not allowed")
            ValueRow("Notifications", if (p.notificationsGranted) "Allowed" else "Blocked")
            ValueRow("Notification access", if (p.notificationAccess) (if (p.listenerConnected) "Connected" else "Granted") else "Not granted")
            ValueRow("Offline speech", if (p.offlineSttInstalled) "Installed" else "Not installed")
            ValueRow("Battery saver", if (p.lowPower) "On" else "Off", divider = false)
        }
        Section("Storage") {
            Txt(e.debugStats, MineType.Footnote.num(), Mine.Ink2, Modifier.padding(16.dp))
        }
        Section {
            ActionRow("Refresh", Phosphor.Refresh) { dispatch(MineAction.Engine(UiAction.RefreshStats)) }
            ActionRow("Run a proactive check now", Phosphor.Sparkle) { dispatch(MineAction.Engine(UiAction.TickProactive)) }
            ActionRow(if (confirmReset) "Cancel database reset" else "Reset database…", Phosphor.Trash, tint = Mine.Urgent, divider = confirmReset) {
                confirmReset = !confirmReset
                if (!confirmReset) deleteDraft = ""
            }
            if (confirmReset) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt("Type DELETE to permanently erase all encrypted data on this phone.", MineType.Footnote, Mine.Urgent)
                    MineField(
                        value = deleteDraft,
                        onValueChange = { deleteDraft = it },
                        style = MineType.Body,
                        color = Mine.Ink1,
                        placeholder = "Type DELETE",
                        modifier = Modifier.fillMaxWidth().background(Mine.Surface2, Shapes.Group).padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    CapsuleButton(
                        label = "Erase everything permanently",
                        enabled = deleteDraft.trim() == "DELETE",
                    ) {
                        confirmReset = false
                        deleteDraft = ""
                        dispatch(MineAction.Engine(UiAction.ConfirmResetDatabase(true)))
                    }
                }
            }
        }
    }
}

/* ============================ S31 – S40 System screens ============================ */

@Composable
fun S31S40SystemScreen(screenId: ScreenId) {
    when (screenId) {
        ScreenId.S31 -> S27Reliability()
        ScreenId.S32 -> S38Privacy()
        ScreenId.S33 -> ProviderSettingsScreen()
        ScreenId.S34 -> S34Places()
        ScreenId.S35 -> S35Voice()
        ScreenId.S36 -> S36Listening()
        ScreenId.S37 -> S37Heard()
        ScreenId.S38 -> S38Privacy()
        ScreenId.S39 -> S39OnDevice()
        else -> S40Insights()
    }
}

/* =================================== S34 Places =================================== */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun S34Places() {
    val dispatch = mineDispatch()
    val on = mineSelect { it.contextSensing5GGuard }
    val label = mineSelect { it.platform.contextLabel }
    val places = mineSelect { it.platform.places }
    val wifiNow = mineSelect { it.platform.wifiNow }
    val wifiProblem = mineSelect { it.platform.wifiProblem }
    val locationGranted = mineSelect { it.platform.locationGranted }
    val ownerId = mineSelect { it.platform.wifiNowPlaceId }
    val errands = mineSelect { s -> s.items.filter { it.triggerType == com.mine.companion.store.TriggerType.leave_home && it.status != ItemStatus.done } }
    var customOpen by rememberSaveable { mutableStateOf(false) }
    var customName by rememberSaveable { mutableStateOf("") }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    val owner = places.firstOrNull { it.id == ownerId }

    // Re-read the network whenever the page is shown, so it never shows a stale "not on Wi-Fi".
    LaunchedEffect(Unit) { dispatch(MineAction.RefreshPlaces) }

    SettingsPage("Places", "Tag the Wi-Fi networks you use, so reminders can fire when you leave home or arrive at work.") {
        Section(footer = "Mine uses Wi-Fi names and motion, never GPS history. Nothing about where you go leaves this phone.") {
            SwitchRow("Place sensing", label ?: if (on) "Learning your places" else "Off", on, divider = false) { dispatch(MineAction.ToggleSetting(SettingKey.contextSensing5GGuard)) }
        }

        if (wifiProblem != null) {
            StatusCard(
                title = if (!locationGranted) "Mine can't see Wi-Fi names yet" else "Can't read this Wi-Fi",
                body = wifiProblem,
                tone = Tone.Warn,
                glyph = Phosphor.Wifi,
                action = if (!locationGranted) "Allow" else "Check again",
                onAction = {
                    if (!locationGranted) dispatch(MineAction.RequestPermission(android.Manifest.permission.ACCESS_FINE_LOCATION))
                    else dispatch(MineAction.RefreshPlaces)
                },
            )
        }

        Section("This Wi-Fi", footer = if (wifiNow != null) "Tap a tag to save this network to it. A network belongs to one place; saving it again moves it." else null) {
            ValueRow("Connected to", wifiNow ?: "—", detail = owner?.let { "Saved as ${it.label}" }, divider = wifiNow != null,
                onClick = { dispatch(MineAction.RefreshPlaces) })
            if (wifiNow != null) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    com.anchor.core.sensing.WifiNetworks.TAGS.forEach { tag ->
                        val chosen = owner?.kind == tag
                        PlaceTagChip(com.anchor.core.sensing.WifiNetworks.tagLabel(tag), chosen) {
                            if (!chosen) dispatch(MineAction.AddCurrentWifi(tag, com.anchor.core.sensing.WifiNetworks.tagLabel(tag)))
                        }
                    }
                    PlaceTagChip("Custom…", customOpen) { customOpen = !customOpen }
                }
                if (customOpen) {
                    FieldRow("Name this place", customName, { customName = it.take(40) }, placeholder = "Library, Studio, Grandma's", divider = true)
                    ActionRow("Save as “${customName.trim().ifBlank { "…" }}”", Phosphor.Plus, enabled = customName.isNotBlank(), divider = false) {
                        dispatch(MineAction.AddCurrentWifi(customName.trim().lowercase(), customName.trim()))
                        customOpen = false
                        customName = ""
                    }
                }
            }
        }

        places.forEach { place ->
            Section(place.label.uppercase(), footer = if (place.networks.isEmpty()) "No networks yet. Connect to its Wi-Fi and tap its tag above." else null) {
                place.networks.forEach { n ->
                    GroupRow(n.display, detail = if (place.id == ownerId && n.display == wifiNow) "Connected now" else null, divider = true,
                        trailing = {
                            Pressable(onClick = { dispatch(MineAction.RemovePlaceWifi(place.id, n.ssid, n.bssid)) }, feel = MineMotion.Press.Icon,
                                label = "Remove ${n.display}", modifier = Modifier.size(36.dp)) { MineIcon(Phosphor.Close, 16.dp, Mine.Ink3) }
                        })
                }
                if (renaming == place.id) {
                    FieldRow("New name", renameText, { renameText = it.take(40) }, placeholder = place.label, divider = true)
                    ActionRow("Save name", Phosphor.Check, enabled = renameText.isNotBlank(), divider = true) {
                        dispatch(MineAction.RenamePlace(place.id, renameText))
                        renaming = null
                    }
                } else {
                    ActionRow("Rename", divider = true) { renaming = place.id; renameText = place.label }
                }
                ActionRow("Remove place", Phosphor.Trash, tint = Mine.Urgent, divider = false) { dispatch(MineAction.DeletePlace(place.id)) }
            }
        }

        Section("When I leave home") {
            if (errands.isEmpty()) {
                GroupRow("Nothing waiting", detail = "Say “remind me to buy milk when I leave”.", divider = false)
            } else errands.forEachIndexed { i, it ->
                GroupRow(it.title, detail = it.fallbackTime?.let { t -> "Or at $t if you don't leave" } ?: "Fires as you leave", divider = i < errands.lastIndex,
                    onClick = { dispatch(MineAction.OpenModal(ModalId.M04, itemId = it.id)) })
            }
        }
    }
}

@Composable
private fun PlaceTagChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Pressable(
        onClick = onClick,
        feel = MineMotion.Press.Chip,
        label = text,
        modifier = Modifier
            .heightIn(min = 34.dp)
            .background(if (selected) Mine.Accent else Mine.Surface2, CircleShape)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (selected) MineIcon(Phosphor.CheckBold, 13.dp, Mine.OnAccent)
            Txt(text, MineType.Footnote.w(600), if (selected) Mine.OnAccent else Mine.Ink1)
        }
    }
}

/* =================================== S35 Voice =================================== */

@Composable
fun S35Voice() {
    val dispatch = mineDispatch()
    val p = mineSelect { it.platform }
    val voiceReplies = mineSelect { it.voiceRepliesEnabled }
    val stt = when {
        p.offlineSttInstalled -> "On-device (private, works offline)"
        p.systemSttAvailable -> "Android speech recognition"
        else -> "Not available"
    }
    SettingsPage("Voice", "Talk to Mine hands-free. Say “stop” or tap × to end.") {
        if (!p.micGranted) {
            StatusCard("Microphone access needed", "Voice and listening can't hear you yet.", Tone.Warn, Phosphor.Mic, "Allow",
                { dispatch(MineAction.RequestPermission(android.Manifest.permission.RECORD_AUDIO)) })
        }
        Section {
            ActionRow("Start a voice conversation", Phosphor.Waveform, divider = false) {
                dispatch(MineAction.Navigate(ScreenId.S15))
                dispatch(MineAction.StartVoice)
            }
        }
        Section("Replies", "When on, Mine reads its answers aloud after you type, too.") {
            SwitchRow("Read replies aloud", null, voiceReplies, divider = false) { dispatch(MineAction.ToggleSetting(SettingKey.voiceRepliesEnabled)) }
        }
        val woofActive = mineSelect { it.engine.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_TTS] } == com.anchor.mine.voice.woof.WoofTts.ID &&
            mineSelect { it.platform.models[com.anchor.mine.voice.woof.WoofTts.ID]?.state } == "ready"
        val woofVoice = mineSelect { it.engine.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_WOOF_VOICE] }?.ifBlank { null } ?: "juno"
        val engineFooter = when {
            // Woof's licence asks for this credit wherever its voice is used.
            woofActive -> "Voice by Underdog Woof (underdog.ai). Free for personal, non-commercial use."
            !p.offlineSttInstalled -> "For fully offline, private voice, download the speech models in Settings → Models."
            else -> null
        }
        Section("Engines", footer = engineFooter) {
            ValueRow("Speech to text", stt)
            ValueRow(
                "Text to speech",
                when {
                    woofActive -> "Underdog Woof · " + (com.anchor.mine.voice.woof.WoofTts.VOICES.firstOrNull { it.first == woofVoice }?.second ?: "Juno")
                    p.offlineTtsInstalled -> "On-device voice"
                    else -> "Android voice"
                },
            )
            NavRow("Models", "Download voices and speech models", divider = false) { dispatch(MineAction.Navigate(ScreenId.S44)) }
        }
    }
}

/* ============================ S36 Listening & notifications ============================ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun S36Listening() {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    val p = mineSelect { it.platform }
    val ambient = mineSelect { it.ambientState }
    val paused = mineSelect { it.ambientListeningPaused }
    val s = e.notificationReading
    var confirmDelete by remember { mutableStateOf(false) }

    val ambientDetail = when (ambient) {
        is AmbientState.Listening -> "Listening now"
        is AmbientState.Processing -> "Making sense of what was said"
        is AmbientState.Sleeping -> "Asleep · ${ambient.reason.display}"
        AmbientState.Off -> "Off"
    }
    SettingsPage("Listening", "Mine can quietly notice commitments in conversation — and read your notifications to you while it does.") {
        if (!paused && !e.voiceprintEnrolled) {
            StatusCard(
                "Mine can't tell your voice apart yet",
                "Until it learns your voice, it may treat other people (or the TV) as you. It takes about a minute.",
                Tone.Warn, Phosphor.Mic, "Teach my voice", { dispatch(MineAction.Navigate(ScreenId.S42)) },
            )
            Spacer(Modifier.height(10.dp))
        }
        if (!paused && !p.batteryUnrestricted) {
            StatusCard(
                "Keep listening when the screen is off",
                "Android's battery saver can stop Mine in the background. Allow Mine to run unrestricted.",
                Tone.Neutral, Phosphor.Lightning, "Allow", { dispatch(MineAction.RequestBatteryExemption) },
            )
            Spacer(Modifier.height(10.dp))
        }
        Section(footer = "Audio is processed on this phone and discarded. Only the commitments you approve are kept.") {
            SwitchRow("Ambient listening", ambientDetail, !paused, divider = !paused) { dispatch(MineAction.ToggleSetting(SettingKey.ambientListeningPaused)) }
            if (!paused) {
                ActionRow("Remember the last 2 minutes", Phosphor.Clock) { dispatch(MineAction.Engine(UiAction.BookmarkAmbientLast2Min)) }
                NavRow("Review what was heard", "${e.ambientReportItems.count { it.state == "pending" }} waiting · ${p.heard.size} notifications", divider = false) {
                    dispatch(MineAction.Navigate(ScreenId.S37))
                }
            }
        }

        Section {
            NavRow("Check that listening works", "What happened to each thing it heard", divider = false) { dispatch(MineAction.Navigate(ScreenId.S47)) }
        }
        SpeechToTextSection()

        SectionHeader("Read notifications aloud")
        if (s.enabled && !p.notificationAccess) {
            StatusCard("Allow notification access", "Android asks once. Mine only reads notifications while listening is on.", Tone.Warn, Phosphor.Bell, "Open settings",
                { dispatch(MineAction.OpenNotificationAccess) })
            Spacer(Modifier.height(10.dp))
        } else if (s.enabled && paused && !s.independent) {
            StatusCard("Waiting for listening", "Notifications are read only while ambient listening is on. Or turn on “Without listening” below.", Tone.Neutral, Phosphor.Info, "Turn listening on",
                { dispatch(MineAction.SetAmbientListening(true)) })
            Spacer(Modifier.height(10.dp))
        } else if (s.enabled && s.independent && s.allowedPackages.isEmpty()) {
            StatusCard("Pick the apps to read", "Nothing is read until you choose apps. Start with the ones people message you on.", Tone.Warn, Phosphor.Bell, "Choose apps",
                { dispatch(MineAction.Navigate(ScreenId.S43)) })
            Spacer(Modifier.height(10.dp))
        }
        GroupedSurface {
            SwitchRow("Read notifications", when { !s.enabled -> "Off"; s.independent -> "Always, from apps you chose"; else -> "While Mine is listening" }, s.enabled, divider = s.enabled) {
                dispatch(MineAction.SetNotificationReading(s.copy(enabled = it)))
            }
            if (s.enabled) {
                SwitchRow(
                    "Without listening",
                    "Reads the apps you tick into your Inbox, even with the mic off. Spoken aloud only while listening.",
                    s.independent,
                ) { dispatch(MineAction.SetNotificationReading(s.copy(independent = it))) }
                NavRow("What Mine can read", "Choose app by app", divider = true) { dispatch(MineAction.Navigate(ScreenId.S43)) }
                ChoiceRow("How much to say", ContentLevel.entries.toList(), s.contentLevel, {
                    when (it) { ContentLevel.FULL -> "Everything"; ContentLevel.SENDER_ONLY -> "Who it's from"; ContentLevel.APP_ONLY -> "Just the app" }
                }) {
                    dispatch(MineAction.SetNotificationReading(s.copy(contentLevel = it)))
                }
                ChoiceRow("From", listOf(AppScope.MESSAGES, AppScope.ALL, AppScope.ALLOWLIST), s.scope, {
                    when (it) { AppScope.MESSAGES -> "Messages"; AppScope.ALL -> "All apps"; AppScope.ALLOWLIST -> "Chosen" }
                }) { dispatch(MineAction.SetNotificationReading(s.copy(scope = it))) }
                SwitchRow("Only with headphones", "Keeps messages private around others", s.headphonesOnly) {
                    dispatch(MineAction.SetNotificationReading(s.copy(headphonesOnly = it)))
                }
                SwitchRow("Quiet outside my day", "Stays silent between ${minuteLabel(e.profile.dayEndMinute)} and ${minuteLabel(e.profile.dayStartMinute)}", s.respectQuietHours) {
                    dispatch(MineAction.SetNotificationReading(s.copy(respectQuietHours = it)))
                }
                SwitchRow("Turn plans into suggestions", "“Call me at 6” becomes something to review", s.captureSuggestions) {
                    dispatch(MineAction.SetNotificationReading(s.copy(captureSuggestions = it)))
                }
                ActionRow("Hear an example", Phosphor.Speaker, divider = false) { dispatch(MineAction.TestNotificationVoice) }
            }
        }
        if (s.enabled) {
            SectionFooter("Codes, card and phone numbers are never read out or saved. Suggestions only come from messages that look like real people: links, promos, “verify your account” and money requests are skipped, and anything kept waits in your Inbox for a yes. Mine never reads its own notifications, calls, alarms or media controls, and holds back during calls and voice chats.")
            val apps = (p.recentApps.keys + s.allowedPackages + s.blockedPackages).distinct().sortedBy { (p.recentApps[it] ?: it).lowercase() }
            if (apps.isNotEmpty()) {
                SectionHeader("Apps")
                GroupedSurface {
                    apps.forEachIndexed { i, pkg ->
                        val label = p.recentApps[pkg] ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
                        val state = when {
                            pkg in s.blockedPackages -> "Muted"
                            pkg in s.allowedPackages -> "Always read"
                            else -> "Default"
                        }
                        ValueRow(label, state, divider = i < apps.lastIndex, valueColor = if (state == "Muted") Mine.Urgent else Mine.Ink3) {
                            // Cycle Default → Always read → Muted → Default.
                            val next = when (state) {
                                "Default" -> s.copy(allowedPackages = s.allowedPackages + pkg, blockedPackages = s.blockedPackages - pkg)
                                "Always read" -> s.copy(allowedPackages = s.allowedPackages - pkg, blockedPackages = s.blockedPackages + pkg)
                                else -> s.copy(allowedPackages = s.allowedPackages - pkg, blockedPackages = s.blockedPackages - pkg)
                            }
                            dispatch(MineAction.SetNotificationReading(next))
                        }
                    }
                }
                SectionFooter("Tap an app to cycle between Default, Always read and Muted. Apps appear here after they send a notification.")
            }
        }

        Section("Your voice", footer = "Mine only transcribes conversations you're part of. Everyone else is “others”, and a TV or strangers on their own never reach speech-to-text.") {
            NavRow(
                "Teach Mine your voice",
                when (e.profile.prefs["ambient.voiceprint_quality"]) {
                    "good" -> "Enrolled · good"
                    "okay" -> "Enrolled · could be better"
                    else -> if (e.voiceprintEnrolled) "Enrolled" else "Not enrolled — listening can't tell it's you"
                },
                badge = if (!e.voiceprintEnrolled) "!" else null,
            ) { dispatch(MineAction.EnrollReset); dispatch(MineAction.Navigate(ScreenId.S42)) }
            val pipe = p.ambientPipeline
            val last = pipe.lastScore
            val devMode = mineSelect { it.devMode }
            val bandLabel = last?.let { com.anchor.core.ambient.VoiceMatch.bandFor(it, pipe.lastTLo, pipe.lastTHi).label }
            ValueRow(
                "Voice check",
                if (last == null) "Speak near the phone while listening"
                else buildString {
                    append(if (pipe.lastLabel == "user") "You" else "Someone else")
                    append(" · ")
                    append(bandLabel)
                    if (devMode) append(" (${"%.3f".format(java.util.Locale.ROOT, last)})")
                },
                detail = "Heard so far: ${pipe.userSegments} from you, ${pipe.otherSegments} from others · ${pipe.windowsTranscribed} conversations kept, ${pipe.windowsDropped} skipped",
                divider = false,
            )
        }

        Section("Privacy") {
            ActionRow(if (confirmDelete) "Tap again to delete all listening data" else "Delete all listening data", Phosphor.Trash, tint = Mine.Urgent, divider = false) {
                if (confirmDelete) { dispatch(MineAction.Engine(UiAction.DeleteAllAmbientData)); confirmDelete = false } else confirmDelete = true
            }
        }
    }
}

/**
 * Where ambient speech is transcribed: on the phone (sherpa-onnx), NVIDIA NIM Whisper, or Whisper
 * with the phone as backup. Whisper needs at least one NVIDIA key; without one this says so and
 * Mine falls back to the phone (or can't transcribe if no phone model is installed).
 */
@Composable
private fun SpeechToTextSection() {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    val p = mineSelect { it.platform }
    val mode = com.anchor.core.ambient.AmbientSttMode.fromWire(e.profile.prefs[com.anchor.core.ambient.AmbientSttMode.SETTING])
    val ownKeys = e.profile.prefs["ambient.stt.nim_key_count"]?.toIntOrNull() ?: 0
    val providerIsNim = isNimEndpoint(e.providerEndpoint) && e.providerKey.isNotBlank()
    val providerKeys = if (providerIsNim) com.anchor.core.provider.KeyPool.sanitize(listOf(e.providerKey) + e.providerExtraKeys).size else 0
    val keyCount = if (ownKeys > 0) ownKeys else providerKeys
    var draft by remember { mutableStateOf("") }
    val pipe = p.ambientPipeline

    SectionHeader("Speech to text")
    val warning = pipe.sttWarning ?: if (mode != com.anchor.core.ambient.AmbientSttMode.DEVICE && keyCount == 0) com.anchor.core.ambient.AmbientSttPlanner.NO_KEY_WARNING else null
    if (warning != null) {
        StatusCard("NVIDIA key needed", warning, Tone.Warn, Phosphor.Warning)
        Spacer(Modifier.height(10.dp))
    }
    GroupedSurface {
        ChoiceRow(null, com.anchor.core.ambient.AmbientSttMode.entries.toList(), mode, { it.label }) {
            dispatch(MineAction.Engine(UiAction.SetPref(com.anchor.core.ambient.AmbientSttMode.SETTING, it.wire)))
            dispatch(MineAction.RefreshAmbient)
        }
        ValueRow(
            "Now using",
            when (pipe.sttRoute) { "nim_whisper" -> "NVIDIA Whisper"; "device" -> "This phone"; else -> "Nothing yet" },
            detail = pipe.sttNote ?: if (!p.offlineSttInstalled) "On-phone speech model not installed" else null,
        )
        if (mode != com.anchor.core.ambient.AmbientSttMode.DEVICE) {
            ValueRow(
                "NVIDIA keys",
                when {
                    ownKeys > 0 -> "$ownKeys for Whisper"
                    providerKeys > 0 -> "Using your AI provider's ($providerKeys)"
                    else -> "None"
                },
                detail = "Rotated like your chat keys: a key that's rate-limited sits out a minute.",
            )
            FieldRow("Add keys", draft, { draft = it }, "nvapi-… (several: separate with spaces)", secret = true)
            ActionRow("Save keys for Whisper", Phosphor.Check, enabled = draft.isNotBlank()) {
                dispatch(MineAction.SaveWhisperKeys(draft.split(Regex("[\\s,;]+"))))
                draft = ""
            }
            if (ownKeys > 0) ActionRow("Remove Whisper keys", Phosphor.Trash, tint = Mine.Urgent) { dispatch(MineAction.SaveWhisperKeys(emptyList())) }
        }
        SwitchRow(
            "Use your AI to understand conversations",
            "Sends transcripts of conversations you're in to ${if (e.providerKey.isNotBlank()) "your AI provider" else "your AI (not connected)"} to find commitments",
            e.profile.prefs["ambient.extract_with_ai"] == "1",
            divider = false,
        ) { dispatch(MineAction.Engine(UiAction.SetPref("ambient.extract_with_ai", if (it) "1" else "0"))) }
    }
    SectionFooter(
        if (mode == com.anchor.core.ambient.AmbientSttMode.DEVICE) "Everything is transcribed on this phone. Nothing leaves it."
        else "With Whisper, the audio of conversations you take part in — including other people's voices — goes to NVIDIA to be transcribed. NVIDIA's own policies apply. Audio of anything else never leaves the phone."
    )
    Spacer(Modifier.height(10.dp))
}

private fun minuteLabel(m: Int): String = "%02d:%02d".format((m / 60) % 24, m % 60)

/* ================================ S37 Heard & review ================================ */

@Composable
fun S37Heard() {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    val heard = mineSelect { it.platform.heard }
    val pending = e.ambientReportItems.filter { it.state == "pending" }
    SettingsPage("Heard while listening", "Review commitments before they become tasks. Nothing here is kept unless you add it.") {
        if (pending.isNotEmpty()) {
            Section("To review", footer = null) {
                pending.forEachIndexed { i, item ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Txt(item.summary, MineType.Callout.w(500), Mine.Ink1)
                        val flags = item.flags.orEmpty()
                        Txt(
                            when {
                                "from_notification" in flags -> "From a notification"
                                "attribution_uncertain" in flags -> "Heard nearby · not sure you said it"
                                "manual_bookmark" in flags -> "From a moment you saved"
                                else -> "Heard in conversation"
                            },
                            MineType.Footnote, Mine.Ink3,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pressable(onClick = { dispatch(MineAction.Engine(UiAction.AcceptAmbientItem(item.id))) }, modifier = Modifier.height(34.dp).background(Mine.Ink1, CircleShape).padding(horizontal = 14.dp)) {
                                Txt("Add to my list", MineType.Footnote.w(600), Mine.Canvas)
                            }
                            Pressable(onClick = { dispatch(MineAction.Engine(UiAction.RejectAmbientItem(item.id))) }, modifier = Modifier.height(34.dp).background(Mine.Surface2, CircleShape).padding(horizontal = 14.dp)) {
                                Txt("Dismiss", MineType.Footnote.w(600), Mine.Ink2)
                            }
                        }
                    }
                    if (i < pending.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp).background(Mine.Hairline))
                }
            }
            val report = e.latestAmbientReport
            if (report != null && pending.size > 1) {
                Spacer(Modifier.height(10.dp))
                CapsuleButton("Add all ${pending.size}", primary = false) { dispatch(MineAction.Engine(UiAction.AcceptAllAmbientItems(report.id))) }
            }
        }
        SectionHeader("Notifications")
        if (heard.isEmpty()) {
            GroupedSurface { GroupRow("Nothing yet", detail = "Notifications Mine hears while listening appear here until you close the app.", divider = false) }
        } else {
            GroupedSurface {
                heard.take(40).forEachIndexed { i, h ->
                    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(h.postedAt))
                    GroupRow(
                        title = listOfNotNull(h.appLabel, h.from).joinToString(" · "),
                        detail = "$time · " + (if (h.spoken) h.preview else "${h.holdReason?.label ?: "Not read"} · ${h.preview}") +
                            (h.distrustReasons.takeIf { it.isNotEmpty() }?.let { "\nNot suggested: ${it.joinToString(", ")}" } ?: ""),
                        divider = i < minOf(heard.size, 40) - 1,
                        trailing = {
                            val sug = h.suggestion
                            when {
                                sug != null && h.suggestionSaved -> Txt("In review", MineType.Caption.w(500), Mine.Settled)
                                sug != null -> Pressable(
                                    onClick = { dispatch(MineAction.SaveHeardSuggestion(h.id)) },
                                    modifier = Modifier.height(30.dp).background(Mine.Surface3, CircleShape).padding(horizontal = 10.dp),
                                ) { Txt("Suggest", MineType.Caption.w(600), Mine.Ink1) }
                                h.spoken -> MineIcon(Phosphor.Speaker, 15.dp, Mine.Ink3)
                                h.holdReason == SkipReason.QUIET_HOURS -> MineIcon(Phosphor.MoonStars, 15.dp, Mine.Ink4)
                                else -> Unit
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            CapsuleButton("Clear list", primary = false) { dispatch(MineAction.ClearHeardFeed) }
        }
    }
}

/* =============================== S38 Privacy & security =============================== */

@Composable
fun S38Privacy() {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    val relockOptions = listOf(0, 30, 60, 300, 900)
    SettingsPage("Privacy & security", "Who can open Mine, and what your AI provider sees.") {
        Section("App lock", footer = "Uses your fingerprint, face or screen lock.") {
            SwitchRow("Require unlock", null, e.appLockEnabled, divider = e.appLockEnabled) { dispatch(MineAction.Engine(UiAction.SetAppLock(it))) }
            if (e.appLockEnabled) {
                ChoiceRow("Lock again after", relockOptions, relockOptions.minBy { kotlin.math.abs(it - e.relockTimeoutSec) }, {
                    when (it) { 0 -> "Now"; 30 -> "30 s"; 60 -> "1 min"; 300 -> "5 min"; else -> "15 min" }
                }, divider = false) { dispatch(MineAction.Engine(UiAction.SetRelockTimeout(it))) }
            }
        }
        Section("Screen") {
            SwitchRow("Block screenshots", "Also hides Mine in the app switcher", e.blockScreenshots, divider = false) { dispatch(MineAction.Engine(UiAction.SetBlockScreenshots(it))) }
        }
        Section("Notifications", footer = "Applies to Mine's own reminders and to notifications it reads aloud.") {
            SwitchRow("Hide content on lock screen", "Shows “Reminder” instead of the text", e.hideNotificationContent, divider = false) {
                dispatch(MineAction.Engine(UiAction.SetHideNotificationContent(it)))
            }
        }
        Section("What your AI sees", footer = "Anything marked “on this phone only” is never included, whatever these say.") {
            SwitchRow("Compact context", "Sends less history: cheaper, a little less aware", e.compactMode) { dispatch(MineAction.Engine(UiAction.SetCompactMode(it))) }
            SwitchRow("Mood check-ins", "Lets Mine ask how you're feeling", e.moodTrackingEnabled, divider = false) { dispatch(MineAction.Engine(UiAction.SetMoodTracking(it))) }
        }
    }
}

/* ================================ S39 On-device & backup AI ================================ */

@Composable
fun S39OnDevice() {
    val dispatch = mineDispatch()
    val e = mineSelect { it.engine }
    var ep by rememberSaveable(e.fallbackEndpoint) { mutableStateOf(e.fallbackEndpoint) }
    var key by rememberSaveable(e.fallbackKey) { mutableStateOf(e.fallbackKey) }
    var model by rememberSaveable(e.fallbackModel) { mutableStateOf(e.fallbackModel) }
    val models = mineSelect { it.platform.models }
    val chosen = e.profile.prefs[com.anchor.core.voice.ModelCatalog.KEY_ACTIVE_LLM]
        ?.let { com.anchor.core.voice.ModelCatalog.byId(it) }?.takeIf { models[it.id]?.state == "ready" }
        ?: com.anchor.core.voice.ModelCatalog.ALL.firstOrNull { it.kind == com.anchor.core.voice.ModelAssetKind.LLM && models[it.id]?.state == "ready" }
    SettingsPage("Backups for your AI", "So Mine still answers when your main provider can't.") {
        Section(footer = "Runs a small model on this phone when you're offline or your providers fail. Slower and simpler, but private: nothing leaves the phone. Nothing is downloaded until you pick a model below.") {
            SwitchRow(
                "On-device model",
                when {
                    !e.onDeviceFallbackEnabled -> "Off"
                    chosen != null -> "On · ${chosen.name}"
                    else -> "On · simple built-in replies until you download a model"
                },
                e.onDeviceFallbackEnabled,
                divider = false,
            ) {
                dispatch(MineAction.Engine(UiAction.SetOnDeviceFallback(it)))
            }
        }
        OnDeviceModelSection(backupOn = e.onDeviceFallbackEnabled)
        Section("Second provider") {
            FieldRow("Address", ep, { ep = it }, "https://…/v1/chat/completions", keyboard = KeyboardType.Uri)
            FieldRow("Model", model, { model = it }, "Optional")
            FieldRow("API key", key, { key = it }, "sk-…", secret = true, divider = false)
        }
        if (com.anchor.core.provider.ReasoningControl.styleFor(model) != com.anchor.core.provider.ReasoningControl.Style.NONE) {
            Section { ReasoningPicker(model.trim()) }
        }
        Spacer(Modifier.height(14.dp))
        CapsuleButton("Save second provider", enabled = ep.isNotBlank() && key.isNotBlank()) {
            dispatch(MineAction.Engine(UiAction.SaveFallbackProvider(ep, key, model)))
            dispatch(MineAction.ShowToast("Second provider saved"))
        }
    }
}

/* ==================================== S40 Insights ==================================== */

@Composable
fun S40Insights() {
    val dispatch = mineDispatch()
    val report = mineSelect { it.engine.latestInsightsReport }
    LaunchedEffect(Unit) { dispatch(MineAction.Engine(UiAction.LoadInsights(7))) }
    SettingsPage("Your week", "What you got done, and when you do your best work.") {
        if (report == null) {
            EmptyHint(Phosphor.ChartBar, "Gathering your week", "Insights appear once you've added and finished a few things.")
            return@SettingsPage
        }
        val w = report.weeklyReview
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Done", "${w.completedCount}", Modifier.weight(1f))
            StatTile("Added", "${w.createdCount}", Modifier.weight(1f))
            StatTile("Rate", "${(w.completionRate.let { if (it <= 1f) it * 100 else it }).toInt()}%", Modifier.weight(1f))
        }
        SectionHeader("Last 7 days")
        GroupedSurface {
            val maxV = (w.dailyBars.maxOfOrNull { maxOf(it.createdCount, it.completedCount) } ?: 1).coerceAtLeast(1)
            val accent = Mine.Accent
            val track = Mine.Surface3
            Canvas(Modifier.fillMaxWidth().height(140.dp).padding(16.dp)) {
                val n = w.dailyBars.size.coerceAtLeast(1)
                val gap = 10.dp.toPx()
                val bw = (size.width - gap * (n - 1)) / n
                w.dailyBars.forEachIndexed { i, b ->
                    val x = i * (bw + gap)
                    drawRoundRect(track, Offset(x, 0f), Size(bw, size.height), CornerRadius(6.dp.toPx()))
                    val h = size.height * b.completedCount / maxV
                    drawRoundRect(accent, Offset(x, size.height - h), Size(bw, h), CornerRadius(6.dp.toPx()))
                }
            }
            val locale = LocalLocale.current.platformLocale
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                w.dailyBars.forEach { b ->
                    val d = runCatching { java.time.LocalDate.parse(b.dayKey).dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, locale) }.getOrDefault("·")
                    Txt(d, MineType.Caption, Mine.Ink3)
                }
            }
        }
        val heat = report.activityHeatStrip
        if (heat.totalActions > 0) {
            Section("When you get things done", footer = "Busiest around ${"%02d:00".format(heat.peakHour)}.") {
                val accent = Mine.Accent
                val maxH = (heat.hourlyCounts.maxOrNull() ?: 1).coerceAtLeast(1)
                Canvas(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
                    val cw = size.width / 24f
                    heat.hourlyCounts.forEachIndexed { h, c ->
                        drawRoundRect(accent.copy(alpha = 0.08f + 0.92f * c / maxH), Offset(h * cw + 1f, 0f), Size(cw - 2f, size.height), CornerRadius(3.dp.toPx()))
                    }
                }
            }
        }
        if (report.habitStreaks.isNotEmpty()) {
            Section("Habits") {
                report.habitStreaks.forEachIndexed { i, h ->
                    ValueRow(h.habitTitle, "${h.currentStreak} day${if (h.currentStreak == 1) "" else "s"}", detail = "Best: ${h.bestStreak}", divider = i < report.habitStreaks.lastIndex)
                }
            }
        }
        if (report.goalProgress.isNotEmpty()) {
            Section("Goals") {
                report.goalProgress.forEachIndexed { i, g ->
                    val pct = (if (g.progressPercent <= 1f) g.progressPercent * 100 else g.progressPercent).toInt().coerceIn(0, 100)
                    ValueRow(g.goalTitle, "$pct%", detail = "${g.completedSubTasks} of ${g.totalSubTasks} steps", divider = i < report.goalProgress.lastIndex)
                }
            }
        }
        if (w.wins.isNotEmpty()) {
            Section("Wins") {
                w.wins.take(5).forEachIndexed { i, win -> GroupRow(win, divider = i < minOf(w.wins.size, 5) - 1) }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    Column(
        modifier.background(Mine.Surface1, Shapes.Group).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Txt(value, MineType.Title.num(), Mine.Ink1)
        Txt(label, MineType.Footnote, Mine.Ink3)
    }
}

/* ============================= Root-level system surfaces ============================= */

/** Shown when storage could not start. Never a dead end: restore, retry or reset. */
@Composable
fun BootRecoveryScreen(error: String) {
    val dispatch = mineDispatch()
    val keystoreLost = error == "KEYSTORE_LOST"
    var confirm by remember { mutableStateOf(false) }
    var pickedBackup by remember { mutableStateOf<String?>(null) }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pickedBackup = uri.lastPathSegment ?: "backup file"
            dispatch(MineAction.ShowToast("Backup found (${pickedBackup}). Reset Mine below, then import it in Settings → Backup."))
        }
    }
    Column(
        Modifier.fillMaxSize().background(Mine.Canvas).statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Spacer(Modifier.height(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(52.dp).background(Mine.Urgent.copy(alpha = 0.14f), Shapes.R16), contentAlignment = Alignment.Center) {
                MineIcon(Phosphor.Lock, 24.dp, Mine.Urgent)
            }
            Txt(if (keystoreLost) "Mine can't unlock your data" else "Mine couldn't start", MineType.LargeTitle, Mine.Ink1)
            Txt(
                if (keystoreLost) "Android cleared the key that protects Mine's database (this can happen after a security update or a screen-lock change). Your data is still encrypted on the phone, but it can't be opened without that key."
                else "Something went wrong opening the encrypted database.\n\n$error",
                MineType.Body, Mine.Ink2,
            )
            if (keystoreLost) Txt("If you have a backup, reset and then restore it from Settings → Backup.", MineType.Callout, Mine.Ink3)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!keystoreLost) CapsuleButton("Try again", primary = true) { dispatch(MineAction.Engine(UiAction.ReloadStorage)) }
            CapsuleButton(if (confirm) "Tap again to erase and start fresh" else "Reset Mine", primary = keystoreLost) {
                if (confirm) dispatch(MineAction.Engine(UiAction.ConfirmResetDatabase(true))) else confirm = true
            }
            if (keystoreLost) CapsuleButton(
                if (pickedBackup != null) "Backup ready ($pickedBackup) · Pick another" else "Check backup file before resetting",
                primary = false,
            ) { restorePicker.launch(arrayOf("*/*")) }
        }
    }
}

/** Shown over everything while the app lock is engaged. */
@Composable
fun LockScreen(onUnlock: () -> Unit) {
    LaunchedEffect(Unit) { onUnlock() }
    Column(
        Modifier.fillMaxSize().background(Mine.Canvas).statusBarsPadding().navigationBarsPadding().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(64.dp).background(Mine.Surface2, CircleShape), contentAlignment = Alignment.Center) { MineIcon(Phosphor.Lock, 26.dp, Mine.Ink1) }
        Spacer(Modifier.height(18.dp))
        Txt("Mine is locked", MineType.Title, Mine.Ink1)
        Spacer(Modifier.height(6.dp))
        Txt("Unlock to see your chats and memories.", MineType.Callout, Mine.Ink3, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        CapsuleButton("Unlock", Modifier.width(200.dp)) { onUnlock() }
    }
}

/** A deep link or QR code offered new provider settings: confirm before anything changes. */
@Composable
fun ProviderImportPrompt() {
    val dispatch = mineDispatch()
    val pending = mineSelect { it.engine.pendingProviderImport } ?: return
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Mine.Surface1, Shapes.SheetTop)
                .navigationBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Txt("Use this AI provider?", MineType.Title, Mine.Ink1)
            Txt(pending.endpoint, MineType.Callout, Mine.Ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (pending.model.isNotBlank()) Txt("Model: ${pending.model}", MineType.Footnote, Mine.Ink3)
            Txt("Only accept links you created or trust. Your messages will be sent to this address.", MineType.Footnote, Mine.Ink3)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CapsuleButton("Not now", Modifier.weight(1f), primary = false) { dispatch(MineAction.Engine(UiAction.RejectProviderImport)) }
                CapsuleButton("Use it", Modifier.weight(1f)) { dispatch(MineAction.Engine(UiAction.ConfirmProviderImport)) }
            }
        }
    }
}

/** One-time changelog sheet shown when a new app version first opens after upgrading. */
@Composable
fun UpdateChangelogPrompt() {
    val dispatch = mineDispatch()
    val popup = mineSelect { it.platform.updateChangelogPopup } ?: return
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.50f))
            .tap { dispatch(MineAction.DismissUpdateChangelog) },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Mine.Surface1, Shapes.SheetTop)
                .navigationBarsPadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt("What's new in ${popup.versionName}", MineType.Title, Mine.Ink1, Modifier.weight(1f))
                Txt("Updated", MineType.Caption.w(600), Mine.Settled)
            }
            if (popup.loading) {
                Txt("Loading release notes…", MineType.Callout, Mine.Ink3)
            } else {
                Box(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    com.mine.companion.ui.primitives.MarkdownText(popup.notes, MineType.Footnote, Mine.Ink2)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CapsuleButton("Release history", Modifier.weight(1f), primary = false) {
                    dispatch(MineAction.OpenUpdatesFromChangelog)
                }
                CapsuleButton("Got it", Modifier.weight(1f)) {
                    dispatch(MineAction.DismissUpdateChangelog)
                }
            }
        }
    }
}

/* =============================== S46 Updates & changelog =============================== */

@Composable
fun S46Updates() {
    val dispatch = mineDispatch()
    val u by com.anchor.mine.update.UpdateManager.state.collectAsState()
    val installedNotes = mineSelect { it.platform.installedChangelog }
    val unseen = mineSelect { it.engine.profile.prefs["ui.changelog_unseen"] == "1" }
    LaunchedEffect(Unit) {
        if (unseen) dispatch(MineAction.Engine(UiAction.SetPref("ui.changelog_unseen", "0")))
        if (u.history.isEmpty() && !u.checking) dispatch(MineAction.CheckUpdates)
    }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    SettingsPage("Updates", "New versions come from Mine's GitHub releases. Each one is checked before it's installed.") {
        val avail = u.available
        when {
            avail != null && u.readyApk != null -> StatusCard(
                "Mine ${avail.versionName} is ready to install", "Downloaded and verified: right checksum, same signing key as this app.",
                Tone.Good, Phosphor.Download, if (u.installing) "Installing…" else "Install", { dispatch(MineAction.InstallUpdate) },
            )
            avail != null && u.downloading -> StatusCard(
                "Downloading Mine ${avail.versionName}", "${(u.progress * 100).toInt()}% of ${mbLabel(avail.apkBytes)}", Tone.Neutral, Phosphor.Download,
            )
            avail != null -> StatusCard(
                "Mine ${avail.versionName} is available", "${mbLabel(avail.apkBytes)}. You're on ${com.anchor.mine.update.UpdateManager.currentName}.",
                Tone.Good, Phosphor.Download, "Download", { dispatch(MineAction.DownloadUpdate) },
            )
            u.error != null -> StatusCard("Couldn't check", u.error, Tone.Warn, Phosphor.Warning, "Try again", { dispatch(MineAction.CheckUpdates) })
        }
        Section {
            ValueRow("This version", "${com.anchor.mine.update.UpdateManager.currentName} (${com.anchor.mine.update.UpdateManager.currentCode})")
            ValueRow("Last checked", if (u.lastChecked > 0) fmt.format(Date(u.lastChecked)) else "Not yet")
            ActionRow("Check now", Phosphor.Refresh, busy = u.checking, divider = avail != null) { dispatch(MineAction.CheckUpdates) }
            if (avail != null) ActionRow("Skip this version", tint = Mine.Ink2, divider = false) { dispatch(MineAction.SkipUpdate) }
        }
        SectionFooter("Mine checks at most once a day when you open it, and never downloads without asking. Android shows its own install prompt.")
        SectionHeader("What's new")
        if (u.history.isEmpty()) {
            GroupedSurface {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt("Mine ${com.anchor.mine.update.UpdateManager.currentName}", MineType.Callout.w(600), Mine.Ink1)
                    if (!installedNotes.isNullOrBlank()) {
                        com.mine.companion.ui.primitives.MarkdownText(installedNotes.take(4_000), MineType.Footnote, Mine.Ink2)
                    } else {
                        Txt(
                            if (u.checking) "Loading changelog from GitHub…"
                            else "No cached release notes yet. Tap Check now to load changes from GitHub.",
                            MineType.Footnote,
                            Mine.Ink3,
                        )
                    }
                }
            }
        } else u.history.take(10).forEach { r ->
            Spacer(Modifier.height(10.dp))
            GroupedSurface {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt("Mine ${r.versionName}", MineType.Callout.w(600), Mine.Ink1, Modifier.weight(1f))
                        if (r.versionCode == com.anchor.mine.update.UpdateManager.currentCode) Txt("Installed", MineType.Caption.w(600), Mine.Settled)
                        if (r.prerelease) Txt("Preview", MineType.Caption.w(600), Mine.Accent)
                    }
                    r.publishedAt?.take(10)?.let { Txt(it, MineType.Caption, Mine.Ink4) }
                    if (r.notes.isNotBlank()) com.mine.companion.ui.primitives.MarkdownText(r.notes.take(4_000), MineType.Footnote, Mine.Ink2)
                    else Txt("No notes for this release.", MineType.Footnote, Mine.Ink3)
                }
            }
        }
    }
}

private fun mbLabel(bytes: Long): String = if (bytes <= 0) "size unknown" else "%.1f MB".format(bytes / 1_048_576.0)
