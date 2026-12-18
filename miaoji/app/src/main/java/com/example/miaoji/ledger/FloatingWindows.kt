package com.example.miaoji.ledger

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.content.res.ColorStateList
import kotlin.math.min
import androidx.compose.ui.graphics.toArgb
import com.example.miaoji.ui.theme.*

@Suppress("DEPRECATION")
internal val overlayType get() = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE

internal enum class NoticeKind { READING, SAVED, ALREADY, REVIEW, UNAVAILABLE, ERROR }

internal class FloatingWindows(private val context: Context, manual: () -> Unit = {}, onTap: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val dock = FloatingShortcut(context, onTap, manual = manual)
    private var banner: GlassDialog? = null
    private val removeBanner = Runnable { hideBanner() }
    private val appearance = context.getSharedPreferences("book_appearance", Context.MODE_PRIVATE)

    private fun newBanner() = GlassDialog(context).apply {
        requireNotNull(window).apply {
            addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
            setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            attributes = attributes.apply {
                title = "喵计记账反馈"
                y = context.dp(18)
                width = min(context.dp(324), (context.resources.displayMetrics.widthPixels - context.dp(24)).coerceAtLeast(1))
                height = WindowManager.LayoutParams.WRAP_CONTENT
            }
        }
    }

    fun shortcut(visible: Boolean) { if (visible) dock.show() else dock.hide() }

    fun configurationChanged() {
        dock.refresh()
        hideBanner()
    }

    fun notice(kind: NoticeKind, title: String, detail: String = "", onReview: (() -> Unit)? = null) {
        // Keep the system window attached between "reading" and the committed result.
        // This also avoids briefly returning focus to another overlay on rapid callbacks.
        val dialog = banner ?: newBanner()
        val window = requireNotNull(dialog.window)
        handler.removeCallbacks(removeBanner)
        val palette = appearance.bookPalette
        val systemDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val dark = palette.isDark(appearance.bookNight, systemDark)
        val colors = palette.colors(dark)
        dialog.paintGlass = { blur ->
            val glass = GlassTint(colors, blur)
            window.setBackgroundDrawable(GradientDrawable().apply {
                setColor(glass.surface.toArgb())
                cornerRadius = context.dp(22).toFloat()
                setStroke(context.dp(1), glass.rim.toArgb())
            })
        }
        window.setFlags(if (onReview == null) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        fun tone(light: String, night: String) = Color.parseColor(if (dark) night else light)
        val accent = when (kind) {
            NoticeKind.SAVED -> tone("#426F60", "#A4D3BB")
            NoticeKind.REVIEW -> tone("#8B5C32", "#E6BE8D")
            NoticeKind.ERROR -> tone("#9C4654", "#E9A5AF")
            NoticeKind.UNAVAILABLE -> tone("#6A6278", "#C4B9D2")
            else -> colors.primary.toArgb()
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(14), context.dp(12), context.dp(16), context.dp(12))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = listOf("喵计", title, detail).filter(String::isNotBlank).joinToString("，")
            if (onReview != null) setOnClickListener { hideBanner(); onReview() }
        }
        val icon = ImageView(context).apply {
            if (Build.VERSION.SDK_INT >= 29) isForceDarkAllowed = false
            setImageResource(context.applicationInfo.icon)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        card.addView(icon, LinearLayout.LayoutParams(context.dp(42), context.dp(42)))
        val textGroup = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        card.addView(textGroup, LinearLayout.LayoutParams(0, -2, 1f).apply {
            marginStart = context.dp(10)
            marginEnd = context.dp(10)
        })
        textGroup.addView(TextView(context).apply {
            text = title
            textSize = 17f
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            setTextColor(colors.onSurface.toArgb())
        })
        if (detail.isNotBlank()) textGroup.addView(TextView(context).apply {
            text = detail
            textSize = 13f
            setPadding(0, context.dp(3), 0, 0)
            setTextColor(colors.onSurface.toArgb())
        })
        val indicator = if (kind == NoticeKind.READING) ProgressBar(context, null, android.R.attr.progressBarStyleSmall).apply {
            indeterminateTintList = ColorStateList.valueOf(accent)
        } else StatusMark(context, kind, accent)
        indicator.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        card.addView(indicator, LinearLayout.LayoutParams(context.dp(26), context.dp(26)))
        dialog.setContentView(card)
        if (banner == null) {
            dialog.show()
            banner = dialog
        }
        val timeout = if (onReview == null) 4200 else 8500
        val effective = if (Build.VERSION.SDK_INT >= 29) {
            val contentFlags = AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_ICONS or
                (if (onReview != null) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0)
            context.getSystemService(AccessibilityManager::class.java).getRecommendedTimeoutMillis(timeout, contentFlags)
        } else timeout
        if (kind != NoticeKind.READING) handler.postDelayed(removeBanner, effective.toLong())
        else handler.postDelayed(removeBanner, maxOf(effective.toLong(), 12_000L))
    }

    fun notice(message: String, onReview: (() -> Unit)? = null) =
        notice(if (onReview == null) NoticeKind.UNAVAILABLE else NoticeKind.REVIEW, message, onReview = onReview)

    fun hideBanner() {
        handler.removeCallbacks(removeBanner)
        banner?.dismiss()
        banner = null
    }
    fun clear() { hideBanner(); shortcut(false) }
}

private class StatusMark(context: Context, private val kind: NoticeKind, private val accent: Int) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val check = Path().apply { moveTo(6.7f, 12f); lineTo(10.1f, 15.5f); lineTo(17.4f, 8.3f) }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.scale(width / 24f, height / 24f)
        ink.color = accent
        ink.alpha = 27
        ink.style = Paint.Style.FILL
        canvas.drawCircle(12f, 12f, 12f, ink)
        ink.alpha = 255
        ink.style = Paint.Style.STROKE
        when (kind) {
            NoticeKind.SAVED -> canvas.drawPath(check, ink)
            NoticeKind.ALREADY -> {
                canvas.drawRoundRect(9f, 9f, 17f, 18f, 1.4f, 1.4f, ink)
                canvas.drawLine(7f, 6f, 14f, 6f, ink)
                canvas.drawLine(6f, 7f, 6f, 14f, ink)
            }
            else -> {
                canvas.drawLine(12f, 6.5f, 12f, 12.8f, ink)
                canvas.drawPoint(12f, 16.7f, ink)
            }
        }
        canvas.restore()
    }
}
