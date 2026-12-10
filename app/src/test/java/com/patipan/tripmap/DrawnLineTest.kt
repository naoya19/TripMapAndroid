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

    @Test fun drawnLineIsRoadWithEdgesAndNoJunctionLabel() {
        fun dxf(js: List<JunctionPoint>): String {
            val (w, _) = DxfExporter.render(route, js, StartChainageConfig(), emptyList(), DxfExporter.Options(), 100)
            return java.io.File.createTempFile("drawn", ".dxf").also { w.save(it) }.readText()
        }
        val j = drawnLine(route, listOf(GeoPoint(13.001, 100.001), GeoPoint(13.001, 100.0015)))!!
        val without = dxf(emptyList()); val with = dxf(listOf(j))
        fun count(t: String) = Regex("POLYLINE").findAll(t).count()
        assertTrue(count(with) >= count(without) + 3) // ขอบ 2 ข้าง + เส้นอื่นของถนนที่วาด
        assertFalse(with.contains("แยก"))
    }

    @Test fun drawnLineCrossingMainRoadMergesEdges() {
        val j = drawnLine(route, listOf(GeoPoint(13.0011, 99.9997), GeoPoint(13.0011, 100.0003)))!!
        val (w, _) = DxfExporter.render(route, listOf(j), StartChainageConfig(), emptyList(), DxfExporter.Options(), 100)
        val text = java.io.File.createTempFile("cross", ".dxf").also { w.save(it) }.readText()
        assertTrue(text.contains("ROAD_EDGE"))
        assertFalse(text.contains("แยก"))
    }

    @Test fun crossingRoadEdgesAreCutAtTheIntersection() {
        fun edgeCount(js: List<JunctionPoint>): Int {
            val (w, _) = DxfExporter.render(route, js, StartChainageConfig(), emptyList(), DxfExporter.Options(), 100)
            val t = java.io.File.createTempFile("edge", ".dxf").also { w.save(it) }.readText()
            return Regex("POLYLINE").findAll(t).count()
        }
        val cross = drawnLine(route, listOf(GeoPoint(13.0011, 99.9997), GeoPoint(13.0011, 100.0003)))!!
        // ขอบถนนหลัก 2 เส้นถูกตัดเป็นช่วงเพิ่ม + ขอบถนนที่วาดถูกตัดเป็น 4 ช่วง: ต้องมากกว่าไม่มีเส้นวาดชัดเจน
        assertTrue(edgeCount(listOf(cross)) >= edgeCount(emptyList()) + 4)
    }

    @Test fun endNearMainRoadIsExtendedOntoIt() {
        val taps = listOf(GeoPoint(13.001, 100.00015), GeoPoint(13.001, 100.0006))
        val j = drawnLine(route, taps)!!
        assertEquals(100.0, j.path.first().lng, 1e-6)        // ต่อไปตามทิศเดิมจนชนถนนหลัก (ห่างราว 16 ม.)
        assertEquals(13.001, j.path.first().lat, 1e-6)
        assertEquals(100.0006, j.path.last().lng, 1e-9)      // ปลายที่ไกลไม่ถูกแตะ
    }

    @Test fun farEndIsNotSnapped() {
        val taps = listOf(GeoPoint(13.001, 100.001), GeoPoint(13.001, 100.0016))   // ห่างราว 110 ม.
        assertEquals(taps, drawnLine(route, taps)!!.path)
    }

    @Test fun crossingCreatesFilletArcs() {
        fun pt(x: Double, y: Double) = com.patipan.tripmap.dxf.RoadGeometry.Pt(x, y)
        val main = com.patipan.tripmap.dxf.RoadGeometry.branchPolygons(listOf(pt(0.0, -100.0), pt(0.0, 100.0)), 4.0)
        val cross = com.patipan.tripmap.dxf.RoadGeometry.branchPolygons(listOf(pt(-100.0, 0.0), pt(100.0, 0.0)), 4.0)
        val (zones, arcs) = com.patipan.tripmap.dxf.RoadGeometry.fillets(main, cross, 6.0)
        assertEquals(4, zones.size)    // ทางแยกสี่แยก = 4 มุม
        assertEquals(4, arcs.size)
    }
}
