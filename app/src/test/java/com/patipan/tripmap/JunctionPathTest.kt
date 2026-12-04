package com.patipan.tripmap

import com.patipan.tripmap.tracking.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JunctionPathTest {
    private val route = (0..10).map { TrackPoint(13.0, 100.0 + it * 0.0001, 0f, 0L, it * 10.8) }

    @Test fun encodeDecodeRoundTrip() {
        val path = listOf(GeoPoint(13.0, 100.0005), GeoPoint(13.0003, 100.0006))
        assertEquals(path, decodePath(encodePath(path)))
        assertNull(encodePath(emptyList()))
        assertEquals(emptyList<GeoPoint>(), decodePath(null))
        assertEquals(emptyList<GeoPoint>(), decodePath("x,y;"))
    }

    @Test fun branchSnapsStartToRouteAndGuessesSide() {
        val taps = listOf(GeoPoint(13.00002, 100.0005), GeoPoint(13.0002, 100.0005), GeoPoint(13.0004, 100.0006))
        val j = branchJunction(route, taps)!!
        assertEquals(13.0, j.path.first().lat, 1e-9)      // จุดแรกถูกดึงเข้าเส้นทางหลัก
        assertEquals(3, j.path.size)
        assertEquals(JunctionSide.LEFT, j.side)            // ไปทางเหนือ ขณะมุ่งตะวันออก
    }

    @Test fun needsAtLeastTwoTaps() {
        assertNull(branchJunction(route, listOf(GeoPoint(13.0, 100.0005))))
    }
}
