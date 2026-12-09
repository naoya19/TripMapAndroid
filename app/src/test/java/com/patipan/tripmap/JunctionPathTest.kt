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

    @Test fun needsAtLeastTwoTaps() {
        assertNull(drawnLine(route, listOf(GeoPoint(13.0, 100.0005))))
    }
}
