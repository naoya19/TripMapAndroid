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

/** พิกัดเมตรท้องถิ่นรอบจุดอ้างอิง (พอสำหรับระยะไม่กี่กิโลเมตร) */
private class LocalXY(val lat0: Double, val lng0: Double) {
    private val kx = 111_320.0 * Math.cos(Math.toRadians(lat0))
    fun x(lng: Double) = (lng - lng0) * kx
    fun y(lat: Double) = (lat - lat0) * 110_540.0
    fun lat(y: Double) = lat0 + y / 110_540.0
    fun lng(x: Double) = lng0 + x / kx
}

/** (ระยะ, x, y) ของจุดบนเส้น [route] ที่ใกล้ (px,py) ที่สุด — วัดตามช่วงเส้น ไม่ใช่แค่จุดยอด */
private fun nearestOnRoute(route: List<DoubleArray>, px: Double, py: Double): Triple<Double, Double, Double> {
    var best = Triple(Double.MAX_VALUE, route[0][0], route[0][1])
    for (i in 0 until route.size - 1) {
        val ax = route[i][0]; val ay = route[i][1]; val dx = route[i + 1][0] - ax; val dy = route[i + 1][1] - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 < 1e-12) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        val x = ax + t * dx; val y = ay + t * dy
        val d = Math.hypot(px - x, py - y)
        if (d < best.first) best = Triple(d, x, y)
    }
    return best
}

/** จุดตัดแรกของช่วง a→b กับเส้น [route]; null ถ้าไม่ตัด */
private fun firstCrossing(route: List<DoubleArray>, a: DoubleArray, b: DoubleArray): DoubleArray? {
    var best: DoubleArray? = null; var bestT = Double.MAX_VALUE
    for (i in 0 until route.size - 1) {
        val c = route[i]; val d = route[i + 1]
        val rx = b[0] - a[0]; val ry = b[1] - a[1]; val sx = d[0] - c[0]; val sy = d[1] - c[1]
        val den = rx * sy - ry * sx
        if (Math.abs(den) < 1e-12) continue
        val t = ((c[0] - a[0]) * sy - (c[1] - a[1]) * sx) / den
        val u = ((c[0] - a[0]) * ry - (c[1] - a[1]) * rx) / den
        if (t in 0.0..1.0 && u in 0.0..1.0 && t < bestT) { bestT = t; best = doubleArrayOf(a[0] + t * rx, a[1] + t * ry) }
    }
    return best
}

/** Douglas–Peucker: ลดจุดของเส้นที่ลากด้วยนิ้ว (หลายร้อยจุด) โดยคงรูปทรง; ปลายทั้งสองคงไว้ */
private fun simplify(pts: List<DoubleArray>, tolerance: Double): List<DoubleArray> {
    if (pts.size < 3) return pts
    val keep = BooleanArray(pts.size).also { it[0] = true; it[pts.lastIndex] = true }
    fun rec(lo: Int, hi: Int) {
        var maxD = 0.0; var idx = -1
        for (i in lo + 1 until hi) {
            val d = nearestOnRoute(listOf(pts[lo], pts[hi]), pts[i][0], pts[i][1]).first
            if (d > maxD) { maxD = d; idx = i }
        }
        if (idx >= 0 && maxD > tolerance) { keep[idx] = true; rec(lo, idx); rec(idx, hi) }
    }
    rec(0, pts.lastIndex)
    return pts.filterIndexed { i, _ -> keep[i] }
}

/**
 * สร้างจุดทางแยกจากเส้นที่ผู้ใช้วาดตามแผนที่ ([taps] จุดแรกอยู่ที่ถนนหลัก; ลากนิ้วได้หลายร้อยจุด)
 * - จุดแรกถูกดึงเข้าเส้นทางหลักถ้าห่างไม่เกิน 30 ม.
 * - ถ้าเส้นออกห่างถนนหลัก ≥ 20 ม. แล้ววนกลับมาชน (ตัด หรือเข้าใกล้ ≤ 8 ม.) จะตัดเส้นที่จุดชนและดึงปลายเข้าเส้นทางหลักพอดี
 *   = จุดเชื่อม (DXF ถือปลายนั้นเป็นทางแยกอีกจุด ไม่ปิดฝาปลายถนน)
 * - ลดจำนวนจุดด้วย Douglas–Peucker (1.5 ม.)
 * ด้านซ้าย/ขวาดูจากจุดที่ไกลถนนหลักที่สุด; น้อยกว่า 2 จุดคืน null
 */
fun branchJunction(route: List<TrackPoint>, taps: List<GeoPoint>): JunctionPoint? {
    if (taps.size < 2 || route.size < 2) return null
    val first = taps.first()
    val nearest = route.minByOrNull { haversineMeters(it.latitude, it.longitude, first.lat, first.lng) } ?: return null
    val start = if (haversineMeters(nearest.latitude, nearest.longitude, first.lat, first.lng) <= 30.0)
        GeoPoint(nearest.latitude, nearest.longitude) else first

    val local = LocalXY(start.lat, start.lng)
    val r = route.map { doubleArrayOf(local.x(it.longitude), local.y(it.latitude)) }
    val body = taps.drop(1).map { doubleArrayOf(local.x(it.lng), local.y(it.lat)) }

    var away = false
    var prev = doubleArrayOf(0.0, 0.0)
    var hitIndex = -1
    var hit: DoubleArray? = null
    for (i in body.indices) {
        val p = body[i]
        val (d, nx, ny) = nearestOnRoute(r, p[0], p[1])
        if (away) {
            val crossing = firstCrossing(r, prev, p)
            if (crossing != null) { hitIndex = i; hit = crossing; break }
            if (d <= 8.0) { hitIndex = i; hit = doubleArrayOf(nx, ny); break }
        } else if (d >= 20.0) away = true
        prev = p
    }
    val drawn = if (hit != null) body.take(hitIndex) + listOf(hit) else body
    val pathXy = simplify(listOf(doubleArrayOf(0.0, 0.0)) + drawn, 1.5)
    val path = listOf(start) + pathXy.drop(1).map { GeoPoint(local.lat(it[1]), local.lng(it[0])) }

    val farthest = pathXy.maxByOrNull { nearestOnRoute(r, it[0], it[1]).first } ?: pathXy.last()
    return JunctionPoint(
        id = System.nanoTime(),
        latitude = start.lat, longitude = start.lng,
        type = JunctionType.THREE_WAY,
        side = guessJunctionSide(route, local.lat(farthest[1]), local.lng(farthest[0]), minOffsetMeters = 0.0) ?: JunctionSide.RIGHT,
        source = JunctionSource.MANUAL,
        nearestChainageMeters = nearestChainageMeters(route, start.lat, start.lng),
        path = path
    )
}
