package com.vicino

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import no.nordicsemi.android.ble.BleManager

/** Only a user-selected, already paired device. No characteristic writes. */
@SuppressLint("MissingPermission")
internal class DirectSignal(private val ctx: Context, private val address: String) {
    private val main = Handler(Looper.getMainLooper())
    private var client: Link? = null
    var message = ""
        private set
    val running get() = client != null
    private val expired = Runnable { close("Lettura diretta non disponibile. Resta attivo il radar.") }
    private val poll = Runnable { client?.sample() }

    private inner class Link : BleManager(ctx.applicationContext) {
        override fun isRequiredServiceSupported(gatt: BluetoothGatt) = true
        override fun onServicesInvalidated() {}
        fun sample() {
            if (client !== this) return
            val device = ScanHub.devices[address]
            if (device == null || !device.saved || !ScanHub.btOn()) { this@DirectSignal.close(); return }
            readRssi().with { _, value ->
                if (client === this@Link && DeviceState.validSignal(value)) {
                    device.addSample(SystemClock.elapsedRealtime(),value)
                    message = "Lettura diretta · $value dBm"
                    main.removeCallbacks(expired)
                    main.postDelayed(expired,9000L)
                }
            }.done { if (client === this@Link) main.postDelayed(poll, 1000L) }
                .fail { _, _ -> if (client === this@Link) this@DirectSignal.close("Segnale diretto non disponibile") }
                .enqueue()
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
        message = "Cerco il segnale diretto…"
        main.postDelayed(expired, 15000L)
        runCatching {
            val link = Link()
            client = link
            link.connect(remote).timeout(12000L).retry(1, 600)
                .done { if (client === link) main.post(poll) }
                .fail { _, _ -> if (client === link) close("Collegamento diretto non disponibile") }
                .enqueue()
        }.onFailure { close("Collegamento diretto non disponibile") }
    }
    fun close(reason: String = "") {
        main.removeCallbacksAndMessages(null)
        val old = client
        client = null
        runCatching { old?.close() }
        message = reason
    }
}
