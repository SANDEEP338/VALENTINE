package app.wristline.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.ParcelUuid
import android.util.Log
import java.util.UUID

/** The watch's side of the Wristline service: advertises, receives and sends messages. */
@SuppressLint("MissingPermission") // LinkService starts this only once Bluetooth access is granted
class WatchServer(private val context: Context, private val main: Handler, private val listener: Listener) {
    interface Listener {
        fun onPeer(device: BluetoothDevice)
        fun onPeerLost()
        fun onMessage(bytes: ByteArray)
        fun onAdvertiseError(code: Int)
    }

    private val manager = context.getSystemService(BluetoothManager::class.java)
    private var server: BluetoothGattServer? = null
    private var peer: BluetoothDevice? = null
    private var fast = false
    private val mtus = HashMap<String, Int>()
    private val assembler = Framing.Assembler()
    private val outbox = ArrayDeque<ByteArray>()
    private var sending = false

    private val outgoing = BluetoothGattCharacteristic(
        FROM_WATCH, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0,
    ).apply {
        addDescriptor(
            BluetoothGattDescriptor(
                CCCD,
                BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED,
            ),
        )
    }

    val connected get() = peer != null

    fun start() {
        if (server != null) return
        val opened = manager.openGattServer(context, callback) ?: return listener.onAdvertiseError(-1)
        server = opened
        val service = BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                TO_WATCH, BluetoothGattCharacteristic.PROPERTY_WRITE,
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED,
            ),
        )
        service.addCharacteristic(outgoing)
        opened.addService(service) // advertising starts in onServiceAdded
    }

    fun stop() {
        stopAdvertising()
        server?.close()
        server = null
        dropPeer()
    }

    /** Fast advertising while the pairing screen is open, slow otherwise to save battery. */
    fun setFastAdvertising(on: Boolean) {
        if (fast == on) return
        fast = on
        if (server != null && peer == null) advertise()
    }

    fun send(message: ByteArray) {
        val to = peer ?: return
        outbox += Framing.split(message, (mtus[to.address] ?: 23) - 3)
        pump()
    }

    private fun pump() {
        val to = peer ?: return
        if (sending) return
        val frame = outbox.firstOrNull() ?: return
        val result = server?.notifyCharacteristicChanged(to, outgoing, false, frame)
        if (result == BluetoothStatusCodes.SUCCESS) {
            outbox.removeFirst()
            sending = true
        } else {
            main.postDelayed(retry, 100) // the stack is busy
        }
    }

    private val retry = Runnable { pump() }

    private fun dropPeer() {
        val had = peer != null
        peer = null
        outbox.clear()
        sending = false
        assembler.reset()
        main.removeCallbacks(retry)
        if (had) listener.onPeerLost()
    }

    private fun advertise() {
        val advertiser = manager.adapter?.bluetoothLeAdvertiser ?: return listener.onAdvertiseError(-1)
        advertiser.stopAdvertising(advertising)
        val settings = AdvertiseSettings.Builder().setConnectable(true).setTimeout(0)
            .setAdvertiseMode(if (fast) AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY else AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).build()
        val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(SERVICE)).build()
        // The model goes in the scan response, trimmed: a 128-bit UUID leaves 13 bytes.
        val scan = AdvertiseData.Builder()
            .addServiceData(ParcelUuid(SERVICE), Build.MODEL.toByteArray().take(12).toByteArray()).build()
        advertiser.startAdvertising(settings, data, scan, advertising)
    }

    private fun stopAdvertising() {
        manager.adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertising)
    }

    private val advertising = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            if (errorCode != ADVERTISE_FAILED_ALREADY_STARTED) main.post { listener.onAdvertiseError(errorCode) }
        }
    }

    // Bluetooth calls these on its own threads; everything is moved to the main one.
    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            main.post { if (server != null && peer == null) advertise() }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            // This also fires for earbuds and other devices. Only a device that
            // subscribes to our characteristic (below) becomes the peer.
            if (newState != BluetoothProfile.STATE_DISCONNECTED) return
            main.post {
                mtus.remove(device.address)
                if (device.address == peer?.address) dropPeer()
                if (server != null && peer == null) advertise()
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            main.post { mtus[device.address] = mtu }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            if (responseNeeded) server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            val on = value.isNotEmpty() && value[0].toInt() and 1 != 0
            main.post {
                if (on && (peer == null || peer?.address == device.address)) {
                    dropPeer()
                    peer = device
                    stopAdvertising()
                    listener.onPeer(device)
                } else if (!on && peer?.address == device.address) {
                    dropPeer()
                }
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            val ok = !preparedWrite && offset == 0 // frames always fit in one write
            if (responseNeeded) {
                val status = if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                server?.sendResponse(device, requestId, status, 0, null)
            }
            if (ok) main.post {
                if (device.address == peer?.address) assembler.add(value)?.let(listener::onMessage)
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) Log.w(TAG, "notification failed: $status")
            main.post {
                sending = false
                pump()
            }
        }
    }

    companion object {
        private const val TAG = "WatchServer"
        val SERVICE: UUID = UUID.fromString("8F1D0001-6C2B-4E57-9A3E-2B7C5D1E4A60")
        val TO_WATCH: UUID = UUID.fromString("8F1D0002-6C2B-4E57-9A3E-2B7C5D1E4A60")
        val FROM_WATCH: UUID = UUID.fromString("8F1D0003-6C2B-4E57-9A3E-2B7C5D1E4A60")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
