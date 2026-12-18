package com.example.miaoji

import com.example.miaoji.diagnostics.CapturePolicy
import com.example.miaoji.diagnostics.CaptureSession
import com.example.miaoji.diagnostics.OrderProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePolicyTest {
    @Test fun orderDetailWithSpacedDigitsKeepsOrderTimeAndPaymentTimeDistinct() {
        fun spaced(value: String) = value.toCharArray().joinToString("\u200B")
        val time = "2026-12-01 09:13:10"
        val paid = "2026-12-01 09:19:03"
        val sample = listOf("成交价\n¥12.80\n订单编号\n${spaced("123456789012")}\n下单时间\n${spaced(time)}\n付款时间\n${spaced(paid)}")
        val fields = OrderProbe.inspect(sample)!!
        assertEquals("123456789012", fields.orderNumber)
        assertEquals(time, fields.orderTime)
        assertEquals(paid, fields.paymentTime)
        assertNull(fields.actualPaid)
    }
    private val selected = setOf("payment.app", "order.app")
    private val session = CaptureSession(selected, 1000L, 121000L)

    @Test fun authorizationAloneDoesNotStartCapture() {
        assertFalse(CapturePolicy.permits(null, selected, "payment.app", 2000L))
    }

    @Test fun sessionAllowsSelectedCrossAppFlowButRejectsOtherApps() {
        assertTrue(CapturePolicy.permits(session, selected, "order.app", 2000L))
        assertTrue(CapturePolicy.permits(session, selected, "payment.app", 2000L))
        assertFalse(CapturePolicy.permits(session, selected, "unrelated.app", 2000L))
    }

    @Test fun captureStopsAtDeadlineEvenBeforeExpiryHandlerRuns() {
        assertTrue(CapturePolicy.permits(session, selected, "payment.app", 120999L))
        assertFalse(CapturePolicy.permits(session, selected, "payment.app", 121000L))
        assertFalse(CapturePolicy.permits(session, selected, "payment.app", 200000L))
    }

    @Test fun removingSelectionRevokesAnExistingSession() {
        assertFalse(CapturePolicy.permits(session, setOf("order.app"), "payment.app", 2000L))
    }

    @Test fun invalidClockOrSessionCannotReadNewlySelectedApp() {
        assertFalse(CapturePolicy.permits(session, selected, "payment.app", 999L))
        assertFalse(CapturePolicy.permits(session, selected + "another.app", "another.app", 2000L))
    }
}
