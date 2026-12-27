package app.wristline

import android.Manifest.permission.*
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import app.wristline.apple.NowPlaying
import app.wristline.apple.PhoneNotification
import app.wristline.link.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.util.UUID

data class LinkState(
    val connected: Boolean = false,
    val ancs: Boolean = false,
    val ams: Boolean = false,
    val everPaired: Boolean = false,
    val findingPhone: Boolean = false,
    val error: String? = null,
)

/** What the screens show. Written by LinkService, on the main thread. */
object AppState {
    val link = MutableStateFlow(LinkState())
    val media = MutableStateFlow(NowPlaying())
    val call = MutableStateFlow<PhoneNotification?>(null)
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Presenter.createChannels(this)
        AppState.link.value = LinkState(everPaired = Settings(this).everPaired)
    }
}

class Settings(context: Context) {
    private val store = context.getSharedPreferences("wristline", Context.MODE_PRIVATE)

    /** Random, made on first run; lets the phone tell a reinstalled watch app apart. */
    val installId: String
        get() = store.getString("id", null)
            ?: UUID.randomUUID().toString().also { store.edit().putString("id", it).apply() }

    var everPaired: Boolean
        get() = store.getBoolean("paired", false)
        set(v) = store.edit().putBoolean("paired", v).apply()

    var prefs: Prefs
        get() = store.getString("prefs", null)?.let { Prefs.from(JSONObject(it)) } ?: Prefs()
        set(v) = store.edit().putString("prefs", v.toJson().toString()).apply()
}

object Permissions {
    val bluetooth = listOf(BLUETOOTH_CONNECT, BLUETOOTH_ADVERTISE)
    val calls = listOf(READ_PHONE_STATE, ANSWER_PHONE_CALLS)
    val health = listOf(ACTIVITY_RECOGNITION, BODY_SENSORS)

    fun has(context: Context, permission: String) = context.checkSelfPermission(permission) == PERMISSION_GRANTED
    fun hasAll(context: Context, list: List<String>) = list.all { has(context, it) }

    fun missing(context: Context): List<String> = buildList {
        if (!has(context, POST_NOTIFICATIONS)) add("notifications")
        if (!hasAll(context, calls)) add("calls")
        if (!has(context, ACTIVITY_RECOGNITION)) add("activity")
        if (!has(context, BODY_SENSORS) || !has(context, BODY_SENSORS_BACKGROUND)) add("heart")
    }
}
