package com.example.miaoji.ledger

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.*
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.miaoji.ui.QuickEntry
import com.example.miaoji.ui.QuickEdit
import androidx.compose.runtime.mutableStateOf
import com.example.miaoji.ui.theme.MiaojiTheme
import com.example.miaoji.ui.theme.bookNight
import com.example.miaoji.ui.theme.bookPalette
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

internal fun Context.overlayContext(): Context {
    if (Build.VERSION.SDK_INT < 30) return this
    val screen = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    return createDisplayContext(screen).createWindowContext(overlayType, null)
}

/** One focusable, secure editor shared by the shortcut and automatic payment readers. */
internal class QuickEntryWindow private constructor(context: Context) : FrameLayout(context), SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val state = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = state.savedStateRegistry
    private val back = Channel<Unit>(Channel.CONFLATED)
    private val dialog = object : GlassDialog(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val decor = window?.decorView ?: return super.dispatchTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE ||
                event.actionMasked == MotionEvent.ACTION_DOWN &&
                (event.x < 0 || event.y < 0 || event.x >= decor.width || event.y >= decor.height)) {
                back.trySend(Unit)
                return true
            }
            return super.dispatchTouchEvent(event)
        }
    }
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = close()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) back.trySend(Unit)
        return true
    }

    @Suppress("DEPRECATION")
    private fun attach(draft: EntryDraft, saved: LedgerEntry?) {
        state.performRestore(null)
        setViewTreeLifecycleOwner(this)
        setViewTreeSavedStateRegistryOwner(this)
        lifecycle.currentState = Lifecycle.State.RESUMED
        val prefs = context.getSharedPreferences("book_appearance", Context.MODE_PRIVATE)
        val palette = prefs.bookPalette
        val night = prefs.bookNight
        val hidden = prefs.getBoolean("hideAmounts", false)
        val requests = back.receiveAsFlow()
        val edit = QuickEdit(draft, saved)
        val blur = mutableStateOf(false)
        dialog.paintGlass = { blur.value = it }
        addView(ComposeView(context).apply {
            setContent {
                MiaojiTheme(palette, night) {
                    QuickEntry(Ledger.get(context), edit, hidden, requests, blur.value) {
                        if (saved != null) Ledger.get(context).prompt(saved, false)
                        close()
                    }
                }
            }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val window = requireNotNull(dialog.window)
        dialog.setContentView(this, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        // Blur only the rounded window, never the payment page around it.
        window.setBackgroundDrawable(GradientDrawable().apply {
            cornerRadius = context.dp(28).toFloat()
            setColor(android.graphics.Color.TRANSPARENT)
        })
        val screen = context.resources.displayMetrics
        window.attributes = window.attributes.apply {
            title = "喵计记账面板"
            width = minOf(context.dp(354), (screen.widthPixels - context.dp(24)).coerceAtLeast(1))
            height = WindowManager.LayoutParams.WRAP_CONTENT
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = ((screen.heightPixels - context.dp(534)) / 2).coerceIn(context.dp(8), context.dp(142))
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        ContextCompat.registerReceiver(context, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        dialog.show()
        if (Build.VERSION.SDK_INT >= 33) {
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back.trySend(Unit) }
        }
    }

    private fun close() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            post { close() }
            return
        }
        if (active !== this) return
        active = null
        back.close()
        runCatching { context.unregisterReceiver(screenOff) }
        if (dialog.isShowing) dialog.dismiss()
        lifecycle.currentState = Lifecycle.State.DESTROYED
    }

    companion object {
        private var active: QuickEntryWindow? = null
        val visible get() = active != null

        fun open(context: Context, draft: EntryDraft, saved: LedgerEntry? = null): Boolean {
            val app = context.applicationContext
            if (visible || !Settings.canDrawOverlays(app) ||
                app.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
                !app.getSystemService(PowerManager::class.java).isInteractive) return false
            return try {
                val editor = QuickEntryWindow(app.overlayContext())
                active = editor
                editor.attach(draft, saved)
                true
            } catch (error: RuntimeException) {
                active?.close()
                Log.w("MiaojiFloat", "Editor unavailable: " + error.javaClass.simpleName)
                false
            }
        }
    }
}
