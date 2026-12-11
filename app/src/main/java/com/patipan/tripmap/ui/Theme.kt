package com.patipan.tripmap.ui

import android.content.Context
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

private val lightColors = lightColorScheme(
    primary = Color(0xFF2783DE), onPrimary = Color.White,
    primaryContainer = Color(0xFFE5F2FC), onPrimaryContainer = Color(0xFF185D9D),
    background = Color.White, surface = Color.White,
    onSurface = Color(0xFF2C2C2B), onSurfaceVariant = Color(0xFF4A4A4F), outline = Color(0xFFE6E5E3)
)

private val darkColors = darkColorScheme(
    primary = Color(0xFF6DB3F2), onPrimary = Color(0xFF00315A),
    primaryContainer = Color(0xFF1F4A75), onPrimaryContainer = Color(0xFFD3E8FC),
    background = Color(0xFF121416), surface = Color(0xFF1B1D20),
    onBackground = Color(0xFFE6E6E6), onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF2A2D31), onSurfaceVariant = Color(0xFFC4C7CC), outline = Color(0xFF44474C)
)

val LocalDarkMode = compositionLocalOf { false }
val LocalToggleDarkMode = compositionLocalOf<() -> Unit> { {} }

/** จำโหมดมืด/สว่างที่เลือกไว้ข้ามการเปิดแอป */
object ThemePrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("tripmap_ui", Context.MODE_PRIVATE)
    fun isDark(c: Context) = prefs(c).getBoolean("dark", false)
    fun setDark(c: Context, v: Boolean) = prefs(c).edit().putBoolean("dark", v).apply()
}

@Composable fun TripMapTheme(dark: Boolean = false, onToggleDark: () -> Unit = {}, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDarkMode provides dark, LocalToggleDarkMode provides onToggleDark) {
        MaterialTheme(colorScheme = if (dark) darkColors else lightColors, typography = Typography(), content = content)
    }
}

/** สไตล์แผนที่ Google โทนกลางคืนสีน้ำเงินเข้ม (คล้ายแผนที่ Google ตอนนำทางกลางคืน) */
const val DARK_MAP_STYLE = """[
{"elementType":"geometry","stylers":[{"color":"#1d2c4d"}]},
{"elementType":"labels.text.fill","stylers":[{"color":"#8ec3b9"}]},
{"elementType":"labels.text.stroke","stylers":[{"color":"#1a3646"}]},
{"featureType":"administrative.country","elementType":"geometry.stroke","stylers":[{"color":"#4b6878"}]},
{"featureType":"administrative.land_parcel","elementType":"labels.text.fill","stylers":[{"color":"#64779e"}]},
{"featureType":"administrative.province","elementType":"geometry.stroke","stylers":[{"color":"#4b6878"}]},
{"featureType":"landscape.man_made","elementType":"geometry.stroke","stylers":[{"color":"#334e87"}]},
{"featureType":"landscape.natural","elementType":"geometry","stylers":[{"color":"#023e58"}]},
{"featureType":"poi","elementType":"geometry","stylers":[{"color":"#283d6a"}]},
{"featureType":"poi","elementType":"labels.text.fill","stylers":[{"color":"#6f9ba5"}]},
{"featureType":"poi","elementType":"labels.text.stroke","stylers":[{"color":"#1d2c4d"}]},
{"featureType":"poi.park","elementType":"geometry.fill","stylers":[{"color":"#023e58"}]},
{"featureType":"poi.park","elementType":"labels.text.fill","stylers":[{"color":"#3C7680"}]},
{"featureType":"road","elementType":"geometry","stylers":[{"color":"#304a7d"}]},
{"featureType":"road","elementType":"labels.text.fill","stylers":[{"color":"#98a5be"}]},
{"featureType":"road","elementType":"labels.text.stroke","stylers":[{"color":"#1d2c4d"}]},
{"featureType":"road.highway","elementType":"geometry","stylers":[{"color":"#2c6675"}]},
{"featureType":"road.highway","elementType":"geometry.stroke","stylers":[{"color":"#255763"}]},
{"featureType":"road.highway","elementType":"labels.text.fill","stylers":[{"color":"#b0d5ce"}]},
{"featureType":"road.highway","elementType":"labels.text.stroke","stylers":[{"color":"#023e58"}]},
{"featureType":"transit","elementType":"labels.text.fill","stylers":[{"color":"#98a5be"}]},
{"featureType":"transit","elementType":"labels.text.stroke","stylers":[{"color":"#1d2c4d"}]},
{"featureType":"transit.line","elementType":"geometry.fill","stylers":[{"color":"#283d6a"}]},
{"featureType":"transit.station","elementType":"geometry","stylers":[{"color":"#3a4762"}]},
{"featureType":"water","elementType":"geometry","stylers":[{"color":"#0e1626"}]},
{"featureType":"water","elementType":"labels.text.fill","stylers":[{"color":"#4e6d70"}]}
]"""
