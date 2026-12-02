// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.voice.woof

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.anchor.core.voice.woof.WoofConfig
import com.anchor.core.voice.woof.WoofGraphs
import com.anchor.core.voice.woof.WoofRun
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Woof's three graphs on ONNX Runtime (see woof-export/export_woof_onnx.py for their signatures).
 *
 * The attention cache is allocated once per layer at the model's full length, as direct native
 * buffers. Each frame passes the filled part to `step` as a zero-copy slice and writes the one new
 * row back in place, so a frame costs one small copy instead of growing arrays.
 */
class WoofOrtGraphs(
    private val dir: File,
    private val cfg: WoofConfig,
    threads: Int = com.anchor.mine.retrieval.OrtRuntime.recommendedThreads(),
) : WoofGraphs {

    private val env: OrtEnvironment = com.anchor.mine.retrieval.OrtRuntime.environment()
    private val opts = com.anchor.mine.retrieval.OrtRuntime.createSessionOptions(threads = threads)
    private val prefix: OrtSession
    private val step: OrtSession
    private val decoder: OrtSession
    private val voices = HashMap<String, FloatArray>()
    private val L = cfg.layers
    private val hd = cfg.kvWidth
    private val ks: Array<FloatBuffer>
    private val vs: Array<FloatBuffer>
    private val kNames = Array(L) { "k$it" }
    private val vNames = Array(L) { "v$it" }
    private val stepInputs = listOf("noise", "s", "pos") + kNames + vNames

    init {
        fun open(name: String) = env.createSession(File(dir, name).absolutePath, opts)
        prefix = open(WoofConfig.PREFIX)
        step = try { open(WoofConfig.STEP) } catch (t: Throwable) { prefix.close(); throw t }
        decoder = try { open(WoofConfig.DECODER) } catch (t: Throwable) { prefix.close(); step.close(); throw t }
        // Refuse graphs that don't match the config, instead of failing mid-sentence.
        val missing = stepInputs.filter { it !in step.inputNames }
        if (missing.isNotEmpty()) { close(); throw IOException("woof_step.onnx doesn't match woof_config.json (missing ${missing.take(3)})") }
        fun buf(n: Int): FloatBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        ks = Array(L) { buf(cfg.maxPositions * hd) }
        vs = Array(L) { buf(cfg.maxPositions * hd) }
    }

    private fun voice(name: String): FloatArray = voices.getOrPut(name) {
        val v = cfg.voices[name] ?: cfg.voices.values.first()
        val f = File(dir, v.file)
        val bytes = f.readBytes()
        require(bytes.size == v.rows * v.cols * 4) { "${v.file} is ${bytes.size} bytes; expected ${v.rows * v.cols * 4}" }
        val fb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        FloatArray(fb.remaining()).also { fb.get(it) }
    }

    override fun begin(voice: String, ids: LongArray): WoofRun {
        val vname = if (voice in cfg.voices) voice else cfg.voices.keys.first()
        val v = cfg.voices.getValue(vname)
        val voiceT = OnnxTensor.createTensor(env, FloatBuffer.wrap(voice(vname)), longArrayOf(v.rows.toLong(), v.cols.toLong()))
        val idsT = OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(ids.size.toLong()))
        try {
            return prefix.run(mapOf("voice" to voiceT, "text_ids" to idsT)).use { r ->
                val s = (r.get(0) as OnnxTensor).floatBuffer.toArray()
                val e = (r.get(1) as OnnxTensor).floatBuffer.get(0)
                val k0 = r.get(2) as OnnxTensor
                val p0 = k0.info.shape[0].toInt()
                require(p0 < cfg.maxPositions) { "This sentence is too long for Woof." }
                for (i in 0 until L) {
                    copyRows((r.get(2 + i) as OnnxTensor).floatBuffer, ks[i], 0)
                    copyRows((r.get(2 + L + i) as OnnxTensor).floatBuffer, vs[i], 0)
                }
                Run(p0, s, e)
            }
        } finally {
            voiceT.close(); idsT.close()
        }
    }

    private fun copyRows(src: FloatBuffer, dst: FloatBuffer, row: Int) {
        val d = dst.duplicate()
        d.position(row * hd)
        d.put(src)
    }

    private fun view(buf: FloatBuffer, rows: Int): FloatBuffer {
        val d = buf.duplicate()
        d.position(0)
        d.limit(rows * hd)
        return d.slice()
    }

    private inner class Run(private var p: Int, sInit: FloatArray, private var e: Float) : WoofRun {
        override val position: Int get() = p
        override val eosLogit: Float get() = e

        private val sArr = sInit
        private val sBuf = FloatBuffer.wrap(sArr)
        private val sShape = longArrayOf(sArr.size.toLong())
        private val noiseShape = longArrayOf(cfg.latent.toLong())
        private val posArr = LongArray(1)
        private val posBuf = LongBuffer.wrap(posArr)
        private val posShape = longArrayOf(1L)
        private val kvShape = longArrayOf(0L, hd.toLong())
        private val inputs = HashMap<String, OnnxTensor>(3 + 2 * L)

        override fun step(noise: FloatArray): FloatArray {
            check(p < cfg.maxPositions) { "Woof ran out of positions" }
            try {
                sBuf.rewind()
                posArr[0] = p.toLong()
                posBuf.rewind()
                kvShape[0] = p.toLong()
                inputs["noise"] = OnnxTensor.createTensor(env, FloatBuffer.wrap(noise), noiseShape)
                inputs["s"] = OnnxTensor.createTensor(env, sBuf, sShape)
                inputs["pos"] = OnnxTensor.createTensor(env, posBuf, posShape)
                for (i in 0 until L) {
                    // Direct native-order buffers: ONNX Runtime reads them in place.
                    inputs[kNames[i]] = OnnxTensor.createTensor(env, view(ks[i], p), kvShape)
                    inputs[vNames[i]] = OnnxTensor.createTensor(env, view(vs[i], p), kvShape)
                }
                return step.run(inputs).use { r ->
                    val z = (r.get(0) as OnnxTensor).floatBuffer.toArray()
                    (r.get(1) as OnnxTensor).floatBuffer.get(sArr)
                    e = (r.get(2) as OnnxTensor).floatBuffer.get(0)
                    for (i in 0 until L) {
                        copyRows((r.get(3 + i) as OnnxTensor).floatBuffer, ks[i], p)
                        copyRows((r.get(3 + L + i) as OnnxTensor).floatBuffer, vs[i], p)
                    }
                    p++
                    z
                }
            } finally {
                for (t in inputs.values) runCatching { t.close() }
                inputs.clear()
            }
        }

        override fun close() {}
    }

    override fun decode(latents: Array<FloatArray>): FloatArray {
        if (latents.isEmpty()) return FloatArray(0)
        val flat = FloatArray(latents.size * cfg.latent)
        for (i in latents.indices) {
            System.arraycopy(latents[i], 0, flat, i * cfg.latent, cfg.latent)
        }
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(flat), longArrayOf(latents.size.toLong(), cfg.latent.toLong())).use { t ->
            decoder.run(mapOf("latents" to t)).use { r -> (r.get(0) as OnnxTensor).floatBuffer.toArray() }
        }
    }

    override fun close() {
        runCatching { prefix.close() }
        runCatching { step.close() }
        runCatching { decoder.close() }
        runCatching { opts.close() }
    }

    private fun FloatBuffer.toArray(): FloatArray = FloatArray(remaining()).also { get(it) }
}
