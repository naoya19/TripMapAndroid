package com.patipan.tripmap

import com.patipan.tripmap.tracking.GeoPoint
import com.patipan.tripmap.tracking.TrackPoint
import com.patipan.tripmap.tracking.branchJunction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BranchConnectTest {
    // ถนนหลักตรงแนวเหนือ-ใต้ที่ lng 100.0 ยาวประมาณ 220 ม.
    private val route = (0..44).map { TrackPoint(13.0 + it * 0.00005, 100.0, 3f, 0L, it * 5.5) }
    private fun g(lat: Double, lng: Double) = GeoPoint(lat, lng)

    @Test fun lineThatReturnsToMainRoadIsCutAndSnapped() {
        val j = branchJunction(route, listOf(
            g(13.001, 100.0), g(13.001, 100.0002), g(13.001, 100.0004), g(13.0015, 100.0004),
            g(13.0015, 100.0002), g(13.0015, 99.99995), g(13.0018, 99.9995) // จุดสุดท้ายอยู่เลยถนนหลักไปแล้ว ต้องถูกตัดทิ้ง
        ))!!
        val last = j.path.last()
        assertEquals(100.0, last.lng, 1e-6)             // ปลายอยู่บนถนนหลักพอดี
        assertTrue(j.path.none { it.lng < 99.99999 })  // ไม่มีจุดเลยถนนหลัก
        assertTrue(j.path.size in 3..7)
    }

    @Test fun openEndedBranchKeepsItsEnd() {
        val j = branchJunction(route, listOf(g(13.001, 100.0), g(13.001, 100.0003), g(13.001, 100.0006)))!!
        assertEquals(100.0006, j.path.last().lng, 1e-9)
    }
}
