package com.vicino

/** One local experiment. Never match different addresses or persist radio samples. */
internal class TrackerTrial(private val start: Long) {
    companion object { const val STEP = 7000L }
    private val signals = mutableMapOf<String, Array<MutableMap<Long, Int>>>()
    fun record(address: String, time: Long, rssi: Int) {
        val elapsed = time - start
        if (elapsed !in 0L until 3 * STEP || !DeviceState.validSignal(rssi)) return
        val offset = elapsed % STEP
        if (offset < 2000L) return // give the user time to move
        val steps = signals.getOrPut(address) { Array(3) { mutableMapOf<Long, Int>() } }
        steps[(elapsed / STEP).toInt()][offset / 500L] = rssi
    }
    data class Match(val address: String, val change: Int)
    fun best(): Match? {
        val ranked = signals.mapNotNull { (address, steps) ->
            if (steps.any { it.size < 3 }) return@mapNotNull null
            val levels = steps.map {
                val v = it.values.sorted()
                (v[(v.size - 1) / 2] + v[v.size / 2]) / 2
            }
            Match(address, levels[1] - maxOf(levels[0], levels[2]))
        }.sortedByDescending { it.change }
        val top = ranked.firstOrNull() ?: return null
        if (top.change < 10 || ranked.drop(1).any { top.change - it.change < 6 }) return null
        return top
    }
}
