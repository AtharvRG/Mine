// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.mine.companion.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.anchor.core.ui.MessageOrigin
import com.mine.companion.store.ChatMessage
import com.mine.companion.store.Sender
import com.mine.companion.ui.icons.MineIcon
import com.mine.companion.ui.icons.Phosphor
import androidx.compose.ui.graphics.vector.ImageVector
import com.mine.companion.ui.primitives.Fx
import com.mine.companion.ui.primitives.Presence
import com.mine.companion.ui.primitives.tap
import com.mine.companion.ui.theme.Haptics
import com.mine.companion.ui.theme.Hex
import com.mine.companion.ui.theme.MineMotion
import com.mine.companion.ui.theme.Txt
import com.mine.companion.ui.theme.mineText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/* ======================================================================== */
/* Where a message came from                                                */
/* ======================================================================== */

internal fun originGlyph(icon: MessageOrigin.Icon?): ImageVector = when (icon) {
    MessageOrigin.Icon.SUNRISE -> Phosphor.Sunrise
    MessageOrigin.Icon.SUN -> Phosphor.Sun
    MessageOrigin.Icon.SUNSET -> Phosphor.Sunset
    MessageOrigin.Icon.MOON -> Phosphor.MoonStars
    MessageOrigin.Icon.BELL -> Phosphor.Bell
    MessageOrigin.Icon.BELL_OFF -> Phosphor.BellOff
    MessageOrigin.Icon.PHONE -> Phosphor.Phone
    MessageOrigin.Icon.MAP_PIN -> Phosphor.MapPin
    MessageOrigin.Icon.HOME -> Phosphor.Home
    MessageOrigin.Icon.TARGET -> Phosphor.Target
    MessageOrigin.Icon.CLOCK -> Phosphor.Clock
    MessageOrigin.Icon.COFFEE -> Phosphor.Coffee
    MessageOrigin.Icon.MIC -> Phosphor.Mic
    MessageOrigin.Icon.MESSAGE -> Phosphor.Chat
    MessageOrigin.Icon.ZAP -> Phosphor.Lightning
    MessageOrigin.Icon.LINK -> Phosphor.History
    MessageOrigin.Icon.SPARKLES, null -> Phosphor.Sparkle
}

/** Accent per origin: warm for the day's rhythm, cool for everything Mine noticed. */
internal fun originTint(icon: MessageOrigin.Icon?): Color = when (icon) {
    MessageOrigin.Icon.SUNRISE, MessageOrigin.Icon.SUN, MessageOrigin.Icon.SUNSET, MessageOrigin.Icon.COFFEE -> Hex.Gold
    MessageOrigin.Icon.MOON -> Hex.Sky.copy(alpha = 0.85f)
    else -> Hex.Sky
}

/** The small titled line above a message Mine wrote on its own ("Morning briefing"). */
@Composable
internal fun OriginHeader(title: String, icon: MessageOrigin.Icon?) {
    val tint = originTint(icon)
    Row(
        Modifier
            .background(tint.copy(alpha = 0.08f), CircleShape)
            .border(1.dp, tint.copy(alpha = 0.14f), CircleShape)
            .padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)
            .semantics { contentDescription = title },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MineIcon(originGlyph(icon), 11.dp, tint)
        Txt(title, mineText(11.5f, 600, tracking = 0.01f), tint)
    }
}

/** The quiet tag under a user message that wasn't typed ("Voice", "Call note"), and "Edited". */
@Composable
internal fun UserMessageTags(originTitle: String?, originIcon: MessageOrigin.Icon?, edited: Boolean) {
    if (originTitle == null && !edited) return
    Row(
        Modifier.padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (originTitle != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MineIcon(originGlyph(originIcon), 10.dp, Hex.Mute)
                Txt(originTitle, mineText(11f, 500), Hex.Mute)
            }
        }
        if (edited) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MineIcon(Phosphor.Pencil, 10.dp, Hex.Mute)
                Txt("Edited", mineText(11f, 500), Hex.Mute)
            }
        }
    }
}

