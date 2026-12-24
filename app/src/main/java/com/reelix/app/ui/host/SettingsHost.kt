package com.reelix.app.ui.host

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.reelix.app.BuildConfig
import com.reelix.app.R
import com.reelix.app.data.alist.AlistClient
import com.reelix.app.data.image.ArtworkBatchStatus
import com.reelix.app.data.pan.PanCookieStore
import com.reelix.app.data.repo.LibraryRepository
import com.reelix.app.data.repo.MediaCacheRepository
import com.reelix.app.data.repo.ProgressRepository
import com.reelix.app.data.settings.SettingsRepository
import com.reelix.app.data.source.SourceManager
import com.reelix.app.data.source.jar.SourceProbe
import com.reelix.app.ui.screen.settings.ConnectionTestResult
import com.reelix.app.ui.screen.settings.NativeSettingsActions
import com.reelix.app.ui.screen.settings.NativeSettingsSession
import com.reelix.app.ui.screen.settings.NativeSettingsSnapshot
import com.reelix.app.ui.screen.settings.NativeSettingsView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SettingsHost(
    context: Context,
    scope: CoroutineScope,
    session: NativeSettingsSession,
    settings: SettingsRepository.AppSettings,
    settingsRepo: SettingsRepository,
    sourceState: SourceManager.State,
    sourceManager: SourceManager,
    libraryRepo: LibraryRepository,
    libraryTaskStatus: LibraryRepository.ScanStatus,
    libraryScanProgress: String?,
    artworkTaskStatus: ArtworkBatchStatus,
    historyCount: Int,
    panProviders: Set<String>,
    settingsServerUrl: String?,
    progressRepo: ProgressRepository,
    mediaCacheRepo: MediaCacheRepository,
    onRetryArtwork: () -> Unit,
    onEvictClearedHistory: suspend (List<com.reelix.app.data.db.PlayProgressEntity>) -> Unit,
    onRefreshLibrary: () -> Unit,
    onOpenAuth: (PanCookieStore.Provider) -> Unit,
    onClearAuth: (PanCookieStore.Provider) -> Unit,
    onProbeResults: (List<SourceProbe.Result>) -> Unit,
    onProbingChange: (Boolean) -> Unit,
    onClose: () -> Unit,
    onViewRef: (NativeSettingsView?) -> Unit,
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { NativeSettingsView(it, session).also(onViewRef) },
        onRelease = { view ->
            view.dispose()
            onViewRef(null)
        },
        update = { view ->
            view.render(
                NativeSettingsSnapshot(
                    settings,
                    sourceState,
                    libraryTaskStatus,
                    libraryScanProgress,
                    artworkTaskStatus,
                    historyCount,
                    panProviders,
                    settingsServerUrl,
                    BuildConfig.VERSION_NAME,
                ),
                NativeSettingsActions(
                    onUpdate = { settingsRepo.update(it) },
                    onUpdateArtworkOrder = { settingsRepo.updateArtworkOrder(it) },
                    onClose = {
                        session.reset()
                        onClose()
                    },
                    onTestConnection = { candidate ->
                        withContext(Dispatchers.IO) {
                            try {
                                when (candidate.librarySource.uppercase()) {
                                    "WEBDAV" -> {
                                        val client = com.reelix.app.data.webdav.WebDavClient(
                                            candidate.webdavUrl,
                                            candidate.webdavUser,
                                            candidate.webdavPass,
                                        )
                                        client.login(candidate.webdavUser, candidate.webdavPass).getOrThrow()
                                        ConnectionTestResult(true, "WebDAV 连接成功")
                                    }
                                    "EMBY" -> {
                                        val client = com.reelix.app.data.emby.EmbyClient(
                                            candidate.embyUrl,
                                            candidate.embyApiKey,
                                            candidate.embyUser,
                                            candidate.embyPass,
                                        )
                                        client.login(candidate.embyUser, candidate.embyPass).getOrThrow()
                                        ConnectionTestResult(true, "Emby/Jellyfin 连接成功")
                                    }
                                    "SMB" -> {
                                        val client = com.reelix.app.data.smb.SmbClient(
                                            host = candidate.smbHost,
                                            shareName = candidate.smbShare,
                                            basePath = candidate.smbPath,
                                            username = candidate.smbUser,
                                            password = candidate.smbPass,
                                        )
                                        client.login(candidate.smbUser, candidate.smbPass).getOrThrow()
                                        ConnectionTestResult(true, "SMB 连接成功")
                                    }
                                    else -> {
                                        val client = AlistClient(baseUrl = candidate.alistUrl)
                                        client.login(candidate.alistUser, candidate.alistPass).getOrThrow()
                                        val items = client.list("/")
                                        ConnectionTestResult(true, context.getString(R.string.settings_test_ok, items.size))
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                ConnectionTestResult(
                                    false,
                                    context.getString(R.string.settings_test_failed, failure.message?.take(100).orEmpty()),
                                )
                            }
                        }
                    },
                    onReloadSource = {
                        if (settingsRepo.current.tvboxConfigUrl.isNotBlank()) {
                            sourceManager.loadFromUrl(settingsRepo.current.tvboxConfigUrl)
                            val sites = sourceManager.sites()
                            if (sites.isNotEmpty()) {
                                onProbingChange(true)
                                try {
                                    onProbeResults(SourceProbe.probeAll(sites))
                                } finally {
                                    onProbingChange(false)
                                }
                            }
                        }
                    },
                    onOpenAuth = onOpenAuth,
                    onClearAuth = onClearAuth,
                    onRefresh = onRefreshLibrary,
                    onManageDirectories = {
                        com.reelix.app.ui.screen.library.LibraryDialogs.directories(
                            context,
                            libraryRepo,
                            settings.alistScanRoot,
                        )
                    },
                    onRetryArtwork = onRetryArtwork,
                    onClearImages = { done ->
                        scope.launch {
                            mediaCacheRepo.clearAllImages()
                            done()
                        }
                    },
                    onClearHistory = {
                        scope.launch {
                            val removed = progressRepo.snapshotAll()
                            progressRepo.clearAll()
                            onEvictClearedHistory(removed)
                        }
                    },
                ),
            )
        },
    )
}
