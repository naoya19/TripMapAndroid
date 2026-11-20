package com.patipan.tripmap.share

import com.patipan.tripmap.tracking.JunctionSide
import com.patipan.tripmap.tracking.JunctionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KmzImportTest {
    // รูปแบบเดียวกับที่ TripReportExporter.writeKmz เขียน (จุดละ ~111 ม. ตามเส้นแวง/ละติจูด 0.001°)
    private val coords = (0..30).joinToString(" ") { "100.0,${14.0 + it * 0.0001},0" } // จุดละ ~11 ม.
    private val kml = """<?xml version="1.0" encoding="UTF-8"?>
<kml xmlns="http://www.opengis.net/kml/2.2"><Document><name>ทดสอบ &amp; ทริป</name>
<Placemark><name>เส้นทางจริง</name><styleUrl>#route</styleUrl><LineString><tessellate>1</tessellate><coordinates>$coords</coordinates></LineString></Placemark>
<Folder><name>หลัก กม. ตามช่วงที่เลือก (LT)</name><Placemark><name>กม.4+100 LT</name><description>Chainage</description><Point><coordinates>100.0,14.0,0</coordinates></Point></Placemark></Folder>
<Folder><name>ทางแยก</name><Placemark><name>3 แยก (กม.4+200)</name><styleUrl>#junction</styleUrl><ExtendedData><Data name="junction_type"><value>3 แยก</value></Data><Data name="branch_side"><value>left</value></Data><Data name="source"><value>osm</value></Data></ExtendedData><Point><coordinates>100.0,14.001,0</coordinates></Point></Placemark></Folder>
<Folder><name>ช่วงของถนน</name><Placemark><name>ช่วง 1</name><styleUrl>#segment</styleUrl><ExtendedData><Data name="road_segment"><value>ช่วง 1</value></Data><Data name="length_m"><value>333</value></Data><Data name="attributes"><value>4 เลน · ต่อเลน 3.50 · ≈14 ม. · ไหล่ทาง 1.5 ม./ข้าง · Asphalt</value></Data></ExtendedData><Point><coordinates>100.0,14.0015,0</coordinates></Point></Placemark></Folder>
</Document></kml>"""

    @Test fun roundTripsRouteJunctionAndSegment() {
        val t = KmzImport.parse(kml)
        assertEquals("ทดสอบ & ทริป", t.trip.name)
        assertEquals(31, t.points.size)
        assertEquals(4100, t.trip.startChainageMeters)
        assertEquals("LT", t.trip.chainageDirection)
        assertEquals(JunctionSide.LEFT, t.junctions.single().side)
        assertEquals(JunctionType.THREE_WAY, t.junctions.single().type)
        val s = t.roadSegments.single()
        assertEquals(4, s.lanes); assertEquals(3.5, s.laneWidthMeters!!, 0.0); assertEquals(1.5, s.shoulderMeters!!, 0.0)
        assertTrue(s.startChainageMeters == 0 && s.endChainageMeters == t.trip.netDistanceMeters.toInt()) // ปัดชิดขอบเส้นทาง
    }
}
