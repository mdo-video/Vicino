package com.vicino

internal object Radio {
    // Trim both tails as described by Android Beacon Library, with a shorter window for walking.
    fun estimate(values: List<Int>): Float {
        val sorted = values.sorted()
        val cut = if (sorted.size < 5) 0 else maxOf(1, sorted.size / 10)
        return sorted.subList(cut, sorted.size - cut).average().toFloat()
    }
    fun stable(values: List<Int>): Boolean {
        if (values.size < 5) return false
        val s = values.sorted()
        return s[s.lastIndex - s.size/5] - s[s.size/5] <= 6
    }
    fun calibration(samples: List<LongArray>, start: Long, now: Long): Int? {
        val v = samples.filter { it[0] in start..now }
        if (v.isEmpty() || now - v.last()[0] > 2000L || v.last()[0]-v.first()[0] < 3500L) return null
        val levels = v.map { it[1].toInt() }
        return if (stable(levels)) Math.round(estimate(levels)).takeIf { it in -100..-20 } else null
    }
    fun battery(percent: Int?) = when (percent) {
        in 0..10 -> "Critica"
        in 11..20 -> "Bassa"
        in 21..100 -> "Buona"
        else -> "Non disponibile"
    }
    fun interval(meters: Float) = (240 + meters.coerceIn(0f,10f)*135).toLong()
    fun freshFix(age: Long, accuracy: Float) = age in 0L..15000L && accuracy > 0 && accuracy <= 100f
}
