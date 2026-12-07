package dev.janis.tinypro.device

/**
 * MIFARE Classic key recovery from two authentication traces (mfkey32v2).
 *
 * This is a Kotlin port of the Crypto1 state recovery used by the Proxmark3
 * `mfkey32v2` tool. Algorithm and constants come from crapto1:
 *
 *   Copyright (C) 2008-2014 bla <blapost@gmail.com>
 *   Copyright (C) Proxmark3 contributors
 *   Licensed under the GNU General Public License v3 or later.
 *
 * Tiny Pro Studio is GPL-3.0; see LICENSE and the in-app licenses screen.
 * Use this only on cards and readers you own or are allowed to test.
 *
 * Inputs are the four-byte values in the order they appear on the air, read
 * as big-endian integers. A recovery needs two authentication attempts for
 * the same key (same UID, block and key A/B) with different card nonces.
 */
internal object Mfkey32 {
    private const val LF_POLY_ODD = 0x29CE5C
    private const val LF_POLY_EVEN = 0x870804
    private const val FILTER_POLY = 0xEC57E80A.toInt()

    /** Recovers a 48-bit key, or null when this pair does not yield one. */
    fun recoverKey(
        uid: Int,
        nt0: Int,
        nr0Enc: Int,
        ar0Enc: Int,
        nt1: Int,
        nr1Enc: Int,
        ar1Enc: Int,
    ): Long? {
        val ks0 = ar0Enc xor prngSuccessor(nt0, 64)
        val ks1 = ar1Enc xor prngSuccessor(nt1, 64)

        var oks = 0
        var eks = 0
        for (i in 31 downTo 0 step 2) oks = (oks shl 1) or beBit(ks0, i)
        for (i in 30 downTo 0 step 2) eks = (eks shl 1) or beBit(ks0, i)

        // Initial candidates: every 20-bit state that produces the first
        // keystream bit. One list for the odd and one for the even LFSR half.
        var odd = IntArray(1 shl 20)
        var even = IntArray(1 shl 20)
        var oddCount = 0
        var evenCount = 0
        for (i in (1 shl 20) downTo 0) {
            if (filter(i) == (oks and 1)) odd[oddCount++] = i
            if (filter(i) == (eks and 1)) even[evenCount++] = i
        }

        // 10 keystream bits are enough to shrink the candidate sets before
        // the recursive part starts.
        for (i in 0 until 4) {
            oks = oks ushr 1
            eks = eks ushr 1
            odd = extendSimple(odd, oddCount, oks and 1)
            oddCount = odd.size
            even = extendSimple(even, evenCount, eks and 1)
            evenCount = even.size
        }

        // mfkey32v2 calls lfsr_recovery32(ks2, 0): no known input at the time
        // the keystream was generated.
        return recover(
            odd, 0, oddCount, oks,
            even, 0, evenCount, eks,
            rem = 11, input = 0,
            uid = uid, nt0 = nt0, nr0Enc = nr0Enc,
            nt1 = nt1, nr1Enc = nr1Enc, ks1 = ks1,
        )
    }

