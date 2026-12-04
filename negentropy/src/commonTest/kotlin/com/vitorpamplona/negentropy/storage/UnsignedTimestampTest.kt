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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Timestamps are unsigned 64-bit values carried in a Long, as in the reference: 2^63 and up are
 * negative Longs that sort after every smaller timestamp, and -1 (2^64 - 1) is infinity.
 */
class UnsignedTimestampTest {
    private val ascending =
        listOf(
            0L,
            1677970534L,
            Long.MAX_VALUE, // 2^63 - 1: an ordinary timestamp, no longer infinity
            Long.MIN_VALUE, // 2^63
            -3L, // 2^64 - 3
            -2L, // 2^64 - 2
        )

    private fun id(n: Int) = Id(ByteArray(Id.SIZE) { (n * 7 + it).toByte() })

    @Test
    fun timestampsCompareUnsigned() {
        for (i in ascending.indices) {
            for (j in ascending.indices) {
                assertEquals(i.compareTo(j), compareTimestamps(ascending[i], ascending[j]).coerceIn(-1, 1), "$i vs $j")
            }
            assertTrue(compareTimestamps(ascending[i], Bound.INFINITY) < 0)
        }
    }

    @Test
    fun boundsAndUnitsOrderUnsigned() {
        for (i in 1 until ascending.size) {
            assertTrue(Bound(ascending[i - 1]) < Bound(ascending[i]))
            assertTrue(StorageUnit(ascending[i - 1], id(1)) < StorageUnit(ascending[i], id(0)))
            assertTrue(Bound(ascending[i]) < Bound(Bound.INFINITY))
        }
    }

    @Test
    fun sealSortsUnsigned() {
        for (storage in listOf(StorageVector(), PrefixSumStorageVector())) {
            // inserted in reverse, two ids per timestamp
            ascending.indices.reversed().forEach {
                storage.insert(ascending[it], id(2 * it + 1))
                storage.insert(ascending[it], id(2 * it))
            }
            storage.seal()

            assertEquals(ascending.flatMap { listOf(it, it) }, (0 until storage.size()).map { storage.getItem(it).timestamp })
        }
    }

    @Test
    fun boundSearchIsUnsigned() {
        val storage = StorageVector()
        ascending.forEachIndexed { i, ts -> storage.insert(ts, id(i)) }
        storage.seal()

        ascending.forEachIndexed { i, ts ->
            assertEquals(i, storage.indexAtOrBeforeBound(Bound(ts), 0, storage.size()), "bound at $ts")
        }
        assertEquals(storage.size(), storage.indexAtOrBeforeBound(Bound(Bound.INFINITY), 0, storage.size()))
    }

    @Test
    fun boundSearchMatchesLinearScanInEverySubrange() {
        // Ranges wholly below 2^63, wholly above it, crossing it, and empty; bounds between,
        // at and past every item, with and without id prefixes.
        val timestamps = listOf(0L, 5L, 5L, Long.MAX_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, -5L, -2L)
        val bounds =
            (timestamps + listOf(1L, 6L, Long.MIN_VALUE + 1, -3L, Bound.INFINITY)).flatMap {
                listOf(Bound(it), Bound(it, HashedByteArray(id(3).bytes.copyOf(4))), Bound(it, HashedByteArray(ByteArray(Id.SIZE) { -1 })))
            }
        for (storage in listOf(StorageVector(), PrefixSumStorageVector())) {
            timestamps.forEachIndexed { i, ts -> storage.insert(ts, id(i)) }
            storage.seal()
            val items = (0 until storage.size()).map { storage.getItem(it) }

            for (begin in 0..items.size) {
                for (end in begin..items.size) {
                    for (bound in bounds) {
                        val expected = (begin until end).firstOrNull { Bound(items[it].timestamp, items[it].id) >= bound } ?: end
                        assertEquals(expected, storage.indexAtOrBeforeBound(bound, begin, end), "[$begin, $end) bound ${bound.timestamp}")
                    }
                }
            }
        }
    }
}
