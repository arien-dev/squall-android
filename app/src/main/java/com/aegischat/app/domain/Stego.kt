package com.aegischat.app.domain

import java.nio.ByteBuffer

/**
 * LSB steganography in RGB channels, compatible with the web helper:
 * - payload = "AEGIS_STEGO:" + E2EE envelope JSON (UTF-8)
 * - 4-byte big-endian length prefix
 * - bits MSB first in LSB of RGB channels, skipping alpha ((i+1)%4 != 0)
 * - pixel = (pixel & 0xFE) | bit
 */
object StegoCodec {
    const val PREFIX = "AEGIS_STEGO:"
    const val MAX_PAYLOAD_BYTES = 500_000

    fun maxCapacityBytes(argbPixels: IntArray): Int {
        val rgbChannels = argbPixels.size.toLong() * 3
        return ((rgbChannels - 32) / 8).toInt().coerceAtLeast(0)
    }

    /** Returns ARGB pixels with the stego message embedded, or null if the image is too small. */
    fun encode(argbPixels: IntArray, hiddenEnvelopeJson: String): IntArray? {
        val body = (PREFIX + hiddenEnvelopeJson).toByteArray(Charsets.UTF_8)
        if (body.size > MAX_PAYLOAD_BYTES) return null
        val lengthBytes = ByteBuffer.allocate(4).putInt(body.size).array()
        val full = lengthBytes + body
        val totalBits = full.size * 8
        if (totalBits > argbPixels.size.toLong() * 3) return null
        val out = argbPixels.copyOf()
        var bitIndex = 0
        var pixelIndex = 0
        while (bitIndex < totalBits && pixelIndex < out.size) {
            var pixel = out[pixelIndex]
            // iterate RGB channels (skip alpha at shift 24)
            for (i in 1..3) {
                if (bitIndex >= totalBits) break
                val byteValue = full[bitIndex / 8].toInt() and 0xFF
                val bit = (byteValue shr (7 - (bitIndex % 8))) and 1
                val shift = when (i) {
                    1 -> 16 // R
                    2 -> 8  // G
                    else -> 0 // B
                }
                val channelValue = (pixel shr shift) and 0xFF
                val newChannel = (channelValue and 0xFE) or bit
                pixel = (pixel and (0xFF shl shift).inv()) or (newChannel shl shift)
                bitIndex++
            }
            out[pixelIndex] = pixel
            pixelIndex++
        }
        return if (bitIndex == totalBits) out else null
    }

