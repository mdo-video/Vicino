package com.vicino

import org.junit.Assert.*
import org.junit.Test

class DeviceStateTest {
    @Test fun aliasWinsOverBroadcast() {
        assertEquals("Le mie cuffie", DeviceState.label(" Le mie cuffie ", "Pods", "BLE", null))
        assertEquals("Pods", DeviceState.label(" ", "Pods", "BLE", null))
        assertEquals("BLE", DeviceState.label(null, null, "BLE", "Old"))
        assertEquals("Old", DeviceState.label(null, null, "", "Old"))
    }
    @Test fun noInventedRange() {
        assertEquals("Connesso · distanza non disponibile", DeviceState.status(true,null,true))
        assertEquals("Connesso · 3 m", DeviceState.status(true,"3 m",true))
        assertEquals("Ricerca ferma",DeviceState.status(false,null,false))
        assertEquals("Nessun segnale recente",DeviceState.status(false,null,true))
    }
    @Test fun retainWhileConnectedOrPaired() {
        assertTrue(DeviceState.keep(false,true,40000))
        assertTrue(DeviceState.keep(true,false,40000))
        assertFalse(DeviceState.keep(false,false,40000))
    }
    @Test fun accessoriesAndSignal() {
        assertEquals("Smart band", DeviceState.category("Xiaomi Smart Band 9 8C52","Bluetooth"))
        assertEquals("Occhiali", DeviceState.category("Ray-Ban Meta","Audio"))
        assertEquals("Audio", DeviceState.category("Unknown","Audio"))
        assertTrue(DeviceState.validSignal(-65))
        assertFalse(DeviceState.validSignal(0))
        assertFalse(DeviceState.validSignal(127))
        assertEquals("12 s fa",DeviceState.age(12000L))
        assertEquals("2 min fa",DeviceState.age(120000L))
    }
    @Test fun allFindHubFrameSizesWithAndWithoutFlags() {
        for (size in listOf(21,22,33,34)) for (type in listOf(0x40,0x41)) {
            val packet = ByteArray(size)
            packet[0] = type.toByte()
            assertTrue(DeviceState.hubFrame(packet))
        }
        for (size in listOf(0,1,20,23,32,35)) assertFalse(DeviceState.hubFrame(ByteArray(size){0x40}))
        assertFalse(DeviceState.hubFrame(ByteArray(21){0x10}))
        assertFalse(DeviceState.hubFrame(null))
    }
    @Test fun batteryAndProbeRules() {
        assertTrue(DeviceState.probeable(true,true,false))
        assertTrue(DeviceState.probeable(true,false,true))
        assertFalse(DeviceState.probeable(false,true,true))
        assertFalse(DeviceState.probeable(true,false,false))
        for (n in 0..255) assertEquals(n.takeIf { it <= 100 },DeviceState.battery(byteArrayOf(n.toByte())))
        assertNull(DeviceState.battery(null))
        assertNull(DeviceState.battery(byteArrayOf(15,35)))
    }
    @Test fun trackerNamePriority() {
        assertEquals("Nome Android", DeviceState.visibleName(false,true,"Old",null,"Nome Android"))
        assertEquals("Provvisorio", DeviceState.visibleName(false,true,"Old","Provvisorio","Radio"))
        assertEquals("Salvato", DeviceState.visibleName(true,true,"Salvato","Provvisorio","Radio"))
        assertNull(DeviceState.visibleName(false,true,"Old",null,null))
        assertEquals("Segnale Find Hub · 22:33",DeviceState.hubTitle(null,"00:11:22:33"))
        assertEquals("Borsa · 00:01",DeviceState.hubTitle("Borsa","00:11:00:01"))
    }
    @Test fun radarGapAndRecovery() {
        val d = Dev("test")
        d.addSample(1000L, -60)
        d.update(1000L)
        val first = d.distance!!
        assertTrue(d.inRange)
        assertNull(d.recentDistance(1000L))
        d.update(12000L)
        assertFalse(d.inRange)
        assertNull(d.distance)
        assertEquals(first, d.recentDistance(12000L)!!, 0f)
        assertNull(d.recentDistance(31000L))
        d.addSample(13000L, -70)
        d.update(13000L)
        assertTrue(d.inRange)
        assertEquals(-70f, d.smooth!!, 0f)
        assertNull(d.recentDistance(13000L))
        d.resetSignal()
        assertNull(d.recentDistance(24000L))
        assertNull(d.distance)
    }

    @Test fun ticksWithoutSamplesCannotSimulateMovement() {
        val d = Dev("test")
        d.addSample(1000L, -80)
        d.update(1000L)
        d.addSample(2000L, -50)
        d.update(2000L)
        val reading = d.distance!!
        d.update(3000L)
        d.update(4000L)
        assertEquals(reading, d.distance!!, 0f)
    }
    private fun TrackerTrial.feed(id: String, vararg levels: Int) {
        levels.forEachIndexed { index, level ->
            repeat(5) { record(id, index * TrackerTrial.STEP + 2200L + it*800L, level) }
        }
    }
    @Test fun movementWinsOverStrongStationaryTag() {
        val t = TrackerTrial(0)
        t.feed("stationary",-32,-30,-33)
        t.feed("chosen",-76,-46,-72)
        assertEquals(TrackerTrial.Match("chosen",26),t.best())
        t.feed("similar",-73,-45,-69)
        assertNull(t.best())
    }
    @Test fun rejectUnconfirmedMovement() {
        val t = TrackerTrial(0)
        t.feed("weak",-64,-58,-65)
        t.feed("missing",-80,-44)
        t.feed("noReturn",-80,-44,-46)
        repeat(30) { t.record("missing", 16500L, -80) }
        t.feed("bad",-70,127,-70)
        assertNull(t.best())
    }
    @Test fun differentAddressesNeverCombine() {
        val t = TrackerTrial(0)
        t.feed("one",-80,-42)
        repeat(5) { t.record("two", 16500L+it*700L,-80) }
        assertNull(t.best())
    }
    @Test fun radarIgnoresSpikesAndRejectsBadCalibration() {
        assertEquals(-60f,Radio.estimate(listOf(-125,-60,-60,-60,-22)),0f)
        val readings = (0..5).map { longArrayOf(1000L+1000L*it,-62L) }
        assertEquals(-62,Radio.calibration(readings,1000L,6000L))
        assertNull(Radio.calibration(readings,1000L,10000L))
        assertNull(Radio.calibration(readings,4000L,6000L))
        assertFalse(Radio.stable(listOf(-90,-87,-65,-55,-50)))
        assertTrue(Radio.interval(0.5f)<Radio.interval(5f))
        val d = Dev("paired")
        d.calibration = -68
        d.addSample(1500L,-68)
        d.update(1500L)
        assertEquals(1f,d.distance!!,0.001f)
    }
    @Test fun locationAndBatteryBounds() {
        assertFalse(Radio.freshFix(16000L,5f))
        assertFalse(Radio.freshFix(0L,101f))
        assertTrue(Radio.freshFix(1200L,10f))
        assertEquals("Non disponibile",Radio.battery(null))
        assertEquals("Critica",Radio.battery(0))
        assertEquals("Bassa",Radio.battery(20))
        assertEquals("Buona",Radio.battery(21))
    }
}
