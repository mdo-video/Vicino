package com.vicino

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** One user-selected accessory. No service discovery or writes. */
@SuppressLint("MissingPermission")
internal class DirectSignal(private val ctx: Context, private val address: String) {
    private val main = Handler(Looper.getMainLooper())
    private var client: BluetoothGatt? = null
    var message = ""
        private set
    val running get() = client != null
    private val expired = Runnable { close("Lettura diretta non disponibile. Resta attivo il radar.") }
    private val poll = Runnable {
        val link = client ?: return@Runnable
        if (!runCatching { link.readRemoteRssi() }.getOrDefault(false)) {
            close("Lettura del segnale non disponibile")
        }
    }
    private val events = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (client !== g) return@post
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    close("Collegamento diretto non disponibile")
                } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                    main.removeCallbacks(poll)
                    main.post(poll)
                }
            }
        }
        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            main.post {
                if (client !== g) return@post
                val device = ScanHub.devices[address]
                if (device == null || !device.saved || !ScanHub.btOn()) {
                    close()
                    return@post
                }
                if (status == BluetoothGatt.GATT_SUCCESS && DeviceState.validSignal(rssi)) {
                    device.addSample(SystemClock.elapsedRealtime(), rssi)
                    message = "Lettura diretta · $rssi dBm"
                    main.removeCallbacks(expired)
                    main.postDelayed(expired, 9000L)
                }
                main.removeCallbacks(poll)
                main.postDelayed(poll, 1200L)
            }
        }
    }
    fun start() {
        if (running) return
        val remote = runCatching {
            ctx.getSystemService(BluetoothManager::class.java)?.adapter?.getRemoteDevice(address)
        }.getOrNull()
        if (remote == null || !runCatching { remote.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)) {
            message = "Controlla Bluetooth e associazione"
            return
        }
        client = runCatching { remote.connectGatt(ctx.applicationContext, false, events, BluetoothDevice.TRANSPORT_LE) }.getOrNull()
        if (client == null) { message = "Collegamento diretto non disponibile"; return }
        message = "Cerco il segnale diretto…"
        main.postDelayed(expired, 12000L)
    }
    fun close(reason: String = "") {
        main.removeCallbacks(poll)
        main.removeCallbacks(expired)
        val old = client
        client = null
        runCatching { old?.close() }
        message = reason
    }
}
