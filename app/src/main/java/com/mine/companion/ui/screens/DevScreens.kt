// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.mine.companion.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anchor.core.devlog.DevLog
import com.anchor.mine.ambient.AmbientTrace
import com.mine.companion.store.GraphUi
import com.mine.companion.store.MineAction
import com.mine.companion.store.ScreenId
import com.mine.companion.store.mineDispatch
import com.mine.companion.store.mineSelect
import com.mine.companion.ui.icons.MineIcon
import com.mine.companion.ui.icons.Phosphor
import com.mine.companion.ui.primitives.GroupRow
import com.mine.companion.ui.primitives.GroupedSurface
import com.mine.companion.ui.primitives.Pressable
import com.mine.companion.ui.theme.Mine
import com.mine.companion.ui.theme.MineMotion
import com.mine.companion.ui.theme.MineType
import com.mine.companion.ui.theme.Txt
import com.mine.companion.ui.theme.w
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private fun formatClock(ms: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))

/* ============================ S47 Listening check ============================ */

/**
 * Proof that ambient listening works: each stretch of conversation and what happened to it,
 * stage by stage. No audio and no words, only outcomes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun S47ListeningCheck() {
    val clips by AmbientTrace.flow.collectAsState()
    val totals by AmbientTrace.totals.collectAsState()
    val ambient = mineSelect { it.ambientState }
    SettingsPage("Listening check", "What happened to everything Mine heard today. Audio is never kept; this list only says what happened.") {
        Section("Today") {
            ValueRow("Status", when (ambient) {
                is com.mine.companion.store.AmbientState.Listening -> "Listening now"
                is com.mine.companion.store.AmbientState.Processing -> "Reading what was said"
                is com.mine.companion.store.AmbientState.Sleeping -> "Asleep · ${ambient.reason.display}"
                else -> "Off"
            })
            ValueRow("Conversations heard", totals.clips.toString())
            ValueRow("Skipped (nobody was you)", totals.dropped.toString())
            ValueRow("Transcribed", totals.transcribed.toString())
            ValueRow("Audio sent to NVIDIA", totals.sentToCloud.toString())
            ValueRow("Read for plans", totals.processed.toString())
            ValueRow("Sent to your Inbox", totals.items.toString(), divider = false)
        }
        SectionFooter("Each row below is one stretch of talk. A box is green when that step worked, red when it failed, grey when it was skipped on purpose.")
        if (clips.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            StatusCard("Nothing yet", "Turn listening on and talk for a little: each conversation shows up here within a minute.", Tone.Neutral, Phosphor.Mic)
        }
        clips.forEach { c ->
            Spacer(Modifier.height(10.dp))
            GroupedSurface {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(formatClock(c.at), MineType.Callout.w(600), Mine.Ink1, Modifier.weight(1f))
                        Txt(if (c.seconds > 0) "${c.seconds}s · you ${c.userSegments} · others ${c.otherSegments}" else "skipped", MineType.Caption, Mine.Ink3)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StageBox("Heard", c.heard)
                        StageBox("You", c.matched)
                        StageBox("Kept", c.recorded)
                        StageBox("Text", c.transcribed)
                        StageBox("Sent", c.sent)
                        StageBox("Read", c.processed)
                        if (c.inboxItems > 0) StageBox("Inbox ${c.inboxItems}", AmbientTrace.Stage(AmbientTrace.Mark.OK))
                    }
                    val notes = listOf(c.matched, c.transcribed, c.sent, c.processed).mapNotNull { it.note }.distinct()
                    if (notes.isNotEmpty()) Txt(notes.joinToString(" · "), MineType.Caption, Mine.Ink4)
                }
            }
        }
    }
}

@Composable
private fun StageBox(label: String, st: AmbientTrace.Stage) {
    val (bg, fg) = when (st.mark) {
        AmbientTrace.Mark.OK -> Mine.Settled.copy(alpha = 0.16f) to Mine.Settled
        AmbientTrace.Mark.FAILED -> Mine.Urgent.copy(alpha = 0.16f) to Mine.Urgent
        AmbientTrace.Mark.SKIPPED -> Mine.Surface2 to Mine.Ink4
        AmbientTrace.Mark.WAITING -> Mine.Surface2 to Mine.Ink3
    }
    Row(
        Modifier.background(bg, CircleShape).padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MineIcon(when (st.mark) { AmbientTrace.Mark.OK -> Phosphor.Check; AmbientTrace.Mark.FAILED -> Phosphor.Close; AmbientTrace.Mark.WAITING -> Phosphor.Clock; else -> Phosphor.CaretRight }, 11.dp, fg)
        Txt(label, MineType.Caption.w(600), fg)
    }
}

/* ============================ S48 Developer hub ============================ */

