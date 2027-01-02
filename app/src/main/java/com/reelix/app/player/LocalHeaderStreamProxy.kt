package com.reelix.app.player

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Lightweight localhost-only (`127.0.0.1`) HTTP Range proxy for libVLC when a stream
 * requires custom headers such as `Cookie` (which libVLC does not accept via `:http-*` options).
 *
 * Forwards `Range` / `If-Range` and streams `200`/`206` responses directly without buffering
 * the entire video in memory. Client disconnects (`Broken pipe` / `ECONNRESET`) are caught
 * silently and cancel the upstream OkHttp call.
 */
class LocalHeaderStreamProxy(
    private val headers: Map<String, String>,
    private val http: OkHttpClient = defaultClient(),
) : Closeable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    @Volatile
    private var closed = false
    @Volatile
    private var targetUrl: String = ""

    init {
        thread(name = "LocalHeaderStreamProxy", isDaemon = true) {
            try {
                while (!closed) {
                    val client = try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                    thread(name = "LocalHeaderStreamProxy-conn", isDaemon = true) {
                        try {
                            client.use { handleClient(it) }
                        } catch (_: IOException) {
                            // Client closed socket during probe/seek/teardown.
                        } catch (_: Throwable) {
                            // Never let a background proxy thread kill the app process.
                        }
                    }
                }
            } catch (_: Throwable) {
                // Server socket closed or interrupted.
            }
        }
    }

    val port: Int get() = server.localPort

    fun url(upstreamUrl: String): String {
        targetUrl = upstreamUrl
        return "http://127.0.0.1:${server.localPort}/stream"
    }

    private fun handleClient(socket: Socket) {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        val requestLine = reader.readLine() ?: return
        val clientHeaders = mutableMapOf<String, String>()
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                clientHeaders[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }

        val method = requestLine.substringBefore(' ').uppercase()
        val upstream = targetUrl
        if (upstream.isBlank() || (method != "GET" && method != "HEAD")) {
            writeSimpleStatus(socket, 400, "Bad Request")
            return
        }

        val reqBuilder = Request.Builder().url(upstream)
        if (method == "HEAD") reqBuilder.head() else reqBuilder.get()
        headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) reqBuilder.header(k, v)
        }
        clientHeaders["range"]?.let { reqBuilder.header("Range", it) }
        clientHeaders["if-range"]?.let { reqBuilder.header("If-Range", it) }

        val call = http.newCall(reqBuilder.build())
        try {
            val resp = try {
                call.execute()
            } catch (_: IOException) {
                writeSimpleStatus(socket, 502, "Bad Gateway")
                return
            }
            resp.use { r ->
                val out = socket.getOutputStream()
                val statusMsg = r.message.ifBlank { if (r.code == 206) "Partial Content" else "OK" }
                val head = buildString {
                    append("HTTP/1.1 ").append(r.code).append(' ').append(statusMsg).append("\r\n")
                    r.header("Content-Type")?.let { append("Content-Type: ").append(it).append("\r\n") }
                    r.header("Content-Length")?.let { append("Content-Length: ").append(it).append("\r\n") }
                    r.header("Content-Range")?.let { append("Content-Range: ").append(it).append("\r\n") }
                    r.header("ETag")?.let { append("ETag: ").append(it).append("\r\n") }
                    r.header("Last-Modified")?.let { append("Last-Modified: ").append(it).append("\r\n") }
                    append("Accept-Ranges: ").append(r.header("Accept-Ranges") ?: "bytes").append("\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(head.toByteArray(Charsets.ISO_8859_1))
                out.flush()
                if (method == "GET") {
                    val body = r.body?.byteStream()
                    if (body != null) {
                        val buf = ByteArray(64 * 1024)
                        while (!closed) {
                            val n = body.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                        out.flush()
                    }
                }
            }
        } catch (_: IOException) {
            // Broken pipe / reset by peer while streaming to client.
        } finally {
            call.cancel()
        }
    }

    private fun writeSimpleStatus(socket: Socket, code: Int, reason: String) {
        try {
            val out = socket.getOutputStream()
            out.write("HTTP/1.1 $code $reason\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            out.flush()
        } catch (_: IOException) {
            // Ignore write errors on already-closed client socket.
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { server.close() }
    }

    companion object {
        fun needsProxy(headers: Map<String, String>): Boolean =
            headers.keys.any { it.equals("cookie", ignoreCase = true) }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
