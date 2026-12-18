package com.example.miaoji

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LogoResourceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun adaptiveIconsHaveARecognizableMonochromeLayer() {
        for (id in listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round)) {
            val icon = context.getDrawable(id) as AdaptiveIconDrawable
            assertMark(requireNotNull(icon.monochrome), 108)
            assertMark(icon, 108)
        }
    }

    @Test fun smallLogoIsReadable() {
        for (size in listOf(24, 30, 52)) assertMark(context.getDrawable(R.drawable.ic_miaoji_cat)!!, size)
    }

    private fun assertMark(icon: android.graphics.drawable.Drawable, size: Int) {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, size, size)
        val canvas = Canvas(bitmap)
        canvas.drawColor(context.getColor(R.color.brand_ink))
        icon.draw(canvas)
        val pixels = IntArray(size * size)
        bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
        assertTrue(pixels.all { Color.red(it) == Color.green(it) && kotlin.math.abs(Color.red(it) - Color.blue(it)) <= 3 })
        val whites = pixels.count { Color.red(it) > 220 }
        assertTrue("white pixels: $whites / ${pixels.size}", whites in pixels.size/8..pixels.size/2)
    }
}
