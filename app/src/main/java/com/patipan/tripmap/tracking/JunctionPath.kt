package com.patipan.tripmap.tracking

/** เส้นทางแยกที่ผู้ใช้วาดตามแผนที่ เก็บเป็นข้อความ "lat,lon;lat,lon;…" (ใส่ในคอลัมน์เดียว ไม่ต้องมีตารางใหม่) */
fun encodePath(path: List<GeoPoint>): String? =
    path.takeIf { it.isNotEmpty() }?.joinToString(";") { "${it.lat},${it.lng}" }

fun decodePath(text: String?): List<GeoPoint> =
    text.orEmpty().split(';').mapNotNull { pair ->
        val v = pair.split(',')
        val lat = v.getOrNull(0)?.toDoubleOrNull()
        val lng = v.getOrNull(1)?.toDoubleOrNull()
        if (lat != null && lng != null) GeoPoint(lat, lng) else null
    }

/**
 * เส้นที่ผู้ใช้ลากวาดบนแผนที่ → เส้นตรงอัตโนมัติจากจุดแรกถึงจุดสุดท้ายที่ลาก (ตรงตามที่ลากเท่านั้น
 * ไม่ดึงเข้าถนนหลัก ไม่นับเป็นทางแยก). น้อยกว่า 2 จุดคืน null
 */
fun drawnLine(route: List<TrackPoint>, taps: List<GeoPoint>): JunctionPoint? {
    if (taps.size < 2 || route.size < 2) return null
    val start = taps.first(); val end = taps.last()
    if (haversineMeters(start.lat, start.lng, end.lat, end.lng) < 1.0) return null
    return JunctionPoint(
        id = System.nanoTime(),
        latitude = start.lat, longitude = start.lng,
        type = JunctionType.DRAWN, side = JunctionSide.BOTH, source = JunctionSource.MANUAL,
        nearestChainageMeters = nearestChainageMeters(route, start.lat, start.lng),
        path = listOf(start, end)
    )
}
