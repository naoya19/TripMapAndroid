package com.patipan.tripmap.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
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
    // ไอคอนแถบแจ้งเตือน/แถบนำทางของระบบ: โหมดมืด = สีขาว, โหมดสว่าง = สีเข้ม
    val view = LocalView.current
    SideEffect {
        var c = view.context
        while (c is ContextWrapper && c !is Activity) c = c.baseContext
        (c as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalDarkMode provides dark, LocalToggleDarkMode provides onToggleDark) {
        MaterialTheme(colorScheme = if (dark) darkColors else lightColors, typography = Typography(), content = content)
    }
}
