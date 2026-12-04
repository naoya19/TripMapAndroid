package com.patipan.tripmap

import com.patipan.tripmap.dxf.RoadGeometry
import com.patipan.tripmap.dxf.RoadGeometry.Pt
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class RoadEdgesTest {
    private fun distToSeg(p: Pt, a: Pt, b: Pt): Double {
        val dx = b.x - a.x; val dy = b.y - a.y
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }
    private fun dist(p: Pt, line: List<Pt>) = line.zipWithNext().minOf { (a, b) -> distToSeg(p, a, b) }

    @Test fun drawnBranchesMergeWithoutSpikesOrEdgesInsideRoad() {
        // ถนนหลักโค้ง ~700 ม. จุดละ 5 ม. + แขนแยกที่ย้อนกลับ (เคสจริงจากไฟล์ผู้ใช้) + แขนสั้น 12 ม.
        val main = (0..140).map { Pt(it * 5.0, if (it < 100) 0.0 else (it - 100) * 5.0) }
        val branchA = listOf(Pt(500.0, 0.0), Pt(518.0, 9.0), Pt(502.5, 0.0))
        val branchB = listOf(Pt(500.0, 0.0), Pt(502.0, 12.5))
        val chains = RoadGeometry.roadEdges(main, listOf(branchA, branchB), 3.5, 1.2, true, true)
        if (chains == null) {
            val polys = listOf(RoadGeometry.roadPolygon(main, 3.5)) + RoadGeometry.branchPolygons(branchA, 3.5) + RoadGeometry.branchPolygons(branchB, 3.5)
            val u = RoadGeometry.unionAll(polys)
            val sm = RoadGeometry.smooth(u, 1.2)
            val surf = RoadGeometry.surfacePolygons(sm)
            val ch = RoadGeometry.trimCaps(surf, listOf(main.first(), main.last(), branchA.last(), branchB.last()), 5.0)
            throw AssertionError("polys=${polys.map { it.geometryType + it.isValid + it.area }} union=${u.geometryType}/${u.area} smooth=${sm.geometryType}/${sm.area} surf=${surf.size} chains=${ch.size}/${ch.sumOf { it.size }}")
        }
        val lines = listOf(main, branchA, branchB)
        for (c in chains!!) for (p in c) {
            assertTrue("edge point inside road: $p", lines.minOf { dist(p, it) } >= 3.5 - 0.1)
            assertTrue("spike: $p", lines.minOf { dist(p, it) } <= 3.5 + 3.0)
        }
    }
}
