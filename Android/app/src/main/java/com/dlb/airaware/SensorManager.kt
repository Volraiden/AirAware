package com.dlb.airaware

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.io.IOException
import java.util.UUID
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Talks to the Arduino over Bluetooth. Unlike iPhone, Android can use both:
 *  - HC-05 / HC-06 (Bluetooth Classic): pair it in Android Settings first (PIN 1234 or 0000), then pick it here.
 *  - HM-10 / AT-09 (Bluetooth LE): found by scanning, no pairing needed.
 */
@SuppressLint("MissingPermission") // every entry point checks hasPermission() first
class SensorManager(private val context: Context, private val scope: CoroutineScope) {
    enum class State { Off, NoPermission, Idle, Scanning, Connecting, Connected, Demo }

    class Found(val address: String, val name: String, val classic: Boolean)

    private val _state = MutableStateFlow(State.Idle)
    private val _found = MutableStateFlow<List<Found>>(emptyList())
    private val _value = MutableStateFlow<Int?>(null)
    private val _warming = MutableStateFlow(false)
    private val _name = MutableStateFlow<String?>(null)
    private val _calibrated = MutableStateFlow(false)
    val state: StateFlow<State> = _state
    val found: StateFlow<List<Found>> = _found
    val value: StateFlow<Int?> = _value
    val warmingUp: StateFlow<Boolean> = _warming
    val deviceName: StateFlow<String?> = _name
    val isCalibrated: StateFlow<Boolean> = _calibrated

    /** Called with every smoothed reading once the sensor is warm. */
    var onReading: ((Int) -> Unit)? = null

    private val prefs = context.getSharedPreferences("airaware", Context.MODE_PRIVATE)
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    private val lines = LineBuffer()
    private val smoother = Smoother()
    private var baseline: Int? = prefs.getInt("sensor.baseline", -1).takeIf { it >= 0 }.also { _calibrated.value = it != null }
    private val lock = Any()

    private var link: Job? = null
    private var socket: BluetoothSocket? = null
    private var gatt: BluetoothGatt? = null
    private var scanCallback: ScanCallback? = null
    private var scanTimeout: Job? = null
    private var demo: Job? = null

    val hasSavedDevice get() = prefs.contains(KEY_ADDRESS)

    // region Controls

    /** Reconnects to the sensor used last time. */
    fun resume() {
        val address = prefs.getString(KEY_ADDRESS, null) ?: return
        val bluetooth = adapter ?: return
        if (!hasPermission() || !bluetooth.isEnabled) return
        val device = runCatching { bluetooth.getRemoteDevice(address) }.getOrNull() ?: return
        open(device, prefs.getBoolean(KEY_CLASSIC, false))
    }

    fun scan() {
        stopDemo()
        _found.value = emptyList()
        when {
            adapter == null || !adapter.isEnabled -> { _state.value = State.Off; return }
            !hasPermission() -> { _state.value = State.NoPermission; return }
        }
        _state.value = State.Scanning

        // Classic devices such as the HC-05 must be paired in Android Settings, so list those.
        val paired = adapter.bondedDevices.orEmpty()
            .filter { isSensorLike(it.name.orEmpty(), it.bluetoothClass?.majorDeviceClass) }
            .map { Found(it.address, it.name ?: "Paired device", classic = true) }
        _found.value = paired

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name ?: ""
                val advertised = result.scanRecord?.serviceUuids.orEmpty().any { it.uuid == BLE_SERVICE }
                // Some HM-10 clones don't advertise FFE0, so also accept known names.
                if (!advertised && !isSensorLike(name, null)) return
                val address = result.device.address
                if (_found.value.any { it.address == address }) return
                _found.value += Found(address, name.ifEmpty { "Unnamed sensor" }, classic = false)
            }