@Composable
fun S48Developer() {
    val dispatch = mineDispatch()
    val calls by DevLog.callsFlow.collectAsState()
    val events by DevLog.eventsFlow.collectAsState()
    SettingsPage("Developer tools", "Everything Mine does, as it happens. Kept in memory only while developer mode is on; keys and secrets are never shown.") {
        Section {
            NavRow("AI requests & responses", "${calls.size} recent") { dispatch(MineAction.Navigate(ScreenId.S49)) }
            NavRow("Jobs, reminders & memory changes", "${events.size} recent") { dispatch(MineAction.Navigate(ScreenId.S50)) }
            NavRow("Memory graph", "Every item and link, zoomable") { dispatch(MineAction.Navigate(ScreenId.S52)) }
            NavRow("Database", "Read-only tables and rows") { dispatch(MineAction.Navigate(ScreenId.S51)) }
            NavRow("Listening check", "What happened to each clip") { dispatch(MineAction.Navigate(ScreenId.S47)) }
            NavRow("Diagnostics", "Engine state and self-tests", divider = false) { dispatch(MineAction.Navigate(ScreenId.S30)) }
        }
        Section {
            ActionRow("Clear the logs", Phosphor.Trash, tint = Mine.Urgent, divider = false) { DevLog.clear() }
        }
    }
}

/* ============================ S49 AI calls ============================ */

@Composable
fun S49AiCalls() {
    val calls by DevLog.callsFlow.collectAsState()
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var job by rememberSaveable { mutableStateOf("all") }
    val jobs = remember(calls) { listOf("all") + calls.map { it.job.substringBefore(':') }.distinct() }
    SettingsPage("AI requests", "Exactly what was sent and what came back, newest first. Tap one to read it in full.") {
        if (jobs.size > 2) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            jobs.forEach { j -> FilterChip(j, j == job) { job = j } }
        }
        val shown = calls.filter { job == "all" || it.job.startsWith(job) }
        if (shown.isEmpty()) StatusCard("No requests yet", "Chat with Mine, tap ↑ on a message, or let listening run.", Tone.Neutral, Phosphor.Cpu)
        shown.forEach { c ->
            Spacer(Modifier.height(8.dp))
            GroupedSurface {
                Column(Modifier.fillMaxWidth().animateContentSize(MineMotion.gentle())) {
                    GroupRow(
                        title = "${c.job} · ${c.model ?: "default model"}",
                        detail = "${formatClock(c.startedAt)} · ${c.ms?.let { "${it} ms" } ?: "running"} · ${c.outcome}${c.error?.let { " · $it" } ?: ""}",
                        divider = open == c.id,
                        onClick = { open = if (open == c.id) null else c.id },
                        trailing = { MineIcon(if (open == c.id) Phosphor.CaretUp else Phosphor.CaretDown, 14.dp, Mine.Ink4) },
                    )
                    if (open == c.id) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Txt("Target: ${c.target}", MineType.Caption, Mine.Ink3)
                            CodeBlock("Request", DevLog.pretty(c.request), context)
                            if (c.reasoning.isNotBlank()) CodeBlock("Reasoning", c.reasoning, context)
                            CodeBlock("Response", c.response.ifBlank { "(empty)" }, context)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(title: String, body: String, context: Context) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(title, MineType.Caption.w(600), Mine.Ink2, Modifier.weight(1f))
            Pressable(onClick = {
                runCatching { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(title, body)) }
            }, feel = MineMotion.Press.Icon, label = "Copy $title", modifier = Modifier.size(32.dp)) { MineIcon(Phosphor.Copy, 13.dp, Mine.Ink3) }
        }
        SelectionContainer {
            Txt(
                body.take(40_000) + if (body.length > 40_000) "\n… (${body.length - 40_000} more characters; copy to read all)" else "",
                MineType.Caption.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), Mine.Ink2,
                Modifier.fillMaxWidth().background(Mine.Surface2, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(10.dp),
            )
        }
    }
}

