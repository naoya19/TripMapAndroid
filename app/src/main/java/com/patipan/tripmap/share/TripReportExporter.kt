package com.patipan.tripmap.share

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.patipan.tripmap.dxf.DxfExporter
import com.patipan.tripmap.tracking.*
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.*

enum class ReportFormat { KMZ, DXF }

data class ExportSelection(
    val startRouteMeters: Int = 0,
    val endRouteMeters: Int = Int.MAX_VALUE,
    val intervalMeters: Int = 1_000
)

data class TripReport(
    val startedAt: Long,
    val durationMillis: Long,
    val netDistanceMeters: Double,
    val traveledDistanceMeters: Double,
    val points: List<TrackPoint>,
    val name: String = "",
    val startChainage: StartChainageConfig = StartChainageConfig(),
    val junctions: List<JunctionPoint> = emptyList(),
    val roadSegments: List<RoadSegment> = emptyList(),
    val selection: ExportSelection = ExportSelection(),
    val dxfOptions: DxfExporter.Options = DxfExporter.Options(),
    val labelShifts: Map<Int, Double> = emptyMap(),
    val labelFlips: Set<Int> = emptySet()
)

object TripReportExporter {
    /** [preview] = เปิดไฟล์ KMZ ใน Google Earth ทันที (ไม่ผ่านหน้าต่างแชร์) */
    fun share(context: Context, report: TripReport, format: ReportFormat, preview: Boolean = false) {
        val prepared = prepareReport(report)
        val dir = File(context.cacheDir, "trip-reports").apply { mkdirs() }
        // ถ้าช่วงที่ export มีช่วงถนนที่ตั้งชื่อไว้ช่วงเดียว ใช้ชื่อช่วงนั้นเป็นชื่อไฟล์ ไม่งั้นใช้ชื่อทริป
        val segmentName = prepared.roadSegments.filter { it.name.isNotBlank() }.singleOrNull()?.name
        val safeBase = safeFileName(segmentName ?: report.name)
        // ใส่ช่วงที่เลือกในชื่อไฟล์ (เช่น _km1-6) ให้แต่ละช่วงเป็นไฟล์คนละชื่อ — กันโปรแกรมดู CAD เปิดไฟล์ชื่อเดิมที่ค้างแคชจากการส่งออกครั้งก่อน
        val rangeTag = run {
            val maxAll = report.points.maxOfOrNull { it.chainageMeters.toInt() } ?: 0
            if (prepared.selection.startRouteMeters <= 0 && prepared.selection.endRouteMeters >= maxAll) ""
            else {
                fun km(route: Int) = report.startChainage.displayMeters(route.toDouble()).let { "${it / 1000}+${(it % 1000).toString().padStart(3, '0')}" }
                "_km${km(prepared.selection.startRouteMeters)}-${km(prepared.selection.endRouteMeters)}".replace("+", "p")
            }
        }
        // ป้ายทุก 100 ม. ต้องคนละชื่อกับป้ายทุก 1 กม. ไม่งั้น Google Earth/CAD เปิดไฟล์เก่าที่ค้างแคช
        val fileBase = safeBase + rangeTag + if (prepared.selection.intervalMeters < 1_000) "_${prepared.selection.intervalMeters}m" else ""
        val file = when (if (preview) ReportFormat.KMZ else format) {
            ReportFormat.KMZ -> File(dir, "$fileBase.kmz").also { writeKmz(it, prepared) }
            ReportFormat.DXF -> DxfExporter.export(
                context = context,
                points = prepared.points,
                junctions = prepared.junctions,
                startChainage = prepared.startChainage,
                fileName = "$fileBase.dxf",
                roadSegments = prepared.roadSegments,
                options = prepared.dxfOptions,
                intervalMeters = prepared.selection.intervalMeters,
                labelShifts = prepared.labelShifts,
                labelFlips = prepared.labelFlips
            ).file
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val mime = when (if (preview) ReportFormat.KMZ else format) {
            ReportFormat.KMZ -> "application/vnd.google-earth.kmz"
            // Do NOT use image/vnd.dxf: Telegram/LINE can treat DXF as an image and convert it.
            ReportFormat.DXF -> "application/octet-stream"
        }
        if (preview) {
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                clipData = android.content.ClipData.newRawUri("Trip Map file", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try { context.startActivity(Intent(view).setPackage("com.google.earth")) }
            catch (_: android.content.ActivityNotFoundException) { // ยังไม่ได้ลง Google Earth → ให้เลือกแอปที่เปิด KMZ ได้
                context.startActivity(Intent.createChooser(view, "เปิดด้วย"))
            }
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, if (format == ReportFormat.DXF) "Trip Map DXF — เปิดเป็นไฟล์ .dxf" else "ไฟล์จาก Trip Map")
            clipData = android.content.ClipData.newRawUri("Trip Map file", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "แชร์ทริป"))
    }

    internal fun prepareReport(report: TripReport): TripReport {
        val max = report.points.maxOfOrNull { it.chainageMeters.toInt() } ?: 0
        val start = report.selection.startRouteMeters.coerceIn(0, max)
        val end = report.selection.endRouteMeters.coerceIn(start, max)
        val points = slicePoints(report.points, start.toDouble(), end.toDouble())
        val junctions = report.junctions.filter { it.nearestChainageMeters in start.toDouble()..end.toDouble() }
        // เก็บเฉพาะช่วงที่ทับซ้อนกับขอบเขตที่เลือก — ช่วงที่อยู่นอกขอบเขตไม่เกี่ยวกับกับ export ครั้งนี้
        val segments = report.roadSegments.filter {
            it.startChainageMeters <= end && it.endChainageMeters >= start
        }
        return report.copy(
            points = points,
            junctions = junctions,
            roadSegments = segments,
            selection = report.selection.copy(startRouteMeters = start, endRouteMeters = end)
        )
    }

    private fun slicePoints(points: List<TrackPoint>, start: Double, end: Double): List<TrackPoint> {
        if (points.isEmpty()) return emptyList()
        val ordered = points.sortedBy { it.chainageMeters }
        fun interpolate(target: Double): TrackPoint {
            val exact = ordered.minByOrNull { abs(it.chainageMeters - target) }!!
            val hi = ordered.firstOrNull { it.chainageMeters >= target } ?: exact
            val lo = ordered.lastOrNull { it.chainageMeters <= target } ?: exact
            if (hi === lo || abs(hi.chainageMeters - lo.chainageMeters) < 0.001) return exact.copy(chainageMeters = target)
            val t = ((target - lo.chainageMeters) / (hi.chainageMeters - lo.chainageMeters)).coerceIn(0.0, 1.0)
            return TrackPoint(
                latitude = lo.latitude + (hi.latitude - lo.latitude) * t,
                longitude = lo.longitude + (hi.longitude - lo.longitude) * t,
                accuracyMeters = (lo.accuracyMeters + (hi.accuracyMeters - lo.accuracyMeters) * t).toFloat(),
                timestamp = (lo.timestamp + ((hi.timestamp - lo.timestamp) * t)).toLong(),
                chainageMeters = target
            )
        }
        val result = ordered.filter { it.chainageMeters in start..end }.toMutableList()
        if (result.isEmpty() || abs(result.first().chainageMeters - start) > 0.01) result.add(0, interpolate(start))
        if (abs(result.last().chainageMeters - end) > 0.01) result.add(interpolate(end))
        return result.distinctBy { "%.3f".format(java.util.Locale.US, it.chainageMeters) }
    }

    /** Google Earth KMZ: เส้นทาง + ป้าย กม. ตามช่วงที่เลือก + จุดทางแยกพร้อมคุณสมบัติถนน */
    private fun writeKmz(file: File, report: TripReport) {
        val points = report.points
        fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun label(routeMeters: Int, flip: Boolean = false) = chainage(report.startChainage.displayMeters(routeMeters.toDouble()).toDouble(), (if (flip) report.startChainage.direction.opposite() else report.startChainage.direction).name)
        val maxChain = points.maxOfOrNull { it.chainageMeters.toInt() } ?: 0
        val pins = buildString {
            for (meters in report.selection.startRouteMeters..maxChain step report.selection.intervalMeters.coerceIn(100, 1_000)) {
                val at = report.labelShifts[meters] ?: meters.toDouble()
                val point = points.minByOrNull { abs(it.chainageMeters - at) } ?: continue
                append("<Placemark><name>${escape(label(meters, meters in report.labelFlips))}</name><description>Chainage ${escape(label(meters, meters in report.labelFlips))}</description><Point><coordinates>${point.longitude},${point.latitude},0</coordinates></Point></Placemark>")
            }
        }
        val junctionPins = buildString {
            report.junctions.filter { it.type != JunctionType.DRAWN }.forEach { j ->
                val attrs = j.effective(report.roadSegments)
                val typeLabel = j.type.label()
                val sideLabel = when (j.side) { JunctionSide.LEFT -> "left"; JunctionSide.RIGHT -> "right"; JunctionSide.BOTH -> "both" }
                val sourceLabel = if (j.source == JunctionSource.OSM) "osm" else "manual"
                val chainageLabel = escape(label(j.nearestChainageMeters.toInt()))
                append("<Placemark><name>${escape(typeLabel)} ($chainageLabel)</name><styleUrl>#junction</styleUrl>")
                append("<ExtendedData>")
                append("<Data name=\"junction_type\"><value>${escape(typeLabel)}</value></Data>")
                append("<Data name=\"branch_side\"><value>$sideLabel</value></Data>")
                append("<Data name=\"source\"><value>$sourceLabel</value></Data>")
                append("<Data name=\"nearest_chainage\"><value>${escape(chainageLabel)}</value></Data>")
                append("<Data name=\"road_attrs\"><value>${escape(attrs.summary())}</value></Data>")
                j.note.takeIf { it.isNotBlank() }?.let {
                    append("<Data name=\"note\"><value>${escape(it)}</value></Data>")
                }
                append("</ExtendedData>")
                append("<Point><coordinates>${j.longitude},${j.latitude},0</coordinates></Point></Placemark>")
            }
        }
        val segmentPins = buildString {
            report.roadSegments.forEach { s ->
                val mid = report.points.minByOrNull { abs(it.chainageMeters - (s.startChainageMeters + s.endChainageMeters) / 2.0) } ?: return@forEach
                append("<Placemark><name>${escape(s.name.ifBlank { "ช่วง" })}</name><styleUrl>#segment</styleUrl>")
                append("<ExtendedData>")
                append("<Data name=\"road_segment\"><value>${escape(s.name.ifBlank { "ช่วง" })}</value></Data>")
                append("<Data name=\"length_m\"><value>${s.lengthMeters}</value></Data>")
                append("<Data name=\"attributes\"><value>${escape(s.attributes().summary())}</value></Data>")
                s.note.takeIf { it.isNotBlank() }?.let {
                    append("<Data name=\"note\"><value>${escape(it)}</value></Data>")
                }
                append("</ExtendedData>")
                append("<Point><coordinates>${mid.longitude},${mid.latitude},0</coordinates></Point></Placemark>")
            }
        }
        val coordinates = points.joinToString(" ") { "${it.longitude},${it.latitude},0" }
        val title = escape(report.name.ifBlank { "Trip Map route" })
        val kml = """<?xml version="1.0" encoding="UTF-8"?>
<kml xmlns="http://www.opengis.net/kml/2.2"><Document><name>$title</name>
<Style id="route"><LineStyle><color>ffff8000</color><width>6</width></LineStyle></Style>
<Style id="chainage"><IconStyle><scale>1.1</scale></IconStyle></Style>
<Style id="junction"><IconStyle><color>ff0080ff</color><scale>1.2</scale></IconStyle></Style>
<Style id="segment"><IconStyle><color>ff2d865e</color><scale>1.3</scale></IconStyle></Style>
<Placemark><name>เส้นทางจริง</name><styleUrl>#route</styleUrl><LineString><tessellate>1</tessellate><coordinates>$coordinates</coordinates></LineString></Placemark>
<Folder><name>หลัก กม. ตามช่วงที่เลือก (${report.startChainage.direction.name})</name>$pins</Folder>
${if (report.junctions.isNotEmpty()) "<Folder><name>ทางแยก</name>$junctionPins</Folder>" else ""}
${if (report.roadSegments.isNotEmpty()) "<Folder><name>ช่วงของถนน</name>$segmentPins</Folder>" else ""}
</Document></kml>"""
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("doc.kml")); zip.write(kml.toByteArray(Charsets.UTF_8)); zip.closeEntry()
        }
    }

    private fun chainage(meters: Double, suffix: String = ""): String {
        val rounded = (meters/100).roundToInt()*100
        return "กม.${rounded/1000}+${(rounded%1000).toString().padStart(3,'0')}" + if (suffix.isBlank()) "" else " $suffix"
    }
}
