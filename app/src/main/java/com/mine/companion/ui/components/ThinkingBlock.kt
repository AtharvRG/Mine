// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.mine.companion.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anchor.core.ui.ThinkStep
import com.anchor.core.ui.ThinkingTrace
import com.mine.companion.ui.icons.MineIcon
import com.mine.companion.ui.icons.Phosphor
import com.mine.companion.ui.primitives.Pressable
import com.mine.companion.ui.theme.LocalReducedMotion
import com.mine.companion.ui.theme.Mine
import com.mine.companion.ui.theme.MineMotion
import com.mine.companion.ui.theme.MineType
import com.mine.companion.ui.theme.Txt
import com.mine.companion.ui.theme.w

/**
 * Mine's thinking, above its reply.
 *
 * While working: a shimmering label ("Thinking", "Searching the web", "Checking your memory")
 * with a one-line peek at the newest reasoning, and the steps as they happen.
 * Done: one line, "Thought for 6s · searched 3 sites", with the last reasoning line as a peek;
 * tap to open the full reasoning and every step (web searches list the sites read).
 *
 * The shimmer is drawn in the draw phase only (no recomposition per frame) and stops under
 * reduced motion, so it costs next to nothing even in battery saver.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThinkingBlock(trace: ThinkingTrace, live: Boolean, key: String) {
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val lastStep = trace.steps.lastOrNull()
    val label = when {
        live && trace.text.isBlank() && lastStep?.kind == "web" -> "Searching the web"
        live && trace.text.isBlank() && lastStep?.kind == "memory" -> "Checking your memory"
        live -> "Thinking"
        trace.text.isBlank() -> "Worked for ${trace.seconds ?: 1}s"
        else -> "Thought for ${trace.seconds ?: 1}s"
    }
    val summary = remember(trace) {
        val sites = trace.steps.flatMap { it.sites }.distinct()
        listOfNotNull(
            sites.size.takeIf { it > 0 }?.let { if (it == 1) "read 1 site" else "read $it sites" },
            trace.steps.count { it.kind == "save" || it.kind == "link" }.takeIf { it > 0 }?.let { if (it == 1) "1 change" else "$it changes" },
        ).joinToString(" · ")
    }
    val peek = remember(trace.text) { lastLine(trace.text) }

    Column(
        Modifier
            .fillMaxWidth()
            .animateContentSize(MineMotion.gentle())
            .semantics { contentDescription = if (live) "Mine is thinking" else "$label. Tap to ${if (open) "hide" else "show"} the reasoning" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Pressable(
            onClick = { if (!live) open = !open },
            enabled = !live,
            disabledAlpha = 1f,
            feel = MineMotion.Press.Card,
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.heightIn(min = 28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MineIcon(if (lastStep?.kind == "web" && live) Phosphor.Globe else Phosphor.Sparkle, 12.dp, Mine.Ink3)
                ShimmerText(label, active = live)
                if (!live && summary.isNotBlank()) Txt("· $summary", MineType.Caption, Mine.Ink4, maxLines = 1)
                if (!live) MineIcon(if (open) Phosphor.CaretUp else Phosphor.CaretDown, 12.dp, Mine.Ink4)
            }
        }
        if (!open && peek != null) {
            Txt(peek, MineType.Caption, Mine.Ink4, Modifier.padding(start = 18.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (live || open) {
            if (trace.steps.isNotEmpty()) {
                Column(Modifier.padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    trace.steps.forEach { StepRow(it) }
                }
            }
            if (open && trace.text.isNotBlank()) {
                Row(Modifier.padding(start = 18.dp, top = 2.dp)) {
                    Box(Modifier.width(2.dp).heightIn(min = 16.dp).background(Mine.Hairline, CircleShape))
                    Txt(trace.text, MineType.Footnote, Mine.Ink3, Modifier.padding(start = 10.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepRow(step: ThinkStep) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MineIcon(
                when (step.kind) {
                    "web" -> Phosphor.Globe
                    "memory" -> Phosphor.Brain
                    "link" -> Phosphor.Link
                    "wakeup" -> Phosphor.Alarm
                    "note" -> Phosphor.Notebook
                    else -> Phosphor.Check
                },
                11.dp, Mine.Ink4,
            )
            Txt(step.label, MineType.Caption.w(500), Mine.Ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            step.detail?.takeIf { it.isNotBlank() }?.let {
                Txt("“$it”", MineType.Caption, Mine.Ink4, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (step.sites.isNotEmpty()) {
            FlowRow(Modifier.padding(start = 17.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                step.sites.forEach { site ->
                    Txt(
                        site, MineType.Caption, Mine.Ink3,
                        Modifier.background(Color.White.copy(alpha = 0.05f), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** A label with a soft highlight sweeping across it, ChatGPT-style. Draw-phase only. */
@Composable
private fun ShimmerText(text: String, active: Boolean) {
    val reduce = LocalReducedMotion.current
    if (!active || reduce) {
        Txt(text, MineType.Footnote.w(500), if (active) Mine.Ink2 else Mine.Ink3)
        return
    }
    val t = rememberInfiniteTransition(label = "shimmer")
    val sweep = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1_400, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    val highlight = Mine.Ink1
    val shimmerColors = remember(highlight) { listOf(Color.Transparent, highlight, Color.Transparent) }
    Txt(
        text, MineType.Footnote.w(500), Mine.Ink4,
        Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val band = size.width * 0.55f
                val x = -band + (size.width + band * 2f) * sweep.value
                drawRect(
                    Brush.linearGradient(
                        shimmerColors,
                        start = Offset(x - band, 0f), end = Offset(x + band, 0f),
                    ),
                    blendMode = BlendMode.SrcAtop,
                )
            },
    )
}

private fun lastLine(text: String): String? =
    text.trim().lines().map { it.trim() }.lastOrNull { it.isNotEmpty() }?.take(160)
