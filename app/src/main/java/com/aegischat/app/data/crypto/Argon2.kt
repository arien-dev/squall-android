package com.aegischat.app.data.crypto

/**
 * Pure-Kotlin Argon2id (RFC 9106) with a minimal BLAKE2b implementation.
 *
 * The SQUALL web client derives the private-key vault key with Argon2id
 * (m=32768 KiB, t=3, p=1, hashLength=32) via hash-wasm. This implementation matches
 * those parameters and produces identical output without adding a native dependency.
 */
object Argon2 {
    const val TYPE_ARGON2D = 0
    const val TYPE_ARGON2I = 1
    const val TYPE_ARGON2ID = 2

    private const val BLOCK_INTS = 128
    private const val BLOCK_BYTES = 1024
    private const val ADDRESSES_IN_BLOCK = 128
    private const val VERSION_13 = 0x13

    private val iv = longArrayOf(
        0x6a09e667f3bcc908L, -0x4498517a7b3558c5L, 0x3c6ef372fe94f82bL, -0x5ab00ac5a0e2c90fL,
        0x510e527fade682d1L, -0x64fa9773d4c193e1L, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L,
    )

    private val sigma = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
        intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
        intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
        intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
        intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
        intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
        intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
        intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
        intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
    )

    /** Argon2id with empty secret and associated data. */
    fun argon2id(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int = 3,
        memoryKiB: Int = 32768,
        parallelism: Int = 1,
        hashLength: Int = 32,
    ): ByteArray = hash(password, salt, iterations, memoryKiB, parallelism, hashLength, TYPE_ARGON2ID, VERSION_13)

    fun hash(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        memoryKiB: Int,
        parallelism: Int,
        hashLength: Int,
        type: Int = TYPE_ARGON2ID,
        version: Int = VERSION_13,
        secret: ByteArray = ByteArray(0),
        associatedData: ByteArray = ByteArray(0),
    ): ByteArray {
        require(iterations >= 1) { "iterations must be >= 1" }
        require(parallelism >= 1) { "parallelism must be >= 1" }
        require(memoryKiB >= 8 * parallelism) { "memory too small" }
        require(hashLength >= 4) { "hash length too small" }
        require(salt.size >= 8) { "salt too short" }

        val h0 = Blake2b(64).apply {
            updateLe32(parallelism)
            updateLe32(hashLength)
            updateLe32(memoryKiB)
            updateLe32(iterations)
            updateLe32(version)
            updateLe32(type)
            updateLe32(password.size)
            update(password)
            updateLe32(salt.size)
            update(salt)
            updateLe32(secret.size)
            update(secret)
            updateLe32(associatedData.size)
            update(associatedData)
        }.digest()

        val memoryBlocks = (memoryKiB / (4 * parallelism)) * (4 * parallelism)
        val laneLength = memoryBlocks / parallelism
        val segmentLength = laneLength / 4
        val blocks = Array(parallelism) { Array(laneLength) { LongArray(BLOCK_INTS) } }

        val seed = ByteArray(h0.size + 8)
        System.arraycopy(h0, 0, seed, 0, h0.size)

        for (lane in 0 until parallelism) {
            putIntLe(seed, h0.size, 0)
            putIntLe(seed, h0.size + 4, lane)
            blocks[lane][0] = bytesToBlock(blake2bLong(seed, BLOCK_BYTES))
            putIntLe(seed, h0.size, 1)
            blocks[lane][1] = bytesToBlock(blake2bLong(seed, BLOCK_BYTES))
        }

        val zero = LongArray(BLOCK_INTS)
        val inputBlock = LongArray(BLOCK_INTS)
        val addressBlock = LongArray(BLOCK_INTS)
        val rScratch = LongArray(BLOCK_INTS)
        val tmpScratch = LongArray(BLOCK_INTS)

        for (pass in 0 until iterations) {
            for (slice in 0 until 4) {
                for (lane in 0 until parallelism) {
                    val dataIndependent = type == TYPE_ARGON2I ||
                        (type == TYPE_ARGON2ID && pass == 0 && slice < 2)
                    if (dataIndependent) {
                        inputBlock.fill(0)
                        inputBlock[0] = pass.toLong()
                        inputBlock[1] = lane.toLong()
                        inputBlock[2] = slice.toLong()
                        inputBlock[3] = memoryBlocks.toLong()
                        inputBlock[4] = iterations.toLong()
                        inputBlock[5] = type.toLong()
                    }
                    val startingIndex = if (pass == 0 && slice == 0) 2 else 0
                    for (index in startingIndex until segmentLength) {
                        val curr = slice * segmentLength + index
                        val prevIdx = if (curr > 0) curr - 1 else laneLength - 1
                        val pseudo: Long
                        if (dataIndependent) {
                            if (index == startingIndex || index % ADDRESSES_IN_BLOCK == 0) {
                                inputBlock[6] = inputBlock[6] + 1
                                fillBlock(zero, inputBlock, addressBlock, false, rScratch, tmpScratch)
                                fillBlock(zero, addressBlock, addressBlock, false, rScratch, tmpScratch)
                            }
                            pseudo = addressBlock[index % ADDRESSES_IN_BLOCK]
                        } else {
                            pseudo = blocks[lane][prevIdx][0]
                        }
                        val j1 = pseudo and 0xffffffffL
                        val j2 = (pseudo ushr 32) and 0xffffffffL
                        val refLane = if (pass == 0 && slice == 0) lane else (j2 % parallelism).toInt()
                        val sameLane = refLane == lane
                        val refAreaSize: Long = when {
                            pass == 0 -> when {
                                slice == 0 -> (index - 1).toLong()
                                sameLane -> (slice * segmentLength + index - 1).toLong()
                                else -> (slice * segmentLength + if (index == 0) -1 else 0).toLong()
                            }
                            sameLane -> (laneLength - segmentLength + index - 1).toLong()
                            else -> (laneLength - segmentLength + if (index == 0) -1 else 0).toLong()
                        }
                        val rel0 = (j1 * j1) ushr 32
                        val rel = refAreaSize - 1 - ((refAreaSize * rel0) ushr 32)
                        val startPos = if (pass == 0) 0 else if (slice == 3) 0 else (slice + 1) * segmentLength
                        val absPos = ((startPos + rel) % laneLength).toInt()
                        if (pass > 0) {
                            fillBlock(
                                blocks[lane][prevIdx],
                                blocks[refLane][absPos],
                                blocks[lane][curr],
                                true,
                                rScratch,
                                tmpScratch,
                            )
                        } else {
                            fillBlock(
                                blocks[lane][prevIdx],
                                blocks[refLane][absPos],
                                blocks[lane][curr],
                                false,
                                rScratch,
                                tmpScratch,
                            )
                        }
                    }
                }
            }
        }

        val finalBlock = blocks[0][laneLength - 1].copyOf()
        for (lane in 1 until parallelism) {
            val last = blocks[lane][laneLength - 1]
            for (i in 0 until BLOCK_INTS) finalBlock[i] = finalBlock[i] xor last[i]
        }
        return blake2bLong(blockToBytes(finalBlock), hashLength)
    }

    private fun fillBlock(
        prev: LongArray,
        ref: LongArray,
        next: LongArray,
        withXor: Boolean,
        r: LongArray,
        tmp: LongArray,
    ) {
        for (i in 0 until BLOCK_INTS) {
            val value = ref[i] xor prev[i]
            r[i] = value
            tmp[i] = if (withXor) value xor next[i] else value
        }
        for (i in 0 until 8) {
            val base = 16 * i
            p(r, base, base + 1, base + 2, base + 3, base + 4, base + 5, base + 6, base + 7,
                base + 8, base + 9, base + 10, base + 11, base + 12, base + 13, base + 14, base + 15)
        }
        for (i in 0 until 8) {
            val b = 2 * i
            p(
                r, b, b + 1, b + 16, b + 17, b + 32, b + 33, b + 48, b + 49,
                b + 64, b + 65, b + 80, b + 81, b + 96, b + 97, b + 112, b + 113,
            )
        }
        for (i in 0 until BLOCK_INTS) next[i] = r[i] xor tmp[i]
    }

    private fun p(
        v: LongArray,
        a0: Int, a1: Int, a2: Int, a3: Int, a4: Int, a5: Int, a6: Int, a7: Int,
        a8: Int, a9: Int, a10: Int, a11: Int, a12: Int, a13: Int, a14: Int, a15: Int,
    ) {
        g(v, a0, a4, a8, a12)
        g(v, a1, a5, a9, a13)
        g(v, a2, a6, a10, a14)
        g(v, a3, a7, a11, a15)
        g(v, a0, a5, a10, a15)
        g(v, a1, a6, a11, a12)
        g(v, a2, a7, a8, a13)
        g(v, a3, a4, a9, a14)
    }

    private fun g(v: LongArray, a: Int, b: Int, c: Int, d: Int) {
        var va = v[a]
        var vb = v[b]
        var vc = v[c]
        var vd = v[d]
        va = blamka(va, vb)
        vd = java.lang.Long.rotateRight(vd xor va, 32)
        vc = blamka(vc, vd)
        vb = java.lang.Long.rotateRight(vb xor vc, 24)
        va = blamka(va, vb)
        vd = java.lang.Long.rotateRight(vd xor va, 16)
        vc = blamka(vc, vd)
        vb = java.lang.Long.rotateRight(vb xor vc, 63)
        v[a] = va
        v[b] = vb
        v[c] = vc
        v[d] = vd
    }

    private fun blamka(x: Long, y: Long): Long =
        x + y + 2L * (x and 0xffffffffL) * (y and 0xffffffffL)

    private fun blake2bLong(input: ByteArray, outLen: Int): ByteArray {
        if (outLen <= 64) {
            val h = Blake2b(outLen)
            h.updateLe32(outLen)
            h.update(input)
            return h.digest()
        }
        var v = Blake2b(64).apply {
            updateLe32(outLen)
            update(input)
        }.digest()
        val out = java.io.ByteArrayOutputStream(outLen)
        out.write(v, 0, 32)
        var remaining = outLen - 32
        while (remaining > 64) {
            v = Blake2b(64).apply { update(v) }.digest()
            out.write(v, 0, 32)
            remaining -= 32
        }
        val last = Blake2b(remaining).apply { update(v) }.digest()
        out.write(last, 0, last.size)
        return out.toByteArray()
    }

    private fun bytesToBlock(bytes: ByteArray): LongArray {
        val out = LongArray(BLOCK_INTS)
        for (i in 0 until BLOCK_INTS) {
            var value = 0L
            val offset = i * 8
            for (j in 7 downTo 0) {
                value = (value shl 8) or (bytes[offset + j].toLong() and 0xffL)
            }
            out[i] = value
        }
        return out
    }

    private fun blockToBytes(block: LongArray): ByteArray {
        val out = ByteArray(BLOCK_BYTES)
        for (i in 0 until BLOCK_INTS) {
            var value = block[i]
            val offset = i * 8
            for (j in 0 until 8) {
                out[offset + j] = (value and 0xffL).toByte()
                value = value ushr 8
            }
        }
        return out
    }

    private fun putIntLe(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xff).toByte()
        target[offset + 1] = ((value ushr 8) and 0xff).toByte()
        target[offset + 2] = ((value ushr 16) and 0xff).toByte()
        target[offset + 3] = ((value ushr 24) and 0xff).toByte()
    }

    /** Minimal BLAKE2b (unkeyed) supporting digest lengths 1..64. */
    private class Blake2b(private val outLen: Int) {
        private val h = iv.copyOf()
        private val buffer = ByteArray(128)
        private var bufferLen = 0
        private var totalLen = 0L

        init {
            h[0] = h[0] xor (0x01010000L or outLen.toLong())
        }

        fun update(data: ByteArray) {
            var offset = 0
            var len = data.size
            while (len > 0) {
                if (bufferLen == 128) {
                    compress(totalLen, false)
                    bufferLen = 0
                }
                val take = minOf(128 - bufferLen, len)
                System.arraycopy(data, offset, buffer, bufferLen, take)
                bufferLen += take
                offset += take
                len -= take
                totalLen += take
            }
        }

        fun updateLe32(value: Int) {
            update(byteArrayOf(
                (value and 0xff).toByte(),
                ((value ushr 8) and 0xff).toByte(),
                ((value ushr 16) and 0xff).toByte(),
                ((value ushr 24) and 0xff).toByte(),
            ))
        }

        fun digest(): ByteArray {
            val t = totalLen
            // Pad remaining buffer with zeros and compress with final flag.
            for (i in bufferLen until 128) buffer[i] = 0
            compress(t, true)
            val out = ByteArray(outLen)
            for (i in 0 until outLen) {
                val word = h[i / 8]
                out[i] = (word ushr (8 * (i % 8))).toByte()
            }
            return out
        }

        private fun compress(byteCount: Long, final: Boolean) {
            val m = LongArray(16)
            for (i in 0 until 16) {
                var value = 0L
                val offset = i * 8
                for (j in 7 downTo 0) {
                    value = (value shl 8) or (buffer[offset + j].toLong() and 0xffL)
                }
                m[i] = value
            }
            val v = LongArray(16)
            System.arraycopy(h, 0, v, 0, 8)
            System.arraycopy(iv, 0, v, 8, 8)
            v[12] = v[12] xor byteCount
            v[13] = v[13] xor ((byteCount ushr 32) ushr 32)
            if (final) v[14] = v[14] xor -1L
            var round = 0
            while (round < 12) {
                val s = sigma[round]
                g256(v, 0, 4, 8, 12, m[s[0]], m[s[1]])
                g256(v, 1, 5, 9, 13, m[s[2]], m[s[3]])
                g256(v, 2, 6, 10, 14, m[s[4]], m[s[5]])
                g256(v, 3, 7, 11, 15, m[s[6]], m[s[7]])
                g256(v, 0, 5, 10, 15, m[s[8]], m[s[9]])
                g256(v, 1, 6, 11, 12, m[s[10]], m[s[11]])
                g256(v, 2, 7, 8, 13, m[s[12]], m[s[13]])
                g256(v, 3, 4, 9, 14, m[s[14]], m[s[15]])
                round++
            }
            for (i in 0 until 8) h[i] = h[i] xor v[i] xor v[i + 8]
        }
    }

    private fun g256(v: LongArray, a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
        var va = v[a]
        var vb = v[b]
        var vc = v[c]
        var vd = v[d]
        va = va + vb + x
        vd = java.lang.Long.rotateRight(vd xor va, 32)
        vc = vc + vd
        vb = java.lang.Long.rotateRight(vb xor vc, 24)
        va = va + vb + y
        vd = java.lang.Long.rotateRight(vd xor va, 16)
        vc = vc + vd
        vb = java.lang.Long.rotateRight(vb xor vc, 63)
        v[a] = va
        v[b] = vb
        v[c] = vc
        v[d] = vd
    }
}
