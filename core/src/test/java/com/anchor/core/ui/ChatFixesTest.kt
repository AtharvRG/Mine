// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.ui

import com.anchor.core.gateway.EnvelopeParser
import com.anchor.core.models.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chat fixes of this release: tool calls in every shape models write them, internal tool
 * errors kept out of history, message origins, and edit-and-resend.
 */
class ChatFixesTest {

    // ---- tool call shapes ("Missing query for web search") ----------------------------------

    private fun args(raw: String) = EnvelopeParser.resolveArgs(EnvelopeParser.parse(raw)!!.calls.single())

    @Test fun envelope_acceptsStandardShape() {
        val e = EnvelopeParser.parse("""{"reply":"Checking","calls":[{"tool":"web_search","args":{"query":"gemini tts free"}}]}""")!!
        assertEquals("web_search", e.calls.single().tool)
        assertEquals("gemini tts free", EnvelopeParser.resolveArgs(e.calls.single())["query"])
    }

    @Test fun envelope_acceptsOpenAiStyleArguments() {
        assertEquals("gemini tts free", args("""{"reply":"","calls":[{"name":"web_search","arguments":{"query":"gemini tts free"}}]}""")["query"])
        assertEquals("gemini tts free", args("""{"reply":"","calls":[{"tool":"web_search","parameters":{"query":"gemini tts free"}}]}""")["query"])
    }

    @Test fun envelope_acceptsArgumentsAsJsonString_andNestedFunction() {
        val raw = """{"reply":"","calls":[{"type":"function","id":"call_1","function":{"name":"web_search","arguments":"{\"query\":\"inr pricing\"}"}}]}"""
        val call = EnvelopeParser.parse(raw)!!.calls.single()
        assertEquals("web_search", call.tool)
        val a = EnvelopeParser.resolveArgs(call)
        assertEquals("inr pricing", a["query"])
        assertNull("call metadata is not an argument", a["type"])
        assertNull(a["id"])
    }

    @Test fun envelope_acceptsArgumentsWrittenOnTheCall() {
        assertEquals("uranus", args("""{"reply":"","calls":[{"tool":"web_search","query":"uranus"}]}""")["query"])
    }

    @Test fun envelope_keepsRealTypeArgument() {
        val a = args("""{"reply":"","calls":[{"tool":"propose_change","intent":"CREATE","hint":"gym","type":"habit"}]}""")
        assertEquals("habit", a["type"])
    }

    @Test fun webSearch_queryAliases() {
        assertEquals("a", com.anchor.core.gateway.Gateway.queryArg(mapOf("q" to "a")))
        assertEquals("b", com.anchor.core.gateway.Gateway.queryArg(mapOf("search_query" to " b ")))
        assertEquals("c", com.anchor.core.gateway.Gateway.queryArg(mapOf("query" to "", "keywords" to "c")))
        assertEquals("", com.anchor.core.gateway.Gateway.queryArg(emptyMap()))
    }

    // ---- internal errors never read back as Mine's words ------------------------------------

    @Test fun internalToolErrors_areRecognised() {
        assertTrue(ChatResilience.isInternalToolError("Missing query for web search"))
        assertTrue(ChatResilience.isInternalToolError("Missing query for web search\nDuplicate tool call ignored"))
        assertFalse("a real reply mixed in is kept", ChatResilience.isInternalToolError("Missing query for web search\n\nMidday check-in. How's the day going?"))
        assertFalse(ChatResilience.isInternalToolError("Missing you too!"))
        assertFalse(ChatResilience.isInternalToolError("Uranus. Seventh rock from the Sun."))
        assertFalse(ChatResilience.isInternalToolError(null))
    }

    @Test fun toolFailureReply_isPlainWords() {
        val r = ChatResilience.toolFailureReply(listOf("web_search", "web_search"))
        assertTrue(r.contains("web search"))
        assertFalse(r.contains("Missing"))
    }

    // ---- origins ----------------------------------------------------------------------------

    @Test fun origins_nameWhyMineWrote() {
        fun t(source: String, sub: String?) = MessageOrigin.forAssistant(MessageAttrs.parse(MessageAttrs.proactive(source, sub = sub)))?.title
        assertEquals("Morning briefing", t(MessageOrigin.SRC_ANCHOR, MessageOrigin.SUB_MORNING))
        assertEquals("Midday check-in", t(MessageOrigin.SRC_ANCHOR, MessageOrigin.SUB_MIDDAY))
        assertEquals("Night wind-down", t(MessageOrigin.SRC_ANCHOR, MessageOrigin.SUB_NIGHT))
        assertEquals("After your call", t(MessageOrigin.SRC_CALL, null))
        assertEquals("You left home", t(MessageOrigin.SRC_PLACE, MessageOrigin.SUB_LEFT_HOME))
        assertEquals("Task nudge", t(MessageOrigin.SRC_NUDGE, null))
        assertEquals("Follow-up you asked for", t(MessageOrigin.SRC_WAKEUP, null))
        assertEquals("Missed reminder", MessageOrigin.forAssistant(MessageAttrs.parse(MessageAttrs.proactive("reminder", MessageAttrs.KIND_REMINDER, MessageOrigin.SUB_MISSED)))?.title)
        assertNull("an ordinary reply has no title", MessageOrigin.forAssistant(MessageAttrs.parse(null)))
    }

    @Test fun userVia_isTaggedAndParsed() {
        val attrs = MessageAttrs.user(via = MessageAttrs.VIA_CALL_NOTE)
        assertEquals("Call note", MessageOrigin.forUser(MessageAttrs.parse(attrs))?.title)
        assertNull(MessageAttrs.user())
        val withEdit = MessageAttrs.parse(MessageAttrs.user(editOf = "u_1"))
        assertEquals("u_1", withEdit.editOf)
    }

