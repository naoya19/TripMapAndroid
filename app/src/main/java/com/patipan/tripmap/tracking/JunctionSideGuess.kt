package com.patipan.tripmap.tracking

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * เดาด้านของแขนแยกจากตำแหน่งที่ผู้ใช้แตะ เทียบทิศทางเดินทาง (ลำดับจุดใน [route])
 * แตะอยู่ฝั่งซ้ายของเส้นทาง → LEFT, ฝั่งขวา → RIGHT; แตะใกล้เส้นทางเกิน [minOffsetMeters] (บอกฝั่งไม่ได้) → null
 * shortcut: ใช้จุดที่ใกล้ที่สุดจุดเดียว ตรงโค้งหักศอกอาจเดาผิด — ปุ่มด้านข้างให้ผู้ใช้เลือกเองได้เสมอ
 */
fun guessJunctionSide(route: List<TrackPoint>, lat: Double, lon: Double, minOffsetMeters: Double = 6.0): JunctionSide? {
    if (route.size < 2) return null
    val i = route.indices.minByOrNull { haversineMeters(route[it].latitude, route[it].longitude, lat, lon) } ?: return null
    val a = route[if (i == route.lastIndex) i - 1 else i]
    val b = route[if (i == route.lastIndex) i else i + 1]
    val k = cos(Math.toRadians(lat))
    fun east(p: Double) = Math.toRadians(p) * 6_371_000.0 * k
    fun north(p: Double) = Math.toRadians(p) * 6_371_000.0
    val dirE = east(b.longitude - a.longitude); val dirN = north(b.latitude - a.latitude)
    val len = hypot(dirE, dirN)
    if (len < 0.5) return null
    val base = route[i]
    val pE = east(lon - base.longitude); val pN = north(lat - base.latitude)
    val cross = (dirE * pN - dirN * pE) / len // + = ซ้ายของทิศทางเดินทาง
    return when {
        abs(cross) < minOffsetMeters -> null
        cross > 0 -> JunctionSide.LEFT
        else -> JunctionSide.RIGHT
    }
}
