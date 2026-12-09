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
 * สร้างจุดทางแยกจากจุดที่ผู้ใช้แตะตามแนวถนนที่แยกออกไป ([taps] จุดแรกอยู่ที่ถนนหลัก)
 * จุดแรกจะถูกดึงเข้าหาเส้นทางหลักถ้าห่างไม่เกิน 30 ม. เพื่อให้เส้นแยกต่อกับถนนหลักพอดี
 * ด้านซ้าย/ขวาดูจากปลายทางของเส้นแยกเทียบทิศทางเดินทาง; น้อยกว่า 2 จุดคืน null
 */
fun branchJunction(route: List<TrackPoint>, taps: List<GeoPoint>): JunctionPoint? {
    if (taps.size < 2 || route.size < 2) return null
    val first = taps.first()
    val nearest = route.minByOrNull { haversineMeters(it.latitude, it.longitude, first.lat, first.lng) } ?: return null
    val start = if (haversineMeters(nearest.latitude, nearest.longitude, first.lat, first.lng) <= 30.0)
        GeoPoint(nearest.latitude, nearest.longitude) else first
    val end = taps.last()
    return JunctionPoint(
        id = System.nanoTime(),
        latitude = start.lat, longitude = start.lng,
        type = JunctionType.THREE_WAY,
        side = guessJunctionSide(route, end.lat, end.lng, minOffsetMeters = 0.0) ?: JunctionSide.RIGHT,
        source = JunctionSource.MANUAL,
        nearestChainageMeters = nearestChainageMeters(route, start.lat, start.lng),
        path = listOf(start) + taps.drop(1)
    )
}
