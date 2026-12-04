package com.patipan.tripmap.share

import com.patipan.tripmap.tracking.*
import org.junit.Assert.assertEquals
import org.junit.Test

class JunctionFileImportTest {
    private val route = (0..10).map { TrackPoint(13.0, 100.0 + it * 0.0001, 0f, 0L, it * 10.8) }

    @Test fun parsesKmlPointsAndSkipsLinesAndKmPins() {
        val kml = """<kml><Document>
            <Placemark><name>สี่แยกโรงเรียน</name><Point><coordinates>100.0003,13.0001,0</coordinates></Point></Placemark>
            <Placemark><name>กม.5+000 LT</name><Point><coordinates>100.0,13.0,0</coordinates></Point></Placemark>
            <Placemark><name>route</name><LineString><coordinates>100,13 100.1,13</coordinates></LineString></Placemark>
        </Document></kml>"""
        val raws = JunctionFileImport.parseKml(kml)
        assertEquals(1, raws.size)
        assertEquals(13.0001, raws[0].lat, 1e-9)
        assertEquals(100.0003, raws[0].lon, 1e-9)
    }

    @Test fun parsesCsvWithAndWithoutHeader() {
        val a = JunctionFileImport.parseCsv("lat,lon,name\n13.0,100.0002,ทางแยกซ้าย")
        assertEquals(1, a.size); assertEquals(13.0, a[0].lat, 1e-9)
        val b = JunctionFileImport.parseCsv("100.0002,13.0") // lon,lat
        assertEquals(13.0, b[0].lat, 1e-9); assertEquals(100.0002, b[0].lon, 1e-9)
    }

    @Test fun guessesTypeAndSide() {
        assertEquals(JunctionType.FOUR_WAY, JunctionFileImport.guessType("สี่แยกไฟแดง"))
        assertEquals(JunctionType.T, JunctionFileImport.guessType("ทางตัวที"))
        assertEquals(JunctionSide.LEFT, JunctionFileImport.guessSide("แยกซ้ายเข้าวัด", JunctionType.THREE_WAY))
        assertEquals(JunctionSide.BOTH, JunctionFileImport.guessSide("x", JunctionType.FOUR_WAY))
    }

    @Test fun filtersFarAndDuplicatePoints() {
        val raws = listOf(
            JunctionFileImport.Raw(13.0, 100.0003, "a"),       // บนเส้นทาง
            JunctionFileImport.Raw(13.0, 100.00031, "dup"),    // ซ้ำกับตัวบน (<15 ม.)
            JunctionFileImport.Raw(14.0, 100.0, "far")         // ไกลเส้นทาง
        )
        val r = JunctionFileImport.toJunctions(raws, route, emptyList())
        assertEquals(1, r.junctions.size); assertEquals(1, r.duplicates); assertEquals(1, r.farFromRoute)
    }
}
