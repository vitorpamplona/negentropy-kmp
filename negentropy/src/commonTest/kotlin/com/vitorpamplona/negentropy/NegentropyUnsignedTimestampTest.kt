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
package com.vitorpamplona.negentropy

import com.vitorpamplona.negentropy.storage.IStorage
import com.vitorpamplona.negentropy.storage.Id
import com.vitorpamplona.negentropy.storage.PrefixSumStorageVector
import com.vitorpamplona.negentropy.storage.StorageVector
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Reconciles sets whose timestamps span the whole unsigned 64-bit range. The reference reads
 * timestamps as uint64_t, so a peer can hold items at 2^63 and up; reading them as signed Longs
 * put their bounds below every ordinary item and produced spurious have/need ids.
 */
class NegentropyUnsignedTimestampTest {
    private val timestampPool =
        listOf(0L, 1L, 1677970534L, 1677970535L, Long.MAX_VALUE - 1, Long.MAX_VALUE, Long.MIN_VALUE, Long.MIN_VALUE + 1, -4L, -3L, -2L)

    private fun reconcile(
        newStorage: () -> IStorage,
        frameSizeLimit: Long,
        seed: Int,
    ) {
        val random = Random(seed)
        val clientStorage = newStorage()
        val serverStorage = newStorage()
        val onlyClient = mutableSetOf<Id>()
        val onlyServer = mutableSetOf<Id>()

        repeat(3000) {
            // mostly ordinary timestamps, plus runs at the top of the range
            val timestamp = if (random.nextInt(4) == 0) timestampPool.random(random) else 1677970534L + random.nextInt(2000)
            val id = Id(random.nextBytes(Id.SIZE))
            when (random.nextInt(10)) {
                0 -> {
                    clientStorage.insert(timestamp, id)
                    onlyClient.add(id)
                }

                1 -> {
                    serverStorage.insert(timestamp, id)
                    onlyServer.add(id)
                }

                else -> {
                    clientStorage.insert(timestamp, id)
                    serverStorage.insert(timestamp, id)
                }
            }
        }
        clientStorage.seal()
        serverStorage.seal()

        val client = Negentropy(clientStorage, frameSizeLimit)
        val server = Negentropy(serverStorage, frameSizeLimit)
        val haves = mutableListOf<Id>()
        val needs = mutableListOf<Id>()

        var msg: ByteArray? = client.initiate()
        var rounds = 0
        while (msg != null) {
            // a misplaced bound can keep splitting the same range forever: fail instead of hanging
            assertTrue(++rounds <= 100, "reconciliation did not finish in 100 rounds")
            val response = server.reconcile(msg).msg!!
            val result = client.reconcile(response)
            haves.addAll(result.sendIds)
            needs.addAll(result.needIds)
            msg = result.msg
        }

        // exactly the differences, each once: no spurious ids from misplaced bounds
        assertEquals(onlyClient, haves.toSet())
        assertEquals(onlyServer, needs.toSet())
        assertEquals(haves.size, haves.toSet().size)
        assertEquals(needs.size, needs.toSet().size)
    }

    @Test
    fun reconcilesWithoutFrameLimit() {
        for (seed in 1..5) {
            reconcile(::StorageVector, 0, seed)
            reconcile(::PrefixSumStorageVector, 0, seed)
        }
    }

    @Test
    fun reconcilesWithFrameLimit() {
        for (seed in 1..5) {
            reconcile(::StorageVector, 4096, seed)
            reconcile(::PrefixSumStorageVector, 4096, seed)
        }
    }
}
