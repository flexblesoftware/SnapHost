package com.snaphost.pro.server

import com.snaphost.pro.model.ServerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.InetAddress
import java.net.ServerSocket

object ServerController {

    private const val MAX_LOG_LINES = 500
    private val ANSI_REGEX = Regex("\\u001B\\[[;\\d]*[A-Za-z]")

    private val _serverState = MutableStateFlow(ServerState())
    val serverState: StateFlow<ServerState> = _serverState.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    fun updateState(transform: (ServerState) -> ServerState) {
        _serverState.update(transform)
    }

    fun appendLog(rawLine: String) {
        val clean = rawLine.replace(ANSI_REGEX, "").trimEnd('\r', '\n')
        if (clean.isEmpty()) return
        _logs.update { current ->
            val next = if (current.size >= MAX_LOG_LINES) {
                current.drop(current.size - MAX_LOG_LINES + 1) + clean
            } else {
                current + clean
            }
            next
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun findAvailablePort(startPort: Int = 3000, endPort: Int = 3020): Int {
        for (port in startPort..endPort) {
            try {
                ServerSocket(port, 50, InetAddress.getByName("127.0.0.1")).use {
                    return port
                }
            } catch (_: Exception) {
                // Port in use, try next
            }
        }
        return startPort
    }
}