    /**
     * Recursively narrows the two candidate tables, four keystream bits at a
     * time. Returns the first key that verifies against the second trace.
     */
    private fun recover(
        odd: IntArray, oddStart: Int, oddCount: Int, oks: Int,
        even: IntArray, evenStart: Int, evenCount: Int, eks: Int,
        rem: Int,
        input: Int,
        uid: Int,
        nt0: Int,
        nr0Enc: Int,
        nt1: Int,
        nr1Enc: Int,
        ks1: Int,
    ): Long? {
        if (rem == -1) {
            for (ei in 0 until evenCount) {
                var e = even[evenStart + ei]
                e = (e shl 1) xor parity(e and LF_POLY_EVEN) xor (if (input and 4 != 0) 1 else 0)
                for (oi in 0 until oddCount) {
                    val o = odd[oddStart + oi]
                    val state = Crypto1State()
                    state.even = o
                    state.odd = e xor parity(o and LF_POLY_ODD)

                    state.rollbackWord(0, false)
                    state.rollbackWord(nr0Enc, true)
                    state.rollbackWord(uid xor nt0, false)
                    val key = state.lfsr()

                    val check = Crypto1State(key)
                    check.word(uid xor nt1, false)
                    check.word(nr1Enc, true)
                    if (ks1 == check.word(0, false)) return key
                }
            }
            return null
        }

        var o = odd
        var oStart = oddStart
        var oCount = oddCount
        var e = even
        var eStart = evenStart
        var eCount = evenCount
        var oksLeft = oks
        var eksLeft = eks
        var inputLeft = input
        var remaining = rem

        var i = 0
        while (i < 4 && remaining-- > 0) {
            oksLeft = oksLeft ushr 1
            eksLeft = eksLeft ushr 1
            inputLeft = inputLeft ushr 2

            o = extend(o, oStart, oCount, oksLeft and 1, LF_POLY_EVEN shl 1 or 1, LF_POLY_ODD shl 1, 0)
            oStart = 0
            oCount = o.size
            if (oCount == 0) return null

            e = extend(e, eStart, eCount, eksLeft and 1, LF_POLY_ODD, LF_POLY_EVEN shl 1 or 1, inputLeft and 3)
            eStart = 0
            eCount = e.size
            if (eCount == 0) return null
            i++
        }

        countingSort(o, oCount)
        countingSort(e, eCount)

        val oddBuckets = bucketStarts(o, oCount)
        val evenBuckets = bucketStarts(e, eCount)

        // C recurses from the highest bucket down; keeping the same order
        // makes the common case find the matching key a little sooner.
        for (b in 255 downTo 0) {
            val oc = oddBuckets[b + 1] - oddBuckets[b]
            val ec = evenBuckets[b + 1] - evenBuckets[b]
            if (oc > 0 && ec > 0) {
                val key = recover(
                    o, oddBuckets[b], oc, oksLeft,
                    e, evenBuckets[b], ec, eksLeft,
                    remaining, inputLeft,
                    uid, nt0, nr0Enc, nt1, nr1Enc, ks1,
                )
                if (key != null) return key
            }
        }
        return null
    }

    private fun extendSimple(src: IntArray, count: Int, bit: Int): IntArray {
        val dst = IntArray(maxOf(16, count * 2))
        var m = 0
        for (i in 0 until count) {
            val x = src[i] shl 1
            val f0 = filter(x)
            val f1 = filter(x or 1)
            if (f0 != f1) {
                dst[m++] = x or (f0 xor bit)
            } else if (f0 == bit) {
                dst[m++] = x
                dst[m++] = x or 1
            }
        }
        return if (m == dst.size) dst else dst.copyOf(m)
    }

    private fun extend(
        src: IntArray,
        offset: Int,
        count: Int,
        bit: Int,
        mask1: Int,
        mask2: Int,
        input: Int,
    ): IntArray {
        val dst = IntArray(maxOf(16, count * 2))
        var m = 0
        val inTop = input shl 24
        for (i in 0 until count) {
            val x = src[offset + i] shl 1
            val f0 = filter(x)
            val f1 = filter(x or 1)
            if (f0 != f1) {
                dst[m++] = updateContribution(x or (f0 xor bit), mask1, mask2) xor inTop
            } else if (f0 == bit) {
                dst[m++] = updateContribution(x, mask1, mask2) xor inTop
                dst[m++] = updateContribution(x or 1, mask1, mask2) xor inTop
            }
        }
        return if (m == dst.size) dst else dst.copyOf(m)
    }

    private fun updateContribution(item: Int, mask1: Int, mask2: Int): Int {
        var p = item ushr 25
        p = (p shl 1) or parity(item and mask1)
        p = (p shl 1) or parity(item and mask2)
        return (p shl 24) or (item and 0xFFFFFF)
    }

