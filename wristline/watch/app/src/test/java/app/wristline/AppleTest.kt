package app.wristline

import app.wristline.apple.*
import org.junit.Assert.*
import org.junit.Test

/** Plays the iPhone's side of Apple's documented ANCS and AMS exchanges. */
class AppleTest {
    private val written = mutableListOf<ByteArray>()
    private val shown = mutableListOf<PhoneNotification>()
    private val removed = mutableListOf<Int>()
    private val apps = mutableListOf<String>()
    private val s = AncsSession({ written += it }, { shown += it }, { removed += it }, { id, n -> apps += "$id=$n" })

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun source(event: Int, flags: Int, category: Int, uid: Int) = bytes(event, flags, category, 1, uid, 0, 0, 0)
    private fun attr(id: Int, text: String) = text.toByteArray().let { bytes(id, it.size and 255, it.size shr 8) + it }
    private fun details(uid: Int, app: String, title: String, message: String, yes: String = "", no: String = "Clear") =
        bytes(0, uid, 0, 0, 0) + attr(0, app) + attr(1, title) + attr(2, "") + attr(3, message) + attr(6, yes) + attr(7, no)
    private fun appName(id: String, name: String) = bytes(1) + id.toByteArray() + bytes(0) + attr(0, name)

    @Test fun asksForDetailsThenTheAppNameThenShows() {
        s.onSource(source(0, 16, 4, 9))
        assertArrayEquals(bytes(0, 9, 0, 0, 0, 0, 1, 96, 0, 2, 96, 0, 3, 224, 1, 6, 7), written[0])
        s.onData(details(9, "com.chat", "Sam", "Olá 👋"))
        assertTrue(shown.isEmpty())
        assertArrayEquals(bytes(1) + "com.chat".toByteArray() + bytes(0, 0), written[1])
        s.onData(appName("com.chat", "Chat"))
        val n = shown.single()
        assertEquals("Chat|Sam|Olá 👋|Clear", "${n.appName}|${n.title}|${n.message}|${n.negative}")
        assertNull(n.positive)
        assertEquals(listOf("com.chat=Chat"), apps)
        s.onSource(source(0, 16, 4, 10)); s.onData(details(10, "com.chat", "Sam", "again"))
        assertEquals("the name is cached", 3, written.size)
        assertEquals("Chat", shown[1].appName)
    }

    @Test fun reassemblesAnswersSplitAtAnyByte() {
        s.onSource(source(0, 16, 4, 9))
        details(9, "com.chat", "Zoë", "é".repeat(150)).forEach { s.onData(byteArrayOf(it)) }
        appName("com.chat", "Chat").forEach { s.onData(byteArrayOf(it)) }
        assertEquals("é".repeat(150), shown.single().message)
    }

    @Test fun callsJumpTheQueueAndDoNotWaitForAName() {
        s.onSource(source(0, 4, 4, 1)); s.onSource(source(0, 4, 4, 2)); s.onSource(source(0, 24, 1, 3))
        s.onData(details(1, "a.b", "one", ""))
        assertEquals("the app name lookup must not delay the call", 3, written[1][1].toInt())
        s.onData(details(3, "com.apple.mobilephone", "Mum", "", "Answer", "Decline"))
        assertTrue(shown.single().isIncomingCall)
        assertEquals("Answer", shown.single().positive)
    }

    @Test fun aFailedOrLateAnswerDoesNotBlockTheRest() {
        s.onSource(source(0, 0, 4, 1)); s.onSource(source(0, 0, 4, 2))
        s.skipCurrent()
        s.onData(details(1, "a.b", "late", ""))
        assertTrue(shown.isEmpty())
        s.onData(details(2, "a.b", "two", ""))
        s.skipCurrent() // the name lookup fails too
        assertEquals("two" to "B", shown.single().title to shown.single().appName)
        assertFalse(s.busy)
    }

    @Test fun removalCancelsPendingWork() {
        s.onSource(source(0, 0, 4, 1)); s.onSource(source(0, 0, 4, 2)); s.onSource(source(2, 0, 4, 2)); s.onSource(source(2, 0, 4, 1))
        assertEquals(listOf(2, 1), removed)
        assertFalse(s.busy)
        assertEquals(1, written.size)
    }

    @Test fun sendsActions() {
        s.perform(258, true); s.perform(1, false)
        assertArrayEquals(bytes(2, 2, 1, 0, 0, 0), written[0])
        assertArrayEquals(bytes(2, 1, 0, 0, 0, 1), written[1])
    }

    @Test fun followsTheMusic() {
        fun u(e: Int, a: Int, v: String) = bytes(e, a, 0) + v.toByteArray()
        val now = listOf(u(0, 1, "1,1.0,12.5"), u(0, 2, "0.5"), u(2, 0, "Artist"), u(2, 2, "Title")).fold(NowPlaying()) { n, p -> n.updated(p) }
        assertEquals(NowPlaying(title = "Title", artist = "Artist", playing = true, volume = 0.5f), now)
        assertFalse(now.updated(u(0, 1, "0,0,12")).playing)
        assertFalse(now.updated(u(0, 1, "")).playing)
        assertEquals(now, now.updated(bytes(0)))
    }
}
