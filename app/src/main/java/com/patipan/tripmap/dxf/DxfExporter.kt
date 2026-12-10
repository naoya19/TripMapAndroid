package com.patipan.tripmap.dxf

import android.content.Context
import com.patipan.tripmap.data.SurfaceKind
import com.patipan.tripmap.tracking.*
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** แปลงเส้นทาง+จุดทางแยก+ช่วงถนน ให้เป็นไฟล์ DXF พร้อมเปิดใน AutoCAD โดยตรง
 *
 *  เขียนเป็น ASCII รูปแบบ R12 (AC1009) ซึ่งเปิดได้ทุกเวอร์ชันตั้งแต่ AutoCAD 2000 ถึงปัจจุบัน
 *  พิกัดเป็นระบบ UTM เมตร 2 มิติ (ไม่มี Z ตามที่ตกลงกัน)
 */
object DxfExporter {
    data class Options(
        val roadWidthMeters: Double = 7.0,
        val lanes: Int = 2,
        val branchWidthMeters: Double = 6.0,
        val branchLengthMeters: Double = 40.0,
        val cornerSmoothingMeters: Double = 1.2,
        /** รัศมีมุมโค้งตรงจุดที่ถนนที่วาดตัดกับถนนหลัก */
        val cornerRadiusMeters: Double = 6.0,
        /** ชั้นที่ผู้ใช้เปิดไว้ในแผงชั้นข้อมูล — ปิด = ไม่เขียนลง DXF */
        val includeCenterline: Boolean = true,
        val includeRoadEdge: Boolean = true,
        val includeLaneDivider: Boolean = true,
        val includeChainage: Boolean = true,
        val includeJunctions: Boolean = true,
        val includeNotes: Boolean = true
    )

    data class Result(val file: File, val utmZoneLabel: String)

    /** ช่วงของเส้นทางหนึ่งช่วง พร้อมช่วงถนนที่ครอบคลุม (null = ไม่ได้บันทึกค่าถนน) */
    private data class Span(
        val segment: RoadSegment?,
        val fromMeters: Double,
        val toMeters: Double,
        val points: List<TrackPoint>
    )

    /** ช่วงของเส้นทางหนึ่งช่วง พร้อมแขนแยกที่อยู่ในช่วงนั้น */
    private data class Branch(val centerline: List<RoadGeometry.Pt>, val chainage: Double)

    /** ชื่อ layer ของช่วงถนน: ROAD_SEG_01, ROAD_SEG_02, …
     *  ชื่อช่วงจริงจะไปอยู่ใน TEXT แทน เพราะชื่อ layer ของ DXF จำกัด 31 ตัวอักษรและห้ามมีอักษรพิเศษ
     */
    fun segmentLayerName(index: Int) = "ROAD_SEG_%02d".format(index + 1)

    fun export(
        context: Context,
        points: List<TrackPoint>,
        junctions: List<JunctionPoint>,
        startChainage: StartChainageConfig,
        fileName: String,
        roadSegments: List<RoadSegment> = emptyList(),
        options: Options = Options(),
        intervalMeters: Int = 100,
        labelShifts: Map<Int, Double> = emptyMap(),
        labelFlips: Set<Int> = emptySet()
    ): Result {
        val (writer, zoneLabel) = render(points, junctions, startChainage, roadSegments, options, intervalMeters, labelShifts, labelFlips)
        val outDir = File(context.cacheDir, "trip-reports").apply { mkdirs() }
        val outFile = File(outDir, fileName)
        writer.save(outFile)
        return Result(outFile, zoneLabel)
    }

