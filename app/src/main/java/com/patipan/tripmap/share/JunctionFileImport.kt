package com.patipan.tripmap.share

import com.patipan.tripmap.tracking.*
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * อ่านจุดทางแยกจากไฟล์ของผู้ใช้ (KMZ / KML / CSV) — เช่นงานสำรวจหรือหมุดจาก Google Earth
 * KML/KMZ: ทุก Placemark ที่เป็นจุด (Point); CSV: lat,lon[,ชนิด/ด้าน/ชื่อ] จะมี header หรือไม่ก็ได้
 * ชนิด/ด้านเดาจากข้อความในชื่อ/คำอธิบาย (เช่น "สี่แยก", "T", "ซ้าย") ไม่พบ → 3 แยก ด้านขวา
 * shortcut: เดาจากคำที่พบบ่อยเท่านั้น ไม่ได้เทียบกับรูปถนนจริง — ผู้ใช้แก้ชนิด/ด้านเองได้ในหน้าแก้ไขจุดทางแยก
 */
object JunctionFileImport {
    data class Raw(val lat: Double, val lon: Double, val text: String)

    data class Result(val junctions: List<JunctionPoint>, val duplicates: Int, val farFromRoute: Int, val total: Int)

    fun parseRaw(bytes: ByteArray, fileName: String): List<Raw> {
        val name = fileName.lowercase()
        val text = when {
            name.endsWith(".kmz") || (bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) ->
                ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    generateSequence { zip.nextEntry }.firstOrNull { it.name.endsWith(".kml", true) }
                        ?.let { String(zip.readBytes(), Charsets.UTF_8) } ?: error("ไม่พบ .kml ใน KMZ")
                }
            else -> String(bytes, Charsets.UTF_8).removePrefix("﻿")
        }
        return if (text.contains("<kml", true) || text.contains("<Placemark", true)) parseKml(text) else parseCsv(text)
    }

    fun parseKml(kml: String): List<Raw> {
        val strip = Regex("<!\\[CDATA\\[|\\]\\]>|<[^>]+>")
        return Regex("<Placemark[^>]*>(.*?)</Placemark>", RegexOption.DOT_MATCHES_ALL).findAll(kml).mapNotNull { m ->
            val body = m.groupValues[1]
            if (body.contains("<LineString") || body.contains("<Polygon")) return@mapNotNull null
            val c = Regex("<Point>.*?<coordinates>\\s*([-\\d.eE+]+)\\s*,\\s*([-\\d.eE+]+)", RegexOption.DOT_MATCHES_ALL).find(body)
                ?: return@mapNotNull null
            val label = Regex("<name>(.*?)</name>", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1).orEmpty()
            // หมุดหลัก กม. ที่แอปนี้ export เอง ไม่ใช่ทางแยก
            if (Regex("^\\s*กม\\.\\d+\\+\\d{3}").containsMatchIn(label)) return@mapNotNull null
            val desc = body.replace(strip, " ").replace(Regex("\\s+"), " ").trim()
            val lon = c.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
            val lat = c.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
            Raw(lat, lon, desc)
        }.toList()
    }

    fun parseCsv(text: String): List<Raw> {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return emptyList()
        val sep = listOf(',', ';', '\t').maxByOrNull { s -> lines.first().count { it == s } } ?: ','
        fun cells(l: String) = l.split(sep).map { it.trim().trim('"') }
        val first = cells(lines.first())
        val hasHeader = first.firstOrNull()?.toDoubleOrNull() == null
        val head = if (hasHeader) first.map { it.lowercase() } else emptyList()
        fun col(vararg keys: String) = head.indexOfFirst { h -> keys.any { h == it } }.takeIf { it >= 0 }
        val iLat = col("lat", "latitude", "ละติจูด") ?: 0
        val iLon = col("lon", "lng", "long", "longitude", "ลองจิจูด") ?: 1
        return lines.drop(if (hasHeader) 1 else 0).mapNotNull { l ->
            val v = cells(l)
            var lat = v.getOrNull(iLat)?.toDoubleOrNull() ?: return@mapNotNull null
            var lon = v.getOrNull(iLon)?.toDoubleOrNull() ?: return@mapNotNull null
            if (!hasHeader && kotlin.math.abs(lat) > 90) { val t = lat; lat = lon; lon = t } // ไฟล์ที่เรียง lon,lat
            val rest = v.filterIndexed { i, _ -> i != iLat && i != iLon }.joinToString(" ")
            Raw(lat, lon, rest)
        }
    }

    fun guessType(text: String): JunctionType {
        val t = text.lowercase()
        return when {
            Regex("สี่แยก|4\\s*แยก|4-?way|four|cross").containsMatchIn(t) -> JunctionType.FOUR_WAY
            Regex("กลับรถ|กลับ|u-?turn").containsMatchIn(t) -> JunctionType.LEFT_TURN
            Regex("ตัวที|ทางตัน|(^|[^a-z])t([^a-z]|$)").containsMatchIn(t) -> JunctionType.T
            else -> JunctionType.THREE_WAY
        }
    }

    fun guessSide(text: String, type: JunctionType): JunctionSide {
        if (type == JunctionType.FOUR_WAY) return JunctionSide.BOTH
        val t = text.lowercase()
        return when {
            Regex("สองข้าง|both").containsMatchIn(t) -> JunctionSide.BOTH
            Regex("ซ้าย|left").containsMatchIn(t) -> JunctionSide.LEFT
            else -> JunctionSide.RIGHT
        }
    }

    /** แปลงเป็นจุดทางแยกของทริป: ตัดจุดที่ห่างเส้นทางเกิน [maxFromRouteMeters] และจุดที่ซ้ำ (<15 ม.) กับที่มีอยู่ */
    fun toJunctions(
        raws: List<Raw>, route: List<TrackPoint>, existing: List<JunctionPoint>,
        maxFromRouteMeters: Double = 150.0
    ): Result {
        var far = 0; var dup = 0
        val kept = mutableListOf<JunctionPoint>()
        for (r in raws) {
            if (route.none { haversineMeters(it.latitude, it.longitude, r.lat, r.lon) <= maxFromRouteMeters }) { far++; continue }
            val clash = (existing.map { it.latitude to it.longitude } + kept.map { it.latitude to it.longitude })
                .any { haversineMeters(it.first, it.second, r.lat, r.lon) < 15.0 }
            if (clash) { dup++; continue }
            val type = guessType(r.text)
            kept += JunctionPoint(
                latitude = r.lat, longitude = r.lon, type = type, side = guessSide(r.text, type),
                source = JunctionSource.MANUAL,
                nearestChainageMeters = nearestChainageMeters(route, r.lat, r.lon),
                note = r.text.take(80)
            )
        }
        return Result(kept, dup, far, raws.size)
    }
}
