// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.ui

import com.anchor.core.SharedFakeStorage
import com.anchor.core.alarms.AlarmScheduler
import com.anchor.core.alarms.ScheduleResult
import com.anchor.core.context.ContextBuilder
import com.anchor.core.gateway.Gateway
import com.anchor.core.models.OutboxJob
import com.anchor.core.models.Reminder
import com.anchor.core.nudge.CheckinBuilder
import com.anchor.core.provider.HttpTransport
import com.anchor.core.provider.OfflineException
import com.anchor.core.provider.ProviderOrchestrator
import com.anchor.core.provider.RateLimiter
import com.anchor.core.provider.Target
import com.anchor.core.resolver.Resolver
import com.anchor.core.time.DateResolver
import com.anchor.core.time.FakeClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ChatControllerStressTest {

    private class RecordingAlarmScheduler : AlarmScheduler {
        override val lastFiredId = MutableStateFlow<String?>(null)
        val agentWakeups = mutableListOf<Pair<String, Long>>()
        override fun schedule(reminder: Reminder) = ScheduleResult.Armed
        override fun cancel(reminderId: String) {}
        override fun scheduleAgentWakeup(wakeupId: String, fireAtMillis: Long): ScheduleResult {
            agentWakeups += wakeupId to fireAtMillis
            return ScheduleResult.Armed
        }
    }

    private fun buildController(
        online: AtomicBoolean,
        clock: FakeClock = FakeClock(1_000_000L),
        storage: SharedFakeStorage = SharedFakeStorage(clock),
        scheduler: RecordingAlarmScheduler = RecordingAlarmScheduler(),
        requestCounter: AtomicInteger = AtomicInteger(0),
    ): Triple<ChatController, CoroutineScope, RecordingAlarmScheduler> {
        storage.settings["onboarding.done"] = "true"
        storage.settings["key"] = "test-key"
        val dateResolver = DateResolver(clock = clock, is24HourFormat = { false }, timeZone = TimeZone.getTimeZone("UTC"))
        val contextBuilder = ContextBuilder(storage, clock, dateResolver, CheckinBuilder(storage, clock, dateResolver))
        val transport = object : HttpTransport {
            override suspend fun postStream(target: Target, body: String): Flow<String> = flow {
                val n = requestCounter.incrementAndGet()
                if (!online.get()) throw OfflineException("No network")
                emit("""data: {"choices":[{"delta":{"content":"{\"reply\":\"Ack #$n\",\"calls\":[]}"}}]}""")
                emit("data: [DONE]")
            }
        }
        val orchestrator = ProviderOrchestrator(RateLimiter { clock.now() }, transport)
        val scope = CoroutineScope(UnconfinedTestDispatcher())
        val controller = ChatController(
            storage = storage,
            orchestrator = orchestrator,
            contextBuilder = contextBuilder,
            gateway = Gateway(storage, Resolver(), dateResolver, clock),
            alarmScheduler = scheduler,
            coroutineScope = scope,
            defaultDispatcher = UnconfinedTestDispatcher(),
            clock = clock,
            dateResolver = dateResolver,
            networkCheck = { online.get() },
        )
        return Triple(controller, scope, scheduler)
    }

    @Test
    fun extractReplyFromJsonStream_preservesTrailingBackslashEscapesAndFailoverSuffix() {
        // Escaped backslash right before the closing quote must not treat \" as escaped quote.
        assertEquals(
            "path\\",
            ChatController.extractReplyFromJsonStream("""{"reply":"path\\"}"""),
        )
        // Incomplete chunk ending in a single backslash preserves valid prefix while streaming.
        assertEquals(
            "path\\",
            ChatController.extractReplyFromJsonStream("{\"reply\":\"path\\"),
        )
        // Escaped quotes, newlines, tabs, slashes decode properly.
        assertEquals(
            "Line 1\n\"quoted\"\t\\slash/",
            ChatController.extractReplyFromJsonStream("""{"reply":"Line 1\n\"quoted\"\t\\slash\/"}"""),
        )
        // Concatenated failed-stream prefix + recovered stream extracts the latest reply.
        assertEquals(
            "Recovered",
            ChatController.extractReplyFromJsonStream("""{"reply":"Partial"}{"reply":"Recovered"}"""),
        )
        // Blank JSON frame without "reply" returns null rather than leaking raw braces.
        assertNull(ChatController.extractReplyFromJsonStream("""   {"calls": []}"""))
    }

    @Test
    fun talkLaterAndBreakTurns_withSpecialCharacters_serializeValidJsonWakeups() = runTest {
        val clock = FakeClock(1_000_000L)
        val storage = SharedFakeStorage(clock)
        val online = AtomicBoolean(true)
        val (controller, scope, scheduler) = buildController(online, clock, storage)

        // Seed prior conversation topic with quotes, newlines and backslashes that previously risked JSON corruption.
        storage.insertRawMessage("prev_u", "user", "Review \"Q4\" \\notes\nwith team")

        val job1 = scope.launch(start = CoroutineStart.LAZY) { controller.sendText("talk later", "u_talk_later") }
        job1.start()
        runBlocking { job1.join() }

        val deferWakeup = storage.agentWakeups.values.single { it.id.startsWith("aw_defer_") }
        val deferJson = Json.parseToJsonElement(deferWakeup.payloadJson.orEmpty()).jsonObject
        assertEquals("DEFERRED_CHECKIN", deferJson["type"]?.jsonPrimitive?.content)
        assertTrue(deferJson["topic"]?.jsonPrimitive?.content?.contains("\"Q4\"") == true)

        val job2 = scope.launch(start = CoroutineStart.LAZY) { controller.sendText("I'm taking a 20 minute break", "u_break") }
        job2.start()
        runBlocking { job2.join() }

        val breakWakeup = storage.agentWakeups.values.single { it.id.startsWith("aw_break_") }
        val breakJson = Json.parseToJsonElement(breakWakeup.payloadJson.orEmpty()).jsonObject
        assertEquals("BREAK_TIMER", breakJson["type"]?.jsonPrimitive?.content)
        assertEquals("20", breakJson["mins"]?.jsonPrimitive?.content)
        assertEquals((clock.now() + 20 * 60_000L).toString(), storage.getSetting("break.until_ms"))
        val scheduledIds = scheduler.agentWakeups.map { it.first }.toSet()
        assertTrue(scheduledIds.containsAll(listOf(deferWakeup.id, breakWakeup.id)))
        assertNotNull(storage.messages.lastOrNull { it.role == "assistant" })
    }

    @Test
    fun offlineQueueBurst_25MessagesQueuedAndDrainedCleanlyOnReconnect() = runTest {
        val clock = FakeClock(2_000_000L)
        val storage = SharedFakeStorage(clock)
        val online = AtomicBoolean(false)
        val reqCount = AtomicInteger(0)
        val (controller, scope, _) = buildController(online, clock, storage, requestCounter = reqCount)

        for (i in 1..25) {
            val id = "u_burst_$i"
            val text = "Offline thought #$i"
            storage.insertRawMessage(id, "user", text)
            val job = scope.launch(start = CoroutineStart.LAZY) { controller.sendText(text, id) }
            job.start()
            runBlocking { job.join() }
        }

        assertEquals("Offline mode must never hit HTTP transport", 0, reqCount.get())
        assertEquals(
            "All 25 burst messages must sit cleanly in outbox",
            25,
            storage.outbox.count { it.status == OutboxJob.STATUS_PENDING },
        )
        assertEquals(25, controller.state.value.queuedChatIds.size)

        // Come back online and drain the queued batch.
        online.set(true)
        val drainJob = scope.launch(start = CoroutineStart.LAZY) { controller.drainQueuedTurns() }
        drainJob.start()
        runBlocking { drainJob.join() }

        assertTrue(
            "All outbox items must drain after reconnect",
            storage.outbox.none { it.status == OutboxJob.STATUS_PENDING },
        )
        assertTrue(reqCount.get() >= 1)
        assertTrue(controller.state.value.queuedChatIds.isEmpty())
        assertTrue(storage.messages.any { it.role == "assistant" && it.content.orEmpty().contains("Ack #") })
    }
}