    /** สร้างเนื้อ DXF ในหน่วยความจำ (แยกจาก export เพื่อให้เทสต์ได้โดยไม่ต้องมี Context) */
    internal fun render(
        points: List<TrackPoint>,
        junctions: List<JunctionPoint>,
        startChainage: StartChainageConfig,
        roadSegments: List<RoadSegment> = emptyList(),
        options: Options = Options(),
        intervalMeters: Int = 100,
        labelShifts: Map<Int, Double> = emptyMap(),
        labelFlips: Set<Int> = emptySet()
    ): Pair<DxfWriter, String> {
        require(points.size >= 2) { "ต้องมีอย่างน้อย 2 จุดในเส้นทางถึงจะสร้าง DXF ได้" }

        // เส้นที่ผู้ใช้ลากวาดเอง: เป็นถนนอิสระ ไม่นับเป็นทางแยก/แขนแยก (ไม่มีป้าย ไม่ตัดขอบถนนหลัก)
        val drawnLines = junctions.filter { it.type == JunctionType.DRAWN && it.path.size >= 2 }
        @Suppress("NAME_SHADOWING")
        val junctions = junctions.filter { it.type != JunctionType.DRAWN }

        val maxChain = points.maxOf { it.chainageMeters }
        val segments = roadSegments
            .sortedBy { it.startChainageMeters }
            .filter { it.startChainageMeters < maxChain }

        val centroidLat = points.sumOf { it.latitude } / points.size
        val centroidLon = points.sumOf { it.longitude } / points.size
        val zone = UtmProjection.zoneFor(centroidLat, centroidLon)
        fun project(lat: Double, lon: Double): RoadGeometry.Pt {
            val xy = UtmProjection.project(lat, lon, zone)
            return RoadGeometry.Pt(xy[0], xy[1])
        }

        val routeXy = points.map { project(it.latitude, it.longitude) }
        val baseHalfWidth = options.roadWidthMeters / 2
        val spans = buildSpans(points, segments, maxChain)

        // ── แขนแยก: จัดเข้าช่วงตามระยะของจุดทางแยก ──
        val branches: List<Branch> = junctions.flatMap { j ->
            val jXy = project(j.latitude, j.longitude)
            val (basePt, tangent) = RoadGeometry.nearestPointAndTangent(routeXy, jXy)
            val normal = RoadGeometry.Pt(-tangent.y, tangent.x)
            if (j.path.size >= 2) {
                // แยกที่ผู้ใช้วาดตามแผนที่: เริ่มที่จุดบนถนนหลัก แล้วตามจุดที่วาดไปจนสุดทาง
                return@flatMap listOf(Branch(
                    centerline = listOf(basePt) + j.path.drop(1).map { project(it.lat, it.lng) },
                    chainage = j.nearestChainageMeters
                ))
            }
            val sides = when (j.side) {
                JunctionSide.RIGHT -> listOf(-1.0)
                JunctionSide.LEFT -> listOf(1.0)
                JunctionSide.BOTH -> listOf(1.0, -1.0)
            }
            sides.map { s ->
                Branch(
                    centerline = listOf(
                        basePt,
                        RoadGeometry.Pt(
                            basePt.x + normal.x * s * options.branchLengthMeters,
                            basePt.y + normal.y * s * options.branchLengthMeters
                        )
                    ),
                    chainage = j.nearestChainageMeters
                )
            }
        }

        // จุดแยกที่อยู่ติดกัน (≤ 12 ม.) ถือเป็นทางแยกเดียวกัน: นับแขนรวมแล้วเขียนป้ายเดียว
        // เช่น วาดแขนแยก 2 เส้นที่หัวโค้งเดียวกัน = 4 แยก (ถนนหลัก 2 แขน + แขนแยก 2)
        class JGroup(val pt: RoadGeometry.Pt, val items: MutableList<JunctionPoint> = mutableListOf())
        val groups = mutableListOf<JGroup>()
        for (j in junctions) {
            val (basePt, _) = RoadGeometry.nearestPointAndTangent(routeXy, project(j.latitude, j.longitude))
            val g = groups.firstOrNull { hypot(it.pt.x - basePt.x, it.pt.y - basePt.y) <= 12.0 }
                ?: JGroup(basePt).also { groups += it }
            g.items += j
        }
        val junctionLabels = mutableListOf<Pair<RoadGeometry.Pt, String>>()
        val junctionNotes = mutableListOf<Pair<RoadGeometry.Pt, String>>()
        for (g in groups) {
            val first = g.items.first()
            val label = if (g.items.size == 1) {
                "${first.type.label()} (${sideLabel(first.side)})"
            } else {
                val arms = 2 + g.items.map { if (it.path.size >= 2 || it.side != JunctionSide.BOTH) 1 else 2 }.sum()
                val plain = g.items.all { it.type == JunctionType.THREE_WAY || it.type == JunctionType.FOUR_WAY }
                if (plain) "$arms แยก" else g.items.map { it.type.label() }.distinct().joinToString(" + ")
            }
            junctionLabels += g.pt to label
            g.items.map { it.effective(segments).summary() }.filter { it.isNotBlank() }.distinct()
                .forEachIndexed { i, text ->
                    junctionNotes += RoadGeometry.Pt(g.pt.x + 3, g.pt.y - 1.2 - i * 1.8) to text
                }
        }

        // ── เตรียมชั้น ──
        val writer = DxfWriter()
        writer.defineLayer("ROUTE_CENTERLINE", 5)
        writer.defineLayer("ROAD_EDGE", 7)
        // สีเดิม 8 (เทาเข้ม) แทบมองไม่เห็นบนพื้นหลังดำของโปรแกรมดู DXF บนมือถือหลายตัว — เปลี่ยนเป็น
        // 3 (เขียว) ให้ตัดกับเส้นอื่นชัดเจน (เส้นกึ่งกลาง=5 น้ำเงิน, เส้นแบ่งเลน=2 เหลือง)
        writer.defineLayer("SHOULDER_EDGE", 3)
        writer.defineLayer("LANE_DIVIDER", 2, "DASHED")
        writer.defineLayer("CHAINAGE_LEADER", 1)
        writer.defineLayer("CHAINAGE_TEXT", 1)
        writer.defineLayer("JUNCTION", 4)
        writer.defineLayer("SURVEY_NOTE", 6)
        segments.forEachIndexed { index, seg -> writer.defineLayer(segmentLayerName(index), seg.colorIndex) }

        val drawnXy = drawnLines.map { d -> d.path.map { project(it.lat, it.lng) } }
        val allX = routeXy.map { it.x } + branches.flatMap { b -> b.centerline.map { it.x } } + drawnXy.flatten().map { it.x }
        val allY = routeXy.map { it.y } + branches.flatMap { b -> b.centerline.map { it.y } } + drawnXy.flatten().map { it.y }
        writer.writeHeader(allX.min(), allY.min(), allX.max(), allY.max())
        writer.writeTables()
        writer.writeEmptyBlocks()
        writer.beginEntities()

        // ── เส้นกึ่งกลาง (ทั้งเส้นหลักและแขนแยก) ──
        if (options.includeCenterline) {
            // ถนนจำนวนเลนคี่ไม่มีเส้นแบ่งตรงกลาง → ไม่ลงเส้นกึ่งกลางสีน้ำเงินในช่วงนั้น
            // (เลนคู่: เส้นกึ่งกลางทับเส้นแบ่งเลนแบบพอดี จึงคงไว้)
            fun oddLanes(sp: Span) = (sp.segment?.attributes()?.lanes ?: 0) % 2 == 1
            if (spans.none { oddLanes(it) }) {
                writer.writePolyline("ROUTE_CENTERLINE", routeXy.map { doubleArrayOf(it.x, it.y) })
            } else {
                spans.filterNot { oddLanes(it) }.forEach { sp ->
                    val pts = sp.points.map { project(it.latitude, it.longitude) }
                    if (pts.size > 1) writer.writePolyline("ROUTE_CENTERLINE", pts.map { doubleArrayOf(it.x, it.y) })
                }
            }
            branches.forEach { b ->
                writer.writePolyline("ROUTE_CENTERLINE", b.centerline.map { doubleArrayOf(it.x, it.y) })
            }
        }

        // ── ช่วงถนน: แต่ละช่วงได้ความกว้างของตัวเอง ──
        spans.forEach { span ->
            val seg = span.segment
            val layer = seg?.let { segmentLayerName(segments.indexOf(it)) } ?: "ROAD_EDGE"
            val attrs = seg?.attributes()
                ?: RoadAttributes(lanes = options.lanes, widthMeters = options.roadWidthMeters, surface = SurfaceKind.UNKNOWN)

            // ความกว้างช่องทางเดินรถ (ไม่รวมไหล่ทาง) — ใช้วางขอบ/เส้นแบ่งด้วย
            val carriageway = attrs.carriagewayWidthMeters ?: options.roadWidthMeters
            val totalWidth = attrs.totalWidthMeters ?: options.roadWidthMeters
            val halfWidth = (totalWidth / 2).coerceIn(1.0, 30.0)

            val centerLine = span.points.map { project(it.latitude, it.longitude) }
            if (centerLine.size < 2) return@forEach

            val spanBranches = branches.filter {
                it.chainage >= span.fromMeters && it.chainage <= span.toMeters
            }
            val spanDrawn = drawnXy.filterIndexed { i, _ ->
                val c = drawnLines[i].nearestChainageMeters
                c >= span.fromMeters && (c < span.toMeters || span.toMeters >= maxChain)
            }
            // ผิวถนนเต็มความกว้างของแต่ละเส้น — ใช้ตัดเส้นของถนนอีกเส้นที่พาดทับ เพื่อให้จุดตัดเป็นทางแยกที่เนียน
            val mainSurface = RoadGeometry.branchPolygons(centerLine, halfWidth)
            val drawnSurfaces = spanDrawn.map { RoadGeometry.branchPolygons(it, halfWidth) }
            val allDrawnSurface = drawnSurfaces.flatten()
            val (fillZones, fillArcs) = RoadGeometry.fillets(mainSurface, allDrawnSurface, options.cornerRadiusMeters)
            fun cuttersFor(i: Int) = mainSurface + drawnSurfaces.filterIndexed { k, _ -> k != i }.flatten() + fillZones
            fun writeCut(l: String, pts: List<RoadGeometry.Pt>, cutters: List<org.locationtech.jts.geom.Polygon>, lt: String? = null) {
                if (pts.size > 1) RoadGeometry.cutLines(pts, cutters).forEach { piece ->
                    if (piece.size > 1) writer.writePolyline(l, piece.map { doubleArrayOf(it.x, it.y) }, linetype = lt)
                }
            }

            if (options.includeRoadEdge) {
                // ── ขอบถนน: ลองผ่าน JTS ก่อน (โค้งมุมสวย แขนแยกรวมกับถนนหลักเป็นรูปเดียว) ──
                val chains = RoadGeometry.roadEdges(
                    centerLine = centerLine,
                    branches = spanBranches.map { it.centerline },
                    halfWidth = halfWidth,
                    smoothing = options.cornerSmoothingMeters,
                    capStart = span.fromMeters <= points.minOf { it.chainageMeters } + 0.5,
                    capEnd = span.toMeters >= maxChain
                )

                if (chains != null) {
                    chains.forEach { chain -> writeCut(layer, chain, allDrawnSurface + fillZones) }
                } else {
                    // ── ตาข่ายนิรภัย: ถ้า JTS ไม่ได้ผลจริง (หรือได้ผลเพี้ยน) ใช้การออฟเซ็ตตรง ──
                    RoadGeometry.edgeLines(centerLine, halfWidth).forEach { edge -> writeCut(layer, edge, allDrawnSurface + fillZones) }
                    spanBranches.map { it.centerline }.forEach { b ->
                        RoadGeometry.edgeLines(b, halfWidth).forEach { edge ->
                            if (edge.size > 1) {
                                writer.writePolyline(layer, edge.map { doubleArrayOf(it.x, it.y) })
                            }
                        }
                    }
                }
            }

            // ── ขอบถนนที่ผู้ใช้ลากวาด: เส้นตรงสองข้าง หยุดตรงขอบถนนที่พาดทับ (ปลายถนนเปิด ไม่ปิดฝา) ──
            if (options.includeRoadEdge) fillArcs.forEach { writeCut(layer, it, emptyList()) }
            if (options.includeRoadEdge) spanDrawn.forEachIndexed { i, d ->
                RoadGeometry.edgeLines(d, halfWidth).forEach { writeCut(layer, it, cuttersFor(i)) }
            }

            // ── ขอบไหล่ทาง: เส้นคั่นระหว่างช่องทางเดินรถกับไหล่ทาง ──
            if (options.includeRoadEdge && attrs.shoulderEachSide > 0) {
                RoadGeometry.shoulderEdgeOffsets(carriageway, attrs.shoulderEachSide).forEach { off ->
                    val edge = RoadGeometry.offsetPolyline(centerLine, off)
                    // เส้นไหล่ทางหยุดตรงปากทางแยก ไม่พาดผ่านปากแยกที่ถนนแยกมาบรรจบ
                    val cutters = spanBranches.flatMap { RoadGeometry.branchPolygons(it.centerline, halfWidth) } +
                        spanDrawn.flatMap { RoadGeometry.branchPolygons(it, halfWidth) }
                    if (edge.size > 1) RoadGeometry.cutLines(edge, cutters).forEach { piece ->
                        if (piece.size > 1) writer.writePolyline("SHOULDER_EDGE", piece.map { doubleArrayOf(it.x, it.y) })
                    }
                }
            }

            // ── เส้นแบ่งช่องทาง: อยู่กลางช่องทางเดินรถ จำนวนเลน−1 เส้น ──
            if (options.includeLaneDivider && (attrs.lanes ?: 0) >= 2) {
                RoadGeometry.laneDividerOffsets(attrs.lanes ?: 2, carriageway).forEach { off ->
                    val line = RoadGeometry.offsetPolyline(centerLine, off)
                    // เส้นแบ่งเลนใช้ชั้น "LANE_DIVIDER" (ไม่ใช่ชั้นของช่วงถนน) และหยุดตรงถนนที่วาดพาดทับ
                    writeCut("LANE_DIVIDER", line, allDrawnSurface, "DASHED")
                }
            }

            // ── เส้นที่ผู้ใช้ลากวาด: ไหล่/เส้นแบ่งเลนหยุดตรงถนนที่พาดทับ ส่วนเส้นกึ่งกลางลากต่อเนื่องผ่านทางแยก ──
            spanDrawn.forEachIndexed { i, d ->
                if (options.includeRoadEdge && attrs.shoulderEachSide > 0) {
                    RoadGeometry.shoulderEdgeOffsets(carriageway, attrs.shoulderEachSide)
                        .forEach { writeCut("SHOULDER_EDGE", RoadGeometry.offsetPolyline(d, it), cuttersFor(i)) }
                }
                if (options.includeLaneDivider && (attrs.lanes ?: 0) >= 2) {
                    RoadGeometry.laneDividerOffsets(attrs.lanes ?: 2, carriageway)
                        .forEach { writeCut("LANE_DIVIDER", RoadGeometry.offsetPolyline(d, it), cuttersFor(i), "DASHED") }
                }
                if (options.includeCenterline && (attrs.lanes ?: 0) % 2 == 0) writeCut("ROUTE_CENTERLINE", d, emptyList())
            }

            if (seg != null && options.includeNotes) {
                val mid = pointAtChainage(span.points, (span.fromMeters + span.toMeters) / 2.0)
                val midXy = mid?.let { project(it.latitude, it.longitude) }
                if (midXy != null) {
                    seg.dxfLines(startChainage).forEachIndexed { i, line ->
                        writer.writeText("SURVEY_NOTE", line, midXy.x + 4, midXy.y + 4 - i * 1.8, height = 1.8)
                    }
                }
            }
        }

        // ── ป้ายระยะ กม. ──
        if (options.includeChainage) {
            val minChain = points.minOf { it.chainageMeters }
            val labelStep = intervalMeters.coerceIn(100, 1_000)
            var d = minChain
            var labelIndex = 0
            while (d <= maxChain) {
                val at = labelShifts[d.toInt()] ?: d
                val nearest = points.minByOrNull { abs(it.chainageMeters - at) }
                if (nearest != null) {
                    val p = project(nearest.latitude, nearest.longitude)
                    val (_, tangent) = RoadGeometry.nearestPointAndTangent(routeXy, p)
                    val normal = RoadGeometry.Pt(-tangent.y, tangent.x)
                    val side = if (labelIndex % 2 == 0) 1.0 else -1.0
                    val anchor = RoadGeometry.Pt(
                        p.x + normal.x * (baseHalfWidth + 1.0) * side,
                        p.y + normal.y * (baseHalfWidth + 1.0) * side
                    )
                    val textPos = RoadGeometry.Pt(
                        p.x + normal.x * (baseHalfWidth + 6.0) * side,
                        p.y + normal.y * (baseHalfWidth + 6.0) * side
                    )
                    writer.writeLine("CHAINAGE_LEADER", anchor.x, anchor.y, textPos.x, textPos.y)
                    writer.writeText(
                        "CHAINAGE_TEXT",
                        // ป้ายที่สลับด้านเอง ใส่ LT/RT (ด้านที่สลับแล้ว) ต่อท้าย
                        chainageLabel(startChainage.displayMeters(d)) + if (d.toInt() in labelFlips) " ${startChainage.direction.opposite().name}" else "",
                        textPos.x, textPos.y
                    )
                    labelIndex++
                }
                d += labelStep
            }
        }

        // ── จุดทางแยก ──
        if (options.includeJunctions) {
            junctionLabels.forEach { (pt, label) ->
                writer.writeText("JUNCTION", label, pt.x + 3, pt.y + 3, height = 3.0)
            }
            if (options.includeNotes) {
                junctionNotes.forEach { (pt, text) ->
                    writer.writeText("SURVEY_NOTE", text, pt.x + 3, pt.y, height = 1.6)
                }
            }
        }

        writer.endEntities()
        writer.writeEof()

        return writer to zone.label
    }

