package com.example.miaoji.diagnostics

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Keep this request alive across a settings visit and consume it on the first successful handshake. */
internal suspend fun startWhenBound(connection: Flow<Boolean>, start: () -> Boolean) {
    connection.first { bound -> bound && start() }
}
