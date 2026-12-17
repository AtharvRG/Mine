// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.mine.companion.ui.components

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.mine.companion.store.AmbiguityPrompt
import com.mine.companion.store.DeterministicReceipt
import com.mine.companion.store.MineAction
import com.mine.companion.store.ModalId
import com.mine.companion.store.ReceiptActionType
import com.mine.companion.store.mineDispatch
import com.mine.companion.ui.icons.MineIcon
import com.mine.companion.ui.icons.Phosphor
import androidx.compose.ui.graphics.vector.ImageVector
import com.mine.companion.ui.primitives.Fx
import com.mine.companion.ui.primitives.Presence
import com.mine.companion.ui.primitives.Pressable
import com.mine.companion.ui.theme.HapticKind
import com.mine.companion.ui.theme.Mine
import com.mine.companion.ui.theme.MineMotion
import com.mine.companion.ui.theme.MineType
import com.mine.companion.ui.theme.Shapes
import com.mine.companion.ui.theme.Txt
import com.mine.companion.ui.theme.matCard
import com.mine.companion.ui.theme.matRaised
import com.mine.companion.ui.theme.rememberHaptics
import com.mine.companion.ui.theme.specular
import com.mine.companion.ui.theme.w

private val ClarifyPrefix = Regex("^Clarify:\\s*")

/**
 * components/chat/ProposalRow.tsx — Resolution.Ambiguous → Proposal → ChatItem.ProposalRow.
 * Choosing an option morphs that chip into the confirmed state (shared bounds in a
 * LookaheadScope, spring.snappy) and the other options fold away. One tap, no dialog.
 */
@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)
@Composable
fun ProposalRow(messageId: String, prompt: AmbiguityPrompt) {
    val dispatch = mineDispatch()
    val haptics = rememberHaptics()
    val resolved = prompt.options.find { it.id == prompt.resolvedOptionId }
    val transform = BoundsTransform { _, _ -> MineMotion.snappy(Rect.VisibilityThreshold) }

    LookaheadScope {
        Column(
            Modifier
                .fillMaxWidth()
                .animateBounds(this, boundsTransform = transform),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Txt(
                if (resolved != null) "You chose" else prompt.question.replace(ClarifyPrefix, ""),
                MineType.Caption.w(500), Mine.Ink3,
                Modifier.animateBounds(this@LookaheadScope, boundsTransform = transform),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                prompt.options.forEach { opt ->
                    val chosen = opt.id == prompt.resolvedOptionId
                    if (resolved != null && !chosen) return@forEach
                    Pressable(
                        onClick = {
                            haptics.confirm()
                            dispatch(MineAction.ResolveAmbiguity(messageId, opt.id))
                        },
                        enabled = resolved == null,
                        disabledAlpha = 1f,
                        feel = MineMotion.Press.Chip,
                        modifier = Modifier
                            .animateBounds(this@LookaheadScope, boundsTransform = transform)
                            .height(40.dp)
                            .then(
                                if (chosen) Modifier.background(Mine.Ink1, Shapes.R14)
                                else Modifier.matRaised(Shapes.R14).specular(Shapes.R14),
                            )
                            .padding(horizontal = 16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (chosen) MineIcon(Phosphor.CheckBold, 14.dp, Mine.Surface0)
                            Txt(opt.label, MineType.Footnote.w(500), if (chosen) Mine.Surface0 else Mine.Ink1)
                        }
                    }
                }
            }
        }
    }
}

private fun receiptIcon(t: ReceiptActionType): ImageVector = when (t) {
    ReceiptActionType.reschedule -> Phosphor.Calendar
    ReceiptActionType.note_update -> Phosphor.Notebook
    ReceiptActionType.reminder_add -> Phosphor.Alarm
    ReceiptActionType.wakeup_armed -> Phosphor.Alarm
    ReceiptActionType.ambiguity_resolved -> Phosphor.Merge
    ReceiptActionType.created -> Phosphor.Plus
    ReceiptActionType.completed -> Phosphor.Check
    ReceiptActionType.removed -> Phosphor.Trash
    ReceiptActionType.memory -> Phosphor.Brain
    ReceiptActionType.error -> Phosphor.Warning
    ReceiptActionType.link -> Phosphor.Link
    ReceiptActionType.project -> Phosphor.Sparkle
}

