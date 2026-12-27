package app.wristline.link

import java.io.ByteArrayOutputStream

/** Splits messages into BLE-sized frames. See protocol/PROTOCOL.md. */
object Framing {
    const val FIRST = 0x80
    const val LAST = 0x40
    const val MAX_MESSAGE = 65536

    /** [maxFrame] is the largest attribute value the link carries (ATT MTU minus 3). */
    fun split(message: ByteArray, maxFrame: Int): List<ByteArray> {
        require(maxFrame >= 2) { "frame too small" }
        require(message.size in 1..MAX_MESSAGE) { "bad message size ${message.size}" }
        val room = maxFrame - 1
        val count = (message.size + room - 1) / room
        return List(count) { i ->
            val from = i * room
            val part = message.copyOfRange(from, minOf(from + room, message.size))
            var header = i and 0x3F
            if (i == 0) header = header or FIRST
            if (i == count - 1) header = header or LAST
            byteArrayOf(header.toByte()) + part
        }
    }

    class Assembler {
        private val buffer = ByteArrayOutputStream()
        private var next = -1 // -1: waiting for a first frame

        /** Returns the whole message once its last frame arrives, otherwise null. */
        fun add(frame: ByteArray): ByteArray? {
            if (frame.isEmpty()) return null
            val header = frame[0].toInt() and 0xFF
            val seq = header and 0x3F
            if (header and FIRST != 0) {
                buffer.reset()
                next = 0
            }
            if (next < 0 || seq != next || buffer.size() + frame.size - 1 > MAX_MESSAGE) {
                reset()
                return null
            }
            buffer.write(frame, 1, frame.size - 1)
            next = (next + 1) and 0x3F
            if (header and LAST == 0) return null
            return buffer.toByteArray().also { reset() }
        }

        fun reset() {
            buffer.reset()
            next = -1
        }
    }
}