@Composable
private fun FilterChip(label: String, on: Boolean, onClick: () -> Unit) {
    Pressable(
        onClick = onClick, feel = MineMotion.Press.Chip, label = label,
        modifier = Modifier.heightIn(min = 30.dp).background(if (on) Mine.Ink1 else Mine.Surface2, CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
    ) { Txt(label, MineType.Caption.w(600), if (on) Mine.Surface0 else Mine.Ink2) }
}

/* ============================ S50 Logs ============================ */

@Composable
fun S50DevLogs() {
    val events by DevLog.eventsFlow.collectAsState()
    var cat by rememberSaveable { mutableStateOf("all") }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    val cats = listOf("all", "memory", "reminder", "job", "ambient", "notification", "update")
    SettingsPage("Logs", "Memory changes, reminders armed and fired, background jobs and listening, newest first.") {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            cats.forEach { c -> FilterChip(c, c == cat) { cat = c } }
        }
        val shown = events.filter { cat == "all" || it.category == cat }
        if (shown.isEmpty()) StatusCard("Nothing logged yet", "Logs start when developer mode is on.", Tone.Neutral, Phosphor.Info)
        else GroupedSurface {
            shown.take(300).forEachIndexed { i, e ->
                Column(Modifier.fillMaxWidth().animateContentSize(MineMotion.gentle())) {
                    GroupRow(
                        title = e.message,
                        detail = "${formatClock(e.at)} · ${e.category}",
                        divider = i < shown.lastIndex,
                        onClick = if (e.detail != null) ({ open = if (open == e.id) null else e.id }) else null,
                    )
                    val detail = e.detail
                    if (open == e.id && detail != null) SelectionContainer {
                        Txt(detail, MineType.Caption.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), Mine.Ink3, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }
        }
    }
}

/* ============================ S51 Database ============================ */

@Composable
fun S51Database() {
    val dispatch = mineDispatch()
    val tables = mineSelect { it.platform.devTables }
    val table = mineSelect { it.platform.devTable }
    val rows = mineSelect { it.platform.devRows }
    val offset = mineSelect { it.platform.devOffset }
    LaunchedEffect(Unit) { dispatch(MineAction.LoadDbTables) }
    SettingsPage("Database", "Read-only. API keys, passwords and Wi-Fi details are masked.") {
        Section("Tables") {
            if (tables.isEmpty()) GroupRow("Loading…", divider = false)
            tables.forEachIndexed { i, (name, count) ->
                GroupRow(name, detail = if (count >= 0) "$count rows" else "unreadable", divider = i < tables.lastIndex,
                    onClick = { dispatch(MineAction.LoadDbRows(name, 0)) },
                    trailing = { if (name == table) MineIcon(Phosphor.Check, 14.dp, Mine.Accent) })
            }
        }
        if (table != null) {
            SectionHeader("$table · rows ${offset + 1}–${offset + rows.size}")
            rows.forEach { r ->
                Spacer(Modifier.height(8.dp))
                GroupedSurface {
                    SelectionContainer {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            r.forEach { (k, v) ->
                                Row {
                                    Txt(k, MineType.Caption.w(600), Mine.Ink3, Modifier.width(120.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Txt(v ?: "null", MineType.Caption, if (v == null) Mine.Ink4 else Mine.Ink1, maxLines = 6, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            Section {
                if (offset > 0) ActionRow("Previous 50", Phosphor.CaretLeft) { dispatch(MineAction.LoadDbRows(table, max(0, offset - 50))) }
                ActionRow("Next 50", Phosphor.CaretRight, enabled = rows.size == 50, divider = false) { dispatch(MineAction.LoadDbRows(table, offset + 50)) }
            }
        }
    }
}

/* ============================ S52 Memory graph ============================ */

private val TYPE_COLORS = mapOf(
    "task" to Color(0xFF60A5FA), "project" to Color(0xFFA78BFA), "goal" to Color(0xFFF472B6), "event" to Color(0xFFFBBF24),
    "commitment" to Color(0xFF34D399), "person" to Color(0xFFF97316), "place" to Color(0xFF22D3EE), "note" to Color(0xFF94A3B8),
    "habit" to Color(0xFF4ADE80),
)
private val EDGE_COLORS = mapOf(
    "part_of" to Color(0xFFA78BFA), "depends_on" to Color(0xFFF87171), "supports" to Color(0xFF34D399),
    "conflicts_with" to Color(0xFFEF4444), "elevates" to Color(0xFFFBBF24), "negates" to Color(0xFFFB7185),
    "supersedes" to Color(0xFF94A3B8), "involves" to Color(0xFFF97316), "at" to Color(0xFF22D3EE),
    "relates_to" to Color(0xFF64748B), "follow_up" to Color(0xFF60A5FA),
)

/** Force-directed layout, computed off the main thread a few steps per frame so it visibly settles. */
private class GraphLayout(val g: GraphUi) {
    val n = g.nodes.size
    val index = g.nodes.withIndex().associate { it.value.id to it.index }
    val x = FloatArray(n)
    val y = FloatArray(n)
    val degree = IntArray(n)
    private val edges = g.edges.mapNotNull { e -> val a = index[e.src]; val b = index[e.dst]; if (a == null || b == null) null else a to b }
    private var temp: Float
    private val k: Float

    init {
        val r = 60f * sqrt(n.toFloat().coerceAtLeast(1f))
        val rnd = java.util.Random(42)
        for (i in 0 until n) { val a = rnd.nextFloat() * 6.283f; val d = r * sqrt(rnd.nextFloat()); x[i] = kotlin.math.cos(a) * d; y[i] = kotlin.math.sin(a) * d }
        for ((a, b) in edges) { degree[a]++; degree[b]++ }
        k = 70f
        temp = r * 0.4f
    }

    /** One step. Returns false once it has cooled down. */
    fun step(): Boolean {
        if (temp < 0.6f) return false
        val dx = FloatArray(n); val dy = FloatArray(n)
        for (i in 0 until n) for (j in i + 1 until n) {
            val ex = x[i] - x[j]; val ey = y[i] - y[j]
            val d2 = max(ex * ex + ey * ey, 0.01f)
            val f = k * k / d2
            dx[i] += ex * f; dy[i] += ey * f; dx[j] -= ex * f; dy[j] -= ey * f
        }
        for ((a, b) in edges) {
            val ex = x[a] - x[b]; val ey = y[a] - y[b]
            val d = sqrt(ex * ex + ey * ey).coerceAtLeast(0.1f)
            val f = d / k
            dx[a] -= ex * f; dy[a] -= ey * f; dx[b] += ex * f; dy[b] += ey * f
        }
        for (i in 0 until n) {
            dx[i] -= x[i] * 0.02f; dy[i] -= y[i] * 0.02f // gentle pull to the middle keeps islands on screen
            val d = sqrt(dx[i] * dx[i] + dy[i] * dy[i]).coerceAtLeast(0.01f)
            val m = min(d, temp)
            x[i] += dx[i] / d * m; y[i] += dy[i] / d * m
        }
        temp *= 0.97f
        return true
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun S52Graph() {
    val dispatch = mineDispatch()
    val g = mineSelect { it.platform.graph }
    LaunchedEffect(Unit) { dispatch(MineAction.LoadGraph) }
    var hidden by remember { mutableStateOf(setOf<String>()) }
    var showClosed by rememberSaveable { mutableStateOf(true) }
    var selected by remember { mutableStateOf<String?>(null) }
    var scale by remember { mutableFloatStateOf(0.8f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var tick by remember { mutableIntStateOf(0) }
    val layout = remember(g.loadedAt) { GraphLayout(g) }
    val measurer = rememberTextMeasurer()

    LaunchedEffect(layout) {
        withContext(Dispatchers.Default) {
            while (isActive) {
                var more = false
                repeat(3) { more = layout.step() }
                tick++
                if (!more) break
                delay(16)
            }
        }
    }
    val closed = setOf("done", "cancelled", "archived", "superseded", "expired")
    Column(Modifier.fillMaxSize().background(Mine.Canvas).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pressable(onClick = { dispatch(MineAction.GoBack) }, feel = MineMotion.Press.Icon, label = "Back", modifier = Modifier.size(40.dp)) {
                MineIcon(Phosphor.CaretLeft, 20.dp, Mine.Ink1)
            }
            Column(Modifier.weight(1f)) {
                Txt("Memory graph", MineType.Headline, Mine.Ink1)
                Txt("${g.nodes.size} items · ${g.edges.size} links · pinch to zoom, drag to move, tap an item", MineType.Caption, Mine.Ink3)
            }
            Pressable(onClick = { dispatch(MineAction.LoadGraph) }, feel = MineMotion.Press.Icon, label = "Reload", modifier = Modifier.size(40.dp)) {
                MineIcon(Phosphor.Refresh, 16.dp, Mine.Ink2)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(if (showClosed) "closed shown" else "closed hidden", showClosed) { showClosed = !showClosed }
            EDGE_COLORS.forEach { (type, color) ->
                val on = type !in hidden
                Row(
                    Modifier.background(if (on) color.copy(alpha = 0.18f) else Mine.Surface2, CircleShape)
                        .pointerInput(type) { detectTapGestures { hidden = if (on) hidden + type else hidden - type } }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(8.dp).background(if (on) color else Mine.Ink4, CircleShape))
                    Txt(type.replace('_', ' '), MineType.Caption.w(600), if (on) Mine.Ink1 else Mine.Ink4)
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (g.nodes.isEmpty()) {
                Txt(if (g.loadedAt == 0L) "Loading…" else "No items yet. Talk to Mine about your plans and they'll appear here.",
                    MineType.Footnote, Mine.Ink3, Modifier.align(Alignment.Center).padding(32.dp))
            }
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(layout) {
                        detectTransformGestures { _, p, z, _ ->
                            scale = (scale * z).coerceIn(0.15f, 4f)
                            pan += p
                        }
                    }
                    .pointerInput(layout, scale, pan) {
                        detectTapGestures { tap ->
                            val cx = size.width / 2f + pan.x; val cy = size.height / 2f + pan.y
                            val wx = (tap.x - cx) / scale; val wy = (tap.y - cy) / scale
                            var best: Int? = null; var bestD = (28f / scale) * (28f / scale)
                            for (i in 0 until layout.n) {
                                val d = (layout.x[i] - wx) * (layout.x[i] - wx) + (layout.y[i] - wy) * (layout.y[i] - wy)
                                if (d < bestD) { bestD = d; best = i }
                            }
                            selected = best?.let { g.nodes[it].id }
                        }
                    },
            ) {
                @Suppress("UNUSED_EXPRESSION") tick
                val cx = size.width / 2f + pan.x; val cy = size.height / 2f + pan.y
                val sel = selected
                val neighbours = if (sel == null) emptySet() else g.edges.filter { it.src == sel || it.dst == sel }.flatMap { listOf(it.src, it.dst) }.toSet()
                withTransform({ translate(cx, cy); scale(scale, scale, Offset.Zero) }) {
                    for (e in g.edges) {
                        if (e.type in hidden) continue
                        val a = layout.index[e.src] ?: continue; val b = layout.index[e.dst] ?: continue
                        val na = g.nodes[a]; val nb = g.nodes[b]
                        if (!showClosed && (na.status in closed || nb.status in closed)) continue
                        val faded = sel != null && e.src != sel && e.dst != sel
                        val col = (EDGE_COLORS[e.type] ?: Color.Gray).copy(alpha = if (faded) 0.12f else 0.7f)
                        val p1 = Offset(layout.x[a], layout.y[a]); val p2 = Offset(layout.x[b], layout.y[b])
                        drawLine(col, p1, p2, strokeWidth = 1.6f / scale.coerceAtLeast(0.5f))
                        // Direction: a dot two thirds of the way to the target.
                        drawCircle(col, radius = 2.6f / scale.coerceAtLeast(0.5f), center = p1 + (p2 - p1) * 0.66f)
                    }
                    for (i in 0 until layout.n) {
                        val nd = g.nodes[i]
                        val isClosed = nd.status in closed
                        if (!showClosed && isClosed) continue
                        val faded = sel != null && nd.id != sel && nd.id !in neighbours
                        val base = TYPE_COLORS[nd.type] ?: Color(0xFF94A3B8)
                        val r = 7f + min(layout.degree[i], 10) * 1.4f
                        val c = Offset(layout.x[i], layout.y[i])
                        drawCircle(base.copy(alpha = when { faded -> 0.15f; isClosed -> 0.35f; else -> 0.95f }), radius = r, center = c)
                        if (nd.id == sel) drawCircle(Color.White, radius = r + 4f, center = c, style = Stroke(2f / scale))
                    }
                }
                // Labels in screen space (sharp at any zoom), only when they'd be readable.
                if (scale >= 0.55f || sel != null) {
                    var drawn = 0
                    for (i in 0 until layout.n) {
                        val nd = g.nodes[i]
                        if (!showClosed && nd.status in closed) continue
                        if (sel != null && nd.id != sel && nd.id !in neighbours && scale < 0.55f) continue
                        val sx = cx + layout.x[i] * scale; val sy = cy + layout.y[i] * scale
                        if (sx < -50 || sy < -20 || sx > size.width + 50 || sy > size.height + 20) continue
                        if (drawn++ > 160) break
                        val layoutRes = measurer.measure(nd.title.take(28), TextStyle(fontSize = 10.sp, color = Color.White.copy(alpha = 0.85f)))
                        drawText(layoutRes, topLeft = Offset(sx - layoutRes.size.width / 2f, sy + 10f * scale + 6f))
                    }
                }
            }
        }
        val sel = selected?.let { id -> g.nodes.firstOrNull { it.id == id } }
        if (sel != null) {
            val out = g.edges.filter { it.src == sel.id }.mapNotNull { e -> g.nodes.firstOrNull { it.id == e.dst }?.let { "→ ${e.type.replace('_', ' ')} · ${it.title}" } }
            val inc = g.edges.filter { it.dst == sel.id }.mapNotNull { e -> g.nodes.firstOrNull { it.id == e.src }?.let { "← ${e.type.replace('_', ' ')} · ${it.title}" } }
            Column(
                Modifier.fillMaxWidth().heightIn(max = 260.dp).background(Mine.Surface1).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(TYPE_COLORS[sel.type] ?: Color.Gray, CircleShape))
                    Txt("  ${sel.title}", MineType.Callout.w(600), Mine.Ink1, Modifier.weight(1f))
                    Pressable(onClick = { selected = null }, feel = MineMotion.Press.Icon, label = "Close", modifier = Modifier.size(32.dp)) { MineIcon(Phosphor.Close, 14.dp, Mine.Ink3) }
                }
                Txt("${sel.type} · ${sel.status.replace('_', ' ')}", MineType.Caption, Mine.Ink3)
                sel.body?.takeIf { it.isNotBlank() }?.let { Txt(it, MineType.Footnote, Mine.Ink2) }
                (out + inc).forEach { Txt(it, MineType.Caption, Mine.Ink2) }
                if (out.isEmpty() && inc.isEmpty()) Txt("No links yet.", MineType.Caption, Mine.Ink4)
            }
        }
    }
}
