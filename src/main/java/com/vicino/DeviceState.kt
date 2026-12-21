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

    fun validSignal(value: Int) = value in -127..-1

    fun category(name: String?, fallback: String): String {
        val n = name.orEmpty().lowercase().replace("-", " ").replace("_", " ")
        return when {
            "smart band" in n || "mi band" in n || "miband" in n -> "Smart band"
            "ray ban" in n || "rayban" in n || "oakley meta" in n || n.startsWith("rw400") -> "Occhiali"
            "mx master" in n -> "Mouse"
            n.startsWith("ilce") -> "Fotocamera"
            "airpods" in n || "earbuds" in n || "galaxy buds" in n -> "Auricolari"
            "dji mic" in n -> "Microfono"
            else -> fallback
        }
    }

    fun age(ms: Long): String = when {
        ms < 3000L -> "adesso"
        ms < 60000L -> "${ms / 1000} s fa"
        ms < 3600000L -> "${ms / 60000} min fa"
        else -> "${ms / 3600000} h fa"
    }

    fun keep(saved: Boolean, connected: Boolean, age: Long) =
        saved || connected || age <= 30000L
}