    @Test fun historyLabel_marksProactiveForTheModel() {
        val label = MessageOrigin.historyLabel(MessageAttrs.proactive(MessageOrigin.SRC_ANCHOR, sub = MessageOrigin.SUB_MIDDAY), "assistant")
        assertEquals("[Sent by Mine on its own: Midday check-in]", label)
        assertNull(MessageOrigin.historyLabel(null, "assistant"))
    }

    // ---- edit and resend --------------------------------------------------------------------

    private fun u(id: String, t: Long) = ChatMessage(id, "user", "text $id", "2026-11-28", t)
    private fun a(id: String, t: Long, cause: String? = null) = ChatMessage(id, "assistant", "reply $id", "2026-11-28", t, causeMsgId = cause)
    private fun proactive(id: String, t: Long) = ChatMessage(id, "assistant", "check-in", "2026-11-28", t, MessageAttrs.proactive("anchor", sub = "midday"))

    @Test fun edit_withTwoOrFewerLaterTurns_rewinds() {
        val msgs = listOf(u("u1", 1), a("a1", 2), u("u2", 3), a("a2", 4), proactive("p1", 5), u("u3", 6), a("a3", 7))
        val plan = ChatEdits.plan(msgs, "u1")!!
        assertEquals(2, plan.laterUserTurns)
        assertTrue(plan.rewind)
        assertEquals(listOf("a1", "u2", "a2", "u3", "a3"), plan.removed.map { it.id })
        assertFalse("Mine's own check-ins are not part of a turn", plan.removed.any { it.id == "p1" })
    }

    @Test fun edit_withThreeOrMoreLaterTurns_redoesOnlyItsReply() {
        val msgs = listOf(u("u1", 1), a("a1", 2), u("u2", 3), a("a2", 4), u("u3", 5), a("a3", 6), u("u4", 7), a("a4", 8))
        val plan = ChatEdits.plan(msgs, "u1")!!
        assertEquals(3, plan.laterUserTurns)
        assertFalse(plan.rewind)
        assertEquals(listOf("a1"), plan.removed.map { it.id })
        assertEquals(listOf("u1", "a1"), plan.causeIds)
    }

    @Test fun edit_ofLastMessage_removesJustItsReply() {
        val plan = ChatEdits.plan(listOf(u("u1", 1), a("a1", 2)), "u1")!!
        assertTrue(plan.rewind)
        assertEquals(listOf("a1"), plan.removed.map { it.id })
    }

    @Test fun edit_onlyUserMessages() {
        assertNull(ChatEdits.plan(listOf(u("u1", 1), a("a1", 2)), "a1"))
        assertNull(ChatEdits.plan(listOf(u("u1", 1)), "nope"))
    }

    @Test fun arrange_putsInPlaceEditWhereTheOriginalWas() {
        val edited = ChatMessage("u1b", "user", "i love bees", "2026-11-28", 20, MessageAttrs.user(editOf = "u1"))
        val msgs = listOf(
            u("u1", 1), a("a1", 2), u("u2", 3), a("a2", 4), u("u3", 5), a("a3", 6), u("u4", 7), a("a4", 8),
            edited, a("a1b", 21, cause = "u1b"),
        )
        val out = ChatEdits.arrange(msgs, hidden = setOf("u1", "a1"))
        assertEquals(listOf("u1b", "a1b", "u2", "a2", "u3", "a3", "u4", "a4"), out.map { it.id })
    }

    @Test fun arrange_leavesRewoundEditAtTheEnd() {
        val edited = ChatMessage("u1b", "user", "i love bees", "2026-11-28", 20, MessageAttrs.user(editOf = "u1"))
        val msgs = listOf(u("u1", 1), a("a1", 2), u("u2", 3), a("a2", 4), edited, a("a1b", 21, cause = "u1b"))
        val out = ChatEdits.arrange(msgs, hidden = setOf("u1", "a1", "u2", "a2"))
        assertEquals(listOf("u1b", "a1b"), out.map { it.id })
    }

    @Test fun arrange_followsAnEditOfAnEdit() {
        val e1 = ChatMessage("u1b", "user", "bees", "d", 20, MessageAttrs.user(editOf = "u1"))
        val e2 = ChatMessage("u1c", "user", "wasps", "d", 30, MessageAttrs.user(editOf = "u1b"))
        val msgs = listOf(
            u("u1", 1), a("a1", 2), u("u2", 3), a("a2", 4), u("u3", 5), a("a3", 6), u("u4", 7), a("a4", 8),
            e1, a("a1b", 21, "u1b"), e2, a("a1c", 31, "u1c"),
        )
        val out = ChatEdits.arrange(msgs, hidden = setOf("u1", "a1", "u1b", "a1b"))
        assertEquals("u1c", out.first().id)
        assertEquals("a1c", out[1].id)
        assertEquals(8, out.size)
    }

    @Test fun arrange_withoutEdits_isUnchanged() {
        val msgs = listOf(u("u1", 1), a("a1", 2))
        assertEquals(msgs, ChatEdits.arrange(msgs, emptySet()))
    }

    @Test fun anchorPhase_followsTheDayWindow() {
        assertEquals(MessageOrigin.SUB_MORNING, MessageOrigin.anchorPhase(8 * 60, 7 * 60, 23 * 60))
        assertEquals(MessageOrigin.SUB_NIGHT, MessageOrigin.anchorPhase(23 * 60 - 10, 7 * 60, 23 * 60))
        assertNotNull(MessageOrigin.anchorPhase(2 * 60, 22 * 60, 6 * 60))
    }
}
