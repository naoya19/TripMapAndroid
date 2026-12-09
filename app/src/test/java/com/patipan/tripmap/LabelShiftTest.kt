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
    private val keys = listOf(1000, 2000, 3000, 4000)

    @Test fun noPushWhenNotReachingNeighbour() {
        val r = com.patipan.tripmap.tracking.shiftWithPush(keys, emptyMap(), 2000, 2400.0, true, 9000.0)
        assertEquals(mapOf(2000 to 2400.0), r)
    }

    @Test fun pushesNextLabelsKeepingSpacing() {
        val r = com.patipan.tripmap.tracking.shiftWithPush(keys, emptyMap(), 2000, 3200.0, true, 9000.0)
        assertEquals(3200.0, r[2000]!!, 0.01)
        assertEquals(4200.0, r[3000]!!, 0.01)
        assertEquals(5200.0, r[4000]!!, 0.01) // 3000 ถูกดันไป 4200 เลยป้าย 4000 → ดันต่อเป็นทอด
    }

    @Test fun pushesPreviousLabels() {
        val r = com.patipan.tripmap.tracking.shiftWithPush(keys, emptyMap(), 3000, 1500.0, true, 9000.0)
        assertEquals(500.0, r[2000]!!, 0.01)
        assertEquals(0.0, r[1000]!!, 0.01) // ชนขอบต้นทางหยุดที่ 0
    }

    @Test fun pushOffMovesOnlyOne() =
        assertEquals(mapOf(2000 to 3200.0), com.patipan.tripmap.tracking.shiftWithPush(keys, emptyMap(), 2000, 3200.0, false, 9000.0))

    @Test fun flipsRoundTripAndKeepShifts() {
        val text = com.patipan.tripmap.tracking.encodeLabelAdjust(mapOf(6000 to 6040.5), setOf(7000, 6000))
        assertEquals("6000:6040.5;6000:F;7000:F", text)
        assertEquals(mapOf(6000 to 6040.5), com.patipan.tripmap.tracking.parseLabelShifts(text))
        assertEquals(setOf(6000, 7000), com.patipan.tripmap.tracking.parseLabelFlips(text))
    }
}
