package app.wristline.link

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class Prefs(
    val notify: Boolean = true,
    val calls: Boolean = true,
    val health: Boolean = true,
    val blocked: Set<String> = emptySet(),
) {
    fun toJson(): JSONObject = JSONObject().put("t", "prefs").put("notify", notify).put("calls", calls)
        .put("health", health).put("blocked", JSONArray(blocked.sorted()))

    companion object {
        fun from(o: JSONObject): Prefs {
            val ids = o.optJSONArray("blocked") ?: JSONArray()
            return Prefs(
                o.optBoolean("notify", true), o.optBoolean("calls", true), o.optBoolean("health", true),
                (0 until ids.length()).map { ids.getString(it) }.toSet(),
            )
        }
    }
}

/** Messages the iPhone sends. */
sealed interface FromPhone {
    data class Hello(val version: Int, val time: Long, val tz: Int) : FromPhone
    data class SetPrefs(val prefs: Prefs) : FromPhone
    data object StatusGet : FromPhone
    data class Find(val on: Boolean) : FromPhone
    data class HealthAck(val upTo: Long) : FromPhone

    companion object {
        /** Null for anything malformed or from a newer version, which is ignored. */
        fun parse(bytes: ByteArray): FromPhone? = try {
            val o = JSONObject(String(bytes, Charsets.UTF_8))
            when (o.getString("t")) {
                "hello" -> Hello(o.getInt("v"), o.optLong("time"), o.optInt("tz"))
                "prefs" -> SetPrefs(Prefs.from(o))
                "status.get" -> StatusGet
                "find" -> Find(o.getBoolean("on"))
                "health.ack" -> HealthAck(o.getLong("upTo"))
                else -> null
            }
        } catch (_: JSONException) {
            null
        }
    }
}

data class Sample(val id: Long, val kind: String, val start: Long, val end: Long, val value: Double)

data class Status(
    val battery: Int, val charging: Boolean, val freeMB: Long, val totalMB: Long,
    val ancs: Boolean, val ams: Boolean, val finding: Boolean,
    val time: Long, val tz: Int, val missing: List<String>,
)

/** Messages the watch sends. */
object ToPhone {
    private fun msg(type: String) = JSONObject().put("t", type)
    private fun JSONObject.bytes() = toString().toByteArray(Charsets.UTF_8)

    fun hello(id: String, model: String, os: String, app: String) =
        msg("hello").put("v", 1).put("id", id).put("model", model).put("os", os).put("app", app).bytes()

    fun status(s: Status) = msg("status")
        .put("battery", s.battery).put("charging", s.charging)
        .put("freeMB", s.freeMB).put("totalMB", s.totalMB)
        .put("ancs", s.ancs).put("ams", s.ams).put("finding", s.finding)
        .put("time", s.time).put("tz", s.tz).put("missing", JSONArray(s.missing)).bytes()

    fun findPhone(on: Boolean) = msg("find.phone").put("on", on).bytes()

    fun appSeen(id: String, name: String) = msg("app.seen").put("id", id).put("name", name).bytes()

    fun health(items: List<Sample>, more: Boolean): ByteArray {
        val rows = JSONArray()
        items.forEach { rows.put(JSONArray().put(it.id).put(it.kind).put(it.start).put(it.end).put(it.value)) }
        return msg("health").put("items", rows).put("more", more).bytes()
    }
}