    /** Tries to extract and decode a stego message. Returns the envelope JSON or null. */
    fun decode(argbPixels: IntArray): String? {
        return try {
            val availableBits = argbPixels.size.toLong() * 3
            if (availableBits < 32) return null
            fun readBits(count: Int, startBit: Int): ByteArray {
                val bytes = ByteArray(count / 8)
                var bitIndex = startBit
                for (b in 0 until count / 8) {
                    var value = 0
                    for (k in 0 until 8) {
                        val pixel = argbPixels[(bitIndex / 3).toInt()]
                        val channelInPixel = (bitIndex % 3).toInt()
                        // map 0->R(shift16), 1->G(shift8), 2->B(shift0)
                        val shift = when (channelInPixel) {
                            0 -> 16
                            1 -> 8
                            else -> 0
                        }
                        val bit = (pixel shr shift) and 1
                        value = (value shl 1) or bit
                        bitIndex++
                    }
                    bytes[b] = value.toByte()
                }
                return bytes
            }
            val lengthBytes = readBits(32, 0)
            val length = ByteBuffer.wrap(lengthBytes).int
            if (length !in 1..MAX_PAYLOAD_BYTES) return null
            if ((32L + length * 8L) > availableBits) return null
            val body = readBits(length * 8, 32)
            val text = String(body, Charsets.UTF_8)
            if (!text.startsWith(PREFIX)) return null
            text.removePrefix(PREFIX)
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Biquad voice-mask filter chain matching app.js createVoiceMaskProcessedTrack:
 * low-shelf 350 Hz +14 dB -> high-pass 120 Hz -> peaking 800 Hz Q 3.0 +10 dB.
 * Pure float PCM, WebAudio/RBJ cookbook coefficients, no allocations in process().
 */
class VoiceMaskProcessor {
    private var sampleRate = 48_000
    private var channels = 1
    private var enabled = false
    private val stages = 3
    private val b0 = FloatArray(stages)
    private val b1 = FloatArray(stages)
    private val b2 = FloatArray(stages)
    private val a1 = FloatArray(stages)
    private val a2 = FloatArray(stages)
    private val z1 = Array(stages) { FloatArray(8) }
    private val z2 = Array(stages) { FloatArray(8) }

    fun setEnabled(value: Boolean) { enabled = value }
    fun isEnabled(): Boolean = enabled

    fun initialize(sampleRateHz: Int, numChannels: Int) {
        sampleRate = if (sampleRateHz > 0) sampleRateHz else 48_000
        channels = numChannels.coerceIn(1, 8)
        computeCoefficients()
        reset(sampleRate)
    }

    fun reset(newRate: Int) {
        if (newRate > 0) sampleRate = newRate
        computeCoefficients()
        for (i in 0 until stages) {
            z1[i].fill(0f)
            z2[i].fill(0f)
        }
    }

    private fun computeCoefficients() {
        val sr = sampleRate.toDouble()
        // Stage 0: low-shelf 350 Hz +14 dB (WebAudio lowshelf)
        run {
            val f0 = 350.0
            val gainDb = 14.0
            val a = Math.pow(10.0, gainDb / 40.0)
            val w0 = 2.0 * Math.PI * f0 / sr
            val cos = Math.cos(w0)
            val sin = Math.sin(w0)
            val alpha = sin / 2.0 * Math.sqrt(2.0) // slope S=1 => alpha = sin/2 * sqrt((A+1/A)(1/S-1)+2) -> sqrt(2)/2...
            // WebAudio uses S=1 (no slope option): alpha = sin/2 * sqrt(2)
            val twoSqrtAAlpha = 2.0 * Math.sqrt(a) * alpha
            val b0n = a * ((a + 1) - (a - 1) * cos + twoSqrtAAlpha)
            val b1n = 2 * a * ((a - 1) - (a + 1) * cos)
            val b2n = a * ((a + 1) - (a - 1) * cos - twoSqrtAAlpha)
            val a0n = (a + 1) + (a - 1) * cos + twoSqrtAAlpha
            val a1n = -2 * ((a - 1) + (a + 1) * cos)
            val a2n = (a + 1) + (a - 1) * cos - twoSqrtAAlpha
            b0[0] = (b0n / a0n).toFloat(); b1[0] = (b1n / a0n).toFloat(); b2[0] = (b2n / a0n).toFloat()
            a1[0] = (a1n / a0n).toFloat(); a2[0] = (a2n / a0n).toFloat()
        }
        // Stage 1: high-pass 120 Hz Q = 1/sqrt(2)
        run {
            val f0 = 120.0
            val q = 1.0 / Math.sqrt(2.0)
            val w0 = 2.0 * Math.PI * f0 / sr
            val cos = Math.cos(w0)
            val alpha = Math.sin(w0) / (2.0 * q)
            val b0n = (1 + cos) / 2.0
            val b1n = -(1 + cos)
            val b2n = (1 + cos) / 2.0
            val a0n = 1 + alpha
            val a1n = -2 * cos
            val a2n = 1 - alpha
            b0[1] = (b0n / a0n).toFloat(); b1[1] = (b1n / a0n).toFloat(); b2[1] = (b2n / a0n).toFloat()
            a1[1] = (a1n / a0n).toFloat(); a2[1] = (a2n / a0n).toFloat()
        }
        // Stage 2: peaking 800 Hz Q 3.0 +10 dB
        run {
            val f0 = 800.0
            val q = 3.0
            val gainDb = 10.0
            val a = Math.pow(10.0, gainDb / 40.0)
            val w0 = 2.0 * Math.PI * f0 / sr
            val cos = Math.cos(w0)
            val alpha = Math.sin(w0) / (2.0 * q)
            val b0n = 1 + alpha * a
            val b1n = -2 * cos
            val b2n = 1 - alpha * a
            val a0n = 1 + alpha / a
            val a1n = -2 * cos
            val a2n = 1 - alpha / a
            b0[2] = (b0n / a0n).toFloat(); b1[2] = (b1n / a0n).toFloat(); b2[2] = (b2n / a0n).toFloat()
            a1[2] = (a1n / a0n).toFloat(); a2[2] = (a2n / a0n).toFloat()
        }
    }

    /** Processes interleaved float PCM in-place. No allocations, safe for audio thread. */
    fun processSamples(buffer: FloatArray, frames: Int, channelCount: Int) {
        if (!enabled) return
        val ch = channelCount.coerceIn(1, 8)
        for (frame in 0 until frames) {
            for (c in 0 until ch) {
                val idx = frame * ch + c
                if (idx >= buffer.size) return
                buffer[idx] = processOne(buffer[idx], c)
            }
        }
    }

    /** Allocation-free processing directly on a native FloatBuffer (WebRTC audio thread). */
    fun processFloatBuffer(fb: java.nio.FloatBuffer, totalFloats: Int, channelCount: Int) {
        if (!enabled) return
        val ch = channelCount.coerceIn(1, 8)
        for (i in 0 until totalFloats) {
            val v = fb.get(i)
            fb.put(i, processOne(v, i % ch))
        }
    }

    private fun processOne(sample: Float, c: Int): Float {
        var x = sample
        for (s in 0 until stages) {
            val y = b0[s] * x + z1[s][c]
            z1[s][c] = b1[s] * x - a1[s] * y + z2[s][c]
            z2[s][c] = b2[s] * x - a2[s] * y
            x = y
        }
        return x.coerceIn(-1f, 1f)
    }
}
