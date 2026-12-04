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
        assertNotNull(chains)
        val lines = listOf(main, branchA, branchB)
        for (c in chains!!) for (p in c) {
            assertTrue("edge point inside road: $p", lines.minOf { dist(p, it) } >= 3.5 - 0.3)
            assertTrue("spike: $p", lines.minOf { dist(p, it) } <= 3.5 + 3.0)
        }
    }

    @Test fun shoulderLineStopsAtBranchMouth() {
        val shoulder = (0..100).map { Pt(it * 1.0, 3.5) }
        val cutters = RoadGeometry.branchPolygons(listOf(Pt(50.0, 0.0), Pt(50.0, 30.0)), 3.5)
        val pieces = RoadGeometry.cutLines(shoulder, cutters)
        assertTrue(pieces.size == 2)
        assertTrue(pieces.all { piece -> piece.none { it.x > 46.6 && it.x < 53.4 } })
    }
}
