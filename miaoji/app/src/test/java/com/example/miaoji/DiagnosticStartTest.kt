package com.example.miaoji

import com.example.miaoji.diagnostics.startWhenBound
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticStartTest {
    @Test fun aStartRequestedBeforeBindingSurvivesAStaleConnectionAndStartsOnce() = runBlocking {
        var attempts = 0
        var successfulStarts = 0
        val connection = flow {
            emit(false)
            assertEquals(0, attempts)
            emit(true) // Binder disconnects before the first start can finish.
            emit(false)
            emit(true)
            error("Start was not consumed on reconnect")
        }
        startWhenBound(connection) {
            attempts++
            (attempts == 2).also { if (it) successfulStarts++ }
        }
        assertEquals(2, attempts)
        assertEquals(1, successfulStarts)
    }
}
