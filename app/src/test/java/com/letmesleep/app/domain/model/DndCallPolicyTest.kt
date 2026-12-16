package com.letmesleep.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DndCallPolicyTest {

    @Test
    fun `fromName defaults to ANYONE when null or unknown so calls are never blocked unintentionally`() {
        assertEquals(DndCallAllowMode.ANYONE, DndCallAllowMode.fromName(null))
        assertEquals(DndCallAllowMode.ANYONE, DndCallAllowMode.fromName(""))
        assertEquals(DndCallAllowMode.ANYONE, DndCallAllowMode.fromName("INVALID_VALUE"))
    }

    @Test
    fun `fromName resolves all supported call allow modes`() {
        assertEquals(DndCallAllowMode.ANYONE, DndCallAllowMode.fromName("ANYONE"))
        assertEquals(DndCallAllowMode.CONTACTS, DndCallAllowMode.fromName("CONTACTS"))
        assertEquals(DndCallAllowMode.STARRED, DndCallAllowMode.fromName("STARRED"))
        assertEquals(DndCallAllowMode.NONE, DndCallAllowMode.fromName("NONE"))
    }
}
