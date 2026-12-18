package com.example.miaoji.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.SharedPreferences
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.example.miaoji.R
import com.example.miaoji.ui.hostActivity

enum class Palette(val label: String, val artwork: Int, val ink: Color, val caption: Color, val receipt: Color) {
    CLEAR("清透白", R.drawable.month_ice, Color(0xFF122D59), Color(0xFF455F86), Color(0xFF17396B)),
    PINK("樱花粉", R.drawable.month_rose, Color(0xFF612A40), Color(0xFF835262), Color(0xFF753449)),
    MINT("薄荷夜", R.drawable.month_hill, Color(0xFFF4FFF9), Color(0xFFD1EEEA), Color(0xFF134945)),
    BUTTER("奶油布丁", R.drawable.month_butter, Color(0xFF50331E), Color(0xFF805932), Color(0xFF744020)),
    ORBIT("星夜紫", R.drawable.month_orbit, Color.White, Color(0xFFD8DCFF), Color(0xFF302D59))
}
enum class Night(val label: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色") }
internal val LocalPalette = staticCompositionLocalOf { Palette.CLEAR }

internal val SharedPreferences.bookPalette: Palette
    get() {
        val saved = getString("palette", null)
        return Palette.entries.firstOrNull { it.name == saved } ?: Palette.CLEAR
    }
internal val SharedPreferences.bookNight get() = Night.valueOf(getString("night", Night.SYSTEM.name)!!)
internal val mintTheme: Boolean @Composable get() = LocalPalette.current == Palette.MINT

internal fun Palette.isDark(night: Night, systemDark: Boolean) =
    this == Palette.MINT || night == Night.DARK || night == Night.SYSTEM && systemDark

internal fun Palette.colors(dark: Boolean) = when (this) {
    Palette.MINT -> darkColorScheme().copy(
        background = Color(0xFF090C0F), onBackground = Color(0xFFF1F7F5),
        surface = Color(0xFF12191B), onSurface = Color(0xFFF1F7F5),
        primary = Color(0xFF74DEBD), onPrimary = Color(0xFF06231D),
        primaryContainer = Color(0xFF19352F), onPrimaryContainer = Color(0xFFACF2DC),
        onSurfaceVariant = Color(0xFFA0AEAF), outline = Color(0xFF708482), outlineVariant = Color(0xFF263234)
    )
    else -> {
        fun tone(blue: Long, pink: Long, butter: Long, orbit: Long) = Color(when (this) {
            Palette.BUTTER -> butter
            Palette.ORBIT -> orbit
            Palette.PINK -> pink
            else -> blue
        })
        val paper = if (dark) tone(0xFF101217, 0xFF171216, 0xFF1C1712, 0xFF111122)
            else tone(0xFFF3F4F8, 0xFFF8F3F6, 0xFFFFF8ED, 0xFFF3F2FC)
        val panel = if (dark) tone(0xFF1D2028, 0xFF271F26, 0xFF30251C, 0xFF20213A)
            else tone(0xFFFBFDFF, 0xFFFFFAFC, 0xFFFFFDFA, 0xFFFBFAFF)
        val ink = if (dark) tone(0xFFF5F6FA, 0xFFFAF1F6, 0xFFFFF2E2, 0xFFF4F3FF)
            else tone(0xFF151923, 0xFF261B23, 0xFF412C1E, 0xFF22213B)
        val muted = if (dark) tone(0xFFB1B7C5, 0xFFC6B4C1, 0xFFD5BCAB, 0xFFBCBDDB)
            else tone(0xFF626978, 0xFF746570, 0xFF775D49, 0xFF646483)
        val accent = if (dark) tone(0xFF93BAFF, 0xFFFFA9C7, 0xFFFFC477, 0xFFC0B5FF)
            else tone(0xFF165AD0, 0xFFA93262, 0xFF98521C, 0xFF5D4CC1)
        val soft = if (dark) tone(0xFF253752, 0xFF462D3C, 0xFF52361F, 0xFF363360)
            else tone(0xFFE8EFFD, 0xFFF8E6ED, 0xFFFFEBCD, 0xFFE9E5FF)
        val line = if (dark) tone(0xFF373B46, 0xFF403640, 0xFF4B392E, 0xFF3A3953)
            else tone(0xFFE1E4EA, 0xFFE8DFE5, 0xFFEBE0D3, 0xFFE0DDF2)
        (if (dark) darkColorScheme() else lightColorScheme()).copy(
            primary = accent, onPrimary = if (dark) paper else Color.White,
            primaryContainer = soft, onPrimaryContainer = ink, background = paper, onBackground = ink,
            onSurface = ink, surface = panel, onSurfaceVariant = muted, outline = muted, outlineVariant = line)
    }
}.run {
    copy(secondary = primary, onSecondary = onPrimary, secondaryContainer = primaryContainer,
        onSecondaryContainer = onPrimaryContainer, surfaceVariant = primaryContainer,
        surfaceContainer = surface, surfaceContainerHigh = surface, surfaceContainerLow = background,
        surfaceContainerLowest = surface, surfaceContainerHighest = primaryContainer, surfaceTint = primary)
}

@Composable
fun MiaojiTheme(palette: Palette, night: Night, content: @Composable () -> Unit) {
    val dark = palette.isDark(night, isSystemInDarkTheme())
    val scheme = androidx.compose.runtime.remember(palette, dark) { palette.colors(dark) }
    val view = LocalView.current
    SideEffect {
        view.context.hostActivity()?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = Typography,
            shapes = Shapes(extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(13.dp),
                medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp)),
            content = content)
    }
}
