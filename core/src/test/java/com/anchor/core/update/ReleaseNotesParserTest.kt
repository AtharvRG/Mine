// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.update

import com.anchor.core.SharedFakeStorage
import com.anchor.core.alarms.AlarmScheduler
import com.anchor.core.alarms.ScheduleResult
import com.anchor.core.context.ContextBuilder
import com.anchor.core.gateway.Gateway
import com.anchor.core.models.Reminder
import com.anchor.core.nudge.CheckinBuilder
import com.anchor.core.provider.HttpTransport
import com.anchor.core.provider.ProviderOrchestrator
import com.anchor.core.provider.RateLimiter
import com.anchor.core.provider.Target
import com.anchor.core.resolver.Resolver
import com.anchor.core.time.DateResolver
import com.anchor.core.time.FakeClock
import com.anchor.core.ui.ChatController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ReleaseNotesParserTest {

    @Test
    fun extractVersionSection_parsesBracketAndVPrefixedSectionsCleanly() {
        val md = """
            # Changelog

            ## [1.2.0] - 2026-12-02
            - Faster ONNX inference with XNNPACK
            - Post-update changelog modal

            ### Details
            Subheading stays inside section.

            ## v1.1.0
            - Old feature line
        """.trimIndent()

        val v12 = ReleaseNotesParser.extractVersionSection(md, "1.2.0")
        assertTrue(v12!!.contains("Faster ONNX inference"))
        assertTrue(v12.contains("Subheading stays inside section"))
        assertTrue(!v12.contains("Old feature line"))

        val v11 = ReleaseNotesParser.extractVersionSection(md, "v1.1")
        assertEquals("- Old feature line", v11)
        assertNull(ReleaseNotesParser.extractVersionSection(md, "9.9.9"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun chatControllerInit_neverWritesChangelogMessagesOrPrefFlags() = runTest {
        val clock = FakeClock(1000L)
        val storage = SharedFakeStorage(clock).apply {
            settings["onboarding.done"] = "true"
            settings["key"] = "test-key"
        }
        val dateResolver = DateResolver(clock = clock, is24HourFormat = { false }, timeZone = TimeZone.getTimeZone("UTC"))
        val checkinBuilder = CheckinBuilder(storage, clock, dateResolver)
        val contextBuilder = ContextBuilder(storage, clock, dateResolver, checkinBuilder)
        val dummyTransport = object : HttpTransport {
            override suspend fun postStream(target: Target, body: String): Flow<String> = flow {}
        }
        val orchestrator = ProviderOrchestrator(RateLimiter { clock.now() }, dummyTransport)
        val gateway = Gateway(storage, Resolver(), dateResolver, clock)
        val fakeScheduler = object : AlarmScheduler {
            override val lastFiredId = MutableStateFlow<String?>(null)
            override fun schedule(reminder: Reminder) = ScheduleResult.Armed
            override fun cancel(reminderId: String) {}
        }
        val dispatcher = UnconfinedTestDispatcher()

        ChatController(
            storage = storage,
            orchestrator = orchestrator,
            contextBuilder = contextBuilder,
            gateway = gateway,
            alarmScheduler = fakeScheduler,
            coroutineScope = CoroutineScope(dispatcher),
            defaultDispatcher = dispatcher,
            clock = clock,
            dateResolver = dateResolver,
        )

        val messages = storage.getRecentMessages(20)
        assertTrue("Chat history must remain completely empty of changelogs", messages.isEmpty())
        assertNull("ChatController must not manage changelog unseen flags", storage.getSetting("ui.changelog_unseen"))
    }
}
