/*
 * Copyright (c) 2024 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.negentropy.storage

val BOUND_ZERO = HashedByteArray(ByteArray(0))

/**
 * Orders two timestamps as unsigned 64-bit integers, as the reference's `uint64_t` timestamps do.
 *
 * Timestamps are carried in a [Long], but its bits are read as unsigned: values from 2^63 up are
 * negative [Long]s and sort after every value below 2^63, and -1 (2^64 - 1) is [Bound.INFINITY].
 */
internal fun compareTimestamps(
    a: Long,
    b: Long,
): Int {
    // Same order as (a xor Long.MIN_VALUE).compareTo(b xor Long.MIN_VALUE), without allocating on
    // Kotlin/JS, where a Long is an object: each xor, each Long literal and each comparison of two
    // Longs with the same sign creates one. toDouble() keeps the sign exactly and allocates nothing.
    val aNegative = a.toDouble() < 0.0
    val bNegative = b.toDouble() < 0.0
    return if (aNegative == bNegative) {
        a.compareTo(b)
    } else if (aNegative) {
        1
    } else {
        -1
    }
}

/**
 * A position in the sorted item order: everything below it comes before [timestamp], or at
 * [timestamp] with an id below [prefix]. [timestamp] is an unsigned 64-bit value; see
 * [INFINITY].
 */
class Bound(
    val timestamp: Long,
    val prefix: HashedByteArray = BOUND_ZERO,
) : Comparable<Bound> {
    companion object {
        /**
         * The timestamp of the bound past every item: 2^64 - 1, the reference's `UINT64_MAX`,
         * which is -1 as a [Long]. Encoded on the wire as a zero timestamp delta.
         */
        const val INFINITY: Long = -1L
    }

    init {
        require(prefix.bytes.size <= Id.SIZE) { "bound prefix too long. Expected ${Id.SIZE}, found ${prefix.bytes.size}" }
    }

    override fun compareTo(other: Bound): Int =
        if (timestamp == other.timestamp) {
            prefix.compareTo(other.prefix)
        } else {
            compareTimestamps(timestamp, other.timestamp)
        }
}
