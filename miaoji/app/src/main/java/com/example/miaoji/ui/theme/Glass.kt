package com.example.miaoji.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

internal val ColorScheme.amountInk: Color
    get() = if (surface.luminance() > .5f) Color.Black else Color.White

internal const val GLASS_BLUR_DP = 26

internal class GlassTint(scheme: ColorScheme, blur: Boolean) {
    private val dark = scheme.amountInk == Color.White
    // Without system blur, even faint underlying glyphs compete with small labels.
    val surface = if (blur) scheme.surface.copy(alpha = if (dark) .96f else .94f) else scheme.surface
    val rim = Color.White.copy(alpha = if (dark) .20f else .55f)
}
