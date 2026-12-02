// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.voice.woof

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WoofCoreTest {

    // The vocabulary Woof's runtime uses (space, a–z, A–Z, 0–9, punctuation, … and —).
    private val chars = " abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.,!?;:'\"-()&/%$€£@#+=*_<>[]…—"

    private val configJson = """{
      "format": 1, "sample_rate": 24000, "fps": 12.5, "hop": 1920, "layers": 2, "d_model": 64, "heads": 2,
      "head_dim": 16, "kv_width": 32, "cond_width": 8, "latent": 4, "max_frames": 40, "max_positions": 60,
      "defaults": {"temp": 0.5, "eos": 0.9, "max_seconds_per_char": 0.095, "stall_seconds": 1.0, "retries": 3, "clause_max": 120},
      "vocab": {"chars": "${chars.replace("\\", "\\\\").replace("\"", "\\\"")}", "offset": 3, "bos_id": 1, "unknown_id": 2},
      "voices": {"juno": {"file": "woof_voice_juno.bin", "rows": 3, "cols": 64}, "mira": {"file": "woof_voice_mira.bin", "rows": 3, "cols": 64}},
      "files": {"woof_step.onnx": {"sha256": "ABC", "bytes": 10}},
      "future_field": [1, 2, 3]
    }"""

    private val config = WoofConfig.parse(configJson)

    @Test fun `config parses and ignores unknown fields`() {
        assertEquals(24000, config.sampleRate)
        assertEquals(2, config.layers)
        assertEquals(setOf("juno", "mira"), config.voices.keys)
        assertEquals("abc", config.files["woof_step.onnx"]?.sha256)
        assertEquals(92, config.vocab.chars.length)
    }

    @Test fun `config of another format is refused with a reason`() {
        val r = runCatching { WoofConfig.parse(configJson.replace("\"format\": 1", "\"format\": 2")) }
        assertTrue(r.exceptionOrNull()?.message.orEmpty().contains("format 2"))
    }

    @Test fun `encode puts BOS first and offsets by three`() {
        val ids = WoofVocab.encode("a A—é", config.vocab)
        assertEquals(listOf(1L, 4L, 3L, 30L, 94L, 2L), ids.toList())
    }

    @Test fun `split keeps short sentences and splits long ones at clauses`() {
        assertEquals(listOf("Hi there.", "How are you?", "Fine…", "Good!"), WoofSplit.split("Hi there. How are you? Fine… Good!"))
        val long = "When you get home tonight, after the shopping is done and the car is parked, please remember to call your mother, " +
            "because she has been waiting all week to hear about the trip."
        val parts = WoofSplit.split(long)
        assertTrue(parts.size >= 2)
        assertTrue(parts.all { it.length <= 120 })
        assertEquals(long.replace(" ", ""), parts.joinToString("").replace(" ", ""))
    }

    @Test fun `split falls back to a conjunction near the middle`() {
        val s = "the quick brown fox jumps over the lazy dog again and again while the farmer watches from the porch because he has nothing better to do today"
        val parts = WoofSplit.split(s)
        assertTrue(parts.size == 2)
        assertTrue(parts[1].split(' ').first() in setOf("and", "while", "because"))
    }

    // ---- generation loop with fake graphs ------------------------------------------------------

    private class FakeGraphs(val eosAt: Int, val audioPerFrame: (Int) -> FloatArray) : WoofGraphs {
        var begins = 0
        override fun begin(voice: String, ids: LongArray): WoofRun {
            begins++
            return object : WoofRun {
                var f = 0
                override val position: Int get() = 3 + ids.size + f
                override val eosLogit: Float get() = if (f >= eosAt) 5f else -5f
                override fun step(noise: FloatArray): FloatArray { f++; return noise.copyOf() }
                override fun close() {}
            }
        }
        override fun decode(latents: Array<FloatArray>): FloatArray =
            latents.indices.flatMap { audioPerFrame(it).toList() }.toFloatArray()
        override fun close() {}
    }

    private val loud = { _: Int -> FloatArray(1920) { if (it % 2 == 0) 0.3f else -0.3f } }

    @Test fun `generation stops at EOS but never before frame four`() {
        val synth = WoofSynth(FakeGraphs(eosAt = 0, audioPerFrame = loud), config, { n -> FloatArray(n) { 1f } })
        assertEquals(4, synth.latents("juno", "hi").size)
        val synth2 = WoofSynth(FakeGraphs(eosAt = 9, audioPerFrame = loud), config, { n -> FloatArray(n) { 1f } })
        val lat = synth2.latents("juno", "hello")
        assertEquals(9, lat.size)
        assertEquals(0.5f, lat[0][0]) // noise × temp
    }

    @Test fun `frames are capped by the attention window`() {
        // position starts at 3 + ids; max_positions 60 → at most 60 − 3 − 21 = 36 frames for 20 chars.
        val synth = WoofSynth(FakeGraphs(eosAt = 1000, audioPerFrame = loud), config, { n -> FloatArray(n) })
        assertEquals(36, synth.latents("juno", "x".repeat(20)).size)
    }

    @Test fun `a runaway take is retried and the best one kept`() {
        val g = FakeGraphs(eosAt = 1000, audioPerFrame = loud)
        val synth = WoofSynth(g, config, { n -> FloatArray(n) })
        val take = synth.piece("juno", "Hi.")!!
        assertEquals(4, g.begins) // 1 + 3 retries, all too long
        assertEquals(1, take.bad)
    }

    @Test fun `a clean take stops the retries`() {
        val g = FakeGraphs(eosAt = 5, audioPerFrame = loud)
        val synth = WoofSynth(g, config, { n -> FloatArray(n) })
        val take = synth.piece("juno", "Hello there, friend.")!!
        assertEquals(1, g.begins)
        assertEquals(0, take.bad)
    }

    @Test fun `stall detector measures silence between speech only`() {
        val sr = 24000
        val audio = FloatArray(sr * 3)
        for (i in 0 until sr / 2) audio[i] = if (i % 2 == 0) 0.2f else -0.2f             // 0.5 s speech
        for (i in sr * 2 until sr * 3) audio[i] = if (i % 2 == 0) 0.2f else -0.2f         // 1.5 s silence, then 1 s speech
        val run = WoofStall.longestQuietRun(audio, sr)
        assertTrue(run in 1.4f..1.6f)
        assertEquals(0f, WoofStall.longestQuietRun(FloatArray(sr), sr))
    }

    // ---- respeller ----------------------------------------------------------------------------

    private val lex = WoofRespeller.parse(
        "# comment\nSiobhan\tshiv-AWN\nNguyen\twin\nSan Jose\tsan ho-ZAY\nMy Chemical Romance\tmy chemical romance\tc\nKafka\tKAHF-kuh\nbad line\n"
    )

    @Test fun `respeller replaces whole words, keeps possessives and case`() {
        assertEquals("Shiv-AWN's car", lex.apply("Siobhan's car"))
        assertEquals("We met Win in San ho-ZAY.", lex.apply("We met Nguyen in San José."))
        assertEquals("Nguyenx stays", lex.apply("Nguyenx stays"))
        assertEquals("KAHF-kuh-esque", lex.apply("Kafka-esque"))
        assertEquals(5, lex.size)
    }

    @Test fun `c-flagged names need every word capitalised`() {
        assertEquals("I like My chemical romance", lex.apply("I like My Chemical Romance"))
        assertEquals("my chemical romance is a phrase", lex.apply("my chemical romance is a phrase"))
    }

    // ---- normalizer ---------------------------------------------------------------------------

    private fun n(s: String) = WoofNormalizer.normalize(s, vocab = chars)

    @Test fun `numbers and years`() {
        assertEquals("one hundred and twenty", WoofNormalizer.cardinal(120))
        assertEquals("one thousand and five", WoofNormalizer.cardinal(1005))
        assertEquals("twenty first", WoofNormalizer.ordinal(21))
        assertEquals("nineteen oh five", WoofNormalizer.year(1905))
        assertEquals("two thousand five", WoofNormalizer.year(2005))
        assertEquals("twenty twenty six", WoofNormalizer.year(2026))
        assertEquals("one lakh fifty thousand", WoofNormalizer.indianCardinal(150_000))
        assertEquals("two crore", WoofNormalizer.indianCardinal(20_000_000))
        assertEquals("In nineteen ninety nine, the nineteen eighties.", n("In 1999, the 1980s."))
    }

    @Test fun `phones, codes and times`() {
        assertEquals("Call four one five, five five five, zero one nine nine before five thirty PM.", n("Call 415-555-0199 before 5:30 PM."))
        assertEquals("Your OTP is four eight two nine one three.", n("Your OTP is 482913."))
        assertEquals("Call plus nine one, nine eight seven six five, four three two one zero.", n("Call +91 98765 43210."))
        assertEquals("At fourteen hundred and seven oh five AM, then seven o'clock.", n("At 14:00 and 7:05 a.m., then 7:00."))
    }

    @Test fun `money in rupees, dollars and pounds`() {
        assertEquals("It's two thousand five hundred rupees.", n("It's ₹2,500."))
        assertEquals("One lakh fifty thousand rupees", n("Rs. 1,50,000"))
        assertEquals("twelve dollars and fifty cents", n("$12.50"))
        assertEquals("seven pounds fifty", n("£7.50"))
        assertEquals("five thousand dollars", n("$5k"))
    }

    @Test fun `dates prefer day first`() {
        assertEquals("On the fourteenth of March twenty twenty seven.", n("On 14/03/2027."))
        assertEquals("October twenty first, twenty twenty six", n("2026-10-21"))
        assertEquals("the third to the seventeenth of November.", n("3-17 November."))
        assertEquals("Due March third, twenty twenty seven.", n("Due March 3rd 2027."))
    }

    @Test fun `units, fractions, ranges, roman numerals`() {
        assertEquals("Run five kilometres at twelve kilometres per hour, one kilogram.", n("Run 5km at 12 km/h, 1 kg."))
        assertEquals("three quarters cup, four out of five stars, two and a half hours", n("3/4 cup, 4/5 stars, 2 1/2 hours"))
        assertEquals("Pages five to ten.", n("Pages 5-10."))
        assertEquals("Henry the eighth, Chapter fourteen and World War Two. I am here.", n("Henry VIII, Chapter XIV and World War II. I am here."))
    }

    @Test fun `web, symbols and unsupported characters`() {
        assertEquals("Mail ravi dot k at gmail dot com.", n("Mail ravi.k@gmail.com."))
        assertEquals("Visit w w w dot example dot com slash docs.", n("Visit https://www.example.com/docs."))
        assertEquals("Cafe naive — \"quoted\" text… done and dusted number forty two.", n("Café naïve – “quoted” text... done & dusted #42."))
        assertEquals("Doctor Rao lives on Baker Street.", n("Dr. Rao lives on Baker St."))
        assertEquals("Hi there", n("Hi \uD83D\uDC4B there"))
    }

    @Test fun `plain words pass through untouched`() {
        val s = "Remember to call Ravi about the trip, and bring the blue umbrella!"
        assertEquals(s, n(s))
        assertNull(WoofConfig.parse(configJson).voices["nobody"])
    }
}
