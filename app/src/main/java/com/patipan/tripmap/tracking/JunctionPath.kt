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

private const val SNAP_METERS = 30.0
private const val SNAP_EXTEND_METERS = 60.0

/**
 * ปลายเส้นที่ลากอยู่ใกล้ถนนหลัก (≤ 30 ม.) → ต่อเส้นไปตามทิศเดิมจนชนเส้นทางหลัก (ไม่เกิน 60 ม.);
 * ถ้าต่อแล้วไม่ชนก็ดึงเข้าจุดที่ใกล้ที่สุดบนถนนหลัก; ไกลกว่า 30 ม. ไม่แตะ
 */
private fun snapToRoute(route: List<TrackPoint>, end: GeoPoint, other: GeoPoint): GeoPoint {
    val kx = 111_320.0 * Math.cos(Math.toRadians(end.lat))
    fun x(lng: Double) = (lng - end.lng) * kx
    fun y(lat: Double) = (lat - end.lat) * 110_540.0
    val r = route.map { doubleArrayOf(x(it.longitude), y(it.latitude)) }
    var best = Double.MAX_VALUE; var fx = 0.0; var fy = 0.0
    for (i in 0 until r.size - 1) {
        val ax = r[i][0]; val ay = r[i][1]; val dx = r[i + 1][0] - ax; val dy = r[i + 1][1] - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 < 1e-12) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        val d = Math.hypot(ax + t * dx, ay + t * dy)
        if (d < best) { best = d; fx = ax + t * dx; fy = ay + t * dy }
    }
    if (best > SNAP_METERS) return end
    var tx = fx; var ty = fy
    val ux = -x(other.lng); val uy = -y(other.lat)           // ทิศจากจุดอีกด้านมาทางปลายนี้
    val ulen = Math.hypot(ux, uy)
    if (ulen > 1e-6) {
        val rx = ux / ulen * SNAP_EXTEND_METERS; val ry = uy / ulen * SNAP_EXTEND_METERS
        var bestT = Double.MAX_VALUE
        for (i in 0 until r.size - 1) {
            val cx = r[i][0]; val cy = r[i][1]; val sx = r[i + 1][0] - cx; val sy = r[i + 1][1] - cy
            val den = rx * sy - ry * sx
            if (Math.abs(den) < 1e-12) continue
            val t = (cx * sy - cy * sx) / den
            val u = (cx * ry - cy * rx) / den
            if (t in 0.0..1.0 && u in 0.0..1.0 && t < bestT) { bestT = t; tx = t * rx; ty = t * ry }
        }
    }
    return GeoPoint(end.lat + ty / 110_540.0, end.lng + tx / kx)
}

/**
 * เส้นที่ผู้ใช้ลากวาดบนแผนที่ → เส้นตรงอัตโนมัติจากจุดแรกถึงจุดสุดท้ายที่ลาก ไม่นับเป็นทางแยก
 * ปลายที่ลากเข้าใกล้ถนนหลัก (≤ 30 ม.) จะถูกต่อให้ถึงถนนหลักอัตโนมัติ ([snapToRoute]). น้อยกว่า 2 จุดคืน null
 */
fun drawnLine(route: List<TrackPoint>, taps: List<GeoPoint>): JunctionPoint? {
    if (taps.size < 2 || route.size < 2) return null
    val rawStart = taps.first(); val rawEnd = taps.last()
    val start = snapToRoute(route, rawStart, rawEnd)
    val end = snapToRoute(route, rawEnd, rawStart)
    if (haversineMeters(start.lat, start.lng, end.lat, end.lng) < 1.0) return null
    return JunctionPoint(
        id = System.nanoTime(),
        latitude = start.lat, longitude = start.lng,
        type = JunctionType.DRAWN, side = JunctionSide.BOTH, source = JunctionSource.MANUAL,
        nearestChainageMeters = nearestChainageMeters(route, start.lat, start.lng),
        path = listOf(start, end)
    )
}