            override fun onScanFailed(errorCode: Int) {
                if (_state.value == State.Scanning) _state.value = State.Idle
            }
        }
        scanCallback = callback
        adapter.bluetoothLeScanner?.startScan(callback)
        scanTimeout = scope.launch { delay(30_000); stopScan() }
    }

    fun stopScan() {
        scanTimeout?.cancel()
        scanCallback?.let { runCatching { adapter?.bluetoothLeScanner?.stopScan(it) } }
        scanCallback = null
        if (_state.value == State.Scanning) _state.value = State.Idle
    }

    fun connect(item: Found) {
        val device = runCatching { adapter?.getRemoteDevice(item.address) }.getOrNull() ?: return
        stopScan()
        _name.value = item.name
        open(device, item.classic)
    }

    /** Disconnects and stops reconnecting automatically. */
    fun forget() {
        prefs.edit().remove(KEY_ADDRESS).remove(KEY_CLASSIC).apply()
        closeLink()
        _name.value = null
        clearReading()
        _state.value = State.Idle
    }

    fun startDemo() {
        stopScan()
        if (_state.value == State.Connecting || _state.value == State.Connected) closeLink()
        clearReading()
        _name.value = "Demo sensor"
        _state.value = State.Demo
        demo = scope.launch {
            var step = 0.0
            while (isActive) {
                delay(1000)
                step += 1
                accept((330 + 170 * sin(step / 9)).toInt() + Random.nextInt(-8, 9))
            }
        }
    }

    fun stopDemo() {
        if (_state.value != State.Demo) return
        demo?.cancel()
        _name.value = null
        clearReading()
        _state.value = State.Idle
    }

    // endregion

    // region Connection

    private fun open(device: BluetoothDevice, classic: Boolean) {
        closeLink()
        _name.value = _name.value ?: device.name ?: "AirAware sensor"
        _state.value = State.Connecting
        if (classic) openClassic(device) else openBle(device)
    }

    private fun closeLink() {
        link?.cancel(); link = null
        runCatching { socket?.close() }; socket = null
        runCatching { gatt?.disconnect(); gatt?.close() }; gatt = null
    }

    private fun connected(device: BluetoothDevice, classic: Boolean) {
        prefs.edit().putString(KEY_ADDRESS, device.address).putBoolean(KEY_CLASSIC, classic).apply()
        clearReading()
        _state.value = State.Connected
    }

    private fun linkLost() {
        clearReading()
        if (_state.value == State.Connected) _state.value = State.Connecting
    }

    private fun openClassic(device: BluetoothDevice) {
        link = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val buffer = ByteArray(256)
            while (isActive) {
                try {
                    adapter?.cancelDiscovery()
                    val s = device.createRfcommSocketToServiceRecord(SPP)
                    socket = s
                    s.connect()
                    connected(device, classic = true)
                    val input = s.inputStream
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        receive(String(buffer, 0, n, Charsets.UTF_8))
                    }
                } catch (_: IOException) {
                } finally {
                    runCatching { socket?.close() }
                }
                linkLost()
                delay(3000) // the sensor may be switched off or out of range; keep trying quietly
            }
        }
    }

    private fun openBle(device: BluetoothDevice) {
        // autoConnect = true: Android reconnects by itself when the sensor is back in range.
        gatt = device.connectGatt(context, true, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connected(g.device, classic = false)
                    g.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> linkLost()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val c = g.getService(BLE_SERVICE)?.getCharacteristic(BLE_CHARACTERISTIC) ?: return
            g.setCharacteristicNotification(c, true)
            val cccd = c.getDescriptor(CCCD) ?: return
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(cccd, android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            } else {
                cccd.value = android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(cccd)
            }
        }

        @Deprecated("Used below Android 13")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < 33) c.value?.let { receive(String(it, Charsets.UTF_8)) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            receive(String(value, Charsets.UTF_8))
        }
    }

    // endregion

    private fun clearReading() = synchronized(lock) {
        _value.value = null
        _warming.value = false
        smoother.clear()
        lines.clear()
    }

    private fun receive(text: String) {
        val readings = synchronized(lock) {
            lines.feed(text).mapNotNull { parseSensorLine(it) }
        }
        for (line in readings) when (line) {
            SensorLine.Warming -> _warming.value = true
            is SensorLine.Reading -> { _warming.value = false; accept(line.value) }
        }
    }

    private fun accept(number: Int) {
        val average: Int
        val ready: Boolean
        synchronized(lock) {
            average = shown(smoother.add(number))
            ready = smoother.ready
            _value.value = average
        }
        if (ready) onReading?.invoke(average)
    }

    // Demo readings are made up, so calibration doesn't apply to them.
    private fun shown(raw: Int) = if (_state.value == State.Demo) raw else calibrated(raw, baseline)

    /** Call in clean, fresh air once the sensor is warm. Returns false when there is no steady reading yet. */
    fun calibrate(): Boolean = synchronized(lock) {
        if (_state.value != State.Connected || !smoother.ready) return false
        baseline = smoother.average
        prefs.edit().putInt("sensor.baseline", smoother.average).apply()
        _calibrated.value = true
        _value.value = shown(smoother.average)
        true
    }

    fun resetCalibration() = synchronized(lock) {
        baseline = null
        prefs.edit().remove("sensor.baseline").apply()
        _calibrated.value = false
        if (smoother.ready) _value.value = shown(smoother.average)
    }

    fun hasPermission(): Boolean {
        val needed = if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return needed.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    }

    companion object {
        val permissions: Array<String> = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        private const val KEY_ADDRESS = "sensor.address"
        private const val KEY_CLASSIC = "sensor.classic"
        private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private val BLE_SERVICE: UUID = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb")
        private val BLE_CHARACTERISTIC: UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val knownNames = listOf("airaware", "hmsoft", "hm-10", "bt05", "at-09", "jdy", "cc41", "hc-05", "hc-06", "hc05", "linvor")

        /** Hides headphones, phones and so on from the paired list; keeps modules with a generic class. */
        private fun isSensorLike(name: String, majorClass: Int?): Boolean {
            val lower = name.lowercase()
            return knownNames.any { lower.contains(it) } ||
                (majorClass == BluetoothClass.Device.Major.UNCATEGORIZED && name.isNotEmpty())
        }
    }
}
