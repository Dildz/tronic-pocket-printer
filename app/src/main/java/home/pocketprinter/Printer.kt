package home.pocketprinter

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.SecureRandom
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The message is shown to the user as is. */
class PrinterException(message: String) : Exception(message)

/** The Bluetooth side. MainActivity asks for the Bluetooth permissions before calling anything here. */
@SuppressLint("MissingPermission")
class Printer(private val context: Context) {
    val connected = MutableStateFlow(false)
    val status = MutableStateFlow<Protocol.Status?>(null)

    private val lock = Mutex() // one connect or print at a time
    private var gatt: BluetoothGatt? = null
    private var tx: BluetoothGattCharacteristic? = null
    private var payload = 96
    private val done = Channel<Pair<String, Int>>(Channel.UNLIMITED) // finished Bluetooth steps
    private val inbox = Channel<Protocol.Message>(Channel.UNLIMITED)

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, s: Int, state: Int) {
            Log.i(TAG, "connection state=$state status=$s")
            if (state == BluetoothProfile.STATE_CONNECTED) {
                done.trySend("connect" to s)
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                connected.value = false
                status.value = null
                done.trySend(LOST to s)
                inbox.trySend(Protocol.Disconnected)
            }
        }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, s: Int) {
            Log.i(TAG, "mtu=$mtu status=$s")
            done.trySend("mtu" to if (mtu >= 111) s else -1) // biggest packet is 108 + 3 header
        }
        override fun onServicesDiscovered(g: BluetoothGatt, s: Int) { done.trySend("services" to s) }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, s: Int) { done.trySend("notify" to s) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, s: Int) { done.trySend("write" to s) }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            when (val m = Protocol.parse(value)) {
                null -> {}
                is Protocol.Status -> status.value = m
                else -> { Log.d(TAG, "<- $m"); inbox.trySend(m) }
            }
        }
    }

    suspend fun connect() = lock.withLock { if (!connected.value) open() }

    /** Prints [rows] (see [Protocol.dataPackets]), connecting first if needed. */
    suspend fun print(rows: ByteArray, darkness: Int, progress: (Float) -> Unit = {}) = lock.withLock {
        if (!connected.value) open()
        // The printer reports its status every 2 s, so a fresh connection has to wait for one
        val now = withTimeoutOrNull(5_000) { status.filterNotNull().first() }
        if (now?.noPaper == true) throw PrinterException("Close the lid and check the paper")
        if (now?.hot == true) throw PrinterException("The printer is hot. Give it a minute")
        try {
            guarded(10_000) { write(Protocol.density(darkness)) }
            delay(100)
            send(rows, progress)
        } catch (e: Exception) {
            close() // a half-sent job leaves the printer in an unknown state
            throw e
        }
    }

    fun close() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        tx = null
        connected.value = false
        status.value = null
    }

    private suspend fun open() {
        close()
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
            ?: throw PrinterException("Turn on Bluetooth and try again")
        val device = withTimeoutOrNull(15_000) { scan(scanner) }
            ?: throw PrinterException("Can't find the printer. Is it switched on, and not connected to another phone?")
        while (done.tryReceive().isSuccess) Unit
        while (inbox.tryReceive().isSuccess) Unit
        try {
            guarded(20_000) {
                val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                    ?: throw PrinterException("Couldn't connect to the printer")
                gatt = g
                await("connect")
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                step("mtu", g.requestMtu(247))
                step("services", g.discoverServices())
                val all = g.services.flatMap { it.characteristics }
                tx = all.find { it.uuid == TX }
                val rx = all.find { it.uuid == RX }
                if (tx == null || rx == null) throw PrinterException("This doesn't look like the right printer")
                g.setCharacteristicNotification(rx, true)
                val cccd = rx.getDescriptor(CCCD) ?: throw PrinterException("This doesn't look like the right printer")
                step("notify", g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS)
                handshake()
            }
            connected.value = true
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    private suspend fun handshake() {
        write(Protocol.infoRequest())
        val info = expect<Protocol.DeviceInfo>()
        payload = info.payload
        val nonce = ByteArray(Protocol.NONCE_LENGTH).also { SecureRandom().nextBytes(it) }
        write(Protocol.authChallenge(nonce))
        val reply = expect<Protocol.AuthReply>()
        if (!reply.bytes.contentEquals(Protocol.expectedAuthReply(nonce, info.mac))) Log.w(TAG, "unexpected auth reply")
        write(Protocol.authAnswer(nonce, info.mac))
        if (!expect<Protocol.AuthResult>().accepted) throw PrinterException("The printer refused the connection")
        Log.i(TAG, "ready, payload=$payload")
    }

    private suspend fun send(rows: ByteArray, progress: (Float) -> Unit) {
        val packets = Protocol.dataPackets(rows, payload)
        while (inbox.tryReceive().isSuccess) Unit
        guarded(10_000) { write(Protocol.startJob(packets.size, Protocol.maxDots(rows))) }
        delay(50)
        var next = 0
        var paused = false
        while (true) {
            val message = if (!paused && next < packets.size) {
                guarded(10_000) { write(packets[next]) }
                next++
                progress(next.toFloat() / packets.size)
                delay(4)
                inbox.tryReceive().getOrNull()
            } else {
                guarded(30_000) { inbox.receive() }
            }
            when (message) {
                Protocol.Pause -> paused = true
                is Protocol.Resume -> { next = minOf(message.index, packets.size); paused = false }
                is Protocol.JobComplete -> {
                    guarded(10_000) { write(Protocol.endJob(packets.size)) }
                    Log.i(TAG, "job complete ${message.packets}/${packets.size}")
                    if (message.packets != packets.size) throw PrinterException("Some of the picture didn't reach the printer")
                    return
                }
                Protocol.Disconnected -> throw PrinterException("The printer disconnected")
                else -> {}
            }
        }
    }

    private suspend fun write(data: ByteArray) {
        val g = gatt ?: throw PrinterException("The printer disconnected")
        val c = tx ?: throw PrinterException("The printer disconnected")
        step("write", g.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS)
    }

    private suspend fun step(name: String, started: Boolean) {
        if (!started) throw PrinterException("Bluetooth problem ($name). Try again")
        await(name)
    }

    private suspend fun await(name: String) {
        while (true) {
            val (what, result) = done.receive()
            if (what == LOST) throw PrinterException("The printer disconnected")
            if (what != name) continue
            if (result != BluetoothGatt.GATT_SUCCESS) throw PrinterException("Bluetooth problem ($name $result). Try again")
            return
        }
    }

    private suspend inline fun <reified T : Protocol.Message> expect(): T {
        while (true) {
            val m = inbox.receive()
            if (m is T) return m
            if (m == Protocol.Disconnected) throw PrinterException("The printer disconnected")
        }
    }

    /** withTimeout's own exception counts as a cancellation, which would hide the error. */
    private suspend fun <T> guarded(ms: Long, block: suspend () -> T): T = try {
        withTimeout(ms) { block() }
    } catch (e: TimeoutCancellationException) {
        throw PrinterException("The printer stopped responding")
    }

    private suspend fun scan(scanner: BluetoothLeScanner): BluetoothDevice = suspendCancellableCoroutine { cont ->
        val seen = mutableSetOf<String>()
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name
                val services = result.scanRecord?.serviceUuids.orEmpty().map { it.uuid }
                if (seen.add(result.device.address)) Log.i(TAG, "saw ${name ?: "(no name)"} ${result.rssi} dBm ${services.map { it.toString().substring(4, 8) }}")
                if (name?.trim().equals(Protocol.DEVICE_NAME, ignoreCase = true).not() && SERVICE !in services) return
                if (cont.isActive) { scanner.stopScan(this); cont.resume(result.device) }
            }
            override fun onScanFailed(code: Int) {
                if (cont.isActive) cont.resumeWithException(PrinterException("Bluetooth search failed ($code)"))
            }
        }
        cont.invokeOnCancellation { scanner.stopScan(cb) }
        scanner.startScan(
            null, // no filter: the name can differ, so check the service as well
            ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb,
        )
    }

    private companion object {
        const val TAG = "PocketPrinter"
        const val LOST = "lost"
        val SERVICE: UUID = UUID.fromString("0000ffe6-0000-1000-8000-00805f9b34fb")
        val TX: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
        val RX: UUID = UUID.fromString("0000ffe2-0000-1000-8000-00805f9b34fb")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
