package com.reelix.app.data.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.EnumSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class SmbStreamTarget(
    val host: String,
    val port: Int,
    val share: String,
    val path: String,
    val username: String,
    val password: String,
)

/**
 * 仅监听 127.0.0.1 的轻量 HTTP Range 代理。
 *
 * 把 SMB2/3 文件转成本地 HTTP 流（支持 Range 随机拖动），
 * 让 ExoPlayer、VLC、系统播放器三个内核零改动共用同一条播放链路。
 */
object SmbProxyServer {

    private const val MAX_TOKENS = 64
    private const val CHUNK_SIZE = 128 * 1024

    private val targets = object : LinkedHashMap<String, SmbStreamTarget>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SmbStreamTarget>?): Boolean =
            size > MAX_TOKENS
    }
    private val tokenLock = Any()
    private val workerPool = Executors.newCachedThreadPool()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var port: Int = 0

    private val activeClients = ConcurrentHashMap<Long, Boolean>()

    fun register(target: SmbStreamTarget): String {
        ensureStarted()
        val token = UUID.randomUUID().toString().replace("-", "")
        synchronized(tokenLock) {
            targets[token] = target
        }
        val safeName = target.path.substringAfterLast('/').ifBlank { "video.mp4" }
        val encodedName = java.net.URLEncoder.encode(safeName, "UTF-8").replace("+", "%20")
        // 保留文件名后缀，让 ExoPlayer/PlayerFactory.resolveType 能按扩展名识别为 PROGRESSIVE。
        return "http://127.0.0.1:$port/smb/$token/$encodedName"
    }

    private fun ensureStarted() {
        if (serverSocket?.isClosed == false && port > 0) return
        synchronized(this) {
            if (serverSocket?.isClosed == false && port > 0) return
            val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            port = socket.localPort
            workerPool.execute { acceptLoop(socket) }
        }
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: break
            workerPool.execute {
                val id = Thread.currentThread().id
                activeClients[id] = true
                try {
                    client.use { handleClient(it) }
                } catch (_: Throwable) {
                    // 客户端拖动/退出会主动断开连接，属于正常行为。
                } finally {
                    activeClients.remove(id)
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.soTimeout = 30_000
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        val requestLine = reader.readLine() ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val rawPath = parts[1].substringBefore('?')

        var rangeHeader: String? = null
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Range:", ignoreCase = true)) {
                rangeHeader = line.substringAfter(':').trim()
            }
        }

        val segments = rawPath.split('/').filter { it.isNotBlank() }
        val token = if (segments.size >= 2 && segments[0] == "smb") {
            URLDecoder.decode(segments[1], "UTF-8")
        } else {
            writeError(socket, "404 Not Found")
            return
        }
        val target = synchronized(tokenLock) { targets[token] }
        if (target == null) {
            writeError(socket, "404 Not Found")
            return
        }

        val config = SmbConfig.builder()
            .withTimeout(15, TimeUnit.SECONDS)
            .withSoTimeout(30, TimeUnit.SECONDS)
            .build()
        val smbClient = SMBClient(config)
        smbClient.use { client ->
            client.connect(target.host, target.port).use { connection ->
                val auth = if (target.username.isBlank()) {
                    AuthenticationContext.anonymous()
                } else {
                    AuthenticationContext(target.username, target.password.toCharArray(), "")
                }
                connection.authenticate(auth).use { session ->
                    (session.connectShare(target.share) as DiskShare).use { share ->
                        val smbPath = normalizeSmbPath(target.path).replace('/', '\\')
                        val info = share.getFileInformation(smbPath)
                        val fileSize = info.standardInformation.endOfFile
                        val mime = smbMimeType(target.path)

                        val requestedRange = parseHttpByteRange(rangeHeader, fileSize)
                        val isPartial = rangeHeader != null
                        if (isPartial && requestedRange == null) {
                            writeRangeNotSatisfiable(socket, fileSize)
                            return
                        }
                        val range = requestedRange ?: ByteRange(0L, (fileSize - 1L).coerceAtLeast(0L))
                        val status = if (requestedRange != null) "206 Partial Content" else "200 OK"
                        val contentLen = if (fileSize <= 0L) 0L else range.contentLength

                        val out = socket.getOutputStream()
                        val headerBuilder = StringBuilder()
                            .append("HTTP/1.1 ").append(status).append("\r\n")
                            .append("Content-Type: ").append(mime).append("\r\n")
                            .append("Accept-Ranges: bytes\r\n")
                            .append("Content-Length: ").append(contentLen).append("\r\n")
                            .append("Connection: close\r\n")
                        if (requestedRange != null) {
                            headerBuilder.append("Content-Range: bytes ")
                                .append(range.start).append('-')
                                .append(range.endInclusive).append('/')
                                .append(fileSize).append("\r\n")
                        }
                        headerBuilder.append("\r\n")
                        out.write(headerBuilder.toString().toByteArray(Charsets.ISO_8859_1))
                        if (method == "HEAD" || contentLen <= 0L) {
                            out.flush()
                            return
                        }

                        share.openFile(
                            smbPath,
                            EnumSet.of(AccessMask.GENERIC_READ),
                            null,
                            SMB2ShareAccess.ALL,
                            SMB2CreateDisposition.FILE_OPEN,
                            null,
                        ).use { file ->
                            val buffer = ByteArray(CHUNK_SIZE)
                            var offset = range.start
                            var remaining = contentLen
                            while (remaining > 0L) {
                                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                                val read = file.read(buffer, offset, 0, toRead)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                offset += read
                                remaining -= read
                            }
                            out.flush()
                        }
                    }
                }
            }
        }
    }

    private fun writeError(socket: Socket, status: String) {
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.ISO_8859_1))
        writer.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
        writer.flush()
    }

    private fun writeRangeNotSatisfiable(socket: Socket, fileSize: Long) {
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.ISO_8859_1))
        writer.write(
            "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                "Content-Range: bytes */$fileSize\r\n" +
                "Content-Length: 0\r\nConnection: close\r\n\r\n",
        )
        writer.flush()
    }
}
