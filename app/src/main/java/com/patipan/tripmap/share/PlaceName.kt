package com.patipan.tripmap.share

import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val prefixes = listOf("จังหวัด", "อำเภอ", "เขต", "Province", "District", "Changwat", "Amphoe")

/** "จังหวัดนครปฐม" + "อำเภอพุทธมณฑล" → "นครปฐม พุทธมณฑล" (เอาแค่จังหวัดกับอำเภอ) */
internal fun placeLabel(province: String?, district: String?, locality: String? = null): String =
    listOf(province, district ?: locality).mapNotNull { raw ->
        var t = raw?.trim().orEmpty()
        prefixes.forEach { p -> if (t.startsWith(p, ignoreCase = true)) t = t.removePrefix(p).trim() else if (t.endsWith(p, ignoreCase = true)) t = t.dropLast(p.length).trim() }
        t.ifBlank { null }
    }.distinct().joinToString(" ")

/** ชื่อทริปเริ่มต้น: "นครปฐม พุทธมณฑล 2026-12-04 04.22"; null ถ้าหาชื่อสถานที่ไม่ได้ (ออฟไลน์ ฯลฯ) */
suspend fun defaultTripName(context: Context, lat: Double, lng: Double, startedAt: Long): String? {
    if (!Geocoder.isPresent()) return null
    val place = withTimeoutOrNull(6_000) {
        withContext(Dispatchers.IO) {
            runCatching {
                @Suppress("DEPRECATION")
                Geocoder(context, Locale("th", "TH")).getFromLocation(lat, lng, 1)?.firstOrNull()
            }.getOrNull()?.let { placeLabel(it.adminArea, it.subAdminArea, it.locality) }
        }
    }?.ifBlank { null } ?: return null
    return "$place ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date(startedAt))}"
}

/** ชื่อไฟล์ที่ปลอดภัย แต่คงตัวอักษรไทยไว้ */
fun safeFileName(name: String, fallback: String = "trip-route", max: Int = 60): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_', '.').take(max).ifBlank { fallback }
