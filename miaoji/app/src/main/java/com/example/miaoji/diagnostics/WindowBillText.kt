package com.example.miaoji.diagnostics

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import androidx.annotation.RequiresApi
import com.example.miaoji.ledger.PaymentReceipt
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

internal data class WindowText(val lines: List<String> = emptyList(), val error: String? = null, val retryable: Boolean = false)

internal object WindowBillText {
    @RequiresApi(34)
    suspend fun read(service: AccessibilityService, windowId: Int): WindowText = try {
        readWindow(service, windowId)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        WindowText(error = "系统暂时无法读取这个付款窗口")
    } catch (_: LinkageError) {
        WindowText(error = "这台设备暂时无法使用本机图像识别")
    }

    @RequiresApi(34)
    private suspend fun readWindow(service: AccessibilityService, windowId: Int): WindowText {
        val result = suspendCoroutine<Pair<AccessibilityService.ScreenshotResult?, Int>> { continuation ->
            try {
                service.takeScreenshotOfWindow(windowId, service.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) = continuation.resume(screenshot to 0)
                    override fun onFailure(errorCode: Int) = continuation.resume(null to errorCode)
                })
            } catch (_: SecurityException) {
                continuation.resume(null to AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS)
            }
        }
        val screenshot = result.first ?: return WindowText(error = when (result.second) {
            AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "该窗口已启用系统保护，仅能读取它公开的账单文字"
            AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "系统暂未接通页面识别服务"
            AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "系统正在等待下一次窗口读取"
            else -> "窗口已切换或系统暂未提供图像"
        }, retryable = result.second == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ||
            result.second == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR)
        // Own exactly this app window's buffer. It never goes to a file or a diagnostic report.
        return screenshot.hardwareBuffer.use { buffer ->
            withContext(Dispatchers.Default) {
                if (buffer.width.toLong() * buffer.height > 12_000_000L) return@withContext WindowText(error = "当前窗口过大，无法取得清晰的付款画面")
                val image = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                    ?: return@withContext WindowText(error = "系统没有提供可读取的窗口图像")
                val bitmap = try { image.copy(Bitmap.Config.ARGB_8888, false) } finally { image.recycle() }
                if (bitmap == null) return@withContext WindowText(error = "窗口图像无法读取")
                try { recognize(bitmap) } finally { bitmap.recycle() }
            }
        }
    }

    suspend fun recognize(bitmap: Bitmap): WindowText {
        val reader = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        return try {
            suspendCoroutine { continuation ->
                reader.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                    if (!task.isSuccessful) {
                        continuation.resume(WindowText(error = "本机文字识别未完成，请重新打开清晰的账单详情"))
                    } else {
                        val lines = task.result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                            line.boundingBox?.let { it to line.text.trim().replace(Regex("""(?<=[\u3400-\u9fff])\s+(?=[\u3400-\u9fff])"""), "") }
                        }
                        continuation.resume(WindowText(PaymentReceipt.cleanImageFields(inReadingOrder(lines))))
                    }
                }
            }
        } finally { reader.close() }
    }

    // ML Kit groups columns into blocks. Read label and value on the same row before the next label.
    private fun inReadingOrder(lines: List<Pair<Rect, String>>): List<String> {
        val rows = mutableListOf<MutableList<Pair<Rect, String>>>()
        for (line in lines.sortedBy { it.first.centerY() }) {
            val previous = rows.lastOrNull()?.firstOrNull()?.first
            if (previous == null || line.first.centerY() - previous.centerY() > minOf(line.first.height(), previous.height()) / 2) {
                rows.add(mutableListOf(line))
            } else rows.last().add(line)
        }
        return rows.flatMap { row -> row.sortedBy { it.first.left }.map { it.second } }
    }
}
