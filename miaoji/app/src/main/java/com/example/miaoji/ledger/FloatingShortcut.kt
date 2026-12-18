package com.example.miaoji.ledger

import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.view.ViewCompat
import kotlin.math.abs
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
internal class FloatingShortcut(
    private val context: Context, private val readBill: () -> Unit,
    private val prefs: SharedPreferences = context.getSharedPreferences("floating_position", Context.MODE_PRIVATE),
    private val manual: () -> Unit = readBill
) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private val displays = context.getSystemService(DisplayManager::class.java)
    private var lastRotation = -1
    private var lastSpace = Point()
    private val fitDisplay = Runnable { button?.let(::render) }
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) {
            val display = button?.display ?: return
            if (id == display.displayId && (display.rotation != lastRotation || usableSize() != lastSpace)) refresh()
        }
    }
    private var docked = prefs.getBoolean("docked", false)
    private var onLeft = prefs.getBoolean("left", false)
    private var vertical = prefs.getFloat("height", .42f).coerceIn(0f, 1f)
    // Older versions only saved a side and a height. Start a full icon just inside that side.
    private var horizontal = prefs.getFloat("horizontal", -1f)
    private var button: ImageButton? = null
    private val layout = WindowManager.LayoutParams(0, 0, overlayType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        title = "喵计快捷记账"
        if (Build.VERSION.SDK_INT >= 28) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun usableSize(): Point {
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
            // A service's window configuration may still describe the previous rotation.
            // This overlay is attached to the display, independently of the foreground activity.
            val real = Point().also { wm.defaultDisplay.getRealSize(it) }
            return Point(real.x - bars.left - bars.right, real.y - bars.top - bars.bottom)
        }
        return Point().also { size ->
            wm.defaultDisplay.getSize(size)
            val frame = Rect()
            button?.takeIf { it.isAttachedToWindow }?.getWindowVisibleDisplayFrame(frame)
            if (!frame.isEmpty && frame.height() <= size.y) size.y = frame.height()
        }
    }

    fun show() {
        if (button != null) return
        val view = ImageButton(context).apply {
            setPadding(0, 0, 0, 0)
            background = null
            scaleType = ImageView.ScaleType.FIT_XY
            imageTintList = null
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            if (Build.VERSION.SDK_INT >= 29) isForceDarkAllowed = false
            setOnClickListener { if (docked) setDocked(false, onLeft) else readBill() }
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (Build.VERSION.SDK_INT >= 29) v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
            }
        }
        bindDrag(view)
        button = view
        render(view)
        try { wm.addView(view, layout) }
        catch (error: RuntimeException) { button = null; throw error }
        displays.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
    }

    private fun render(view: ImageButton) {
        layout.width = context.dp(if (docked) 26 else 52)
        layout.height = context.dp(if (docked) 56 else 52)
        val size = usableSize()
        lastSpace = size
        lastRotation = wm.defaultDisplay.rotation
        val maxX = (size.x - layout.width).coerceAtLeast(0)
        val maxY = (size.y - layout.height).coerceAtLeast(0)
        val inset = context.dp(16).coerceAtMost(maxX / 2)
        layout.x = when {
            docked -> if (onLeft) 0 else maxX
            horizontal in 0f..1f -> (maxX * horizontal).roundToInt()
            onLeft -> inset
            else -> maxX - inset
        }
        layout.y = (maxY * vertical).roundToInt()
        avoidCutout(maxY)
        if (docked) {
            val line = GradientDrawable().apply {
                setColor(context.getColor(com.example.miaoji.R.color.brand_ink))
                setStroke(context.dp(1), Color.rgb(231, 237, 247))
                cornerRadius = context.dp(4).toFloat()
            }
            val bar = LayerDrawable(arrayOf(line)).apply {
                setLayerSize(0, context.dp(6), context.dp(38))
                setLayerGravity(0, Gravity.CENTER_VERTICAL or if (onLeft) Gravity.LEFT else Gravity.RIGHT)
                val gap = context.dp(1)
                setLayerInset(0, gap, 0, gap, 0)
            }
            view.setImageDrawable(bar)
            view.contentDescription = "展开喵计浮窗"
        } else {
            view.setImageResource(context.applicationInfo.icon)
            view.contentDescription = "喵计，单击识别账单，双击或长按一秒手动记账，可拖动"
        }
        if (view.isAttachedToWindow) wm.updateViewLayout(view, layout)
    }

    private fun avoidCutout(maxY: Int) {
        if (Build.VERSION.SDK_INT < 28) return
        val viewInsets = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.windowInsets
            else button?.rootWindowInsets ?: return
        val cutout = viewInsets.displayCutout ?: return
        val top: Int
        val start: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = viewInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
            top = bars.top
            start = bars.left
        } else {
            top = viewInsets.stableInsetTop
            start = viewInsets.stableInsetLeft
        }
        val world = Rect(layout.x + start, layout.y + top, layout.x + start + layout.width, layout.y + top + layout.height)
        for (obstacle in cutout.boundingRects) {
            if (Rect.intersects(world, obstacle)) {
                val above = obstacle.top - top - layout.height
                val below = obstacle.bottom - top
                layout.y = if (above >= 0 && (below > maxY || layout.y - above < below - layout.y)) above
                    else below.coerceIn(0, maxY)
                world.offsetTo(world.left, layout.y + top)
            }
        }
    }

    private fun persist() {
        prefs.edit().putBoolean("docked", docked).putBoolean("left", onLeft)
            .putFloat("height", vertical).putFloat("horizontal", horizontal).apply()
    }

    private fun setDocked(next: Boolean, side: Boolean) {
        val view = button ?: return
        presses.cancel()
        onLeft = side
        docked = next
        horizontal = -1f
        render(view)
        persist()
        view.animate().cancel()
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = .66f
        view.animate().alpha(1f).setDuration(130).start()
    }

    private val presses = ShortcutPress({ button?.performClick() }) {
        button?.apply {
            pressFeedback(false)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        manual()
    }

    private fun View.pressFeedback(down: Boolean) {
        isPressed = down
        if (!docked) {
            val scale = if (down) .91f else 1f
            animate().scaleX(scale).scaleY(scale).setDuration(if (down) 80 else 130).start()
        }
    }

    private fun bindDrag(view: ImageButton) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downX = 0f
        var downY = 0f
        var maxX = 0
        var maxY = 0
        var dragged = false
        var cancelled = false
        fun abort() {
            cancelled = true
            presses.cancel()
            view.pressFeedback(false)
            layout.x = startX
            layout.y = startY
            wm.updateViewLayout(view, layout)
        }
        fun move(event: MotionEvent) {
            val dx = event.rawX - downX
            val dy = event.rawY - downY
            if (!dragged && (abs(dx) > slop || abs(dy) > slop)) {
                presses.cancel()
                dragged = true
                view.pressFeedback(false)
            }
            if (dragged) {
                if (!docked) layout.x = (startX + dx.roundToInt()).coerceIn(0, maxX)
                layout.y = (startY + dy.roundToInt()).coerceIn(0, maxY)
                wm.updateViewLayout(view, layout)
            }
        }
        view.setOnTouchListener { _, event ->
            if (cancelled && event.actionMasked != MotionEvent.ACTION_DOWN) return@setOnTouchListener true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val size = usableSize()
                    maxX = (size.x - layout.width).coerceAtLeast(0)
                    maxY = (size.y - layout.height).coerceAtLeast(0)
                    startX = layout.x; startY = layout.y
                    downX = event.rawX; downY = event.rawY
                    dragged = false
                    cancelled = false
                    if (!docked) presses.down()
                    view.pressFeedback(true)
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> abort()
                MotionEvent.ACTION_MOVE -> if (docked || dragged || presses.tracking) move(event)
                MotionEvent.ACTION_UP -> {
                    if (!docked && !dragged && !presses.tracking) {
                        view.isPressed = false
                        return@setOnTouchListener true
                    }
                    move(event)
                    view.pressFeedback(false)
                    if (!dragged) {
                        if (docked) view.performClick() else presses.up()
                    } else {
                        vertical = layout.y.toFloat() / maxY.coerceAtLeast(1)
                        val left = layout.x <= maxX / 2
                        val density = context.resources.displayMetrics.density
                        val toggle = toggleDock(docked, left, (event.rawX - downX) / density,
                            (event.rawY - downY) / density, minOf(layout.x, maxX - layout.x) / density,
                            event.eventTime - event.downTime)
                        if (toggle) {
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            setDocked(!docked, left)
                        } else {
                            onLeft = left
                            if (!docked) horizontal = layout.x.toFloat() / maxX.coerceAtLeast(1)
                            persist()
                        }
                    }
                }
            }
            true
        }
        ViewCompat.addAccessibilityAction(view, "手动记账") { _, _ -> presses.cancel(); manual(); true }
        ViewCompat.addAccessibilityAction(view, "收至左边") { _, _ -> setDocked(true, true); true }
        ViewCompat.addAccessibilityAction(view, "收至右边") { _, _ -> setDocked(true, false); true }
    }

    fun refresh() {
        button?.let { view ->
            view.removeCallbacks(fitDisplay)
            view.postOnAnimation(fitDisplay)
        }
    }

    fun hide() {
        val view = button ?: return
        presses.cancel()
        button = null
        displays.unregisterDisplayListener(displayListener)
        view.removeCallbacks(fitDisplay)
        view.animate().cancel()
        try { wm.removeViewImmediate(view) }
        catch (error: IllegalArgumentException) { Log.w("MiaojiFloat", "Shortcut already detached", error) }
    }
}

