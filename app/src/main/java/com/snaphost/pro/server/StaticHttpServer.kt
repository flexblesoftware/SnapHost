package com.snaphost.pro.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class StaticHttpServer(
    private val rootDir: File,
    private val port: Int,
    private val spaFallbackEnabled: Boolean,
    private val onLog: (String) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val clientPool = Executors.newCachedThreadPool()

    companion object {
        private val MIME_TYPES = mapOf(
            "html" to "text/html; charset=utf-8",
            "htm" to "text/html; charset=utf-8",
            "css" to "text/css; charset=utf-8",
            "js" to "application/javascript; charset=utf-8",
            "mjs" to "application/javascript; charset=utf-8",
            "json" to "application/json; charset=utf-8",
            "svg" to "image/svg+xml",
            "png" to "image/png",
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "webp" to "image/webp",
            "gif" to "image/gif",
            "ico" to "image/x-icon",
            "woff" to "font/woff",
            "woff2" to "font/woff2",
            "ttf" to "font/ttf",
            "otf" to "font/otf",
            "mp4" to "video/mp4",
            "mp3" to "audio/mpeg",
            "wasm" to "application/wasm",
            "txt" to "text/plain; charset=utf-8"
        )
    }

    fun start(scope: CoroutineScope) {
        val socket = ServerSocket(port, 128, InetAddress.getByName("127.0.0.1"))
        serverSocket = socket
        onLog("[static-http] Serving ${rootDir.name} at http://127.0.0.1:$port")

        acceptJob = scope.launch(Dispatchers.IO) {
            while (isActive && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    clientPool.execute { handleClient(client) }
                } catch (_: Exception) {
                    if (socket.isClosed) break
                }
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
            // Ignore close failure
        }
        serverSocket = null
        clientPool.shutdownNow()
        onLog("[static-http] Stopped server on port $port")
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            try {
                s.soTimeout = 10_000
                val reader = BufferedInputStream(s.getInputStream()).bufferedReader(StandardCharsets.US_ASCII)
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawTarget = parts[1]

                // Drain remaining request headers
                var headerLine = reader.readLine()
                while (!headerLine.isNullOrEmpty()) {
                    headerLine = reader.readLine()
                }

                val out = BufferedOutputStream(s.getOutputStream())
                if (method != "GET" && method != "HEAD") {
                    writeTextResponse(out, 405, "Method Not Allowed", "Method Not Allowed")
                    return
                }

                val pathOnly = rawTarget.substringBefore('?').substringBefore('#')
                val decoded = URLDecoder.decode(pathOnly, StandardCharsets.UTF_8.name())
                val cleanRel = decoded.trimStart('/')

                val rootCanonical = rootDir.canonicalPath + File.separator
                var targetFile = if (cleanRel.isEmpty()) {
                    File(rootDir, "index.html")
                } else {
                    File(rootDir, cleanRel)
                }

                if (!targetFile.canonicalPath.startsWith(rootCanonical) &&
                    targetFile.canonicalPath != rootDir.canonicalPath
                ) {
                    writeTextResponse(out, 403, "Forbidden", "Access denied")
                    return
                }

                if (targetFile.isDirectory) {
                    targetFile = File(targetFile, "index.html")
                }

                if (!targetFile.isFile && spaFallbackEnabled && !cleanRel.contains('.')) {
                    val fallback = File(rootDir, "index.html")
                    if (fallback.isFile) {
                        targetFile = fallback
                    }
                }

                if (!targetFile.isFile) {
                    onLog("[404] $method $decoded")
                    writeTextResponse(out, 404, "Not Found", "404 Not Found: $decoded")
                    return
                }

                val ext = targetFile.extension.lowercase()
                val mime = MIME_TYPES[ext] ?: "application/octet-stream"
                val bytes = targetFile.readBytes()

                val headers = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ").append(mime).append("\r\n")
                    append("Content-Length: ").append(bytes.size).append("\r\n")
                    append("Cache-Control: no-cache, no-store, must-revalidate\r\n")
                    append("Pragma: no-cache\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(headers.toByteArray(StandardCharsets.US_ASCII))
                if (method != "HEAD") {
                    out.write(bytes)
                }
                out.flush()
                onLog("[200] $method /${cleanRel.ifEmpty { "index.html" }}")
            } catch (_: Exception) {
                // Client disconnected
            }
        }
    }

    private fun writeTextResponse(out: BufferedOutputStream, code: Int, status: String, body: String) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(status).append("\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Cache-Control: no-cache\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(StandardCharsets.US_ASCII))
        out.write(bodyBytes)
        out.flush()
    }
}
