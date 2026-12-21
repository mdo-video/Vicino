package com.vicino

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.R as MR
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

/** Schermata del singolo dispositivo: radar, distanza grande che "scorre", caldo/freddo e (se c'e') la direzione UWB. */
class DetailActivity : AppCompatActivity() {

    private lateinit var chart: SignalChart
    private lateinit var quality: TextView
    private lateinit var calibrate: MaterialButton
    private lateinit var place: MaterialButton
    private var started = 0L
    private var buzzing = false
    private val haptics = android.os.Handler(android.os.Looper.getMainLooper())
    private val pulse = object : Runnable {
        override fun run() {
            if (!buzzing) return
            val d = ScanHub.devices[addr]
            val meters = d?.distance
            val recent = d != null && d.inRange && SystemClock.elapsedRealtime()-d.lastSeen < 2000L
            if (recent && meters != null && ScanHub.scanning) {
                radar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                haptics.postDelayed(this, Radio.interval(meters))
            } else haptics.postDelayed(this,400L)
        }
    }
    private lateinit var direct: DirectSignal
    private lateinit var directButton: MaterialButton
    private lateinit var signalInfo: TextView
    private lateinit var rename: MaterialButton
    private lateinit var addr: String
    private lateinit var col: Colors
    private lateinit var radar: RadarView
    private lateinit var number: TextView
    private lateinit var unit: TextView
    private lateinit var label: TextView
    private lateinit var pill: TextView
    private lateinit var titleView: TextView
    private lateinit var sub: TextView
    private lateinit var signal: SignalView
    private lateinit var rssiText: TextView
    private lateinit var batPill: TextView
    private lateinit var retry: MaterialButton
    private lateinit var batBody: TextView
    private lateinit var numSpring: SpringFloat
    private lateinit var heatSpring: SpringFloat

    private val history = ArrayList<Pair<Long, Float>>()
    private var lastBucket = -1
    private var showingDash = true
    private var pillTarget = ""
    private val listener: () -> Unit = { update() }

    private fun card(content: View): MaterialCardView = MaterialCardView(this).apply {
        radius = dp(28).toFloat()
        cardElevation = 0f
        strokeWidth = 0
        setCardBackgroundColor(col.cardBg)
        addView(content)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun body(text: String, color: Int): TextView = TextView(this).apply {
        setTextAppearance(MR.style.TextAppearance_Material3_BodyMedium)
        setTextColor(color)
        this.text = text
    }

    private fun pillBg(): GradientDrawable {
        val g = GradientDrawable()
        g.cornerRadius = dp(20).toFloat()
        g.setColor(col.primaryContainer)
        return g
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overridePendingTransition(R.anim.slide_up, R.anim.stay)
        ScanHub.init(this)
        val a = intent.getStringExtra("addr")
        if (a == null) {
            finish()
            return
        }
        addr = a
        direct = DirectSignal(this, addr)
        col = colors()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(32))
        }

        // maniglia in alto, come i fogli di iOS
        val grabber = View(this).apply {
            val g = GradientDrawable()
            g.cornerRadius = dp(3).toFloat()
            g.setColor(col.outline)
            background = g
        }
        root.addView(grabber, LinearLayout.LayoutParams(dp(40), dp(5)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(16)
        })

        titleView = TextView(this).apply {
            setTextAppearance(MR.style.TextAppearance_Material3_HeadlineMedium)
            setTextColor(col.onSurface)
            setPadding(dp(8), 0, dp(8), 0)
            maxLines = 2
        }
        sub = body("", col.onVariant).apply { setPadding(dp(8), dp(4), dp(8), dp(16)) }
        root.addView(titleView)
        root.addView(sub)