/**
 * components/chat/ReceiptChip.tsx — proof that Mine did something (engine ReceiptState).
 * Reads like a sentence; Undo only while not undone; an undone receipt collapses to a
 * struck-through line instead of disappearing, so history stays honest.
 *
 * When other open items depend on this one (sub-tasks, follow-ups), Undo first asks:
 * remove only this (their links go), remove them too, or keep everything.
 */
@Composable
fun ReceiptChip(messageId: String, receipt: DeterministicReceipt) {
    val dispatch = mineDispatch()
    val undone = receipt.undone == true
    val tone = if (receipt.isError) Mine.Urgent else Mine.Settled
    var asking by remember(receipt.id) { mutableStateOf(false) }
    Presence(visible = true, initial = Fx(alpha = 0f, y = 4.dp), enter = MineMotion.gentle()) {
        Column(
            Modifier
                .fillMaxWidth()
                .animateContentSize(MineMotion.gentle())
                .then(if (undone) Modifier else Modifier.matCard(Shapes.R14)),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .size(24.dp)
                        .then(if (undone) Modifier else Modifier.background(tone.copy(alpha = 0.14f), Shapes.R8)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (receipt.pending) Spinner(13.dp, Mine.Ink3)
                    else MineIcon(
                        if (undone) Phosphor.Check else receiptIcon(receipt.actionType),
                        14.dp, if (undone) Mine.Ink4 else tone,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Txt(
                        receipt.text, MineType.Footnote, if (undone) Mine.Ink4 else Mine.Ink2,
                        decoration = if (undone) TextDecoration.LineThrough else null,
                    )
                    val detail = receipt.detail
                    if (!undone && detail != null) Txt(detail, MineType.Caption, Mine.Ink4, maxLines = 1)
                }
                Presence(
                    visible = !undone && !asking && (receipt.undoToken != null || receipt.linkedNoteId != null),
                    initial = Fx(alpha = 0f, scale = 0.9f),
                    enter = MineMotion.snappy(),
                    animateOnFirst = false,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val note = receipt.linkedNoteId
                        if (note != null) {
                            Pressable(
                                onClick = { dispatch(MineAction.OpenModal(ModalId.M07, noteId = note)) },
                                modifier = Modifier.height(32.dp).padding(horizontal = 10.dp),
                            ) { Txt("Open", MineType.Caption.w(500), Mine.Ink2) }
                        }
                        if (receipt.undoToken != null) Pressable(
                            onClick = {
                                if (receipt.dependents.isNotEmpty()) asking = true
                                else dispatch(MineAction.UndoReceipt(messageId, receipt.id))
                            },
                            haptics = HapticKind.Tick,
                            modifier = Modifier
                                .height(32.dp)
                                .background(Color.White.copy(alpha = 0.06f), Shapes.R10)
                                .padding(horizontal = 10.dp),
                        ) { Txt("Undo", MineType.Caption.w(600), Mine.Ink1) }
                    }
                }
            }
            if (asking && !undone) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 46.dp, end = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val names = receipt.dependents.take(3).joinToString(", ") { "“$it”" } +
                        if (receipt.dependents.size > 3) " and ${receipt.dependents.size - 3} more" else ""
                    Txt(
                        (if (receipt.dependents.size == 1) "$names depends on this." else "$names depend on this."),
                        MineType.Caption, Mine.Accent,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CardButton("Undo only this", primary = false) { asking = false; dispatch(MineAction.UndoReceipt(messageId, receipt.id)) }
                        CardButton("Undo with them", primary = true) { asking = false; dispatch(MineAction.UndoReceipt(messageId, receipt.id, cascade = true)) }
                        CardButton("Keep", primary = false) { asking = false }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardButton(label: String, primary: Boolean, onClick: () -> Unit) {
    Pressable(
        onClick = onClick,
        haptics = HapticKind.Tick,
        feel = MineMotion.Press.Chip,
        modifier = Modifier
            .height(32.dp)
            .background(if (primary) Mine.Ink1 else Color.White.copy(alpha = 0.06f), Shapes.R10)
            .padding(horizontal = 12.dp),
    ) { Txt(label, MineType.Caption.w(600), if (primary) Mine.Surface0 else Mine.Ink1) }
}

/** A small rotating arc; cheap (one draw call), and still under reduced motion it just sits still. */
@Composable
fun Spinner(diameter: androidx.compose.ui.unit.Dp, color: Color) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "spin")
    val angle = t.animateFloat(
        0f, 360f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)),
        label = "spin-angle",
    )
    androidx.compose.foundation.Canvas(Modifier.size(diameter)) {
        val stroke = diameter.toPx() * 0.14f
        rotate(angle.value) {
            drawArc(color, 0f, 270f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    }
}

/**
 * One card per message for everything Mine changed because of it. A single change shows as its
 * receipt. Two or more fold into one line ("3 changes · New project: Budget app +2") that opens
 * the Changes sheet, where each one can be undone (or all of them). Errors and the ↑ "reading…"
 * line stay visible on their own.
 */
@Composable
fun ChangeCard(messageId: String, receipts: List<DeterministicReceipt>) {
    val dispatch = mineDispatch()
    val loose = receipts.filter { it.isError || it.pending }
    val changes = receipts.filter { !it.isError && !it.pending }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        loose.forEach { r -> androidx.compose.runtime.key(r.id) { ReceiptChip(messageId, r) } }
        when {
            changes.size == 1 -> ReceiptChip(messageId, changes.first())
            changes.size > 1 -> {
                val live = changes.count { it.undone != true }
                val first = changes.firstOrNull { it.undone != true } ?: changes.first()
                Pressable(
                    onClick = { dispatch(MineAction.OpenChanges(messageId)) },
                    feel = MineMotion.Press.Card,
                    haptics = HapticKind.Tick,
                    label = "${changes.size} changes. Open to review or undo.",
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).matCard(Shapes.R14),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.size(24.dp).background(Mine.Settled.copy(alpha = 0.14f), Shapes.R8), contentAlignment = Alignment.Center) {
                            MineIcon(receiptIcon(first.actionType), 14.dp, Mine.Settled)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Txt(
                                if (live == changes.size) "${changes.size} changes" else "${changes.size} changes · ${changes.size - live} undone",
                                MineType.Footnote.w(600), Mine.Ink1,
                            )
                            Txt("${first.text}${if (changes.size > 1) "  +${changes.size - 1}" else ""}", MineType.Caption, Mine.Ink3, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        MineIcon(Phosphor.CaretRight, 16.dp, Mine.Ink4)
                    }
                }
            }
        }
    }
}

