package app.wristline.apple

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** Constants from Apple's Notification Center Service specification. */
object Ancs {
    val SERVICE: UUID = UUID.fromString("7905F431-B5CE-4E99-A40F-4B1E122D00D0")
    val NOTIFICATION_SOURCE: UUID = UUID.fromString("9FBF120D-6301-42D9-8C58-25E699A21DBD")
    val CONTROL_POINT: UUID = UUID.fromString("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9")
    val DATA_SOURCE: UUID = UUID.fromString("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB")

    const val CATEGORY_INCOMING_CALL = 1
}

data class PhoneNotification(
    val uid: Int, val appId: String, val appName: String,
    val title: String, val subtitle: String, val message: String,
    val category: Int, val silent: Boolean, val preexisting: Boolean,
    /** Null when iOS offers no such action. */
    val positive: String?, val negative: String?,
) {
    val isIncomingCall get() = category == Ancs.CATEGORY_INCOMING_CALL
}

/**
 * One ANCS session: turns Notification Source events into full notifications by asking
 * for their attributes. iOS answers one stream at a time, so one request is in flight.
 */
class AncsSession(
    private val writeControl: (ByteArray) -> Unit,
    private val onNotification: (PhoneNotification) -> Unit,
    private val onRemoved: (Int) -> Unit,
    private val onApp: (id: String, name: String) -> Unit = { _, _ -> },
) {
    private sealed interface Request
    private data class Details(val uid: Int, val flags: Int, val category: Int) : Request
    private data class AppName(val appId: String) : Request

    private val queue = ArrayDeque<Request>()
    private var current: Request? = null
    private val response = ByteArrayOutputStream()
    private val names = HashMap<String, String>()
    private val waiting = HashMap<String, MutableList<PhoneNotification>>()

    /** Increases with each request, so a timeout can tell whether it is still relevant. */
    var requestNumber = 0
        private set
    val busy get() = current != null

    fun onSource(packet: ByteArray) {
        if (packet.size < 8) return
        val b = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        val event = b.get().toInt()
        val flags = b.get().toInt() and 0xFF
        val category = b.get().toInt() and 0xFF
        b.get() // count in category
        val uid = b.int
        queue.removeAll { it is Details && it.uid == uid }
        when (event) {
            0, 1 -> {
                val request = Details(uid, flags, category)
                // A ringing call can't wait behind a backlog of old notifications.
                if (category == Ancs.CATEGORY_INCOMING_CALL) queue.addFirst(request) else queue.addLast(request)
                next()
            }
            2 -> {
                waiting.values.forEach { list -> list.removeAll { it.uid == uid } }
                val c = current
                if (c is Details && c.uid == uid) skipCurrent()
                onRemoved(uid)
            }
        }
    }

    fun onData(packet: ByteArray) {
        val request = current ?: return
        response.write(packet, 0, packet.size)
        val bytes = response.toByteArray()
        when (request) {
            is Details -> {
                // After skipping a request, its late answer may still arrive: ignore it.
                if (bytes.size >= 5 && (bytes[0].toInt() != 0 || intAt(bytes, 1) != request.uid)) return response.reset()
                val a = attributes(bytes, 5, DETAIL_IDS.size) ?: return
                finish()
                deliver(request, a)
            }
            is AppName -> {
                if (bytes[0].toInt() != 1) return response.reset()
                val end = bytes.indexOf(0, 1)
                if (end < 0) return
                val a = attributes(bytes, end + 1, 1) ?: return
                finish()
                named(request.appId, a[0].ifBlank { fallbackName(request.appId) })
            }
        }
        next()
    }

    /** The request in flight failed or timed out. */
    fun skipCurrent() {
        val c = current ?: return
        finish()
        if (c is AppName) named(c.appId, fallbackName(c.appId), keep = false)
        next()
    }

    fun perform(uid: Int, positive: Boolean) {
        writeControl(ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN).put(2).putInt(uid).put(if (positive) 0 else 1).array())
    }

    private fun finish() {
        current = null
        response.reset()
    }

    private fun next() {
        if (current != null) return
        val request = queue.removeFirstOrNull() ?: return
        current = request
        requestNumber++
        writeControl(
            when (request) {
                is Details -> {
                    val b = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).put(0).putInt(request.uid)
                    DETAIL_IDS.forEach { (id, max) ->
                        b.put(id)
                        if (max > 0) b.putShort(max.toShort())
                    }
                    b.array().copyOf(b.position())
                }
                is AppName -> byteArrayOf(1) + request.appId.toByteArray() + byteArrayOf(0, 0)
            },
        )
    }

    private fun deliver(r: Details, a: List<String>) {
        val appId = a[0]
        val n = PhoneNotification(
            r.uid, appId, names[appId] ?: "", a[1], a[2], a[3], r.category,
            silent = r.flags and 1 != 0, preexisting = r.flags and 4 != 0,
            positive = if (r.flags and 8 != 0) a[4].ifBlank { "OK" } else null,
            negative = if (r.flags and 16 != 0) a[5].ifBlank { "Clear" } else null,
        )
        if (appId.isEmpty() || appId in names || n.isIncomingCall) return onNotification(n)
        val list = waiting.getOrPut(appId) { mutableListOf() }
        list += n
        if (list.size == 1 && queue.none { it is AppName && it.appId == appId }) {
            // Ahead of other notifications, but behind a call that is ringing.
            val calls = queue.takeWhile { it is Details && it.category == Ancs.CATEGORY_INCOMING_CALL }.size
            queue.add(calls, AppName(appId))
        }
    }

    private fun named(appId: String, name: String, keep: Boolean = true) {
        if (keep) {
            names[appId] = name
            onApp(appId, name)
        }
        waiting.remove(appId)?.forEach { onNotification(it.copy(appName = name)) }
    }

    /** Null until every expected attribute has fully arrived. */
    private fun attributes(bytes: ByteArray, from: Int, count: Int): List<String>? {
        var at = from
        return List(count) {
            if (at + 3 > bytes.size) return null
            val length = (bytes[at + 1].toInt() and 0xFF) or ((bytes[at + 2].toInt() and 0xFF) shl 8)
            at += 3
            if (at + length > bytes.size) return null
            String(bytes, at, length, Charsets.UTF_8).also { at += length }
        }
    }

    private fun intAt(b: ByteArray, at: Int) = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt(at)
    private fun ByteArray.indexOf(value: Byte, from: Int) = (from until size).firstOrNull { this[it] == value } ?: -1
    private fun fallbackName(appId: String) = appId.substringAfterLast('.').replaceFirstChar { it.uppercase() }

    private companion object {
        /** App id, title, subtitle, message, positive label, negative label; with length limits where required. */
        val DETAIL_IDS = listOf<Pair<Byte, Int>>(0.toByte() to 0, 1.toByte() to 96, 2.toByte() to 96, 3.toByte() to 480, 6.toByte() to 0, 7.toByte() to 0)
    }
}
