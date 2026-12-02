// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.retrieval

import com.anchor.core.SharedFakeStorage
import com.anchor.core.models.Node
import com.anchor.core.time.DateResolver
import com.anchor.core.time.FakeClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class HfTokenizerAndRetrieverStressTest {

    private fun multiWordBpeJson(): String {
        val g = HfTokenizer.BYTE_TO_CHAR[' '.code]
        val merges = listOf("c a", "ca ll", "${g} m", "${g}m om", "${g} t", "${g}t ax", "r e", "re ad")
        val mergesJson = merges.joinToString(",") { "\"$it\"" }
        return """
        {
          "added_tokens": [
            {"id": 50, "content": "[CLS]", "special": true},
            {"id": 51, "content": "[SEP]", "special": true},
            {"id": 52, "content": "[PAD]", "special": true}
          ],
          "normalizer": {"type": "NFC"},
          "pre_tokenizer": {"type": "ByteLevel", "add_prefix_space": false, "use_regex": true},
          "post_processor": {
            "type": "TemplateProcessing",
            "single": [{"SpecialToken": {"id": "[CLS]", "type_id": 0}}, {"Sequence": {"id": "A", "type_id": 0}}, {"SpecialToken": {"id": "[SEP]", "type_id": 0}}],
            "special_tokens": {"[CLS]": {"id": "[CLS]", "ids": [50], "tokens": ["[CLS]"]}, "[SEP]": {"id": "[SEP]", "ids": [51], "tokens": ["[SEP]"]}}
          },
          "model": {
            "type": "BPE",
            "merges": [$mergesJson],
            "vocab": {
              "c": 1, "a": 2, "l": 3, "ca": 4, "call": 5,
              "${g}": 6, "m": 7, "o": 8, "${g}m": 9, "${g}mom": 10, "!": 11,
              "t": 12, "x": 13, "${g}t": 14, "${g}tax": 15,
              "r": 16, "e": 17, "d": 18, "re": 19, "read": 20
            }
          }
        }
        """.trimIndent()
    }

    @Test
    fun byteBpeEncode_concurrent16Threads_producesDeterministicTokensUnderStress() {
        val tokenizer = HfTokenizer.fromJson(multiWordBpeJson())
        val inputs = listOf(
            "call mom!",
            "read tax",
            "call mom read tax call mom!",
            "tax mom call!",
        )
        val expected = inputs.associateWith { tokenizer.encode(it) }

        val threads = 16
        val iterationsPerThread = 250
        val pool = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        val failures = mutableListOf<String>()
        try {
            val futures = (0 until threads).map { tid ->
                pool.submit(
                    Callable {
                        startGate.await()
                        for (i in 0 until iterationsPerThread) {
                            val text = inputs[(tid + i) % inputs.size]
                            val encoded = tokenizer.encode(text)
                            val ref = expected.getValue(text)
                            assertArrayEquals(ref.ids, encoded.ids)
                            assertArrayEquals(ref.attentionMask, encoded.attentionMask)
                        }
                        null
                    }
                )
            }
            startGate.countDown()
            for (f in futures) {
                try {
                    f.get()
                } catch (t: Throwable) {
                    failures += t.stackTraceToString()
                }
            }
        } finally {
            pool.shutdownNow()
        }
        assertTrue("Concurrent BPE failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun hybridRetriever_reusesPreloadedActiveNodesAcrossVectorAndRrfScoring() = runBlocking {
        val clock = FakeClock(500_000L)
        val getNodeCalls = AtomicInteger(0)
        val storage = object : SharedFakeStorage(clock) {
            override suspend fun getNode(id: String): Node? {
                getNodeCalls.incrementAndGet()
                return super.getNode(id)
            }
        }
        val embedder = PureKotlinEmbedder()
        val retriever = HybridRetriever(storage, embedder, clock, DateResolver(clock))

        val titles = (1..120).map { i ->
            if (i % 15 == 0) "Quarterly physician tax clinic #$i" else "Routine checklist item #$i"
        }
        val vectors = embedder.embed(titles, Embedder.Kind.DOCUMENT)
        for (i in titles.indices) {
            val id = "n_${i + 1}"
            storage.saveNode(
                Node(
                    id = id,
                    type = "task",
                    title = titles[i],
                    status = "active",
                    createdAt = clock.now() - i * 1_000L,
                    updatedAt = clock.now() - i * 500L,
                )
            )
            storage.saveEmbedding("node", id, embedder.version, vectors[i])
        }

        val results = retriever.search("physician tax", limit = 15)
        assertTrue(results.isNotEmpty())
        assertEquals(
            "Preloaded getActiveNodes(250) cache must eliminate redundant per-node getNode() N+1 calls",
            0,
            getNodeCalls.get(),
        )
    }
}