    /** แบ่งเส้นทางเป็นช่วงตามที่ผู้ใช้บันทึกไว้ — ช่วงก่อนแรกและหลังสุดที่ไม่มีข้อมูลถือว่าไม่มีช่วง */
    private fun buildSpans(
        points: List<TrackPoint>,
        segments: List<RoadSegment>,
        maxChain: Double
    ): List<Span> {
        if (segments.isEmpty()) {
            return listOf(Span(null, points.first().chainageMeters, maxChain, points))
        }
        val spans = mutableListOf<Span>()
        var from = 0.0
        segments.forEach { seg ->
            val segStart = seg.startChainageMeters.toDouble().coerceIn(0.0, maxChain)
            if (segStart > from) {
                val lead = sliceByChainage(points, from, segStart)
                if (lead.size >= 2) spans += Span(null, from, segStart, lead)
            }
            val to = seg.endChainageMeters.toDouble().coerceAtMost(maxChain)
            if (to > segStart) {
                val slice = sliceByChainage(points, segStart, to)
                if (slice.size >= 2) spans += Span(seg, segStart, to, slice)
            }
            from = max(from, to)
        }
        if (from < maxChain) {
            val tail = points.filter { it.chainageMeters > from }
            if (tail.size >= 2) spans += Span(null, from, maxChain, tail)
        }
        return spans
    }

    private fun sideLabel(side: JunctionSide) = when (side) {
        JunctionSide.LEFT -> "ซ้าย"
        JunctionSide.RIGHT -> "ขวา"
        JunctionSide.BOTH -> "ทั้งสองด้าน"
    }

    private fun chainageLabel(meters: Int): String {
        val safe = meters.coerceAtLeast(0)
        return "กม.${safe / 1000}+${(safe % 1000).toString().padStart(3, '0')}"
    }
}