// Distances in dp. A vertical reposition near the edge should not collapse the shortcut.
internal fun toggleDock(docked: Boolean, left: Boolean, dx: Float, dy: Float, gap: Float, elapsed: Long): Boolean {
    val towardEdge = if (left) -dx else dx
    if (docked) return towardEdge <= -22f && -towardEdge > abs(dy)
    if (gap <= 12f && towardEdge > 4f) return true
    return gap <= 64f && towardEdge >= 32f && towardEdge > abs(dy) * 1.5f && elapsed in 1..220
}

// Commit a single tap only after the system double-tap window has elapsed.
internal class ShortcutPress(single: () -> Unit, private val manual: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper()) { single(); true }
    private val hold = Runnable { tracking = false; manual() }
    private var second = false
    var tracking = false
        private set

    fun down() {
        handler.removeCallbacks(hold)
        second = handler.hasMessages(TAP)
        handler.removeMessages(TAP)
        tracking = true
        handler.postDelayed(hold, 1_000L)
    }

    fun up() {
        if (!tracking) return
        tracking = false
        handler.removeCallbacks(hold)
        if (second) manual()
        else handler.sendEmptyMessageDelayed(TAP, ViewConfiguration.getDoubleTapTimeout().toLong())
    }

    fun cancel() {
        tracking = false
        handler.removeCallbacksAndMessages(null)
    }

    private companion object { const val TAP = 1 }
}
