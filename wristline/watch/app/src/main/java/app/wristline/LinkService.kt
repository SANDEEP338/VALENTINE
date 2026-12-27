package app.wristline

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.wristline.apple.AppleClient
import app.wristline.apple.MediaCommand
import app.wristline.apple.NowPlaying
import app.wristline.apple.PhoneNotification
import app.wristline.health.HealthQueue
import app.wristline.health.PassiveService
import app.wristline.link.FromPhone
import app.wristline.link.Sample
import app.wristline.link.Status
import app.wristline.link.ToPhone
import app.wristline.link.WatchServer
import kotlinx.coroutines.flow.update
import java.util.TimeZone

/** Keeps the link to the iPhone alive and connects its parts. Everything runs on the main thread. */
@SuppressLint("MissingPermission") // start() requires the Bluetooth permissions
class LinkService : Service(), WatchServer.Listener, AppleClient.Listener {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var settings: Settings
    private lateinit var server: WatchServer
    private lateinit var apple: AppleClient
    private lateinit var alarm: FindAlarm
    private var phone: BluetoothDevice? = null
    private var awaitingAck = false

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        server = WatchServer(this, main, this)
        server.setFastAdvertising(screenOpen)
        apple = AppleClient(this, main, this)
        alarm = FindAlarm(this, main) { sendStatus() }
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED).apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, events, filter, ContextCompat.RECEIVER_EXPORTED)
        running = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this, Presenter.LINK_ID, Presenter.link(this, statusText()), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        server.start()
        PassiveService.register(this)
        main.removeCallbacks(heartbeat)
        main.postDelayed(heartbeat, HEARTBEAT)
        return START_STICKY
    }

    override fun onDestroy() {
        running = null
        unregisterReceiver(events)
        main.removeCallbacksAndMessages(null)
        alarm.stop()
        apple.close()
        server.stop()
        super.onDestroy()
    }

    // --- Actions from the screens and notifications ---

    fun media(command: MediaCommand) = apple.command(command)

    fun act(uid: Int, positive: Boolean) {
        val call = AppState.call.value
        if (call?.uid == uid && positive && answerOnWatch()) return
        apple.perform(uid, positive)
    }

    fun findPhone(on: Boolean) {
        server.send(ToPhone.findPhone(on))
        main.removeCallbacks(phoneAlertOver)
        AppState.link.update { it.copy(findingPhone = on && server.connected) }
        if (on) main.postDelayed(phoneAlertOver, 40_000)
    }

    /** The iPhone's alerts stop by themselves after about this long. */
    private val phoneAlertOver = Runnable { AppState.link.update { it.copy(findingPhone = false) } }

    fun stopFind() = alarm.stop()

    fun healthArrived() {
        main.post(::sendHealth)
    }

    /** Permissions changed: pick up what they allow. */
    fun permissionsChanged() {
        PassiveService.register(this)
        sendStatus()
    }

    /**
     * Answers through the watch's own hands-free link, which moves the audio to the wrist.
     * False if the watch doesn't see the call; ANCS then answers it on the iPhone.
     */
    private fun answerOnWatch(): Boolean {
        if (!Permissions.hasAll(this, Permissions.calls)) return false
        return runCatching {
            val ringing = getSystemService(TelephonyManager::class.java).callStateForSubscription == TelephonyManager.CALL_STATE_RINGING
            @Suppress("DEPRECATION") // no replacement for apps that aren't the dialer
            if (ringing) getSystemService(TelecomManager::class.java).acceptRingingCall()
            ringing
        }.getOrDefault(false)
    }

    // --- Wristline link ---

    override fun onPeer(device: BluetoothDevice) {
        phone = device
        awaitingAck = false
        settings.everPaired = true
        AppState.link.update { it.copy(connected = true, everPaired = true, error = null) }
        server.send(ToPhone.hello(settings.installId, Build.MODEL, Build.VERSION.RELEASE, BuildInfo.version(this)))
        sendStatus()
        sendHealth()
        refresh()
        if (device.bondState == BluetoothDevice.BOND_BONDED) apple.connect(device) // otherwise when bonding ends
    }

    override fun onPeerLost() {
        phone = null
        apple.close()
        AppState.call.value = null
        AppState.link.update { it.copy(connected = false, findingPhone = false) }
        refresh()
    }

    override fun onAdvertiseError(code: Int) {
        Log.w(TAG, "advertising failed: $code")
        AppState.link.update { it.copy(error = if (code == -1) "Turn on Bluetooth on this watch." else "Bluetooth is busy (code $code). Restart the watch.") }
    }

    override fun onMessage(bytes: ByteArray) {
        when (val m = FromPhone.parse(bytes)) {
            is FromPhone.Hello, FromPhone.StatusGet -> sendStatus()
            is FromPhone.SetPrefs -> {
                val old = settings.prefs
                settings.prefs = m.prefs
                if (old.health != m.prefs.health) PassiveService.register(this)
            }
            is FromPhone.Find -> {
                if (m.on) alarm.start() else alarm.stop()
                sendStatus()
            }
            is FromPhone.HealthAck -> {
                HealthQueue.get(this).deleteUpTo(m.upTo)
                awaitingAck = false
                sendHealth()
            }
            null -> Log.w(TAG, "ignored a message")
        }
    }

    private fun sendHealth() {
        if (!server.connected || awaitingAck) return
        val items: List<Sample> = HealthQueue.get(this).next(BATCH + 1)
        if (items.isEmpty()) return
        awaitingAck = true
        server.send(ToPhone.health(items.take(BATCH), more = items.size > BATCH))
    }

    private fun sendStatus() {
        if (!server.connected) return
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val disk = StatFs(Environment.getDataDirectory().path)
        val now = System.currentTimeMillis()
        val link = AppState.link.value
        server.send(
            ToPhone.status(
                Status(
                    battery = (battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0) * 100 / scale,
                    charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
                    freeMB = disk.availableBytes / 1_000_000, totalMB = disk.totalBytes / 1_000_000,
                    ancs = link.ancs, ams = link.ams, finding = alarm.ringing,
                    time = now / 1000, tz = TimeZone.getDefault().getOffset(now) / 1000,
                    missing = Permissions.missing(this),
                ),
            ),
        )
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            sendStatus()
            awaitingAck = false // an unanswered batch is sent again
            HealthQueue.get(this@LinkService).deleteOlderThan(System.currentTimeMillis() / 1000 - 14 * 86_400)
            sendHealth()
            main.postDelayed(this, HEARTBEAT)
        }
    }

    private fun statusText() = if (server.connected) "Connected to your iPhone" else "Waiting for your iPhone"

    private fun refresh() = Presenter.updateLink(this, statusText())

    // --- Apple services ---

    override fun onSessionStart() = Presenter.removeAll(this)

    override fun onServices(ancs: Boolean, ams: Boolean) {
        val before = AppState.link.value
        if (before.ancs == ancs && before.ams == ams) return
        AppState.link.update { it.copy(ancs = ancs, ams = ams) }
        if (!ancs) endCall()
        if (!ams) AppState.media.value = NowPlaying()
        sendStatus()
    }

    override fun onNotification(n: PhoneNotification) {
        val prefs = settings.prefs
        if (n.isIncomingCall) {
            if (!prefs.calls) return
            AppState.call.value = n
        } else if (!prefs.notify || n.appId in prefs.blocked) {
            return
        }
        Presenter.show(this, n)
    }

    override fun onRemoved(uid: Int) {
        if (AppState.call.value?.uid == uid) endCall()
        Presenter.remove(this, uid)
    }

    private fun endCall() {
        AppState.call.value?.let { Presenter.remove(this, it.uid) }
        AppState.call.value = null
    }

    override fun onApp(id: String, name: String) = server.send(ToPhone.appSeen(id, name))

    override fun onMedia(now: NowPlaying) {
        AppState.media.value = now
    }

    override fun onRetry(device: BluetoothDevice) {
        if (server.connected && phone?.address == device.address) apple.connect(device)
    }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0)
                    val device = phone ?: return
                    // Bonding can swap a private address for the real one, so ask the device itself.
                    if (state == BluetoothDevice.BOND_BONDED && device.bondState == BluetoothDevice.BOND_BONDED) apple.connect(device)
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0)) {
                    BluetoothAdapter.STATE_ON -> {
                        AppState.link.update { it.copy(error = null) }
                        server.start()
                    }
                    BluetoothAdapter.STATE_TURNING_OFF -> server.stop()
                }
                else -> sendStatus()
            }
        }
    }

    companion object {
        private const val TAG = "LinkService"
        private const val HEARTBEAT = 10 * 60_000L
        private const val BATCH = 100

        /** Non-null while the service runs. Main thread only. */
        var running: LinkService? = null
            private set

        /** Remembered here because the app's screen can open before the service has started. */
        var screenOpen = false
            set(value) {
                field = value
                running?.server?.setFastAdvertising(value)
            }

        fun start(context: Context) {
            if (Permissions.hasAll(context, Permissions.bluetooth)) {
                ContextCompat.startForegroundService(context, Intent(context, LinkService::class.java))
            }
        }
    }
}

object BuildInfo {
    fun version(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
}