        // ---------- radar + distanza ----------
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(16), dp(16), dp(20))
        }
        val screen = LinearLayout(this).apply {
            val g = GradientDrawable()
            g.cornerRadius = dp(24).toFloat()
            g.setColor(Pal.DARK)
            background = g
            clipToOutline = true
        }
        radar = RadarView(this).apply {
            accent = Pal.COLD
            ringColor = Pal.LINE
        }
        screen.addView(radar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        hero.addView(screen, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(260)
        ).apply { bottomMargin = dp(12) })

        val numRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
        }
        number = TextView(this).apply {
            setTextAppearance(MR.style.TextAppearance_Material3_DisplayLarge)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            textSize = 64f
            setTextColor(col.onVariant)
            text = "—"
            includeFontPadding = false
        }
        unit = TextView(this).apply {
            setTextAppearance(MR.style.TextAppearance_Material3_TitleLarge)
            setTextColor(col.onVariant)
            text = " m"
            setPadding(dp(4), 0, 0, dp(8))
        }
        numRow.addView(number)
        numRow.addView(unit)
        hero.addView(numRow)

        label = TextView(this).apply {
            setTextAppearance(MR.style.TextAppearance_Material3_TitleMedium)
            setTextColor(col.onSurface)
            gravity = Gravity.CENTER
            text = "Cerco il dispositivo…"
        }
        hero.addView(label, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) })

        pill = TextView(this).apply {
            setTextAppearance(MR.style.TextAppearance_Material3_LabelLarge)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = pillBg()
            setTextColor(col.onPrimaryContainer)
            text = "Muoviti per capire la direzione"
        }
        pillTarget = "Muoviti per capire la direzione"
        hero.addView(pill, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })
        val heroCard = card(hero)
        root.addView(heroCard)
        val search = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16),dp(12),dp(16),dp(12))
        }
        signalInfo = body("", col.onVariant)
        search.addView(signalInfo)
        search.addView(com.google.android.material.materialswitch.MaterialSwitch(this).apply {
            text = "Vibra quando mi avvicino"
            setTextColor(col.onSurface)
            isChecked = buzzing
            setOnCheckedChangeListener { _, checked ->
                buzzing = checked
                haptics.removeCallbacks(pulse)
                if (checked) haptics.post(pulse)
            }
        })
        directButton = MaterialButton(this).apply {
            isAllCaps = false
            cornerRadius = dp(24)
            setOnClickListener {
                if (direct.running) direct.close() else direct.start()
                update()
            }
        }
        search.addView(directButton)
        rename = MaterialButton(this, null, MR.attr.materialButtonOutlinedStyle).apply {
            text = "Personalizza nome"
            isAllCaps = false
            cornerRadius = dp(24)
            setOnClickListener { editName() }
        }
        search.addView(rename)
        root.addView(card(search))

        // ---------- segnale ----------
        val sig = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        val sigRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sigRow.addView(TextView(this).apply {
            setTextAppearance(MR.style.TextAppearance_Material3_TitleMedium)
            setTextColor(col.onSurface)
            text = "Segnale"
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        rssiText = body("—", col.onVariant)
        sigRow.addView(rssiText, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(12) })
        signal = SignalView(this).apply {
            onColor = col.primary
            offColor = col.outline
        }
        sigRow.addView(signal)
        sig.addView(sigRow)
        quality = body("",col.primary)
        sig.addView(quality)
        chart = SignalChart(this)
        sig.addView(chart, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(82)))
        sig.addView(body("Ultimi 30 s  ·  Più in alto = segnale più forte",col.onVariant))
        calibrate = MaterialButton(this,null,MR.attr.materialButtonOutlinedStyle).apply {
            isAllCaps = false
            cornerRadius = dp(24)
            setOnClickListener {
                if (started == 0L) calibrationDialog() else started = 0L
                update()
            }
        }
        sig.addView(calibrate)
        sig.addView(body(
            "La distanza è indicativa. Ostacoli e interferenze possono alterare anche un segnale stabile.",
            col.onVariant
        ).apply { setPadding(0, dp(8), 0, 0) })
        val sigCard = card(sig)
        root.addView(sigCard)

        // ---------- batteria ----------
        val bat = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        val batRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        batRow.addView(TextView(this).apply {
            setTextAppearance(MR.style.TextAppearance_Material3_TitleMedium)
            setTextColor(col.onSurface)
            text = "Batteria"
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        batPill = TextView(this).apply {
            setTextAppearance(MR.style.TextAppearance_Material3_LabelLarge)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            background = pillBg()
            setTextColor(col.onPrimaryContainer)
            text = "—"
        }
        batRow.addView(batPill)
        bat.addView(batRow)
        batBody = body("", col.onVariant).apply { setPadding(0, dp(8), 0, 0) }
        bat.addView(batBody)
        retry = MaterialButton(this,null,MR.attr.materialButtonOutlinedStyle).apply {
            isAllCaps = false
            text = "Aggiorna batteria"
            cornerRadius = dp(24)
            setOnClickListener {
                if (direct.running) direct.close()
                ScanHub.requestBattery(addr,true)
                update()
            }
        }
        bat.addView(retry)
        val batCard = card(bat)
        root.addView(batCard)
        place = MaterialButton(this,null,MR.attr.materialButtonOutlinedStyle).apply {
            isAllCaps = false
            cornerRadius = dp(24)
            setOnClickListener {
                val p = LastPlace.get(this@DetailActivity,addr) ?: return@setOnClickListener
                val point = p.getDouble("lat").toString()+","+p.getDouble("lon")
                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("geo:$point?q=$point"))
                runCatching { startActivity(intent) }.onFailure { toast("Nessuna app mappe disponibile") }
            }
        }
        root.addView(place)
        root.addView(findHubButton())

        // ---------- UWB ----------
        val uwbCard = if (packageManager.hasSystemFeature("android.hardware.uwb")) {
            val uwb = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(16), dp(20), dp(16))
            }
            val uwbRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            uwbRow.addView(TextView(this).apply {
                setTextAppearance(MR.style.TextAppearance_Material3_TitleMedium)
                setTextColor(col.onSurface)
                text = "Direzione (UWB)"
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            uwbRow.addView(TextView(this).apply {
                setTextAppearance(MR.style.TextAppearance_Material3_LabelLarge)
                setPadding(dp(12), dp(4), dp(12), dp(4))
                background = pillBg()
                setTextColor(col.onPrimaryContainer)
                text = "Disponibile"
            })
            uwb.addView(uwbRow)
            uwb.addView(body(
                "Il telefono supporta UWB. Per questo accessorio la distanza è stimata tramite Bluetooth.",
                col.onVariant
            ).apply { setPadding(0, dp(8), 0, 0) })
            card(uwb).also { root.addView(it) }
        } else null

        val close = MaterialButton(
            this, null, MR.attr.materialButtonOutlinedStyle
        ).apply {
            text = "Chiudi"
            cornerRadius = dp(28)
            insetTop = 0
            insetBottom = 0
            setOnClickListener { finish() }
        }
        Springs.pressable(close, 0.97f)
        root.addView(close, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(56)
        ))

        setContentView(ScrollView(this).apply {
            setBackgroundColor(col.surface)
            isFillViewport = true
            addView(root)
        })

        // molle: numero grande e colore caldo/freddo
        numSpring = SpringFloat(0f, damp = 0.85f, stiff = 120f, minVisible = 0.02f) { v ->
            if (!showingDash) number.text = fmtMeters(v)
        }
        heatSpring = SpringFloat(0f, damp = 1f, stiff = 100f, minVisible = 0.005f) { v ->
            if (!showingDash) number.setTextColor(heatColor(v))
        }

        Springs.enter(titleView, 0, dp(24).toFloat())
        Springs.enter(sub, 40, dp(24).toFloat())
        Springs.enter(heroCard, 90, dp(48).toFloat())
        Springs.enter(sigCard, 170, dp(48).toFloat())
        Springs.enter(batCard, 205, dp(48).toFloat())
        uwbCard?.let { Springs.enter(it, 240, dp(48).toFloat()) }
        Springs.enter(close, if (uwbCard == null) 240 else 310, dp(48).toFloat())
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.stay, R.anim.slide_down)
    }

    private fun editName() {
        val d = ScanHub.devices[addr] ?: return
        if (d.hub && !d.saved) {
            val input = android.widget.AutoCompleteTextView(this).apply {
                setSingleLine()
                hint = "Nome del tuo accessorio"
                setText(d.sessionName.orEmpty(), false)
                filters = arrayOf(android.text.InputFilter.LengthFilter(48))
                threshold = 1
            }
            val names = ScanHub.devices.values.filter { it.saved && !it.inRange && !it.connected }
                .mapNotNull { it.displayName }.distinct().sorted()
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22),dp(10),dp(22),0)
                addView(input)
            }
            if (names.isNotEmpty()) {
                input.setAdapter(android.widget.ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, names))
                body.addView(MaterialButton(this, null, MR.attr.materialButtonOutlinedStyle).apply {
                    text = "Scegli dai nomi salvati"
                    isAllCaps = false
                    setOnClickListener {
                        input.requestFocus()
                        input.setText("",false)
                        input.showDropDown()
                    }
                })
            }
            fun applyLabel(label: String) {
                if (!ScanHub.labelSignal(addr,label)) android.widget.Toast.makeText(this,"Segnale cambiato. Riapri la scheda.",android.widget.Toast.LENGTH_SHORT).show()
            }
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Nome temporaneo · ${addr.takeLast(5)}")
                .setMessage("Usalo solo se hai riconosciuto il tuo tag. Vale per questo indirizzo fino alla fine della scansione. Non modifica Find Hub.")
                .setView(body)
                .setNegativeButton("Annulla", null)
                .setNeutralButton("Rimuovi") { _, _ -> applyLabel("") }
                .setPositiveButton("Applica") { _, _ -> applyLabel(input.text.toString()) }
                .show()
            return
        }
        val field = android.widget.EditText(this).apply {
            setSingleLine()
            hint = d.name ?: "Nome dispositivo"
            setText(d.nickname.orEmpty())
            filters = arrayOf(android.text.InputFilter.LengthFilter(48))
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Nome in Vicino")
            .setMessage("Solo per questo accessorio · ${addr.takeLast(5)}")
            .setView(field)
            .setNegativeButton("Annulla", null)
            .setNeutralButton("Ripristina") { _, _ -> ScanHub.rename(addr, "") }
            .setPositiveButton("Salva") { _, _ -> ScanHub.rename(addr, field.text.toString()) }
            .show()
    }

    override fun onStart() {
        super.onStart()
        haptics.removeCallbacks(pulse)
        if (buzzing) haptics.post(pulse)
        ScanHub.attach(addr)
        ScanHub.enable(true)
        ScanHub.addListener(listener)
        update()
    }

    override fun onStop() {
        haptics.removeCallbacks(pulse)
        started = 0L
        if (::direct.isInitialized) direct.close()
        ScanHub.removeListener(listener)
        ScanHub.detach(addr)
        super.onStop()
    }

    // ------------------------------------------------------------------

    private fun bucket(d: Float): Int = when {
        d < 0.7f -> 0
        d < 2f -> 1
        d < 5f -> 2
        d < 10f -> 3
        else -> 4
    }

    private val bucketLabels = arrayOf(
        "Vicinissimo", "Vicino", "A qualche metro", "Un po' lontano", "Lontano"
    )

    private fun setPill(text: String) {
        if (text == pillTarget) return
        pillTarget = text
        pill.animate().alpha(0f).setDuration(120).withEndAction {
            pill.text = pillTarget
            pill.animate().alpha(1f).setDuration(200).start()
        }.start()
    }

    private fun toast(msg: String) = android.widget.Toast.makeText(this,msg,android.widget.Toast.LENGTH_LONG).show()

    private fun calibrationDialog() {
        val d = ScanHub.devices[addr] ?: return
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Calibra la distanza")
            .setMessage("Metti il dispositivo a un metro dal telefono, senza ostacoli. Tienili fermi per 6 secondi. Salverò la misura solo se il segnale è stabile.")
            .setNegativeButton("Annulla", null)
            .setNeutralButton("Ripristina") { _,_ ->
                getSharedPreferences("radio",0).edit().remove(addr).apply()
                d.calibration = null
                toast("Calibrazione rimossa")
            }
            .setPositiveButton("Inizia") { _,_ -> started = SystemClock.elapsedRealtime(); update() }
            .show()
    }

    private fun toolsFor(d: Dev?) {
        val now = SystemClock.elapsedRealtime()
        chart.update(now,d?.lastSeen ?: 0L,d?.smooth)
        quality.text = d?.quality(now) ?: "Nessuna misura"
        calibrate.visibility = if (d?.saved == true) View.VISIBLE else View.GONE
        place.visibility = View.GONE
        if (d == null || !d.saved) { started = 0L; return }
        if (started > 0 && now-started >= 6000L) {
            val level = d.calibratedLevel(started,now)
            started = 0L
            if (level != null) {
                getSharedPreferences("radio",0).edit().putInt(addr,level).apply()
                d.calibration = level
                toast("Calibrazione salvata a un metro")
            } else toast("Poche letture o segnale instabile. Riprova a un metro.")
        }
        calibrate.text = when {
            started > 0 -> "Annulla · ${6-(now-started)/1000} s"
            d.calibration != null -> "Calibrato · Ricalibra"
            else -> "Calibra a 1 metro"
        }
        val p = LastPlace.get(this,addr) ?: return
        val time = java.text.SimpleDateFormat("dd MMM · HH:mm",java.util.Locale.ITALY).format(java.util.Date(p.getLong("time")))
        place.text = "Apri in Maps · $time\nTelefono al rilevamento · ±${p.getInt("accuracy")} m"
        place.visibility = View.VISIBLE
    }

    private fun updateBattery(d: Dev?) {
        val b = d?.battery
        retry.visibility = if (d?.probeable == true && ScanHub.btOn()) View.VISIBLE else View.GONE
        retry.isEnabled = !ScanHub.checking && d?.batteryState != 1
        batPill.text = when {
            d?.batteryState == 1 -> "Lettura…"
            b != null -> "$b%"
            else -> "—"
        }
        val last = if (d != null && b != null) "Ultima lettura · ${d.batterySource} · ${DeviceState.age(SystemClock.elapsedRealtime()-d.batteryAt)}" else ""
        val note = when {
            d == null -> "Segnale non più disponibile"
            d.batteryState == 1 -> "Verifica in corso"
            d.batteryState == 3 -> d.batteryIssue + ". Per i tag controlla anche Find Hub."
            b != null -> "Stato stimato · ${Radio.battery(b)}"
            d.hub -> "Il livello mostrato da Google può essere disponibile solo in Find Hub."
            d.probeable -> "Verifica il servizio batteria Bluetooth LE."
            else -> "Livello non comunicato ad Android"
        }
        batBody.text = listOf(last,note).filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun update() {
        if (!::numSpring.isInitialized) return
        val d = ScanHub.devices[addr]
        val nm = if (d?.hub == true && !d.saved) DeviceState.hubTitle(d.displayName,addr) else d?.displayName
        titleView.text = if (!nm.isNullOrBlank()) nm else "Dispositivo ${addr.takeLast(5)}"
        val state = when {
            d?.hub == true && !d.saved -> "Identità non confermata"
            d?.connected == true && d.saved -> "Associato · Connesso"
            d?.connected == true -> "Connesso"
            d?.saved == true -> "Associato"
            else -> "Non associato"
        }
        sub.text = "${d?.category ?: "Bluetooth"} · $state · ${addr.takeLast(5)}"
        val canSearch = d?.probeable == true && ScanHub.btOn() && !ScanHub.checking && d.batteryState != 1
        if (!canSearch && direct.running) direct.close()
        directButton.visibility = if (canSearch) View.VISIBLE else View.GONE
        directButton.text = if (direct.running) "Ferma ricerca diretta" else "Cerca segnale diretto"
        val temporary = d?.hub == true && !d.saved
        rename.visibility = if (d?.saved == true || temporary) View.VISIBLE else View.GONE
        rename.text = if (temporary) "Nome temporaneo" else "Personalizza nome"
        val seen = d?.lastSignal ?: 0L
        val last = if (seen > 0) "Ultimo segnale " + DeviceState.age(SystemClock.elapsedRealtime() - seen)
            else "Nessuna misura in questa sessione"
        val hint = when {
            direct.message.isNotEmpty() -> direct.message
            d?.hub == true && !d.saved -> "Nome e distanza non confermano l’identità. Verifica il tuo tag in Find Hub."
            d?.inRange == true -> "Distanza indicativa. Segui le variazioni del segnale."
            canSearch -> "La ricerca diretta prova a leggere il segnale Bluetooth LE di questo accessorio."
            d?.connected == true -> "La connessione da sola non indica la distanza."
            else -> "Il radar richiede un segnale Bluetooth rilevabile."
        }
        signalInfo.text = "$last\n$hint"

        val dist = d?.distance
        val live = d != null && d.inRange && dist != null

        val held = if (ScanHub.scanning && !live) d?.recentDistance(SystemClock.elapsedRealtime()) else null
        radar.alpha = if (held != null) 0.5f else 1f
        if (live && dist != null) {
            if (showingDash) {
                showingDash = false
                numSpring.snapTo(dist)
                heatSpring.snapTo(1f - distFrac(dist))
                radar.setTarget(dist, null, true, snap = true)
            } else {
                numSpring.to(dist)
                heatSpring.to(1f - distFrac(dist))
                radar.setTarget(dist, null, true)
            }

            val now = SystemClock.elapsedRealtime()
            if (history.lastOrNull()?.first != seen) history.add(Pair(seen, dist))
            history.removeAll { now - it.first > 6000L }
            val old = history.firstOrNull()?.second ?: dist
            val delta = dist - old
            val thr = maxOf(0.3f, 0.12f * dist)
            val trend = when {
                history.size < 3 -> 0
                delta < -thr -> -1
                delta > thr -> 1
                else -> 0
            }
            setPill(
                when (trend) {
                    -1 -> "Ti stai avvicinando"
                    1 -> "Ti stai allontanando"
                    else -> "Muoviti per capire la direzione"
                }
            )

            val b = bucket(dist)
            label.text = bucketLabels[b]
            if (!buzzing && lastBucket != -1 && b != lastBucket) {
                window.decorView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            lastBucket = b

            val s = d?.smooth
            signal.setLevel(rssiLevel(s))
            rssiText.text = if (s != null) "${s.roundToInt()} dBm" else "—"
        } else {
            showingDash = true
            number.text = if (held != null) fmtMeters(held) else "—"
            number.setTextColor(col.onVariant)
            history.clear()
            lastBucket = -1
            radar.setTarget(held, null, held != null, snap = true)
            signal.setLevel(0f)
            rssiText.text = "—"
            label.text = if (held != null) "Ultima stima · ${DeviceState.age(SystemClock.elapsedRealtime() - seen)}" else if (d?.connected == true) "Distanza non disponibile" else if (d?.lastSeen == 0L || d == null) "Cerco il dispositivo…" else "Segnale perso"
            setPill(
                when {
                    held != null -> "In attesa di un nuovo segnale"
                    !ScanHub.btOn() -> "Bluetooth spento"
                    d?.connected == true -> "Connesso senza segnale di distanza"
                    !ScanHub.scanning -> "Ricerca ferma"
                    else -> "Avvicinati o aspetta un momento"
                }
            )
        }
        toolsFor(d)
        updateBattery(d)
    }
}
