package com.patipan.tripmap

import com.patipan.tripmap.tracking.encodeLabelShifts
import com.patipan.tripmap.tracking.parseLabelShifts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LabelShiftTest {
    @Test fun roundTrip() {
        val m = mapOf(7000 to 7038.0, 6000 to 6040.5)
        val text = encodeLabelShifts(m)
        assertEquals("6000:6040.5;7000:7038.0", text)
        assertEquals(m, parseLabelShifts(text))
    }

    @Test fun emptyAndGarbage() {
        assertNull(encodeLabelShifts(emptyMap()))
        assertEquals(emptyMap<Int, Double>(), parseLabelShifts(null))
        assertEquals(mapOf(1000 to 1010.0), parseLabelShifts("x;1000:1010;2000:abc;3000"))
    }
}

class LabelPushTest {
    @Test fun flipsRoundTripAndKeepShifts() {
        val text = com.patipan.tripmap.tracking.encodeLabelAdjust(mapOf(6000 to 6040.5), setOf(7000, 6000))
        assertEquals("6000:6040.5;6000:F;7000:F", text)
        assertEquals(mapOf(6000 to 6040.5), com.patipan.tripmap.tracking.parseLabelShifts(text))
        assertEquals(setOf(6000, 7000), com.patipan.tripmap.tracking.parseLabelFlips(text))
    }
}
