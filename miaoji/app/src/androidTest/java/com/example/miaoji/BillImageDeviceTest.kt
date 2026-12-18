package com.example.miaoji

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.miaoji.diagnostics.WindowBillText
import com.example.miaoji.ledger.Category
import com.example.miaoji.ledger.Direction
import com.example.miaoji.ledger.PaymentReceipt
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BillImageDeviceTest {
    @Test fun aRasterPaymentResultKeepsItsDecimalAmount() {
        val bitmap = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 17f * 2.75f }
            val rows = listOf("支付成功", "实付金额", "¥1590.09", "商品名称", "会计视频课程",
                "交易单号", "4200002026120815900009", "完成", "合成凭证测试")
            rows.forEachIndexed { index, row ->
                canvas.drawText(row, 12f * 2.75f, (84 + index * 30) * 2.75f, paint)
            }
            val text = runBlocking { WindowBillText.recognize(bitmap) }
            assertNull(text.error)
            val receipt = PaymentReceipt.livePage(PaymentReceipt.WECHAT,
                "com.tencent.mm.plugin.wallet.pay.ui.WalletOrderInfoUI", text.lines, System.currentTimeMillis())
            assertEquals("Synthetic OCR lines: ${text.lines}", 159009L, receipt?.draft?.cents)
            assertEquals("Synthetic OCR lines: ${text.lines}", Category.EDUCATION, receipt?.draft?.category)
        } finally { bitmap.recycle() }
    }

    @Test fun bundledChineseModelReadsSingleWechatBillLocally() {
        val bitmap = Bitmap.createBitmap(880, 920, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 42f }
            canvas.drawText("账单详情", 60f, 75f, p)
            canvas.drawText("-18.50", 320f, 200f, p)
            canvas.drawText("当前状态", 45f, 340f, p); canvas.drawText("支付成功", 300f, 340f, p)
            canvas.drawText("支付时间", 45f, 430f, p); canvas.drawText("2026-12-04 10:15:30", 300f, 430f, p)
            canvas.drawText("交易单号", 45f, 535f, p); canvas.drawText("42000000123456789012", 300f, 535f, p)
            val text = runBlocking { WindowBillText.recognize(bitmap) }
            assertNull(text.error)
            val bill = PaymentReceipt.page(PaymentReceipt.WECHAT, "com.tencent.mm.ui.LauncherUI", text.lines, 0)
            assertNotNull("Synthetic lines: ${text.lines}", bill)
            assertEquals(1850L, bill!!.draft.cents)
            assertEquals(Direction.EXPENSE, bill.draft.direction)
            assertEquals("42000000123456789012", bill.draft.reference)
            assertNotNull(bill.draft.paidAt)
        } finally { bitmap.recycle() }
    }
}
