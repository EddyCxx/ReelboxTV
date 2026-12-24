package com.reelix.app.data.smb

import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.reelix.app.data.alist.AlistFileData
import com.reelix.app.data.alist.AlistFileItem
import com.reelix.app.data.alist.AlistVideo
import com.reelix.app.data.alist.LibraryDataSource
import com.reelix.app.data.alist.LibraryScan
import com.reelix.app.data.alist.LibraryScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * SMB2/3 片库数据源。
 *
 * 复用现有 [LibraryScanner] 扫描视频目录；[getFile] 通过本机回环 HTTP Range 代理
 * [SmbProxyServer] 返回可直接播放的 URL，避免改造 ExoPlayer / VLC / 系统播放器。
 */
class SmbClient(
    private val host: String,
    private val shareName: String,
    private val basePath: String = "/",
    private val username: String = "",
    private val password: String = "",
) : LibraryDataSource {
    override val sourceKey: String get() = "smb"

    private val endpoint: SmbEndpoint? = parseSmbHostPort(host)
    private val share: String = normalizeSmbShare(shareName)
    private val rootOffset: String = normalizeSmbPath(basePath)

    @Volatile
    private var loggedIn = false

    override val isLoggedIn: Boolean get() = loggedIn && endpoint != null && share.isNotBlank()

    override suspend fun login(username: String, password: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val ep = endpoint ?: error("SMB 主机地址为空或格式不正确")
                if (share.isBlank()) error("SMB 共享名不能为空")
                withShare(ep, share) { diskShare ->
                    val target = rootOffset.replace('/', '\\')
                    diskShare.list(target)
                }
                loggedIn = true
                Unit
            }
        }

    override suspend fun scanVideos(
        root: String,
        maxDepth: Int,
        forceRefresh: Boolean,
        onProgress: (Int, String) -> Unit,
    ): List<AlistVideo> = scanSnapshot(root, maxDepth, forceRefresh, onProgress).videos

    override suspend fun scanSnapshot(
        root: String,
        maxDepth: Int,
        forceRefresh: Boolean,
        onProgress: (Int, String) -> Unit,
    ): LibraryScan = withContext(Dispatchers.IO) {
        val ep = endpoint ?: return@withContext LibraryScan(emptyList())
        if (share.isBlank()) return@withContext LibraryScan(emptyList())
        val account = "smb://${ep.host}:${ep.port}/$share|$rootOffset|$username"
        LibraryScanner { path, _ -> list(ep, path) }
            .scan(root, maxDepth, forceRefresh, account, onProgress)
    }

    override suspend fun getFile(path: String): AlistFileData? = withContext(Dispatchers.IO) {
        val ep = endpoint ?: return@withContext null
        if (share.isBlank()) return@withContext null
        val fullPath = combinePath(rootOffset, path)
        val proxyUrl = SmbProxyServer.register(
            SmbStreamTarget(
                host = ep.host,
                port = ep.port,
                share = share,
                path = fullPath,
                username = username,
                password = password,
            ),
        )
        AlistFileData(
            name = fullPath.substringAfterLast('/'),
            size = 0L,
            isDir = false,
            rawUrl = proxyUrl,
            provider = "smb",
        )
    }

    private fun list(ep: SmbEndpoint, logicalPath: String): List<AlistFileItem> {
        val rel = combinePath(rootOffset, logicalPath).replace('/', '\\')
        return withShare(ep, share) { diskShare ->
            diskShare.list(rel).mapNotNull { info ->
                val name = info.fileName
                if (name == "." || name == "..") return@mapNotNull null
                val isDir = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                val modifiedMs = info.lastWriteTime?.toEpochMillis() ?: 0L
                AlistFileItem(
                    name = name,
                    size = if (isDir) 0L else info.endOfFile,
                    isDir = isDir,
                    modified = if (modifiedMs > 0L) modifiedMs.toString() else "",
                )
            }
        }
    }

    private fun combinePath(base: String, child: String): String =
        listOf(normalizeSmbPath(base), normalizeSmbPath(child))
            .filter { it.isNotBlank() }
            .joinToString("/")

    private fun <T> withShare(ep: SmbEndpoint, targetShare: String, block: (DiskShare) -> T): T {
        val config = SmbConfig.builder()
            .withTimeout(12, TimeUnit.SECONDS)
            .withSoTimeout(25, TimeUnit.SECONDS)
            .build()
        return SMBClient(config).use { client ->
            client.connect(ep.host, ep.port).use { connection ->
                val auth = if (username.isBlank()) {
                    AuthenticationContext.anonymous()
                } else {
                    AuthenticationContext(username, password.toCharArray(), "")
                }
                connection.authenticate(auth).use { session ->
                    (session.connectShare(targetShare) as DiskShare).use(block)
                }
            }
        }
    }
}