    /** Counting sort by the top byte (the linear-contribution bucket). */
    private fun countingSort(a: IntArray, count: Int) {
        val cnt = IntArray(257)
        for (i in 0 until count) cnt[(a[i] ushr 24) + 1]++
        for (i in 1 until cnt.size) cnt[i] += cnt[i - 1]
        val out = IntArray(count)
        for (i in 0 until count) out[cnt[a[i] ushr 24]++] = a[i]
        out.copyInto(a, 0, 0, count)
    }

    private fun bucketStarts(a: IntArray, count: Int): IntArray {
        val starts = IntArray(257)
        for (i in 0 until count) starts[(a[i] ushr 24) + 1]++
        for (i in 1 until starts.size) starts[i] += starts[i - 1]
        return starts
    }

    private fun filter(x: Int): Int {
        var f = 0xf22c0 ushr (x and 0xF) and 16
        f = f or (0x6c9c0 ushr (x ushr 4 and 0xF) and 8)
        f = f or (0x3c8b0 ushr (x ushr 8 and 0xF) and 4)
        f = f or (0x1e458 ushr (x ushr 12 and 0xF) and 2)
        f = f or (0x0d938 ushr (x ushr 16 and 0xF) and 1)
        return FILTER_POLY ushr f and 1
    }

    private fun parity(x: Int): Int = Integer.bitCount(x) and 1

    private fun beBit(x: Int, n: Int): Int = (x ushr (n xor 24)) and 1

    private fun prngSuccessor(value: Int, clocks: Int): Int {
        var x = Integer.reverseBytes(value)
        repeat(clocks) {
            // Parentheses matter: Kotlin's bitwise infix functions all have
            // the same precedence, unlike Java's >>> and ^.
            val feedback = (x ushr 16) xor (x ushr 18) xor (x ushr 19) xor (x ushr 21)
            x = (x ushr 1) or (feedback shl 31)
        }
        return Integer.reverseBytes(x)
    }

    private class Crypto1State {
        var odd = 0
        var even = 0

        constructor()

        constructor(key: Long) {
            for (i in 47 downTo 1 step 2) {
                odd = (odd shl 1) or ((key ushr ((i - 1) xor 7)) and 1L).toInt()
                even = (even shl 1) or ((key ushr (i xor 7)) and 1L).toInt()
            }
        }

        fun word(input: Int, encrypted: Boolean): Int {
            var ret = 0
            for (i in 0 until 32) {
                ret = ret or (bit(beBit(input, i), encrypted) shl (i xor 24))
            }
            return ret
        }

        fun rollbackWord(input: Int, feedback: Boolean): Int {
            var ret = 0
            for (i in 31 downTo 0) {
                ret = ret or (rollbackBit(beBit(input, i), feedback) shl (i xor 24))
            }
            return ret
        }

        private fun bit(input: Int, encrypted: Boolean): Int {
            val ret = filter(odd)
            var feed = ret and (if (encrypted) 1 else 0)
            feed = feed xor (if (input != 0) 1 else 0)
            feed = feed xor (LF_POLY_ODD and odd)
            feed = feed xor (LF_POLY_EVEN and even)
            even = (even shl 1) or parity(feed)
            val t = odd
            odd = even
            even = t
            return ret
        }

        private fun rollbackBit(input: Int, feedback: Boolean): Int {
            odd = odd and 0xFFFFFF
            val t = odd
            odd = even
            even = t

            var out = even and 1
            even = even ushr 1
            out = out xor (LF_POLY_EVEN and even)
            out = out xor (LF_POLY_ODD and odd)
            out = out xor (if (input != 0) 1 else 0)
            val ret = filter(odd)
            out = out xor (ret and (if (feedback) 1 else 0))
            even = even or (parity(out) shl 23)
            return ret
        }

        fun lfsr(): Long {
            var l = 0L
            for (i in 23 downTo 0) {
                l = (l shl 1) or ((odd ushr (i xor 3)) and 1).toLong()
                l = (l shl 1) or ((even ushr (i xor 3)) and 1).toLong()
            }
            return l
        }
    }
}
