package com.patipan.tripmap.share

import com.patipan.tripmap.data.SurfaceKind
import com.patipan.tripmap.data.TripEntity
import com.patipan.tripmap.tracking.*

/**
 * แปลง doc.kml ที่แอปนี้ export เอง (KMZ) กลับเป็นทริป — อ่านด้วย regex เพราะรูปแบบเรากำหนดเอง
 * shortcut: ไม่รองรับ KMZ ที่ถูก Google Earth/โปรแกรมอื่น save ใหม่ (โครงสร้างต่างไป), ถ้าจำเป็นค่อยเปลี่ยนเป็น XmlPullParser
 * shortcut: KMZ ไม่เก็บเวลา/ความแม่นยำ GPS ต่อจุด → ใช้เวลานำเข้า, ช่วงถนนหาจากจุดกลาง±ความยาว (คลาดได้ไม่กี่เมตร)
 */
object KmzImport {
    private val placemark = Regex("<Placemark>(.*?)</Placemark>", RegexOption.DOT_MATCHES_ALL)

    fun parse(kml: String): ImportedTrip {
        val coords = Regex("<LineString>.*?<coordinates>(.*?)</coordinates>", RegexOption.DOT_MATCHES_ALL)
            .find(kml)?.groupValues?.get(1)?.trim()?.split(Regex("\\s+"))
            ?: error("ไม่พบเส้นทางใน KMZ")
        val now = System.currentTimeMillis()
        var total = 0.0
        var prev: DoubleArray? = null
        val points = coords.mapNotNull { c ->
            val v = c.split(',')
            if (v.size < 2) return@mapNotNull null
            val lon = v[0].toDouble(); val lat = v[1].toDouble()
            prev?.let { total += haversineMeters(it[0], it[1], lat, lon) }
            prev = doubleArrayOf(lat, lon)
            TrackPoint(lat, lon, 0f, now, total)
        }
        require(points.size >= 2) { "เส้นทางใน KMZ สั้นเกินไป" }

        val marks = placemark.findAll(kml).map { it.groupValues[1] }.toList()
        fun data(m: String, key: String) = Regex("<Data name=\"$key\"><value>(.*?)</value></Data>", RegexOption.DOT_MATCHES_ALL)
            .find(m)?.groupValues?.get(1)?.let { unescape(it) }
        fun latLon(m: String) = Regex("<Point><coordinates>([^,]+),([^,<]+)").find(m)!!.let { it.groupValues[2].toDouble() to it.groupValues[1].toDouble() }

        // ทิศ + กม.เริ่มต้น: หาจากหมุดแรกในโฟลเดอร์ "หลัก กม." (ชื่อ กม.X+YYY ตรงกับระยะ route ของจุดที่ใกล้ที่สุด)
        val direction = Regex("หลัก กม\\.[^<]*\\((LT|RT)\\)").find(kml)?.groupValues?.get(1) ?: "LT"
        val firstPin = marks.firstOrNull { !it.contains("<styleUrl>") && Regex("กม\\.(\\d+)\\+(\\d{3})").containsMatchIn(it) }
        val start = firstPin?.let {
            val (km, m) = Regex("กม\\.(\\d+)\\+(\\d{3})").find(it)!!.destructured
            val (lat, lon) = latLon(it)
            val shown = km.toInt() * 1000 + m.toInt()
            val r = nearestChainageMeters(points, lat, lon).toInt()
            if (direction == "LT") shown - r else shown + r
        } ?: 0

        val junctions = marks.filter { it.contains("#junction") }.mapIndexedNotNull { i, m ->
            val typeLabel = data(m, "junction_type") ?: return@mapIndexedNotNull null
            val (lat, lon) = latLon(m)
            JunctionPoint(
                id = i + 1L, latitude = lat, longitude = lon,
                type = JunctionType.values().firstOrNull { it.label() == typeLabel } ?: JunctionType.THREE_WAY,
                side = when (data(m, "branch_side")) { "left" -> JunctionSide.LEFT; "both" -> JunctionSide.BOTH; else -> JunctionSide.RIGHT },
                source = if (data(m, "source") == "osm") JunctionSource.OSM else JunctionSource.MANUAL,
                nearestChainageMeters = nearestChainageMeters(points, lat, lon),
                timestamp = now, note = data(m, "note").orEmpty()
            )
        }

        val maxChain = total.toInt()
        var cursor = 0
        val segments = marks.filter { it.contains("#segment") }.mapNotNull { m ->
            val attrs = data(m, "attributes").orEmpty()
            val len = data(m, "length_m")?.toIntOrNull() ?: return@mapNotNull null
            val (lat, lon) = latLon(m)
            val mid = nearestChainageMeters(points, lat, lon).toInt()
            RoadSegment(
                name = data(m, "road_segment").orEmpty(),
                startChainageMeters = (mid - len / 2).coerceAtLeast(0),
                endChainageMeters = (mid + len / 2).coerceAtMost(maxChain),
                lanes = Regex("(\\d+) เลน").find(attrs)?.groupValues?.get(1)?.toInt() ?: 2,
                laneWidthMeters = Regex("ต่อเลน ([\\d.]+)").find(attrs)?.groupValues?.get(1)?.toDouble(),
                widthMeters = Regex("กว้าง ([\\d.]+) ม\\.").find(attrs)?.groupValues?.get(1)?.toDouble(),
                shoulderMeters = Regex("ไหล่ทาง ([\\d.]+) ม").find(attrs)?.groupValues?.get(1)?.toDouble(),
                surface = SurfaceKind.all.firstOrNull { attrs.contains(SurfaceKind.label(it)) } ?: SurfaceKind.UNKNOWN,
                note = data(m, "note").orEmpty()
            )
        }.sortedBy { it.startChainageMeters }.map { s ->
            // ปัดรอยต่อช่วงติดกันให้ชิด/ขอบเส้นทางให้ตรง กันช่องว่างเล็ก ๆ จากการประมาณ
            val st = if (s.startChainageMeters - cursor in 0..30) cursor else s.startChainageMeters
            val en = if (maxChain - s.endChainageMeters in 0..30) maxChain else s.endChainageMeters
            cursor = en
            s.copy(startChainageMeters = st, endChainageMeters = en)
        }

        val name = Regex("<Document><name>(.*?)</name>").find(kml)?.groupValues?.get(1)?.let { unescape(it) }.orEmpty()
        val trip = TripEntity(
            name = name, startedAt = now, endedAt = now,
            netDistanceMeters = total, traveledDistanceMeters = total, durationMillis = 0,
            startChainageMeters = start.coerceAtLeast(0), chainageDirection = direction
        )
        return ImportedTrip(trip, points, junctions, segments)
    }

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}
