package com.patipan.tripmap.update

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** เช็คเวอร์ชันใหม่จาก GitHub Releases (CI สร้าง tag `build-<versionCode>` พร้อมไฟล์ APK ทุกครั้งที่ build) */
object UpdateChecker {
    private const val API = "https://api.github.com/repos/naoya19/TripMapAndroid/releases/latest"

    data class Update(val build: Long, val apkUrl: String)
    enum class Result { NEW, LATEST, ERROR }

    private val _update = MutableStateFlow<Update?>(null)
    val update: StateFlow<Update?> = _update

    fun installedBuild(context: Context): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    /** "build-131" → 131; รูปแบบอื่น → null */
    fun parseBuild(tag: String?): Long? = tag?.removePrefix("build-")?.toLongOrNull()

    suspend fun check(context: Context): Result = withContext(Dispatchers.IO) {
        try {
            val mine = installedBuild(context)
            val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000; readTimeout = 6_000
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val body = try { conn.inputStream.bufferedReader().use { it.readText() } } finally { conn.disconnect() }
            val rel = JSONObject(body)
            val build = parseBuild(rel.optString("tag_name")) ?: return@withContext Result.ERROR
            val assets = rel.optJSONArray("assets")
            var apk: String? = null
            if (assets != null) for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) { apk = a.optString("browser_download_url"); break }
            }
            if (build > mine && apk != null) { _update.value = Update(build, apk); Result.NEW }
            else { _update.value = null; Result.LATEST }
        } catch (_: Exception) { Result.ERROR }
    }
}
