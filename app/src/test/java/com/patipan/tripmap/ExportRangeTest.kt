package com.patipan.tripmap

import com.patipan.tripmap.dxf.DxfExporter
import com.patipan.tripmap.dxf.UtmProjection
import com.patipan.tripmap.share.ExportSelection
import com.patipan.tripmap.share.TripReport
import com.patipan.tripmap.share.TripReportExporter
import com.patipan.tripmap.tracking.*
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportRangeTest {
    // เส้นทางตรงขึ้นเหนือ 8 กม. จุดละ 10 ม. — y ของ UTM เพิ่มตามระยะ จึงตรวจช่วงจากค่า y ได้ตรง ๆ
    private val points = (0..800).map {
        TrackPoint(13.0 + it * 10.0 / 110_574.0, 100.0, 5f, 0L, it * 10.0)
    }
    private val zone = UtmProjection.zoneFor(13.0, 100.0)
    private fun y(chain: Double) = UtmProjection.project(13.0 + chain / 110_574.0, 100.0, zone)[1]

    @Test fun dxfContainsOnlySelectedRange() {
        val report = TripReport(
            0L, 0L, 8000.0, 8000.0, points,
            junctions = listOf(
                JunctionPoint(latitude = 13.0 + 500.0 / 110_574.0, longitude = 100.0, type = JunctionType.THREE_WAY, side = JunctionSide.LEFT, nearestChainageMeters = 500.0),
                JunctionPoint(latitude = 13.0 + 3000.0 / 110_574.0, longitude = 100.0, type = JunctionType.THREE_WAY, side = JunctionSide.LEFT, nearestChainageMeters = 3000.0),
                JunctionPoint(latitude = 13.0 + 7000.0 / 110_574.0, longitude = 100.0, type = JunctionType.THREE_WAY, side = JunctionSide.RIGHT, nearestChainageMeters = 7000.0)
            ),
            roadSegments = listOf(
                RoadSegment(startChainageMeters = 0, endChainageMeters = 1500, lanes = 3),
                RoadSegment(startChainageMeters = 1500, endChainageMeters = 4000, lanes = 2),
                RoadSegment(startChainageMeters = 5000, endChainageMeters = 8000, lanes = 4)
            ),
            selection = ExportSelection(1000, 6000, 1000)
        )
        val p = TripReportExporter.prepareReport(report)
        val dxf = DxfExporter.render(p.points, p.junctions, p.startChainage, p.roadSegments, p.dxfOptions, p.selection.intervalMeters).first.text()
        val lines = dxf.lines().map { it.trim() }
        val body = lines.drop(lines.indexOf("ENTITIES"))
        val ys = body.windowed(2).filter { it[0] == "20" }.mapNotNull { it[1].toDoubleOrNull() }.filter { it != 0.0 } // หัว POLYLINE มี 0,0,0 เป็นค่าตายตัว ไม่ใช่เรขาคณิต
        val lo = y(1000.0) - 60; val hi = y(6000.0) + 60
        val out = ys.filter { it < lo || it > hi }
        assertTrue("outside range: ${out.size}/${ys.size} min=${ys.min() - y(1000.0)} max=${ys.max() - y(6000.0)}", out.isEmpty())
    }
}
