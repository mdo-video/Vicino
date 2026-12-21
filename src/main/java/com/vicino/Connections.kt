package com.vicino

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build

/** Profile clients exist only while Vicino has a visible screen. */
@SuppressLint("MissingPermission")
internal class Connections(private val app: Context, private val adapter: BluetoothAdapter) {
    private val profiles = mutableMapOf<Int, BluetoothProfile>()
    private val links = mutableMapOf<String, BluetoothDevice>()
    private var closed = false
    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (closed) runCatching { adapter.closeProfileProxy(profile, proxy) }
            else profiles[profile] = proxy
        }
        override fun onServiceDisconnected(profile: Int) { profiles.remove(profile) }
    }

    fun start() {
        val ids = mutableListOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)
        if (Build.VERSION.SDK_INT >= 29) ids.add(BluetoothProfile.HEARING_AID)
        if (Build.VERSION.SDK_INT >= 33) ids.add(BluetoothProfile.LE_AUDIO)
        for (id in ids) runCatching { adapter.getProfileProxy(app, listener, id) }
    }

    fun acl(device: BluetoothDevice, up: Boolean) {
        if (up) links[device.address] = device else links.remove(device.address)
    }

    fun snapshot(): Map<String, BluetoothDevice> {
        val active = links.toMutableMap()
        val manager = app.getSystemService(BluetoothManager::class.java)
        for (id in listOf(BluetoothProfile.GATT, BluetoothProfile.GATT_SERVER)) {
            runCatching { manager?.getConnectedDevices(id)?.forEach { active[it.address] = it } }
        }
        for (proxy in profiles.values.toList()) {
            runCatching { proxy.connectedDevices.forEach { active[it.address] = it } }
        }
        return active
    }

    fun close() {
        closed = true
        for ((id, proxy) in profiles.toMap()) runCatching { adapter.closeProfileProxy(id, proxy) }
        profiles.clear()
        links.clear()
    }
}
