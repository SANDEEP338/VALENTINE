package app.wristline

import app.wristline.link.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ProtocolTest {
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Test fun matchesTheSharedVectors() {
        val frames = JSONObject(File("../../protocol/vectors.json").readText()).getJSONArray("frames")
        for (i in 0 until frames.length()) {
            val v = frames.getJSONObject(i)
            val expected = v.getJSONArray("frames").let { a -> List(a.length()) { a.getString(it) } }
            assertEquals(expected, Framing.split(v.getString("message").toByteArray(), v.getInt("mtuPayload")).map { it.hex() })
        }
    }

    @Test fun roundTripsLongMessagesPastTheSequenceWrap() {
        val message = ByteArray(5000) { it.toByte() }
        val a = Framing.Assembler()
        val frames = Framing.split(message, 20)
        assertTrue(frames.size > 64)
        frames.dropLast(1).forEach { assertNull(a.add(it)) }
        assertArrayEquals(message, a.add(frames.last()))
    }

    @Test fun dropsAMessageWithAGapThenRecovers() {
        val a = Framing.Assembler()
        val f = Framing.split(ByteArray(60) { 1 }, 20)
        a.add(f[0]); assertNull(a.add(f[2])); assertNull(a.add(f[3]))
        assertNotNull(f.map { a.add(it) }.last())
    }

    @Test fun parsesPhoneMessagesAndIgnoresJunk() {
        fun p(s: String) = FromPhone.parse(s.toByteArray())
        assertEquals(FromPhone.Find(true), p("""{"t":"find","on":true}"""))
        assertEquals(FromPhone.HealthAck(7), p("""{"t":"health.ack","upTo":7}"""))
        assertEquals(
            FromPhone.SetPrefs(Prefs(notify = true, calls = false, health = true, blocked = setOf("a.b"))),
            p("""{"t":"prefs","notify":true,"calls":false,"health":true,"blocked":["a.b"]}"""),
        )
        listOf("", "nope", "{}", """{"t":"future"}""", """{"t":"find"}""").forEach { assertNull(it, p(it)) }
    }

    @Test fun prefsSurviveStorage() {
        val prefs = Prefs(false, true, false, setOf("x", "y"))
        assertEquals(prefs, Prefs.from(JSONObject(prefs.toJson().toString())))
    }
}
