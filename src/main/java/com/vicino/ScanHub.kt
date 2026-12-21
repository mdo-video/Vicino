package com.vicino

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.util.UUID

/** Un dispositivo Bluetooth visto (o associato) con il suo segnale filtrato. */
class Dev(val address: String) {
    var name: String? = null
    var nickname: String? = null
    var sessionName: String? = null
    var nameCheckedAt = 0L
    val displayName get() = DeviceState.visibleName(saved, hub, nickname, sessionName, name)
    var category = "Bluetooth"
    var lowEnergy = false
    var hub = false
    val probeable get() = DeviceState.probeable(saved, lowEnergy, hub)
    var batteryAt = 0L
    var batterySource = ""
    var batteryIssue = ""
    fun recordBattery(value: Int, source: String) {
        battery = value
        batterySource = source
        batteryAt = SystemClock.elapsedRealtime()
        batteryIssue = ""
        batteryState = 2
    }
    var lastSignal = 0L
    var lastBle = 0L
    private var fresh = false
    private var lastDistance: Float? = null
    fun recentDistance(now: Long): Float? =
        lastDistance?.takeIf { lastSeen > 0 && now - lastSeen in LOST_MS until 30000L }
    var connected = false
    var saved: Boolean = false
    var lastSeen: Long = 0L
    var smooth: Float? = null
    var distance: Float? = null
    var inRange: Boolean = false

    /** Batteria in % (null = non nota). Stato lettura: 0 mai provata, 1 in corso, 2 letta, 3 non disponibile. */
    var battery: Int? = null
    var batteryState: Int = 0
    var batteryTriedAt: Long = 0L

    /** Segnale (dBm) misurato a 1 metro: se il dispositivo dichiara la potenza lo ricaviamo, altrimenti valore tipico. */
    var refRssi: Int = DEFAULT_REF

    var calibration: Int? = null
    fun calibratedLevel(start: Long, now: Long) = Radio.calibration(samples,start,now)
    fun quality(now: Long): String = when {
        !inRange || now - lastSeen > 3000L -> "In attesa di letture"
        samples.size < 5 -> "Poche letture"
        Radio.stable(samples.map { it[1].toInt() }) -> "Segnale stabile"
        else -> "Segnale variabile"
    }
    private val samples = ArrayList<LongArray>() // [istante, rssi]

    fun resetSignal() {
        samples.clear()
        lastDistance = null
        lastBle = 0L
        fresh = false
        lastSeen = 0L
        smooth = null
        distance = null
        inRange = false
    }

    fun addSample(t: Long, rssi: Int) {
        if (lastSeen > 0 && t - lastSeen >= LOST_MS) resetSignal()
        if (t < lastSeen || !DeviceState.validSignal(rssi)) return
        fresh = true
        if (samples.isNotEmpty() && samples.last()[0] / 200 == t / 200) samples.removeAt(samples.lastIndex)
        samples.add(longArrayOf(t, rssi.toLong()))
        lastSignal = t
        lastSeen = t
        if (samples.size > 40) samples.removeAt(0)
    }

    /** Media troncata degli ultimi secondi + media mobile: il segnale radio e' molto "rumoroso". */
    fun update(now: Long) {
        samples.removeAll { now - it[0] > WINDOW_MS }
        inRange = lastSeen != 0L && now - lastSeen < LOST_MS
        if (!inRange) { smooth = null; distance = null }
        if (!fresh) return
        fresh = false
        if (samples.isNotEmpty()) {
            val med = Radio.estimate(samples.map { it[1].toInt() })
            val prev = smooth
            smooth = if (prev == null) med else prev + 0.35f * (med - prev)
        }
        val s = smooth
        if (s != null) {
            distance = rssiToDistance(s, calibration ?: refRssi)
            lastDistance = distance
        }
    }

