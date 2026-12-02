// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.voice.woof

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * `woof_config.json`, as written by `woof-export/export_woof_onnx.py` (format 1): graph sizes,
 * the character vocabulary, generation defaults, voices and the checksum of every file.
 * Parsed by hand so a field Mine doesn't know about never breaks loading.
 */
data class WoofConfig(
    val format: Int,
    val sampleRate: Int,
    val fps: Double,
    val hop: Int,
    val layers: Int,
    val kvWidth: Int,
    val condWidth: Int,
    val latent: Int,
    val maxFrames: Int,
    val maxPositions: Int,
    val defaults: Defaults,
    val vocab: Vocab,
    val voices: Map<String, Voice>,
    val files: Map<String, FileSum>,
    val attribution: String,
) {
    data class Defaults(
        val temp: Float = 0.5f,
        val eos: Float = 0.9f,
        val maxSecondsPerChar: Float = 0.095f,
        val stallSeconds: Float = 1.0f,
        val retries: Int = 3,
        val clauseMax: Int = 120,
    )

    data class Vocab(val chars: String, val offset: Int = 3, val bosId: Int = 1, val unknownId: Int = 2)
    data class Voice(val file: String, val rows: Int, val cols: Int)
    data class FileSum(val sha256: String, val bytes: Long)

    companion object {
        const val FILE = "woof_config.json"
        const val PREFIX = "woof_prefix.onnx"
        const val STEP = "woof_step.onnx"
        const val DECODER = "woof_decoder.onnx"
        /** Formats this build of Mine can run. */
        const val SUPPORTED_FORMAT = 1

        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /** Throws [IllegalArgumentException] with a plain reason when the file can't be used. */
        fun parse(text: String): WoofConfig {
            val o = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { throw IllegalArgumentException("woof_config.json isn't valid JSON") }
            fun int(k: String, from: JsonObject = o) = (from[k] as? JsonPrimitive)?.intOrNull ?: throw IllegalArgumentException("woof_config.json has no \"$k\"")
            fun dbl(k: String, from: JsonObject, def: Double) = (from[k] as? JsonPrimitive)?.doubleOrNull ?: def
            val format = int("format")
            require(format == SUPPORTED_FORMAT) { "This Woof export is format $format; this version of Mine runs format $SUPPORTED_FORMAT." }
            val d = o["defaults"] as? JsonObject ?: JsonObject(emptyMap())
            val v = o["vocab"] as? JsonObject ?: throw IllegalArgumentException("woof_config.json has no vocabulary")
            val chars = when (val c = v["chars"]) {
                is JsonPrimitive -> c.contentOrNull.orEmpty()
                is JsonArray -> c.joinToString("") { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }
                else -> ""
            }
            require(chars.isNotEmpty()) { "woof_config.json has an empty vocabulary" }
            val voices = (o["voices"] as? JsonObject).orEmpty().mapValues { (_, e) ->
                val vo = e.jsonObject
                Voice((vo["file"] as JsonPrimitive).content, int("rows", vo), int("cols", vo))
            }
            require(voices.isNotEmpty()) { "woof_config.json lists no voices" }
            val files = (o["files"] as? JsonObject).orEmpty().mapValues { (_, e) ->
                val fo = e.jsonObject
                FileSum((fo["sha256"] as JsonPrimitive).content.lowercase(), (fo["bytes"] as? JsonPrimitive)?.longOrNull ?: -1L)
            }
            return WoofConfig(
                format = format,
                sampleRate = int("sample_rate"),
                fps = dbl("fps", o, 12.5),
                hop = int("hop"),
                layers = int("layers"),
                kvWidth = int("kv_width"),
                condWidth = int("cond_width"),
                latent = int("latent"),
                maxFrames = int("max_frames"),
                maxPositions = int("max_positions"),
                defaults = Defaults(
                    temp = dbl("temp", d, 0.5).toFloat(),
                    eos = dbl("eos", d, 0.9).toFloat(),
                    maxSecondsPerChar = dbl("max_seconds_per_char", d, 0.095).toFloat(),
                    stallSeconds = dbl("stall_seconds", d, 1.0).toFloat(),
                    retries = (d["retries"] as? JsonPrimitive)?.intOrNull ?: 3,
                    clauseMax = (d["clause_max"] as? JsonPrimitive)?.intOrNull ?: 120,
                ),
                vocab = Vocab(
                    chars = chars,
                    offset = (v["offset"] as? JsonPrimitive)?.intOrNull ?: 3,
                    bosId = (v["bos_id"] as? JsonPrimitive)?.intOrNull ?: 1,
                    unknownId = (v["unknown_id"] as? JsonPrimitive)?.intOrNull ?: 2,
                ),
                voices = voices,
                files = files,
                attribution = (o["attribution"] as? JsonPrimitive)?.contentOrNull ?: "Voice by Underdog Woof",
            )
        }
    }
}
