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
package com.vitorpamplona.negentropy.message

import com.vitorpamplona.negentropy.Negentropy
import com.vitorpamplona.negentropy.storage.StorageVector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MessageConsumerTest {
    @OptIn(ExperimentalStdlibApi::class)
    @Test
    fun testTimestampInDecoder() {
        val operator = MessageConsumer("86a091d70e0202".hexToByteArray())

        assertEquals(1678011277, operator.decodeTimestampIn())
        assertEquals(1678011278, operator.decodeTimestampIn())
        assertEquals(1678011279, operator.decodeTimestampIn())
    }

    @OptIn(ExperimentalStdlibApi::class)
    @Test
    fun testBoundDecoder() {
        val operator = MessageConsumer("86a091d70e20eb6b05c2e3b008592ac666594d78ed83e7b9ab30f825b9b08878128f7500008c".hexToByteArray())

        val bound = operator.decodeBound()

        assertEquals(1678011277, bound.timestamp)
        assertEquals("eb6b05c2e3b008592ac666594d78ed83e7b9ab30f825b9b08878128f7500008c", bound.prefix.toHexString())
    }

    @Test
    fun testDecodeVarIntMaxLong() {
        val encoded = encodeVarInt(Long.MAX_VALUE)
        assertEquals(Long.MAX_VALUE, MessageConsumer(encoded).decodeVarInt())
    }

    @Test
    fun testDecodeVarIntThrowsOnEmptyBuffer() {
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(byteArrayOf()).decodeVarInt()
        }
    }

    @Test
    fun testDecodeVarIntThrowsOnTruncatedContinuationByte() {
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(byteArrayOf(0x80.toByte())).decodeVarInt()
        }
    }

    @Test
    fun testDecodeVarIntThrowsOnOverlongZeroPaddedVarInt() {
        val overlong = ByteArray(11) { if (it < 10) 0x80.toByte() else 0x00 }
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(overlong).decodeVarInt()
        }
    }

    @Test
    fun testDecodeVarIntThrowsOnOverflow() {
        // 2^63 encoded as a 10-byte varint exceeds signed Long.MAX_VALUE
        val overflow =
            byteArrayOf(
                0x81.toByte(),
                0x80.toByte(),
                0x80.toByte(),
                0x80.toByte(),
                0x80.toByte(),
                0x80.toByte(),
                0x80.toByte(),
                0x80.toByte(),
                0x80.toByte(),
                0x00,
            )
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(overflow).decodeVarInt()
        }
    }

    @Test
    fun testReconcileRejectsTruncatedMessagesWithoutHanging() {
        val negentropy = Negentropy(StorageVector().apply { seal() })

        // EOF before bound prefix length
        assertFailsWith<IllegalArgumentException> {
            negentropy.reconcile(byteArrayOf(0x61, 0x00))
        }

        // EOF mid-varint
        assertFailsWith<IllegalArgumentException> {
            negentropy.reconcile(byteArrayOf(0x61, 0x80.toByte()))
        }

        // EOF before mode varint
        assertFailsWith<IllegalArgumentException> {
            negentropy.reconcile(byteArrayOf(0x61, 0x00, 0x00))
        }

        // EOF before IdList count varint
        assertFailsWith<IllegalArgumentException> {
            negentropy.reconcile(byteArrayOf(0x61, 0x00, 0x00, 0x02))
        }
    }

    @Test
    fun testReconcileRejectsOversizedIdListCountWithoutOom() {
        val negentropy = Negentropy(StorageVector().apply { seal() })
        val payload =
            byteArrayOf(
                0x61,
                0x00,
                0x00,
                0x02,
                // Int.MAX_VALUE = 2,147,483,647
                0x87.toByte(),
                0xff.toByte(),
                0xff.toByte(),
                0xff.toByte(),
                0x7f,
            )

        assertFailsWith<IllegalArgumentException> {
            negentropy.reconcile(payload)
        }
    }

    @Test
    fun testDecodeBoundRejectsPrefixLengthAboveIdSizeAndIntTruncation() {
        // Prefix length = 33 (> Id.SIZE = 32)
        val tooLong = byteArrayOf(0x00, 0x21) + ByteArray(33)
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(tooLong).decodeBound()
        }

        // Prefix length = 2^32 (would truncate to 0 via toInt())
        val truncatedToZero = byteArrayOf(0x00, 0x90.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x00)
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(truncatedToZero).decodeBound()
        }
    }

    @Test
    fun testNextModeRejectsModeValueTruncatingToValidCode() {
        // Mode = 2^32 (would truncate to 0 == Mode.Skip.CODE via toInt())
        val payload = byteArrayOf(0x00, 0x00, 0x90.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x00)
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(payload).nextMode()
        }
    }

    @Test
    fun testNextModeRejectsUnknownMode() {
        // A peer sending an unknown mode must get an exception a server's catch (e: Exception)
        // handles, not a kotlin.Error that escapes it.
        val payload = byteArrayOf(0x00, 0x00, 0x03)
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(payload).nextMode()
        }
    }

    @Test
    fun testNextModeRejectsTruncatedFingerprint() {
        // Mode.Fingerprint needs 16 bytes; only 15 follow
        val payload = byteArrayOf(0x00, 0x00, 0x01) + ByteArray(15)
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(payload).nextMode()
        }
    }

    @Test
    fun testDecodeBoundRejectsPrefixPastEnd() {
        // A valid prefix length of 32 with only 10 bytes left
        val payload = byteArrayOf(0x00, 0x20) + ByteArray(10)
        assertFailsWith<IllegalArgumentException> {
            MessageConsumer(payload).decodeBound()
        }
    }

    @Test
    fun testByteArrayReaderRejectsIntOverflowLength() {
        val reader = ByteArrayReader(byteArrayOf(0x01, 0x02))
        assertEquals(0x01, reader.readInt())
        assertFailsWith<IllegalArgumentException> {
            reader.readNBytes(Int.MAX_VALUE)
        }
    }
}
