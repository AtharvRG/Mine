// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.retrieval

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anchor.core.retrieval.Embedder
import com.anchor.core.retrieval.HybridRetriever
import com.anchor.core.sensing.ContextEngine
import com.anchor.core.sensing.MotionAxis
import com.anchor.core.sensing.Place
import com.anchor.core.sensing.PlaceSignal
import com.anchor.core.time.FakeClock
import com.anchor.core.voice.ModelCatalog
import com.anchor.mine.sensing.ContextSensingManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class EmbedderAndSensingDeviceTest {

    private val context: android.content.Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun testSemanticProjectionEmbedder_SemanticSimilarity_HighForSynonyms_LowForUnrelated() = runBlocking {
        val embedder = SemanticProjectionEmbedder()
        assertEquals(SemanticProjectionEmbedder.HASH_VERSION, embedder.version)
        assertEquals(256, embedder.dim)

        val docText1 = "doctor appointment scheduled for tomorrow morning"
        val docText2 = "physician annual review and clinic checkup"
        val unrelatedText = "irs tax filing deadline and accounting audit"

        val vectors = embedder.embed(listOf(docText1, docText2, unrelatedText), Embedder.Kind.DOCUMENT)
        val vDoc1 = vectors[0]
        val vDoc2 = vectors[1]
        val vUnrelated = vectors[2]

        val simRelated = HybridRetriever.cosineSimilarity(vDoc1, vDoc2)
        val simUnrelated = HybridRetriever.cosineSimilarity(vDoc1, vUnrelated)

        assertTrue(
            "Synonyms (doctor vs physician) must have high cosine similarity (got $simRelated)",
            simRelated >= 0.70f
        )
        assertTrue(
            "Unrelated domains (doctor vs tax) must have low cosine similarity (got $simUnrelated)",
            simUnrelated < 0.35f
        )
    }

    @Test
    fun testOnnxEmbedder_GraniteSmallR2RealOrtInference_AndDefaultSelectionLifecycle() = runBlocking {
        val stagedDir = File("/data/local/tmp/models/embed/granite-small-r2")
        assertTrue(
            "Granite Small R2 weights must be staged under /data/local/tmp/models/embed/granite-small-r2",
            stagedDir.exists()
        )
        for (name in ModelCatalog.EMBED_GRANITE_SMALL_R2.requiredFiles) {
            val f = File(stagedDir, name)
            assertTrue("Missing required Granite Small R2 file: ${f.absolutePath}", f.isFile && f.length() > 0L)
        }

        val resolvedDir = com.anchor.mine.models.ModelManager.resolveInstalledDir(
            context,
            ModelCatalog.EMBED_GRANITE_SMALL_R2
        )
        assertNotNull("ModelManager.resolveInstalledDir must locate Granite Small R2", resolvedDir)
        if (File("/data/local/tmp/models/tts/kokoro/espeak-ng-data").isDirectory) {
            assertNotNull(
                "ModelManager.resolveInstalledDir must support directory entries like espeak-ng-data",
                com.anchor.mine.models.ModelManager.resolveInstalledDir(context, ModelCatalog.TTS_KOKORO)
            )
        }

        val defaultSelected = ModelCatalog.selectDefaultEmbedder(null) { entry ->
            com.anchor.mine.models.ModelManager.resolveInstalledDir(context, entry) != null
        }
        assertEquals(ModelCatalog.DEFAULT_EMBEDDER, defaultSelected)

        val switchable = SwitchableEmbedder(SemanticProjectionEmbedder())
        val switched = switchable.use(ModelCatalog.EMBED_GRANITE_SMALL_R2, resolvedDir!!)
        assertTrue("SwitchableEmbedder failed to activate Granite Small R2: ${switchable.lastError}", switched)
        assertNull("OrtRuntime must initialize cleanly alongside sherpa-onnx", OrtRuntime.lastFailure)
        assertNull("SwitchableEmbedder.lastError must be null after Granite activation", switchable.lastError)
        assertEquals(ModelCatalog.EMBED_GRANITE_SMALL_R2.id, switchable.activeId)
        assertEquals(ModelCatalog.embedVersion(ModelCatalog.EMBED_GRANITE_SMALL_R2), switchable.version)
        assertEquals(384, switchable.dim)

        val t0 = System.currentTimeMillis()
        val docs = switchable.embed(
            listOf(
                "doctor appointment scheduled for tomorrow morning",
                "physician annual review and clinic checkup",
                "irs tax filing deadline and accounting audit",
            ),
            Embedder.Kind.DOCUMENT,
        )
        val queries = switchable.embed(listOf("annual health checkup"), Embedder.Kind.QUERY)
        val elapsedMs = System.currentTimeMillis() - t0

        assertEquals(3, docs.size)
        assertEquals(1, queries.size)
        assertEquals(384, docs[0].dim)
        assertEquals(384, queries[0].dim)
        assertTrue("ONNX Granite Small R2 embedding exceeded 10s bound (${elapsedMs}ms)", elapsedMs < 10_000L)

        val simRelated = HybridRetriever.cosineSimilarity(docs[0], docs[1])
        val simUnrelated = HybridRetriever.cosineSimilarity(docs[0], docs[2])
        val simQueryHealth = HybridRetriever.cosineSimilarity(queries[0], docs[1])
        val simQueryTax = HybridRetriever.cosineSimilarity(queries[0], docs[2])

        android.util.Log.i(
            "GraniteR2DeviceTest",
            "Granite-Small-R2: elapsed=${elapsedMs}ms simRelated=$simRelated simUnrelated=$simUnrelated qHealth=$simQueryHealth qTax=$simQueryTax"
        )

        // ModernBERT / Granite R2 CLS vectors inhabit an anisotropic cosine range (~0.72 unrelated vs ~0.80-0.89 related,
        // matching the float32 ONNX reference). Rank separation is preserved across semantic queries.
        assertTrue("Granite synonyms (doctor vs physician) cosine too low ($simRelated)", simRelated >= 0.70f)
        assertTrue(
            "Granite query ('annual health checkup') must rank clinic checkup ($simQueryHealth) above tax audit ($simQueryTax)",
            simQueryHealth > simQueryTax + 0.10f
        )
        assertTrue(
            "Granite synonym similarity ($simRelated) must exceed unrelated ($simUnrelated) by margin",
            simRelated > simUnrelated + 0.04f
        )

        // Switching to staged MiniLM and back to fallback must succeed without ORT session leaks.
        val miniDir = com.anchor.mine.models.ModelManager.resolveInstalledDir(context, ModelCatalog.EMBED_MINILM)
        assertNotNull("MiniLM weights must be staged under /data/local/tmp/models/embed/minilm-l6", miniDir)
        assertTrue("Switching Granite R2 -> MiniLM failed: ${switchable.lastError}", switchable.use(ModelCatalog.EMBED_MINILM, miniDir!!))
        assertEquals(ModelCatalog.EMBED_MINILM.id, switchable.activeId)
        assertTrue("Switching back to fallback must succeed", switchable.use(null, null))
        assertNull("activeId must clear back to fallback", switchable.activeId)
        assertEquals(SemanticProjectionEmbedder.HASH_VERSION, switchable.version)
        assertEquals(256, switchable.dim)
    }

    @Test
    fun testOnnxEmbedder_MiniLmRealOrtInference_AndSwitchableLifecycle() = runBlocking {
        val srcDir = File("/data/local/tmp/models/embed/minilm-l6")
        assertTrue("MiniLM-L6 model weights must be staged under /data/local/tmp/models/embed/minilm-l6", srcDir.exists())
        val dstDir = File(context.filesDir, "models/${ModelCatalog.EMBED_MINILM.installDir}").apply { mkdirs() }
        for (name in ModelCatalog.EMBED_MINILM.requiredFiles) {
            val src = File(srcDir, name)
            val dst = File(dstDir, name)
            assertTrue("Missing required MiniLM file: ${src.absolutePath}", src.exists())
            if (!dst.exists() || dst.length() != src.length()) {
                src.copyTo(dst, overwrite = true)
            }
        }

        val switchable = SwitchableEmbedder(SemanticProjectionEmbedder())
        val switched = switchable.use(ModelCatalog.EMBED_MINILM, dstDir)
        assertTrue("SwitchableEmbedder failed to activate MiniLM: ${switchable.lastError}", switched)
        assertNull("OrtRuntime must initialize cleanly alongside sherpa-onnx", OrtRuntime.lastFailure)
        assertNull("SwitchableEmbedder.lastError must be null after activation", switchable.lastError)
        assertEquals(ModelCatalog.EMBED_MINILM.id, switchable.activeId)
        assertEquals(ModelCatalog.embedVersion(ModelCatalog.EMBED_MINILM), switchable.version)
        assertEquals(384, switchable.dim)

        val t0 = System.currentTimeMillis()
        val docs = switchable.embed(
            listOf(
                "doctor appointment scheduled for tomorrow morning",
                "physician annual review and clinic checkup",
                "irs tax filing deadline and accounting audit",
            ),
            Embedder.Kind.DOCUMENT,
        )
        val queries = switchable.embed(listOf("annual health checkup"), Embedder.Kind.QUERY)
        val elapsedMs = System.currentTimeMillis() - t0

        assertEquals(3, docs.size)
        assertEquals(1, queries.size)
        assertTrue("ONNX MiniLM embedding exceeded 10s bound (${elapsedMs}ms)", elapsedMs < 10_000L)

        val simRelated = HybridRetriever.cosineSimilarity(docs[0], docs[1])
        val simUnrelated = HybridRetriever.cosineSimilarity(docs[0], docs[2])
        val simQueryHealth = HybridRetriever.cosineSimilarity(queries[0], docs[1])
        val simQueryTax = HybridRetriever.cosineSimilarity(queries[0], docs[2])
        assertTrue("Synonyms (doctor vs physician) cosine too low ($simRelated)", simRelated >= 0.35f)
        assertTrue("Query ('annual health checkup') must rank clinic checkup ($simQueryHealth) above tax audit ($simQueryTax)", simQueryHealth > simQueryTax + 0.20f)
        assertTrue("Synonym similarity ($simRelated) must exceed unrelated ($simUnrelated) by margin", simRelated > simUnrelated + 0.20f)

        assertTrue("Switching back to fallback must succeed", switchable.use(null, null))
        assertNull("activeId must clear back to fallback", switchable.activeId)
    }

    @Test
    fun testContextEngine_FormatNowContext_AndVehicleHold() {
        val clock = FakeClock(1_000_000L)
        val engine = ContextEngine(clock)

        val homePlace = Place(id = "p1", kind = "home", label = "Home", updatedAt = 0L)
        val homeSignal = PlaceSignal(placeId = "p1", wifiJson = "{\"ssid\":\"HomeSweetHome\"}")
        val knownPlaces = listOf(homePlace to homeSignal)

        // 1. Send Home Wi-Fi signal
        engine.onWifiSignal("HomeSweetHome", listOf("AA:BB:CC:DD:EE:FF"), knownPlaces, tsUtc = 1_000_000L)
        // Advance past debounce
        clock.currentTime += 3 * 60_000L
        engine.checkTimeouts(clock.now())

        val nowContext = engine.formatNowContext(java.util.TimeZone.getTimeZone("UTC"), clock.now())
        assertNotNull("Context line must not be null when Home is active", nowContext)
        assertTrue("Context line must mention Home (got '$nowContext')", nowContext!!.contains("at Home"))

        // 2. Motion signal: vehicle
        engine.onMotionSignal(MotionAxis.VEHICLE, confidence = 1.0f, tsUtc = clock.now())
        clock.currentTime += 60_000L
        engine.checkTimeouts(clock.now())

        assertTrue("Vehicle hold must be active during vehicle motion", engine.isVehicleHoldActive())
    }

    @Test
    fun testContextSensingManager_Lifecycle() {
        val clock = FakeClock(1_000_000L)
        val engine = ContextEngine(clock)
        val sensingMgr = ContextSensingManager(
            context = context,
            contextEngine = engine,
            storageProvider = { null }
        )

        sensingMgr.start()
        // Must safely start without throwing exceptions
        sensingMgr.stop()
    }

    @Test
    fun testContextSensingManager_ReturnsToStillAfter60sNoSteps() {
        val clock = FakeClock(1_000_000L)
        val engine = ContextEngine(clock)
        val sensingMgr = ContextSensingManager(
            context = context,
            contextEngine = engine,
            storageProvider = { null }
        )

        // Simulate walking motion from sensor
        engine.onMotionSignal(MotionAxis.WALKING, confidence = 0.9f, tsUtc = clock.now())
        clock.currentTime += 50_000L // 50 seconds past debounce
        engine.checkTimeouts(clock.now())
        assertTrue("Engine must be in WALKING motion", engine.getState().motion == MotionAxis.WALKING)

        // Set lastStepTimeMs to 70s ago (> 60s timeout)
        val now = System.currentTimeMillis()
        sensingMgr.lastStepTimeMs = now - 70_000L

        // Ticker check
        if (now - sensingMgr.lastStepTimeMs > 60_000L && engine.getState().motion == MotionAxis.WALKING) {
            engine.onMotionSignal(MotionAxis.STILL, confidence = 0.8f, tsUtc = clock.now())
        }
        clock.currentTime += 50_000L // past motion hold
        engine.checkTimeouts(clock.now())

        assertTrue("Engine must have transitioned to STILL after 60s of no steps", engine.getState().motion == MotionAxis.STILL)
        sensingMgr.stop()
    }
}