/* ======================================================================== */
/* Continued from yesterday                                                 */
/* ======================================================================== */

/**
 * The end of yesterday's conversation, at the top of a new day that carried straight on from
 * it. Collapsed to the last exchange; tap to see the few lines before.
 */
@Composable
internal fun BridgeCard(lines: List<ChatMessage>) {
    if (lines.isEmpty()) return
    var open by rememberSaveable(lines.firstOrNull()?.id) { mutableStateOf(false) }
    val shown = if (open) lines else lines.takeLast(2)
    Presence(visible = true, initial = Fx(alpha = 0f, y = 6.dp, blur = 4.dp), enter = tween(320, easing = MineMotion.EaseOutQuint)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White.copy(alpha = 0.035f))
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(18.dp))
                .tap { open = !open }
                .semantics { contentDescription = if (open) "Continued from yesterday. Tap to fold." else "Continued from yesterday. Tap to see more." }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MineIcon(Phosphor.History, 12.dp, Hex.Mute)
                Txt("Continued from yesterday", mineText(11.5f, 600, tracking = 0.01f), Hex.Mute, Modifier.weight(1f))
                if (lines.size > 2) MineIcon(if (open) Phosphor.CaretUp else Phosphor.CaretDown, 12.dp, Hex.Mute)
            }
            shown.forEach { m ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .size(4.dp)
                            .background(if (m.sender == Sender.user) Hex.Gold.copy(alpha = 0.7f) else Hex.Sky.copy(alpha = 0.7f), CircleShape),
                    )
                    Txt(
                        (if (m.sender == Sender.user) "You: " else "Mine: ") + m.text.replace('\n', ' '),
                        mineText(12.5f, lineHeight = 1.5f), Hex.Bone.copy(alpha = 0.62f),
                        Modifier.weight(1f), maxLines = if (open) 4 else 2,
                    )
                }
            }
        }
    }
}

/* ======================================================================== */
/* Editing a sent message                                                   */
/* ======================================================================== */

/** Above the composer while a message is being edited: what happens, and Cancel. */
@Composable
internal fun EditBar(original: String, laterTurns: Int, onCancel: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Hex.ChatBg)
            .padding(start = 20.dp, end = 20.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.05f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(3.dp).height(52.dp).background(Hex.Gold))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MineIcon(Phosphor.Pencil, 11.dp, Hex.Gold)
                    Txt("Editing your message", mineText(11.5f, 600), Hex.Gold)
                }
                Txt(
                    when {
                        laterTurns == 0 -> "Mine will answer the new version."
                        laterTurns <= com.anchor.core.ui.ChatEdits.LATER_TURNS_TO_REWIND ->
                            "The $laterTurns message${if (laterTurns == 1) "" else "s"} after it will be removed."
                        else -> "Only its reply is redone; the rest of the chat stays."
                    },
                    mineText(12f), Hex.Bone.copy(alpha = 0.7f), maxLines = 1,
                )
                Txt(original.replace('\n', ' '), mineText(11.5f), Hex.Mute, maxLines = 1)
            }
            Box(Modifier.size(36.dp).tap(onClick = onCancel).semantics { contentDescription = "Cancel edit" }, contentAlignment = Alignment.Center) {
                MineIcon(Phosphor.Close, 14.dp, Hex.Mute)
            }
        }
    }
}

/* ======================================================================== */
/* Pulling through to the next or previous day                              */
/* ======================================================================== */

/**
 * Over-pull past the top or bottom of a day's chat, with resistance, to reach the day before or
 * after (like pulling past the last chat in Telegram). The list follows the finger at a fraction
 * of its travel, a hint names the day, a detent tick marks the point of no return, and letting go
 * past it moves there. Short of it, everything springs back.
 */
