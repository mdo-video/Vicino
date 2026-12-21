package com.vicino

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal class TrackerGuide(private val owner: MainActivity) {
    private val handler = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    private var trial: TrackerTrial? = null
    private fun release() {
        handler.removeCallbacksAndMessages(null)
        if (ScanHub.trial === trial) ScanHub.trial = null
        trial = null
    }
    fun close() {
        release()
        dialog?.dismiss()
        dialog = null
    }

    fun open() {
        close()
        val panel = LinearLayout(owner).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(owner.dp(24),owner.dp(8),owner.dp(24),0)
        }
        val instruction = TextView(owner).apply {
            textSize = 19f
            setTextColor(owner.colors().primary)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val body = TextView(owner).apply {
            textSize = 16f
            setPadding(0,owner.dp(12),0,owner.dp(12))
        }
        val progress = ProgressBar(owner,null,android.R.attr.progressBarStyleHorizontal).apply {
            max = TrackerTrial.STEP.toInt()
            visibility = View.GONE
        }
        val timer = TextView(owner)
        val name = EditText(owner).apply {
            hint = "Nome temporaneo"
            setSingleLine(true)
            filters = arrayOf(android.text.InputFilter.LengthFilter(48))
            visibility = View.GONE
        }
        panel.addView(instruction)
        panel.addView(body)
        panel.addView(progress)
        panel.addView(timer)
        panel.addView(name)
        val alert = MaterialAlertDialogBuilder(owner)
            .setTitle("Identifica tracker")
            .setView(ScrollView(owner).apply { addView(panel) })
            .setNegativeButton("Chiudi",null)
            .setNeutralButton("Riprova",null)
            .setPositiveButton("Inizia",null).create()
        dialog = alert
        alert.setOnDismissListener { if (dialog === alert) close() }
        alert.show()
        val action = alert.getButton(AlertDialog.BUTTON_POSITIVE)
        val retry = alert.getButton(AlertDialog.BUTTON_NEUTRAL)
        retry.visibility = View.GONE
        retry.setOnClickListener { open() }
        instruction.text = "Scegli un solo tracker"
        body.text = "Lascia fermo il telefono e gli altri oggetti. Parti con il tuo tracker a 2 metri. Segui i tre passaggi per 21 secondi. Vicino confronta i segnali Find Hub senza associazione."
        fun stop(reason: String) {
            release()
            instruction.text = "Nessun risultato sicuro"
            body.text = reason
            progress.visibility = View.GONE
            timer.text = ""
            name.visibility = View.GONE
            action.visibility = View.GONE
            retry.visibility = View.VISIBLE
        }
        fun candidate(id: String): Dev? = ScanHub.devices[id]?.takeIf {
            ScanHub.scanning && it.hub && !it.saved && !it.connected && it.lastBle > 0 &&
                SystemClock.elapsedRealtime() - it.lastBle < Dev.LOST_MS
        }
        fun finish(experiment: TrackerTrial) {
            release()
            val hit = experiment.best() ?: return stop("Letture insufficienti o segnali troppo simili. Lascia fermi gli altri tracker e avvicina solo quello scelto.")
            val d = candidate(hit.address) ?: return stop("Il segnale è cambiato o non è più disponibile.")
            progress.visibility = View.GONE
            timer.text = ""
            instruction.text = "Possibile corrispondenza"
            body.text = DeviceState.hubTitle(d.displayName,d.address) +
                "\n\nIl segnale è aumentato e poi diminuito di almeno ${hit.change} dB. Verifica che sia il tuo. Il nome vale solo per questa ricerca e può sparire se cambia l’indirizzo."
            name.visibility = View.VISIBLE
            name.setText(d.sessionName.orEmpty())
            retry.visibility = View.VISIBLE
            action.text = "Assegna"
            action.visibility = View.VISIBLE
            action.setOnClickListener {
                val value = name.text.toString().trim()
                if (value.isBlank()) name.error = "Inserisci il nome del tracker"
                else if (candidate(hit.address) !== d || !ScanHub.labelSignal(hit.address,value))
                    stop("Segnale scaduto. Ripeti la prova prima di assegnare il nome.")
                else {
                    close()
                    owner.onOpen(hit.address)
                }
            }
        }
        action.setOnClickListener {
            if (!ScanHub.scanning || ScanHub.checking) {
                stop("Avvia la ricerca e attendi la fine di eventuali verifiche.")
                return@setOnClickListener
            }
            val start = SystemClock.elapsedRealtime()
            val experiment = TrackerTrial(start)
            trial = experiment
            ScanHub.trial = experiment
            action.visibility = View.GONE
            progress.visibility = View.VISIBLE
            val steps = listOf("Tienilo a 2 metri", "Avvicinalo a 10 cm", "Riportalo a 2 metri")
            var shown = -1
            handler.post(object : Runnable {
                override fun run() {
                    if (!ScanHub.scanning || ScanHub.trial !== experiment) return stop("Ricerca interrotta. Riattiva il Bluetooth e riprova.")
                    val elapsed = SystemClock.elapsedRealtime() - start
                    val phase = (elapsed / TrackerTrial.STEP).toInt()
                    if (phase >= 3) return finish(experiment)
                    if (phase != shown) {
                        shown = phase
                        instruction.text = steps[phase]
                        body.text = "Passaggio ${phase+1} di 3 · Muovi solo il tracker scelto."
                        instruction.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    }
                    val offset = elapsed % TrackerTrial.STEP
                    progress.progress = offset.toInt()
                    timer.text = "${(TrackerTrial.STEP-offset+999)/1000} s"
                    handler.postDelayed(this, 200L)
                }
            })
        }
    }
}
