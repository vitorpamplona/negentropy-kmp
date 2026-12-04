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

import com.vitorpamplona.negentropy.storage.StorageVector
import com.vitorpamplona.negentropy.testutils.StorageAssets
import kotlin.test.Test
import kotlin.test.assertFailsWith

/**
 * A peer's message is untrusted input: a truncated or malformed one must be rejected with an
 * [IllegalArgumentException], never hang, exhaust memory or be misread as a valid message.
 */
@OptIn(ExperimentalStdlibApi::class)
class NegentropyMalformedMessageTest {
    private fun responder() = Negentropy(StorageVector().apply { seal() })

    private fun assertRejected(hex: String) {
        assertFailsWith<IllegalArgumentException>(hex) { responder().reconcile(hex.hexToByteArray()) }
    }

    @Test
    fun truncatedVarIntIsRejected() {
        // ends before the bound's prefix length
        assertRejected("6100")
        // ends inside the timestamp
        assertRejected("6180")
        // ends before the mode
        assertRejected("610000")
        // ends before the id count
        assertRejected("61000002")
    }

    @Test
    fun overlongVarIntIsRejected() {
        // a timestamp of more than 64 bits
        assertRejected("61" + "ff".repeat(10) + "7f" + "0000")
    }

    @Test
    fun boundPrefixLongerThanIdIsRejected() {
        assertRejected("610021" + "00".repeat(33) + "00")
    }

    @Test
    fun boundPrefixPastEndIsRejected() {
        // claims Int.MAX_VALUE bytes of prefix
        assertRejected("6100" + "87ffffff7f")
    }

    @Test
    fun idCountPastEndIsRejectedBeforeAllocating() {
        // claims 2^32 - 1 ids and holds none
        assertRejected("61000002" + "8fffffff7f")
        // claims Int.MAX_VALUE ids and holds one
        assertRejected("61000002" + "87ffffff7f" + "00".repeat(32))
        // claims two ids and holds one
        assertRejected("6100000202" + "00".repeat(32))
    }

    @Test
    fun fingerprintPastEndIsRejected() {
        assertRejected("61000001" + "00".repeat(15))
    }

    @Test
    fun unknownModeIsRejected() {
        assertRejected("61000003")
        // 2^32 truncates to Int 0, which would read as a skip
        assertRejected("610000" + "9080808000")
    }

    @Test
    fun everyTruncationOfAValidMessageParsesOrIsRejected() {
        val message = Negentropy(StorageAssets.defaultStorage()).initiate()

        for (size in 1 until message.size) {
            val prefix = message.copyOf(size)
            try {
                Negentropy(StorageAssets.defaultStorage()).reconcile(prefix)
            } catch (e: IllegalArgumentException) {
                // rejected: fine
            }
        }
    }
}
