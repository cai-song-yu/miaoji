package com.example.miaoji.ledger

import android.app.Dialog
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Window
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import com.example.miaoji.R
import com.example.miaoji.ui.theme.GLASS_BLUR_DP
import java.util.function.Consumer

/** Frost just the rounded background. Never dim or blur the rest of the payment screen. */
internal open class GlassDialog(context: Context) : Dialog(context, R.style.Theme_Miaoji_GlassOverlay) {
    private var stopGlass: (() -> Unit)? = null
    private var blurred = false
    var paintGlass: (Boolean) -> Unit = {}
        set(value) {
            field = value
            value(blurred)
        }

    init {
        setCancelable(false)
        requireNotNull(window).apply {
            setType(overlayType)
            setFormat(PixelFormat.TRANSLUCENT)
            addFlags(LayoutParams.FLAG_SECURE or LayoutParams.FLAG_HARDWARE_ACCELERATED)
            clearFlags(LayoutParams.FLAG_DIM_BEHIND)
            decorView // Apply the theme before callers set bounds and rounded backgrounds.
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        stopGlass = requireNotNull(window).observeGlass { blurred = it; paintGlass(it) }
    }

    override fun onDetachedFromWindow() {
        stopGlass?.invoke()
        stopGlass = null
        super.onDetachedFromWindow()
    }
}

internal fun Window.observeGlass(paint: (Boolean) -> Unit): () -> Unit {
    if (Build.VERSION.SDK_INT < 31 || !decorView.isHardwareAccelerated) return {}
    val manager = context.getSystemService(WindowManager::class.java)
    val listener = Consumer<Boolean> { enabled -> if (decorView.isAttachedToWindow) paint(enabled) }
    setBackgroundBlurRadius(context.dp(GLASS_BLUR_DP))
    paint(manager.isCrossWindowBlurEnabled)
    manager.addCrossWindowBlurEnabledListener(listener)
    return { manager.removeCrossWindowBlurEnabledListener(listener) }
}
