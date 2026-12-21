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
}
