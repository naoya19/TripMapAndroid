package com.patipan.tripmap

import android.content.Context
import android.content.pm.PackageManager

/**
 * คีย์ Google Maps ที่ผู้ใช้กรอกในแอป (เก็บใน SharedPreferences) — ใช้แทนคีย์ที่ฝังตอน build
 * Maps SDK อ่านคีย์จาก metadata ของแอปตอนสร้างแผนที่ครั้งแรก เราจึงเขียนทับ metadata ใน Application.onCreate
 * shortcut: วิธีนี้ไม่ใช่ API ทางการ (บางเครื่องอาจไม่ได้ผล) และต้องปิด-เปิดแอปใหม่หลังเปลี่ยนคีย์
 */
object MapsKey {
    private const val PREFS = "maps_key"
    private const val NAME = "com.google.android.geo.API_KEY"

    fun get(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("key", "").orEmpty()

    // รับทุกรูปแบบ (AIza…, AQ.… ฯลฯ) — แค่กันช่องว่าง/คีย์สั้นผิดปกติ; Google ตรวจจริงตอนโหลดแผนที่
    fun looksValid(key: String) = Regex("[0-9A-Za-z._-]{20,}").matches(key.trim())

    fun save(context: Context, key: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("key", key.trim()).apply()
        apply(context)
    }

    fun apply(context: Context) {
        val key = get(context)
        if (key.isBlank()) return
        runCatching {
            // อินสแตนซ์ของแอปเอง และอินสแตนซ์ที่ PackageManager ส่งคืน (ที่ Maps SDK อ่าน) — เขียนทั้งคู่
            val own = context.applicationInfo
            if (own.metaData == null) own.metaData = android.os.Bundle()
            own.metaData.putString(NAME, key)
            val viaPm = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
            viaPm.metaData?.putString(NAME, key)
        }
    }
}
