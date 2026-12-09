package com.patipan.tripmap

import com.patipan.tripmap.dxf.DxfExporter
import com.patipan.tripmap.tracking.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawnLineTest {
    private val route = (0..44).map { TrackPoint(13.0 + it * 0.00005, 100.0, 3f, 0L, it * 5.5) }

    @Test fun strokeBecomesStraightLineFirstToLast() {
        val taps = listOf(GeoPoint(13.001, 100.0), GeoPoint(13.0012, 100.0003), GeoPoint(13.001, 100.0006), GeoPoint(13.0015, 100.0004))
        val j = drawnLine(route, taps)!!
        assertEquals(JunctionType.DRAWN, j.type)
        assertEquals(listOf(taps.first(), taps.last()), j.path)
    }

    @Test fun drawnLineIsPlainPolylineWithoutJunctionLabel() {
        val j = drawnLine(route, listOf(GeoPoint(13.001, 100.0), GeoPoint(13.001, 100.0005)))!!
        val (w, _) = DxfExporter.render(route, listOf(j), StartChainageConfig(), emptyList(), DxfExporter.Options(), 100)
        val text = java.io.File.createTempFile("drawn", ".dxf").also { w.save(it) }.readText()
        assertTrue(text.contains("DRAWN"))
        assertFalse(text.contains("แยก"))
    }
}
