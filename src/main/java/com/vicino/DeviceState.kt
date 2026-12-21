package com.vicino

internal object DeviceState {
    fun label(alias: String?, system: String?, broadcast: String?, previous: String?): String? =
        listOfNotNull(alias, system, broadcast, previous).map { it.trim() }.firstOrNull { it.isNotEmpty() }

    fun status(connected: Boolean, distance: String?, scanning: Boolean): String = when {
        connected && distance != null -> "Connesso · $distance"
        connected -> "Connesso · distanza non disponibile"
        distance != null -> "Rilevato · $distance"
        scanning -> "Nessun segnale recente"
        else -> "Ricerca ferma"
    }

    fun keep(saved: Boolean, connected: Boolean, age: Long) =
        saved || connected || age <= 30000L
}