    companion object {
        const val DEFAULT_REF = -59
        const val WINDOW_MS = 6000L
        const val LOST_MS = 10000L

        /** Modello "path loss": d = 10^((rssi@1m - rssi) / (10 * n)), con n = 2,4 (ambienti chiusi). */
        fun rssiToDistance(rssi: Float, ref: Int): Float {
            val d = Math.pow(10.0, (ref - rssi) / (10.0 * 2.4))
            return d.toFloat().coerceIn(0.1f, 40f)
        }
    }
}

/**
 * Cuore dell'app: scansione Bluetooth (BLE + classico) condivisa tra le schermate.
 * Tutto gira sul thread principale (le callback del Bluetooth arrivano li').
 */
@SuppressLint("MissingPermission")
object ScanHub {
    internal var trial: TrackerTrial? = null

    private var connections: Connections? = null
    private const val RETRY_BATTERY_MS = 60000L
    private const val GATT_TIMEOUT_MS = 10000L
    private val FIND_HUB = android.os.ParcelUuid.fromString("0000feaa-0000-1000-8000-00805f9b34fb")
    private val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    private val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

    val devices = LinkedHashMap<String, Dev>()

    var scanning: Boolean = false
        private set
    var enabled: Boolean = false
        private set
    var error: String? = null
        private set

    private var appCtx: Context? = null
    private var attached = 0
    private var tickN = 0
    private var leScanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var gattAddr: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val listeners = ArrayList<() -> Unit>()

    fun init(ctx: Context) {
        if (appCtx != null) return
        val app = ctx.applicationContext
        appCtx = app
        val f = IntentFilter()
        f.addAction(BluetoothDevice.ACTION_FOUND)
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        f.addAction(BluetoothDevice.ACTION_NAME_CHANGED)
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        ContextCompat.registerReceiver(app, receiver, f, ContextCompat.RECEIVER_EXPORTED)
    }

    // ---------- permessi e stato del Bluetooth ----------

    fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasLocation(): Boolean = appCtx?.let {
        ContextCompat.checkSelfPermission(it, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    } == true

    fun hasScanPerm(): Boolean {
        val app = appCtx ?: return false
        return requiredPermissions().all {
            ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun hasConnectPerm(): Boolean {
        val app = appCtx ?: return false
        return Build.VERSION.SDK_INT < 31 ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun adapter(): BluetoothAdapter? =
        (appCtx?.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun btOn(): Boolean = try {
        adapter()?.isEnabled == true
    } catch (e: SecurityException) {
        false
    }

    // ---------- ascoltatori e ciclo di vita ----------

    fun addListener(l: () -> Unit) {
        if (!listeners.contains(l)) listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun notifyListeners() {
        for (l in ArrayList(listeners)) l()
    }

    /** Ogni schermata visibile chiama attach() in onStart e detach() in onStop. */
    private val releaseScan = Runnable { if (attached == 0) reconcile() }
    private var focused: String? = null

    fun attach(detail: String? = null) {
        handler.removeCallbacks(releaseScan)
        if (detail != null) focused = detail
        attached++
        reconcile()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun detach(detail: String? = null) {
        if (detail != null && focused == detail) focused = null
        attached = (attached - 1).coerceAtLeast(0)
        if (attached == 0) {
            LastPlace.stop()
            handler.removeCallbacks(tick)
            // Allow the next Activity to take over without resetting the radio.
            handler.postDelayed(releaseScan, 750L)
        } else reconcile()
    }

    /** Volonta' dell'utente: cerca / ferma. */
    fun enable(on: Boolean) {
        enabled = on
        reconcile()
    }

    /** La ricerca gira solo se: l'utente la vuole, c'e' una schermata visibile, ci sono i permessi e il Bluetooth e' acceso. */
    fun reconcile() {
        if (attached > 0 && hasConnectPerm() && btOn()) {
            if (connections == null) adapter()?.let { ad ->
                connections = Connections(appCtx!!, ad).also { it.start() }
            }
            refreshBonded()
        } else {
            connections?.close()
            connections = null
            devices.values.forEach { it.connected = false }
            if (!hasConnectPerm()) devices.clear()
        }
        val want = enabled && attached > 0 && hasScanPerm() && btOn()
        if (!want && (checking || gatt != null)) cancelChecks()
        if (want && !scanning) startInternal() else if (!want && scanning) stopInternal()
        notifyListeners()
    }

    private val tick = object : Runnable {
        override fun run() {
            onTick()
            handler.postDelayed(this, 1000)
        }
    }

    private fun onTick() {
        val now = SystemClock.elapsedRealtime()
        tickN++
        if (tickN % 3 == 1 || tickN == 2) refreshBonded()
        if (tickN % 3 == 2) refreshBatteries()
        for (d in devices.values) d.update(now)
        if (attached > 0 && scanning && hasLocation()) appCtx?.let { LastPlace.tick(it, devices.values, now) } else LastPlace.stop()
        devices.values.removeAll { !it.saved && !it.connected && it.hub && it.address != focused && now - it.lastSeen >= Dev.LOST_MS }
        devices.values.removeAll { !DeviceState.keep(it.saved, it.connected, now - it.lastSeen) }
        notifyListeners()
    }

    // ---------- dispositivi gia' in memoria ----------

    private fun friendly(b: BluetoothDevice, broadcast: String? = null, previous: String? = null): String? =
        DeviceState.label(
            if (Build.VERSION.SDK_INT >= 30) runCatching { b.alias }.getOrNull() else null,
            runCatching { b.name }.getOrNull(), broadcast, previous
        )

    private fun identify(d: Dev, b: BluetoothDevice) {
        val kind = runCatching { b.type }.getOrNull()
        d.lowEnergy = kind == BluetoothDevice.DEVICE_TYPE_LE || kind == BluetoothDevice.DEVICE_TYPE_DUAL
        val group = runCatching { b.bluetoothClass?.majorDeviceClass }.getOrNull()
        val fallback = when (group) {
            android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio / video"
            android.bluetooth.BluetoothClass.Device.Major.WEARABLE -> "Indossabile"
            android.bluetooth.BluetoothClass.Device.Major.PERIPHERAL -> "Periferica"
            android.bluetooth.BluetoothClass.Device.Major.COMPUTER -> "Computer"
            android.bluetooth.BluetoothClass.Device.Major.PHONE -> "Telefono"
            else -> if (d.lowEnergy) "Bluetooth LE" else "Bluetooth"
        }
        d.category = DeviceState.category(runCatching { b.name }.getOrNull(), DeviceState.category(d.name, fallback))
    }

    // Never persist an alias for an unconfirmed address or transfer it across rotations.
    private val sessionLabels = mutableMapOf<String,String>()
    fun labelSignal(address: String, value: String): Boolean {
        if (!scanning) return false
        val name = value.trim().take(48)
        if (devices[address]?.saved == true) return false
        if (name.isEmpty()) sessionLabels.remove(address) else sessionLabels[address] = name
        devices[address]?.sessionName = sessionLabels[address]
        notifyListeners()
        return true
    }

    fun rename(address: String, value: String) {
        val d = devices[address] ?: return
        if (!d.saved) return
        d.nickname = value.trim().take(48).ifBlank { null }
        appCtx?.getSharedPreferences("labels",0)?.edit()?.putString(address,d.nickname)?.apply()
        notifyListeners()
    }

    private fun refreshBonded() {
        if (attached == 0 || !hasConnectPerm() || !btOn()) return
        val ad = adapter() ?: return
        val paired = runCatching { ad.bondedDevices?.associateBy { it.address } }.getOrNull()
        val active = connections?.snapshot().orEmpty()
        for ((address, b) in active + paired.orEmpty()) {
            val d = devices.getOrPut(address) { Dev(address) }
            d.name = friendly(b, previous = d.name)
            identify(d,b)
            d.nickname = appCtx?.getSharedPreferences("labels",0)?.getString(address,null)
        }
        for (d in devices.values) {
            if (paired != null) d.saved = d.address in paired
            d.calibration = if (d.saved) appCtx?.getSharedPreferences("radio",0)?.getInt(d.address,0)?.takeIf { it < 0 } else null
            d.connected = d.address in active
        }
    }

    // ---------- batteria ----------

    /** Batteria nota ad Android per i dispositivi collegati (cuffie, auricolari, orologi). Non e' un'API ufficiale: se manca torna null. */
    private fun systemBattery(addr: String): Int? {
        val ad = adapter() ?: return null
        if (!hasConnectPerm()) return null
        return try {
            val dev = ad.getRemoteDevice(addr)
            val m = BluetoothDevice::class.java.getMethod("getBatteryLevel")
            val v = m.invoke(dev) as? Int
            if (v != null && v in 0..100) v else null
        } catch (e: Throwable) {
            null
        }
    }

    private fun refreshBatteries() {
        for (d in devices.values) {
            if (!d.connected || d.batteryState == 1) continue
            val b = systemBattery(d.address) ?: continue
            d.recordBattery(b, "Android")
        }
    }

    /**
     * Chiede la batteria di un dispositivo: prima il dato di sistema, poi (se il dispositivo e' nel raggio)
     * una connessione veloce al servizio batteria standard del Bluetooth LE. Una lettura alla volta.
     */
    private val pending = java.util.ArrayDeque<String>()
    private var total = 0
    private var levels = 0
    private var replies = 0
    private var answered = false
    var checking = false
        private set
    var report = ""
        private set
    private val advance = Runnable { nextCheck() }

    fun checkAll() {
        if (checking || !scanning) return
        if (gatt != null) finishGatt(null, "In attesa della verifica")
        val list = devices.values.filter { it.probeable }.sortedByDescending { it.connected || it.inRange }
        pending.clear()
        pending.addAll(list.map { it.address })
        runCatching { adapter()?.cancelDiscovery() }
        total = pending.size
        levels = 0
        replies = 0
        checking = true
        nextCheck()
    }

    fun cancelChecks() {
        if (checking) { report = "Verifica interrotta"; handler.postDelayed(discoveryRestart,1500) }
        checking = false
        pending.clear()
        handler.removeCallbacks(advance)
        if (gatt != null) finishGatt(null, "Lettura interrotta")
        notifyListeners()
    }

    private fun nextCheck() {
        if (!checking) return
        while (pending.isNotEmpty()) {
            val addr = pending.removeFirst()
            val d = devices[addr] ?: continue
            if (!d.probeable) continue
            report = "Verifica ${total-pending.size}/$total · ${d.displayName ?: addr.takeLast(5)}"
            requestBattery(addr, true)
            if (gatt != null || !checking) { notifyListeners(); return }
            handler.removeCallbacks(advance)
        }
        checking = false
        if (scanning) handler.postDelayed(discoveryRestart, 1500)
        report = if (total == 0) "Nessun accessorio BLE associato" else "Verificati $total · Risposte $replies · Batterie lette $levels"
        notifyListeners()
    }

    fun requestBattery(addr: String, force: Boolean = false) {
        val d = devices[addr] ?: return
        if (!d.probeable || gatt != null || !hasConnectPerm() || !btOn() || attached == 0) return
        if (!force && (checking || !d.inRange && !d.connected)) return
        val now = SystemClock.elapsedRealtime()
        if (!force && (d.batteryAt > 0 && now-d.batteryAt < 300000L ||
                d.batteryTriedAt > 0 && now-d.batteryTriedAt < RETRY_BATTERY_MS)) return
        val ad = adapter() ?: return
        val ctx = appCtx ?: return
        d.batteryState = 1
        d.batteryIssue = ""
        d.batteryTriedAt = now
        answered = false
        gattAddr = addr
        try {
            val dev = ad.bondedDevices?.firstOrNull { it.address == addr } ?: ad.getRemoteDevice(addr)
            if (dev.bondState != BluetoothDevice.BOND_BONDED) {
                finishGatt(null,"Associazione non confermata")
                return
            }
            gatt = dev.connectGatt(ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) finishGatt(null) else handler.postDelayed(gattTimeout, GATT_TIMEOUT_MS)
        } catch (e: Exception) { finishGatt(null) }
    }

    private val gattTimeout = Runnable { if (gatt != null) finishGatt(null, "Tempo di risposta scaduto") }

    private fun finishGatt(level: Int?, issue: String = "Nessuna risposta alla lettura Bluetooth") {
        handler.removeCallbacks(gattTimeout)
        val a = gattAddr
        val g = gatt
        gatt = null
        gattAddr = null
        try {
            g?.disconnect()
        } catch (e: Exception) {
        }
        try {
            g?.close()
        } catch (e: Exception) {
        }
        val d = if (a != null) devices[a] else null
        if (d != null) {
            val sys = if (d.connected) systemBattery(d.address) else null
            when {
                level != null -> d.recordBattery(level, "Bluetooth LE")
                sys != null -> d.recordBattery(sys, "Android")
                else -> { d.batteryState = 3; d.batteryIssue = issue }
            }
            d.batteryTriedAt = SystemClock.elapsedRealtime()
            if (checking && (level != null || sys != null)) levels++
        }
        if (checking) {
            if (answered) replies++
            handler.postDelayed(advance,250L)
        }
        notifyListeners()
    }

    private fun handleRead(g: BluetoothGatt, status: Int, v: ByteArray?) {
        handler.post {
            if (g !== gatt) return@post
            val level = if (status == BluetoothGatt.GATT_SUCCESS) DeviceState.battery(v) else null
            finishGatt(level, "Livello batteria non leggibile")
        }
    }

    // Le callback GATT arrivano su un altro thread: rimandiamo tutto sul principale.
    private fun discover(g: BluetoothGatt) {
        if (!runCatching { g.discoverServices() }.getOrDefault(false)) finishGatt(null, "Servizi non disponibili")
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            handler.post {
                if (g !== gatt) return@post
                if (status == BluetoothGatt.GATT_SUCCESS && DeviceState.validSignal(rssi)) {
                    devices[g.device.address]?.addSample(SystemClock.elapsedRealtime(), rssi)
                }
                discover(g)
            }
        }
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            handler.post {
                if (g !== gatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    finishGatt(null)
                } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                    answered = true
                    if (!runCatching { g.readRemoteRssi() }.getOrDefault(false)) discover(g)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            handler.post {
                if (g !== gatt) return@post
                val ch = runCatching { g.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL) }.getOrNull()
                if (status != BluetoothGatt.GATT_SUCCESS || ch == null) {
                    finishGatt(null, if (status == BluetoothGatt.GATT_SUCCESS) "Servizio batteria standard assente" else "Servizi non leggibili")
                    return@post
                }
                try {
                    if (!g.readCharacteristic(ch)) finishGatt(null)
                } catch (e: Exception) {
                    finishGatt(null)
                }
            }
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            handleRead(g, status, c.value)
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int
        ) {
            handleRead(g, status, value)
        }
    }

    // ---------- scansione ----------

    private fun startInternal() {
        val ad = adapter() ?: return
        error = null
        try {
            refreshBonded()
            val s = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).apply {
                if (ad.isLeExtendedAdvertisingSupported) setLegacy(false)
            }.build()
            val scanner = ad.bluetoothLeScanner ?: throw IllegalStateException("Bluetooth LE")
            leScanner = scanner
            scanner.startScan(null, s, leCallback)
            scanning = true
            beginDiscovery()
        } catch (e: Exception) {
            scanning = false
            error = "Ricerca non riuscita"
        }
    }

    private fun stopInternal() {
        if (checking) cancelChecks()
        if (gatt != null) finishGatt(null)
        try {
            leScanner?.stopScan(leCallback)
        } catch (e: Exception) {
        }
        try {
            adapter()?.cancelDiscovery()
        } catch (e: Exception) {
        }
        handler.removeCallbacks(discoveryRestart)
        leScanner = null
        scanning = false
        LastPlace.stop()
        trial = null
        sessionLabels.clear()
        devices.values.forEach { it.sessionName = null; it.resetSignal() }
    }

    private val discoveryRestart = Runnable { if (scanning) beginDiscovery() }

    /** La ricerca "classica" (cuffie, casse vecchie) dura ~12 s: la facciamo ripartire finche' si cerca. */
    private fun beginDiscovery() {
        try {
            val ad = adapter()
            val bleAt = focused?.let { devices[it]?.lastBle } ?: 0L
            if (trial != null || (bleAt > 0 && SystemClock.elapsedRealtime() - bleAt < Dev.LOST_MS)) {
                // Keep BLE listening without starting another classic inquiry.
                handler.removeCallbacks(discoveryRestart)
                handler.postDelayed(discoveryRestart, 1500L)
                return
            }
            if (ad != null && !checking && !ad.isDiscovering) ad.startDiscovery()
        } catch (e: Exception) {
        }
    }

    private fun onSeen(dev: BluetoothDevice, rssi: Int, advName: String?, tx: Int?) {
        if (!scanning) return
        if (!DeviceState.validSignal(rssi)) return // 127 = RSSI non disponibile
        val d = devices.getOrPut(dev.address) { Dev(dev.address) }
        if (!d.saved) d.saved = runCatching { dev.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        d.name = if (d.saved || d.connected) friendly(dev, advName, d.name)
            else if (d.hub) d.name ?: advName
            else advName?.trim()?.takeIf { it.isNotEmpty() } ?: d.name ?: friendly(dev)
        if (d.category == "Bluetooth") identify(d,dev)
        if (tx != null && tx != 127 && tx in -40..20) d.refRssi = tx - 41
        d.addSample(SystemClock.elapsedRealtime(), rssi)
    }

    private fun receive(result: ScanResult) {
        if (!scanning) return
        val age = SystemClock.elapsedRealtimeNanos() - result.timestampNanos
        if (age >= Dev.LOST_MS * 1000000L) return
        val record = result.scanRecord
        onSeen(result.device, result.rssi, record?.deviceName, result.txPower)
        if (DeviceState.validSignal(result.rssi)) devices[result.device.address]?.lastBle = SystemClock.elapsedRealtime()
        if (DeviceState.hubFrame(record?.getServiceData(FIND_HUB))) {
            val d = devices[result.device.address] ?: return
            val now = SystemClock.elapsedRealtime()
            if (!d.hub || now - d.nameCheckedAt >= 5000L) {
                d.name = friendly(result.device, record?.deviceName, d.name)
                d.nameCheckedAt = now
            }
            if (!d.saved && !d.connected) trial?.record(d.address, result.timestampNanos / 1000000L, result.rssi)
            d.hub = true
            d.sessionName = sessionLabels[d.address]
        }
    }

    private val leCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            receive(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            for (r in results) receive(r)
        }

        override fun onScanFailed(errorCode: Int) {
            stopInternal()
            error = "Ricerca non riuscita (codice $errorCode)"
            notifyListeners()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val dev = IntentCompat.getParcelableExtra(
                        i, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java
                    ) ?: return
                    val rssi = i.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
                    if (rssi == Short.MIN_VALUE.toInt()) return
                    onSeen(dev, rssi, i.getStringExtra(BluetoothDevice.EXTRA_NAME), null)
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    if (scanning) handler.postDelayed(discoveryRestart, 1500)
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> reconcile()
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val dev = IntentCompat.getParcelableExtra(i, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
                    connections?.acl(dev, i.action == BluetoothDevice.ACTION_ACL_CONNECTED)
                    refreshBonded()
                    notifyListeners()
                }
                BluetoothDevice.ACTION_NAME_CHANGED, BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    refreshBonded()
                    notifyListeners()
                }
            }
        }
    }
}
