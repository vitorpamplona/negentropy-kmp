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

import com.vitorpamplona.negentropy.fingerprint.Fingerprint
import com.vitorpamplona.negentropy.storage.Bound
import com.vitorpamplona.negentropy.storage.HashedByteArray
import com.vitorpamplona.negentropy.storage.Id
import com.vitorpamplona.negentropy.storage.compareTimestamps

class MessageConsumer(
    buffer: ByteArray,
    lastTimestamp: Long = 0,
) {
    private val consumer = ByteArrayReader(buffer)

    // all timestamps in a Negentropy messages are deltas from the previous one
    // the first timestamp is a unit timestamp
    private var lastTimestampIn = lastTimestamp

    fun hasItemsToConsume() = consumer.available() > 0

    companion object {
        private const val MAX_VARINT_BYTES = 10
    }

    // faster to copy the function here.
    internal fun decodeVarInt(): Long {
        var res = 0L
        var bytesRead = 0

        while (true) {
            val currByte = consumer.readInt()
            require(currByte >= 0) { "Unexpected EOF while decoding varint" }
            bytesRead++
            require(bytesRead <= MAX_VARINT_BYTES) { "Varint too long" }
            // values are unsigned 64-bit, as in the reference: the next shift must not push bits out
            require(res ushr 57 == 0L) { "Varint overflow" }
            res = (res shl 7) or (currByte.toLong() and 127)
            if (isEndVarInt(currByte)) {
                return res
            }
        }
    }

    // Same as the reference's decodeTimestampIn: unsigned 64-bit arithmetic, where a zero delta
    // means infinity and a sum that wraps past 2^64 saturates to it.
    internal fun decodeTimestampIn(): Long {
        val encoded = decodeVarInt()
        var timestamp = if (encoded == 0L) Bound.INFINITY else encoded - 1
        timestamp += lastTimestampIn
        if (compareTimestamps(timestamp, lastTimestampIn) < 0) timestamp = Bound.INFINITY
        lastTimestampIn = timestamp
        return timestamp
    }

    internal fun decodeBound(): Bound {
        val timestamp = decodeTimestampIn()
        val len = decodeVarInt()
        require(len in 0L..Id.SIZE.toLong()) { "bound prefix too long. Expected <= ${Id.SIZE}, found $len" }
        return Bound(timestamp, HashedByteArray(consumer.readNBytes(len.toInt())))
    }

    fun decodeProtocolVersion(): Byte {
        val protocolVersion = consumer.readByte()

        check(protocolVersion in 0x60..0x6F) { "invalid negentropy protocol version byte $protocolVersion" }

        return protocolVersion
    }

    // ---

    fun nextMode(): Mode {
        val currBound = decodeBound()
        val mode = decodeVarInt()
        return when (mode) {
            Mode.Skip.CODE.toLong() -> {
                Mode.Skip(currBound)
            }

            Mode.Fingerprint.CODE.toLong() -> {
                Mode.Fingerprint(currBound, Fingerprint(consumer.readNBytes(Fingerprint.SIZE)))
            }

            Mode.IdList.CODE.toLong() -> {
                val count = decodeVarInt()
                val maxIds = (consumer.available() / Id.SIZE).toLong()
                require(count in 0L..maxIds) {
                    "IdList count $count exceeds available bytes (${consumer.available()})"
                }
                Mode.IdList(
                    currBound,
                    List(count.toInt()) { Id(consumer.readNBytes(Id.SIZE)) },
                )
            }

            else -> {
                throw IllegalArgumentException("unexpected mode $mode")
            }
        }
    }
}
