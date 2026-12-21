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
}