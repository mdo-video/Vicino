package com.vicino

import android.annotation.SuppressLint
import android.content.Context
import android.location.*
import android.os.*
import java.io.File
import android.util.AtomicFile
import org.json.JSONObject

/** Foreground only, one observation per paired device, excluded from backup. */
internal object LastPlace {
    private var data: JSONObject? = null
    private var manager: LocationManager? = null
    private var fix: Location? = null
    private var next = 0L
    private fun file(c: Context) = AtomicFile(File(c.noBackupFilesDir,"last-places.json"))
    private fun load(c: Context): JSONObject = data ?: runCatching {
        JSONObject(String(file(c).readFully(),Charsets.UTF_8))
    }.getOrDefault(JSONObject()).also { data = it }
    fun enabled(c: Context) = load(c).optBoolean("enabled")
    fun get(c: Context, id: String) = load(c).optJSONObject(id)
    private fun persist(c: Context, json: JSONObject): Boolean = runCatching {
        val f = file(c)
        val out = f.startWrite()
        try {
            out.write(json.toString().toByteArray())
            f.finishWrite(out)
        } catch (e: Exception) { f.failWrite(out); throw e }
        data = json
        true
    }.getOrDefault(false)
    fun set(c: Context, on: Boolean): Boolean {
        stop()
        if (!on) {
            file(c).delete()
            data = null
            return !enabled(c)
        }
        return persist(c,JSONObject().put("enabled",true))
    }
    private val listener = object : LocationListener {
        override fun onLocationChanged(p: Location) {
            if (manager != null && p.hasAccuracy() && Radio.freshFix(SystemClock.elapsedRealtime()-p.elapsedRealtimeNanos/1000000L,p.accuracy)) fix = p
        }
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }
    fun stop() {
        runCatching { manager?.removeUpdates(listener) }
        manager = null
        fix = null
        next = 0L
    }
    @SuppressLint("MissingPermission")
    fun tick(c: Context, devices: Collection<Dev>, now: Long) {
        if (!enabled(c)) return
        val seen = devices.filter { it.saved && it.inRange && now-it.lastSeen in 0L..3000L }
        if (seen.isEmpty()) { if (manager != null) stop(); return }
        if (manager == null) {
            val m = c.getSystemService(LocationManager::class.java) ?: return
            for (provider in listOf(LocationManager.NETWORK_PROVIDER,LocationManager.GPS_PROVIDER)) {
                runCatching {
                    m.requestLocationUpdates(provider, 12000L, 0f, listener, Looper.getMainLooper())
                    manager = m
                }
            }
        }
        val p = fix ?: return
        if (now < next || !Radio.freshFix(now-p.elapsedRealtimeNanos/1000000L,p.accuracy)) return
        val updated = JSONObject(load(c).toString())
        for (d in seen) updated.put(d.address, JSONObject().put("lat",p.latitude).put("lon",p.longitude)
            .put("accuracy",p.accuracy.toInt()).put("time",System.currentTimeMillis()-(now-d.lastSeen)))
        if (persist(c,updated)) next = now + 10000L
    }
}