/** The Changes sheet: every change from one message, each undoable, plus Undo all. */
@Composable
fun ChangesSheet(messageId: String) {
    val dispatch = mineDispatch()
    val receipts = com.mine.companion.store.mineSelect { st ->
        (st.todayMessages.firstOrNull { it.id == messageId }
            ?: st.pastDayMessages.values.asSequence().flatten().firstOrNull { it.id == messageId })?.receipts.orEmpty()
    }.filter { !it.isError && !it.pending }
    var confirmAll by remember(messageId) { mutableStateOf(false) }
    val undoable = receipts.filter { it.undone != true && it.undoToken != null }
    val anyDependents = undoable.any { it.dependents.isNotEmpty() }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Txt(
            "What Mine saved or changed from this message. Undo any of it; links go with the items they join.",
            MineType.Footnote, Mine.Ink3, Modifier.padding(bottom = 4.dp),
        )
        if (receipts.isEmpty()) Txt("Nothing here any more.", MineType.Footnote, Mine.Ink3)
        receipts.forEach { r -> androidx.compose.runtime.key(r.id) { ReceiptChip(messageId, r) } }
        if (undoable.size > 1) {
            if (confirmAll && anyDependents) {
                Txt("Some of these have other items depending on them. Their links will be removed; the other items stay.", MineType.Caption, Mine.Accent)
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardButton(if (confirmAll || !anyDependents) "Undo all ${undoable.size}" else "Undo all…", primary = true) {
                    if (anyDependents && !confirmAll) confirmAll = true
                    else { confirmAll = false; dispatch(MineAction.UndoAllReceipts(messageId)) }
                }
                if (confirmAll) CardButton("Keep", primary = false) { confirmAll = false }
            }
        }
    }
}