@Stable
internal class DayPullState(
    private val scope: CoroutineScope,
    private val thresholdPx: Float,
    private val haptics: Haptics?,
) {
    /** Visual offset of the list: positive pulls down (towards the older day). */
    val offset = Animatable(0f)
    private var raw by mutableFloatStateOf(0f)
    private var armed = false

    var canOlder: Boolean = false
    var canNewer: Boolean = false
    var onOlder: () -> Unit = {}
    var onNewer: () -> Unit = {}

    /** 0..1 for the hint; sign says which way. */
    val progress: Float get() = (offset.value / thresholdPx).coerceIn(-1.2f, 1.2f)
    val active: Boolean get() = abs(offset.value) > 1f

    /** Resistance curve: easy at first, then increasingly stiff. */
    private fun resist(d: Float): Float {
        val limit = thresholdPx * 1.6f
        return limit * (1f - 1f / (abs(d) / limit + 1f)) * sign(d)
    }

    /** Feeds leftover drag. Returns how much of [dy] was used. */
    fun drag(dy: Float): Float {
        if (dy == 0f) return 0f
        val next = raw + dy
        // Only pull in a direction that has a day to go to; never across zero by accident.
        if ((next > 0f && !canOlder) || (next < 0f && !canNewer)) {
            if (raw != 0f) { raw = 0f; scope.launch { offset.snapTo(0f) } }
            return 0f
        }
        raw = next
        val v = resist(raw)
        scope.launch { offset.snapTo(v) }
        val past = abs(v) >= thresholdPx
        if (past != armed) {
            armed = past
            if (past) haptics?.detent()
        }
        return dy
    }

    /** Finger lifted. True when it moved to another day. */
    fun release(): Boolean {
        val wasArmed = armed
        val dir = offset.value.sign
        raw = 0f
        armed = false
        scope.launch { offset.animateTo(0f, MineMotion.gentle()) }
        if (!wasArmed) return false
        if (dir > 0f) onOlder() else onNewer()
        return true
    }

    /** Nested-scroll hook for a list: only leftovers the list couldn't use pull the day. */
    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // While pulled, scrolling back first unwinds the pull.
            if (source != NestedScrollSource.UserInput || raw == 0f) return Offset.Zero
            val y = available.y
            if (raw > 0f && y < 0f || raw < 0f && y > 0f) {
                val use = if (abs(y) > abs(raw)) -raw else y
                drag(use)
                return Offset(0f, use)
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            return Offset(0f, drag(available.y))
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (raw == 0f && !active) return Velocity.Zero
            release()
            return available
        }
    }
}

@Composable
internal fun rememberDayPullState(haptics: Haptics?): DayPullState {
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { 92.dp.toPx() }
    return remember(scope, threshold) { DayPullState(scope, threshold, haptics) }
}

/**
 * The hint that grows in as the day is pulled: "Pull for Thu, 7 May", turning into "Release" at
 * the detent. [atTop] places it above the list (older day) or below it (newer day).
 */
@Composable
internal fun DayPullHint(state: DayPullState, atTop: Boolean, label: String?) {
    if (label == null) return
    val p = state.progress
    val mine = if (atTop) p > 0f else p < 0f
    val amount = if (mine) abs(p).coerceAtMost(1f) else 0f
    val ready = mine && abs(p) >= 1f
    val shown by animateFloatAsState(amount, tween(90), label = "dayHint")
    if (shown <= 0.01f) return
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .graphicsLayer {
                    alpha = shown
                    val s = 0.92f + 0.08f * shown
                    scaleX = s
                    scaleY = s
                    translationY = (if (atTop) -1f else 1f) * (1f - shown) * 12.dp.toPx()
                }
                .background(if (ready) Hex.Bone.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = if (ready) 0.16f else 0.07f), CircleShape)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MineIcon(if (atTop) Phosphor.CaretUp else Phosphor.CaretDown, 12.dp, if (ready) Hex.Bone else Hex.Mute)
            Txt(if (ready) "Release for $label" else "Pull for $label", mineText(12f, 500), if (ready) Hex.Bone else Hex.Mute)
        }
    }
}
