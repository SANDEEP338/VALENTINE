package app.wristline.apple

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Handler
import android.util.Log
import app.wristline.link.WatchServer
import java.util.UUID

/** Reads notifications (ANCS) and music (AMS) from the iPhone over the bonded link. */
@SuppressLint("MissingPermission")
class AppleClient(private val context: Context, private val main: Handler, private val listener: Listener) {
    interface Listener {
        fun onSessionStart()
        fun onServices(ancs: Boolean, ams: Boolean)
        fun onNotification(n: PhoneNotification)
        fun onRemoved(uid: Int)
        fun onApp(id: String, name: String)
        fun onMedia(now: NowPlaying)
        /** The client dropped; reconnect if the phone is still here. */
        fun onRetry(device: BluetoothDevice)
    }

    private class Op(val name: String, val run: (BluetoothGatt) -> Boolean, val onFail: () -> Unit = {})

    private var gatt: BluetoothGatt? = null
    private var session: AncsSession? = null
    private var ancs = false
    private var ams = false
    private var now = NowPlaying()
    private val ops = ArrayDeque<Op>()
    private var running: Op? = null

    fun connect(device: BluetoothDevice) {
        close()
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, main)
    }

    fun close() {
        main.removeCallbacks(rediscover)
        main.removeCallbacks(opTimeout)
        ops.clear()
        running = null
        session = null
        gatt?.close()
        gatt = null
        now = NowPlaying()
        setServices(ancs = false, ams = false)
    }

    fun perform(uid: Int, positive: Boolean) = session?.perform(uid, positive)

    fun command(c: MediaCommand) {
        if (ams) write(Ams.SERVICE, Ams.REMOTE_COMMAND, byteArrayOf(c.id))
    }

    private fun setServices(ancs: Boolean, ams: Boolean) {
        this.ancs = ancs
        this.ams = ams
        listener.onServices(ancs, ams)
    }

    // iOS hides ANCS until the person allows "Share System Notifications", so keep looking.
    private val rediscover = object : Runnable {
        override fun run() {
            if (gatt == null || (ancs && ams)) return
            enqueue(Op("discover", { it.discoverServices() }))
            main.postDelayed(this, 60_000)
        }
    }

    private fun setUp(g: BluetoothGatt) {
        val hasAncs = g.getService(Ancs.SERVICE) != null
        val hasAms = g.getService(Ams.SERVICE) != null
        if (hasAncs && !ancs) {
            session = AncsSession(
                writeControl = ::writeControl, onNotification = listener::onNotification,
                onRemoved = listener::onRemoved, onApp = listener::onApp,
            )
            listener.onSessionStart()
            subscribe(Ancs.SERVICE, Ancs.DATA_SOURCE)
            subscribe(Ancs.SERVICE, Ancs.NOTIFICATION_SOURCE) // events start right after this
        }
        if (hasAms && !ams) {
            subscribe(Ams.SERVICE, Ams.ENTITY_UPDATE)
            Ams.SUBSCRIPTIONS.forEach { write(Ams.SERVICE, Ams.ENTITY_UPDATE, it) }
        }
        setServices(hasAncs, hasAms)
    }

    private fun writeControl(bytes: ByteArray) {
        val s = session
        val isRequest = bytes[0].toInt() != 2
        write(Ancs.SERVICE, Ancs.CONTROL_POINT, bytes) { if (isRequest) s?.skipCurrent() }
        if (!isRequest || s == null) return
        val number = s.requestNumber
        main.postDelayed({ if (s === session && s.busy && s.requestNumber == number) s.skipCurrent() }, 5_000)
    }

    private fun subscribe(service: UUID, characteristic: UUID) = enqueue(
        Op("subscribe $characteristic", { g ->
            val c = g.getService(service)?.getCharacteristic(characteristic)
            val d = c?.getDescriptor(WatchServer.CCCD)
            d != null && g.setCharacteristicNotification(c, true) &&
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        }),
    )

    private fun write(service: UUID, characteristic: UUID, bytes: ByteArray, onFail: () -> Unit = {}) = enqueue(
        Op("write $characteristic", { g ->
            val c = g.getService(service)?.getCharacteristic(characteristic)
            c != null && g.writeCharacteristic(c, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        }, onFail),
    )

    // Android allows one GATT operation at a time.
    private fun enqueue(op: Op) {
        ops += op
        runNext()
    }

    private fun runNext() {
        val g = gatt ?: return
        while (running == null) {
            val op = ops.removeFirstOrNull() ?: return
            running = op
            if (op.run(g)) {
                main.postDelayed(opTimeout, 10_000)
            } else {
                Log.w(TAG, "could not start: ${op.name}")
                running = null
                op.onFail()
            }
        }
    }

    private val opTimeout = Runnable { finished(false) }

    private fun finished(ok: Boolean) {
        main.removeCallbacks(opTimeout)
        val op = running ?: return
        running = null
        if (!ok) {
            Log.w(TAG, "failed: ${op.name}")
            op.onFail()
        }
        runNext()
    }

    // Delivered on the main thread, because connectGatt was given its handler.
    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                main.post(rediscover)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val device = g.device
                close()
                // The link itself may still be up (status 133 is a common first-try failure).
                main.postDelayed({ if (gatt == null) listener.onRetry(device) }, 3_000)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) setUp(g)
            finished(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onServiceChanged(g: BluetoothGatt) {
            if (g !== gatt) return
            // Handles are stale now, so both services are set up again from scratch.
            session = null
            setServices(ancs = false, ams = false)
            main.removeCallbacks(rediscover)
            main.post(rediscover)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (g === gatt) finished(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (g === gatt) finished(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (g !== gatt) return
            when (c.uuid) {
                Ancs.NOTIFICATION_SOURCE -> session?.onSource(value)
                Ancs.DATA_SOURCE -> session?.onData(value)
                Ams.ENTITY_UPDATE -> {
                    now = now.updated(value)
                    listener.onMedia(now)
                }
            }
        }
    }

    private companion object { const val TAG = "AppleClient" }
}
