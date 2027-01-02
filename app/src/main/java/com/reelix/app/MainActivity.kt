package com.reelix.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.core.view.doOnLayout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelix.app.ui.viewmodel.OnlineViewModel
import com.reelix.app.ui.viewmodel.PlaybackViewModel
import com.reelix.app.data.repo.MediaCacheRepository
import com.reelix.app.ui.host.DetailHost
import com.reelix.app.ui.host.DetailSource
import com.reelix.app.ui.host.PlayerHost
import com.reelix.app.ui.host.PlayingTarget
import com.reelix.app.ui.host.SettingsHost
import com.reelix.app.data.alist.AlistClient
import com.reelix.app.data.model.Episode
import com.reelix.app.data.model.HomeFeed
import com.reelix.app.data.model.HomeRail
import com.reelix.app.data.model.MediaDetail
import com.reelix.app.data.model.MediaItem
import com.reelix.app.data.db.PlayProgressEntity
import com.reelix.app.data.model.MediaKind
import com.reelix.app.data.model.PlayRoute
import com.reelix.app.data.repo.LibraryRepository
import com.reelix.app.data.image.PosterFetcher
import com.reelix.app.ui.screen.settings.ConnectionTestResult
import com.reelix.app.ui.screen.settings.NativeSettingsActions
import com.reelix.app.ui.screen.settings.NativeSettingsSection
import com.reelix.app.ui.screen.settings.NativeSettingsSession
import com.reelix.app.ui.screen.settings.NativeSettingsSnapshot
import com.reelix.app.ui.screen.settings.NativeSettingsView
import com.reelix.app.ui.component.FocusLevel
import com.reelix.app.ui.component.FocusableSurface
import com.reelix.app.ui.screen.home.hasAnyMediaSourceConfigured
import com.reelix.app.data.web.PhoneFillServer
import com.reelix.app.data.web.FillField
import com.reelix.app.data.web.ServerField
import com.reelix.app.data.web.ServerFieldType
import com.reelix.app.data.web.ServerGroup
import com.reelix.app.data.web.ServerOption
import com.reelix.app.data.web.ServerSnapshot
import com.reelix.app.data.web.ServerSubscription
import com.reelix.app.data.web.SettingsWebServer
import com.reelix.app.data.web.shouldRunSettingsWebServer
import com.reelix.app.data.settings.SettingsRepository
import com.reelix.app.data.settings.SavedSubscription
import com.reelix.app.data.pan.PanAuthItem
import com.reelix.app.data.pan.PanCookieStore
import com.reelix.app.data.source.CategoryContent
import com.reelix.app.data.source.HomeContent
import com.reelix.app.data.source.SourceManager
import com.reelix.app.data.emby.EmbyClient
import com.reelix.app.data.webdav.WebDavClient
import com.reelix.app.data.smb.SmbClient
import com.reelix.app.data.source.jar.OnlineSearch
import com.reelix.app.data.source.jar.ParseExecutor
import com.reelix.app.data.source.jar.SniffRules
import com.reelix.app.data.source.jar.SourceProbe
import com.reelix.app.data.source.jar.WebViewSniffer
import com.reelix.app.data.source.jar.isDirectPlayback
import com.reelix.app.data.source.jar.playbackWebRequests
import com.reelix.app.data.source.jar.combinePlaybackHeaders
import com.reelix.app.data.source.online.OnlineCache
import com.reelix.app.data.source.online.OnlineCacheStore
import com.reelix.app.data.source.online.PlayResolutionCache
import com.reelix.app.data.source.online.OnlineSiteSnapshot
import com.reelix.app.ui.screen.player.ResumePoint
import com.reelix.app.data.repo.toMediaItem
import com.reelix.app.data.repo.withEffectiveArtwork
import com.reelix.app.data.repo.ProgressRepository
import com.reelix.app.data.repo.HistorySnapshotStore
import com.reelix.app.ui.nav.TopBar
import com.reelix.app.ui.nav.TopDest
import com.reelix.app.ui.nav.TopBarView
import com.reelix.app.ui.screen.detail.DetailView
import com.reelix.app.ui.screen.home.HomeView
import com.reelix.app.ui.screen.home.HomeCollectionItem
import com.reelix.app.ui.screen.library.LibraryView
import com.reelix.app.ui.screen.online.OnlineView
import com.reelix.app.ui.screen.online.OnlineViewState
import com.reelix.app.ui.screen.panauth.PanAuthScreen
import com.reelix.app.ui.screen.panlogin.PanLoginScreen
import com.reelix.app.ui.screen.player.PlayerScreen
import com.reelix.app.ui.component.KeyRouting
import com.reelix.app.ui.screen.search.OnlineSearchUiState
import com.reelix.app.ui.screen.search.SearchView
import com.reelix.app.ui.screen.search.SearchSession
import com.reelix.app.ui.theme.RxColors
import com.reelix.app.ui.theme.RxProvideTextSelection
import com.reelix.app.ui.theme.RxType
import com.reelix.app.ui.theme.ReelboxTheme
import com.reelix.app.ui.theme.layout.NativeThemeRegistry
import com.reelix.app.ui.theme.layout.NativeThemeId
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ensureActive
import com.reelix.app.R

private const val EXIT_WINDOW_MS = 2_000L

/**
 * 片库条目名单是否已经可信。
 *
 * `Ready` = 扫描完成，名单完整。`Idle` 有两种情况：没有启用任何片库源
 * （名单本来就空，可信），或配置了源但还没开始扫描（名单空但不可信）。
 */
internal fun libraryTitlesKnown(
    state: LibraryRepository.LibraryState,
    anySourceEnabled: Boolean,
): Boolean = when (state) {
    is LibraryRepository.LibraryState.Ready -> true
    is LibraryRepository.LibraryState.Idle -> !anySourceEnabled
    else -> false
}

private fun applySubscriptionAction(
    settings: SettingsRepository.AppSettings,
    values: Map<String, String>,
): SettingsRepository.AppSettings {
    val action = values["action"].orEmpty()
    val id = values["id"].orEmpty()
    val subscriptions = settings.savedSubscriptions
    return when (action) {
        "add", "update" -> {
            val url = values["url"].orEmpty().trim()
            require(url.length <= 2048 && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                "请输入有效的 http/https 订阅地址"
            }
            val editing = if (action == "update") subscriptions.firstOrNull { it.id == id }
                ?: error("订阅不存在或已被删除") else null
            val name = values["name"].orEmpty().trim().take(80).ifBlank {
                runCatching { java.net.URI(url).host }.getOrNull().orEmpty().ifBlank { url.take(48) }
            }
            val existingUrl = subscriptions.firstOrNull { it.url == url }
            val item = when {
                editing?.url == url -> editing.copy(name = name)
                existingUrl != null -> existingUrl.copy(name = name)
                else -> SavedSubscription(SettingsRepository.subscriptionId(url), name, url)
            }
            val next = when {
                editing != null -> subscriptions.mapNotNull { current ->
                    when {
                        current.id == editing.id -> item
                        current.id == item.id || current.url == url -> null
                        else -> current
                    }
                }
                existingUrl != null -> subscriptions.map { if (it.id == existingUrl.id) item else it }
                else -> subscriptions + item
            }
            settings.copy(savedSubscriptions = next, tvboxConfigUrl = url)
        }
        "activate" -> {
            val selected = subscriptions.firstOrNull { it.id == id } ?: error("订阅不存在或已被删除")
            settings.copy(tvboxConfigUrl = selected.url)
        }
        "delete" -> {
            val selected = subscriptions.firstOrNull { it.id == id } ?: error("订阅不存在或已被删除")
            val remaining = subscriptions.filterNot { it.id == id }
            val activeUrl = if (settings.tvboxConfigUrl == selected.url) remaining.firstOrNull()?.url.orEmpty()
            else settings.tvboxConfigUrl
            settings.copy(savedSubscriptions = remaining, tvboxConfigUrl = activeUrl)
        }
        else -> error("未知订阅操作")
    }
}

class MainActivity : ComponentActivity() {
    private val onlineViewModel: OnlineViewModel by lazy {
        ViewModelProvider(this)[OnlineViewModel::class.java]
    }
    private val playbackViewModel: PlaybackViewModel by lazy {
        ViewModelProvider(this)[PlaybackViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ★ 顺序修正（2026-11-06）：必须在 super.onCreate 之后调。
        //   之前放在 super 之前，窗口还没交给 Activity，edge-to-edge 的
        //   insets 监听会额外走一次重建。
        enableEdgeToEdge()
        setContent {
            ReelboxTheme {
                RxProvideTextSelection {
                    ReelboxRoot(
                        onlineVm = onlineViewModel,
                        playbackVm = playbackViewModel,
                    )
                }
            }
        }
    }
}

/**
 * 应用根 —— 状态机式导航。
 *
 * 三级层次（返回键逐级退）：
 *   播放页  →  详情页  →  首页/片库
 *
 * 为什么现在不用 Navigation-Compose：
 * 详情页有三套布局要反复对比调参，路由加进去反而妨碍快速验证。
 * 等 UI 定型再换。
 */
@Composable
private fun ReelboxRoot(
    onlineVm: OnlineViewModel,
    playbackVm: PlaybackViewModel,
) {
    val context = LocalContext.current

    val scope = rememberCoroutineScope()

    val onlineBrowseState by onlineVm.browse.collectAsStateWithLifecycle()
    val onlineSearch by onlineVm.search.collectAsStateWithLifecycle()
    val onlineDetailState by onlineVm.onlineDetail.collectAsStateWithLifecycle()
    val playResolveState by playbackVm.resolveState.collectAsStateWithLifecycle()

    val cachedSiteKeys = onlineBrowseState.cachedSiteKeys
    val onlineDetail = onlineDetailState.detail
    val onlineDetailLoading = onlineDetailState.loading
    val onlineSiteIndex = onlineBrowseState.siteIndex
    val onlineSiteKey = onlineBrowseState.siteKey
    val onlineHome = onlineBrowseState.home
    val onlineCategory = onlineBrowseState.category
    val onlineLoading = onlineBrowseState.loading
    val onlineCategoryLoading = onlineBrowseState.categoryLoading
    val onlineContentLoading = onlineBrowseState.contentLoading
    val onlineError = onlineBrowseState.error
    val onlineCategoryId = onlineBrowseState.categoryId

    var dest by remember { mutableStateOf(TopDest.HOME) }
    var detailItem by remember { mutableStateOf<MediaItem?>(null) }
    var detailSource by remember { mutableStateOf<DetailSource?>(null) }
    var playing by remember { mutableStateOf<PlayingTarget?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showPanLogin by remember { mutableStateOf(false) }
    var showPanAuth by remember { mutableStateOf(false) }
    // 从「配置类条目」进来时要直接定位到哪个网盘
    var pendingPanProvider by remember { mutableStateOf<PanCookieStore.Provider?>(null) }
    // 清除授权后递增，强制设置页重新读取已配置集合。
    var panAuthTick by remember { mutableIntStateOf(0) }

    // 在线海报墙的焦点位置。详情页会把在线页移出组合，所以必须由 Activity 这一层持有。
    //
    // ★ 刻意不用 mutableStateOf：焦点每移动一格都写 State 会让整个页面重组一次，
    //   正好抵消掉 RecyclerView 省下来的性能。这里只需要“离开页面前记住”，
    //   返回详情时 MainActivity 本来就会重组，读数组里的最新值即可。
    val onlinePosterIndex = remember { intArrayOf(0) }
    val onlineBrowse = remember { mutableMapOf<String, com.reelix.app.ui.component.PosterGridMemory>() }
    var restoreOnlinePosterFocus by remember { mutableStateOf(false) }
    var onlineViewRef by remember { mutableStateOf<OnlineView?>(null) }

    // 主界面改成 View 后，焦点下标必须由 Activity 持有：
    // 详情页会把当前页移出组合，页面内部的 remember 活不到返回那一刻。
    val homePosterIndex = remember { intArrayOf(0) }
    val homeBrowse = remember { com.reelix.app.ui.component.PosterGridMemory() }
    val libraryBrowse = remember { com.reelix.app.ui.component.PosterGridMemory() }
    val libraryPosterIndex = remember { intArrayOf(0) }
    val searchPosterIndex = remember { intArrayOf(0) }
    var restoreHomePosterFocus by remember { mutableStateOf(false) }
    var homeReturnRegion by remember { mutableStateOf("hero") }
    var restoreLibraryPosterFocus by remember { mutableStateOf(false) }
    var restoreSearchPosterFocus by remember { mutableStateOf(false) }
    var homeViewRef by remember { mutableStateOf<HomeView?>(null) }
    var libraryViewRef by remember { mutableStateOf<LibraryView?>(null) }
    var searchViewRef by remember { mutableStateOf<SearchView?>(null) }
    var topBarViewRef by remember { mutableStateOf<TopBarView?>(null) }
    var detailViewRef by remember { mutableStateOf<DetailView?>(null) }
    // 从播放页返回时，把焦点还给刚才那张选集卡（而不是顶部的"继续观看"）。
    var restoreDetailEpisodeFocus by remember { mutableStateOf(false) }
    var restoreSettingsButtonFocus by remember { mutableStateOf(false) }
    var settingsReturnKey by remember { mutableStateOf("settings") }
    val nativeSettingsSession = remember { NativeSettingsSession() }
    var nativeSettingsViewRef by remember { mutableStateOf<NativeSettingsView?>(null) }
    val searchSession = remember { SearchSession() }
    // 从哪个一级页面进入详情；返回时据此恢复对应海报墙的焦点。
    var detailOrigin by remember { mutableStateOf<TopDest?>(null) }

    // 播放页关闭后详情页的 AndroidView 会重建，等它挂上再要焦点。
    //
    // ★ 这里不能在开头就把 restoreDetailEpisodeFocus 置回 false：
    //   它本身是 LaunchedEffect 的 key，提前写回会让这次协程在第一个 delay
    //   结束前就被取消，重试循环一次都跑不到（返回焦点失败的根因之一）。
    //   只在成功或超时后清标记；详情页内部也会并行重试。
    androidx.compose.runtime.LaunchedEffect(playing, restoreDetailEpisodeFocus) {
        if (playing != null || !restoreDetailEpisodeFocus) return@LaunchedEffect
        repeat(25) { attempt ->
            kotlinx.coroutines.delay(if (attempt == 0) 80L else 120L)
            if (detailViewRef?.focusLastPlayedEpisode() == true) {
                restoreDetailEpisodeFocus = false
                return@LaunchedEffect
            }
        }
        restoreDetailEpisodeFocus = false
    }

    // 首页返回焦点：HomeView 重建后 hero/网格可能还没挂上，
    // 只请求一次会静默失败（焦点悬空，按方向键才被系统捡回来）。
    // 这里最多重试约 3 秒，而且以"目标区域真的拿到焦点"为准。
    androidx.compose.runtime.LaunchedEffect(dest, detailItem, restoreHomePosterFocus) {
        if (!restoreHomePosterFocus || detailItem != null || dest != TopDest.HOME) return@LaunchedEffect
        repeat(25) { attempt ->
            kotlinx.coroutines.delay(if (attempt == 0) 60L else 120L)
            val view = homeViewRef ?: return@repeat
            if (view.restoreFocusChecked(homePosterIndex[0], homeReturnRegion)) {
                restoreHomePosterFocus = false
                homeReturnRegion = "hero"
                return@LaunchedEffect
            }
        }
        restoreHomePosterFocus = false
        homeReturnRegion = "hero"
    }

    val heroFocus = remember { FocusRequester() }
    var topBarInitialFocusPending by remember { mutableStateOf(true) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<com.reelix.app.data.update.AppReleaseInfo?>(null) }
    LaunchedEffect(Unit) {
        if (!BuildConfig.PUBLIC_BUILD) return@LaunchedEffect
        val last = com.reelix.app.data.update.AppUpdateChecker.lastAutoCheckAt(context)
        if (!com.reelix.app.data.update.AppUpdateChecker.shouldRunAutoCheck(last, System.currentTimeMillis())) {
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(4_000)
        com.reelix.app.data.update.AppUpdateChecker.markAutoCheckNow(context)
        com.reelix.app.data.update.AppUpdateChecker.fetchLatestRelease().onSuccess { release ->
            if (com.reelix.app.data.update.AppUpdateChecker.isNewerVersion(BuildConfig.VERSION_NAME, release.tagName)) {
                availableUpdate = release
            }
        }
    }
    var exitReturnToTopBar by remember { mutableStateOf(false) }
    var exitReturnFocusView by remember { mutableStateOf<android.view.View?>(null) }
    val hostRootView = LocalView.current

    // 任何一级页面或覆盖层变化都关闭退出确认弹窗，避免状态残留。
    LaunchedEffect(dest, showSettings, showPanLogin, showPanAuth, detailItem, playing) {
        showExitConfirm = false
        homeViewRef?.freezeFocusReset = false
        exitReturnFocusView = null
    }
    // 2026-11-09：演示数据（MockData 的 9 部假电影）已移除。
    // 这里原本是 `remember { buildMockFeed() }`，无条件创建一份假 HomeFeed，
    // 只在"片库为空时的搜索列表"里用到 —— 那部分也一起去掉了。

    // ---- 设置（SharedPreferences，同步可读） ----
    val settingsRepo = remember { SettingsRepository(context) }
    val settings by settingsRepo.state.collectAsStateWithLifecycle()
    val settingsWebServer = remember { SettingsWebServer() }
    var settingsServerUrl by remember { mutableStateOf<String?>(null) }

    fun serverField(
        key: String,
        label: String,
        value: String,
        placeholder: String = "",
        hint: String = "",
        secret: Boolean = false,
    ) = ServerField(key, label, value, placeholder, hint, secret)

    fun artworkChannelUrl(kind: String): String =
        settingsRepo.current.artworkChannels.firstOrNull { it.kind == kind }?.baseUrl.orEmpty()

    fun artworkChannelDefault(kind: String): String =
        settingsRepo.current.artworkChannels.firstOrNull { it.kind == kind }?.defaultUrl.orEmpty()

    settingsWebServer.snapshotProvider = {
        val s = settingsRepo.current
        ServerSnapshot(
            version = BuildConfig.VERSION_NAME,
            deviceLabel = "Reelbox 设置",
            accessInfo = settingsWebServer.accessUrl(),
            subscriptions = s.savedSubscriptions.map { item ->
                ServerSubscription(
                    id = item.id,
                    name = item.name,
                    url = item.url,
                    active = item.url == s.tvboxConfigUrl,
                )
            },
            groups = listOfNotNull(
                ServerGroup(
                    key = "library",
                    title = "片库连接",
                    hint = "四个源可同时启用；手机填写 SMB 主机与共享名并保存后会自动启用 SMB。订阅库、网盘授权、任务和缓存在电视端操作。",
                    fields = listOf(
                        serverField("alistUrl", "Alist 服务地址", s.alistUrl, "http://192.168.1.100:5244"),
                        serverField("alistUser", "Alist 用户名", s.alistUser),
                        serverField("alistPass", "Alist 密码", s.alistPass, secret = true),
                        serverField("alistScanRoot", "扫描目录", s.alistScanRoot, "/", "Alist/WebDAV/Emby 共用"),
                        serverField("webdavUrl", "WebDAV 地址", s.webdavUrl, "http://192.168.1.100:8080/dav"),
                        serverField("webdavUser", "WebDAV 用户名", s.webdavUser),
                        serverField("webdavPass", "WebDAV 密码", s.webdavPass, secret = true),
                        serverField("embyUrl", "Emby/Jellyfin 地址", s.embyUrl, "http://192.168.1.100:8096"),
                        serverField("embyApiKey", "Emby/Jellyfin API Key", s.embyApiKey, secret = true),
                        serverField("embyUser", "Emby/Jellyfin 用户名", s.embyUser),
                        serverField("embyPass", "Emby/Jellyfin 密码", s.embyPass, secret = true),
                        serverField("smbHost", "SMB 主机 / IP", s.smbHost, "192.168.1.100（可选 :445）"),
                        serverField("smbShare", "SMB 共享名", s.smbShare, "movies"),
                        serverField("smbPath", "SMB 目录路径", s.smbPath, "/", "默认根目录 /"),
                        serverField("smbUser", "SMB 用户名", s.smbUser, "", "留空尝试匿名连接"),
                        serverField("smbPass", "SMB 密码", s.smbPass, secret = true),
                    ),
                ),
                ServerGroup(
                    key = "tvbox",
                    title = "在线源 · 订阅",
                    hint = "可保存多条 TVBox 订阅；设为当前或新增后电视会加载对应配置。",
                    fields = emptyList(),
                ),
                if (!BuildConfig.PUBLIC_BUILD) {
                    ServerGroup(
                        key = "tmdb",
                        title = "海报与资料",
                        hint = "这里编辑 API Key 和渠道地址；启用、语言、优先顺序及连接测试仍在电视端设置。",
                        fields = listOf(
                            serverField("tmdbApiKey", "API Key (v3)", s.tmdbApiKey, "32 位十六进制", secret = true),
                            serverField("streamxUrl", "Streamx 地址", artworkChannelUrl("STREAMX"), artworkChannelDefault("STREAMX")),
                            serverField("tvmazeUrl", "TVmaze 地址", artworkChannelUrl("TVMAZE"), artworkChannelDefault("TVMAZE")),
                            serverField("doubanUrl", "豆瓣地址", artworkChannelUrl("DOUBAN"), artworkChannelDefault("DOUBAN")),
                        ),
                    )
                } else null,
            ),
        )
    }

    settingsWebServer.saveHandler = { group, values ->
        settingsRepo.update { s ->
            when (group) {
                "library" -> {
                    val nextSmbHost = values["smbHost"]?.trim() ?: s.smbHost
                    val nextSmbShare = values["smbShare"]?.trim() ?: s.smbShare
                    val autoEnableSmb = !s.smbEnabled && s.smbHost.isBlank() &&
                        nextSmbHost.isNotBlank() && nextSmbShare.isNotBlank()
                    s.copy(
                        alistUrl = values["alistUrl"]?.trim() ?: s.alistUrl,
                        alistUser = values["alistUser"]?.trim() ?: s.alistUser,
                        alistPass = values["alistPass"] ?: s.alistPass,
                        alistScanRoot = values["alistScanRoot"]?.trim()?.ifBlank { "/" } ?: s.alistScanRoot,
                        webdavUrl = values["webdavUrl"]?.trim() ?: s.webdavUrl,
                        webdavUser = values["webdavUser"]?.trim() ?: s.webdavUser,
                        webdavPass = values["webdavPass"] ?: s.webdavPass,
                        embyUrl = values["embyUrl"]?.trim() ?: s.embyUrl,
                        embyApiKey = values["embyApiKey"]?.trim() ?: s.embyApiKey,
                        embyUser = values["embyUser"]?.trim() ?: s.embyUser,
                        embyPass = values["embyPass"] ?: s.embyPass,
                        smbEnabled = if (autoEnableSmb) true else s.smbEnabled,
                        smbHost = nextSmbHost,
                        smbShare = nextSmbShare,
                        smbPath = values["smbPath"]?.trim()?.ifBlank { "/" } ?: s.smbPath,
                        smbUser = values["smbUser"]?.trim() ?: s.smbUser,
                        smbPass = values["smbPass"] ?: s.smbPass,
                    )
                }
                "subscriptions" -> applySubscriptionAction(s, values)
                "tmdb" -> if (BuildConfig.PUBLIC_BUILD) s else {
                    val nextKey = values["tmdbApiKey"]?.trim() ?: s.tmdbApiKey
                    if (nextKey != s.tmdbApiKey) com.reelix.app.data.tmdb.TmdbClient.clearCache()
                    val urls = mapOf(
                        "STREAMX" to values["streamxUrl"],
                        "TVMAZE" to values["tvmazeUrl"],
                        "DOUBAN" to values["doubanUrl"],
                    )
                    val channels = s.artworkChannels.toMutableList()
                    urls.forEach { (kind, url) ->
                        if (url != null) {
                            val index = channels.indexOfFirst { it.kind == kind }
                            if (index >= 0) channels[index] = channels[index].copy(baseUrl = url.trim())
                            else channels += com.reelix.app.data.image.ArtworkChannel(kind = kind, baseUrl = url.trim())
                        }
                    }
                    s.copy(tmdbApiKey = nextKey, artworkChannels = channels)
                }
                else -> s
            }
        }
        "已保存"
    }

    val nativeTheme = remember(settings.appearance.layoutTheme) { NativeThemeRegistry.create(settings.appearance.layoutTheme) }
    // 「立体海报」是首页-only 主题：详情与顶部导航保持默认布局。
    val nonHomeTheme = nativeTheme?.takeUnless { it.id == NativeThemeId.COVERFLOW }
    LaunchedEffect(settings.appearance) {
        val safe = TopDest.valueOf(settings.appearance.safePage(dest.name))
        if (safe != dest) {
            dest = safe
            topBarViewRef?.post { topBarViewRef?.focusHome() }
        }
        detailOrigin = detailOrigin?.let { TopDest.valueOf(settings.appearance.safePage(it.name)) }
    }

    // ---- 片库（真实 Alist） ----
    // 地址变了就重建 client，避免一直用旧地址
    // Every configured source joins one library; only non-empty addresses are used.
    val configuredLibrarySources = remember(
        settings.alistUrl, settings.webdavUrl, settings.embyUrl, settings.smbHost, settings.smbShare,
        settings.alistEnabled, settings.webdavEnabled, settings.embyEnabled, settings.smbEnabled,
        settings.pan115WebEnabled,
        settings.quarkWebEnabled,
        settings.ucWebEnabled,
        settings.cloud189TvEnabled,
    ) {
        buildMap {
            if (settings.alistEnabled && settings.alistUrl.isNotBlank()) put("alist", Unit)
            if (settings.webdavEnabled && settings.webdavUrl.isNotBlank()) put("webdav", Unit)
            if (settings.embyEnabled && settings.embyUrl.isNotBlank()) put("emby", Unit)
            if (settings.smbEnabled && settings.smbHost.isNotBlank() && settings.smbShare.isNotBlank()) put("smb", Unit)
            if (settings.pan115WebEnabled) put("pan115_web", Unit)
            if (settings.quarkWebEnabled) put(com.reelix.app.data.cloudpan.CloudPanKeys.QUARK_WEB, Unit)
            if (settings.ucWebEnabled) put(com.reelix.app.data.cloudpan.CloudPanKeys.UC_WEB, Unit)
            if (settings.cloud189TvEnabled) put(com.reelix.app.data.cloudpan.CloudPanKeys.CLOUD189_TV, Unit)
        }.keys.toList()
    }
    val libraryUrl = when {
        settings.librarySource.equals("WEBDAV", ignoreCase = true) -> settings.webdavUrl
        settings.librarySource.equals("EMBY", ignoreCase = true) -> settings.embyUrl
        settings.librarySource.equals("SMB", ignoreCase = true) -> "smb://${settings.smbHost}/${settings.smbShare}"
        else -> settings.alistUrl
    }
    val libraryUser = when {
        settings.librarySource.equals("WEBDAV", ignoreCase = true) -> settings.webdavUser
        settings.librarySource.equals("EMBY", ignoreCase = true) -> settings.embyUser
        settings.librarySource.equals("SMB", ignoreCase = true) -> settings.smbUser
        else -> settings.alistUser
    }
    val libraryPass = when {
        settings.librarySource.equals("WEBDAV", ignoreCase = true) -> settings.webdavPass
        settings.librarySource.equals("EMBY", ignoreCase = true) -> settings.embyPass
        settings.librarySource.equals("SMB", ignoreCase = true) -> settings.smbPass
        else -> settings.alistPass
    }
    val libraryRepo = remember(
        settings.librarySource,
        settings.alistUrl,
        settings.alistUser,
        settings.alistPass,
        settings.alistScanRoot,
        settings.webdavUrl,
        settings.webdavUser,
        settings.webdavPass,
        settings.embyUrl,
        settings.embyApiKey,
        settings.embyUser,
        settings.embyPass,
        settings.smbHost,
        settings.smbShare,
        settings.smbPath,
        settings.smbUser,
        settings.smbPass,
        settings.alistEnabled,
        settings.webdavEnabled,
        settings.embyEnabled,
        settings.smbEnabled,
        settings.pan115WebEnabled,
        settings.quarkWebEnabled,
        settings.ucWebEnabled,
        settings.cloud189TvEnabled,
    ) {
        LibraryRepository(buildMap {
            if (settings.alistEnabled && settings.alistUrl.isNotBlank()) put("alist", AlistClient(baseUrl = settings.alistUrl))
            if (settings.webdavEnabled && settings.webdavUrl.isNotBlank())
                put("webdav", WebDavClient(settings.webdavUrl, settings.webdavUser, settings.webdavPass))
            if (settings.embyEnabled && settings.embyUrl.isNotBlank())
                put("emby", EmbyClient(settings.embyUrl, settings.embyApiKey, settings.embyUser, settings.embyPass))
            if (settings.smbEnabled && settings.smbHost.isNotBlank() && settings.smbShare.isNotBlank())
                put("smb", SmbClient(settings.smbHost, settings.smbShare, settings.smbPath, settings.smbUser, settings.smbPass))
            if (settings.pan115WebEnabled)
                put("pan115_web", com.reelix.app.data.pan115.Pan115Client(com.reelix.app.data.pan115.Pan115CredentialStore.create(context)))
            if (settings.quarkWebEnabled)
                put(
                    com.reelix.app.data.cloudpan.CloudPanKeys.QUARK_WEB,
                    com.reelix.app.data.cloudpan.QuarkUcClient(
                        com.reelix.app.data.cloudpan.CloudPanProviderConfig.QUARK,
                        com.reelix.app.data.cloudpan.CloudPanCredentialStore.create(context, com.reelix.app.data.cloudpan.CloudPanKeys.QUARK_WEB),
                    ),
                )
            if (settings.ucWebEnabled)
                put(
                    com.reelix.app.data.cloudpan.CloudPanKeys.UC_WEB,
                    com.reelix.app.data.cloudpan.QuarkUcClient(
                        com.reelix.app.data.cloudpan.CloudPanProviderConfig.UC,
                        com.reelix.app.data.cloudpan.CloudPanCredentialStore.create(context, com.reelix.app.data.cloudpan.CloudPanKeys.UC_WEB),
                    ),
                )
            if (settings.cloud189TvEnabled)
                put(
                    com.reelix.app.data.cloudpan.CloudPanKeys.CLOUD189_TV,
                    com.reelix.app.data.cloudpan.Cloud189TvClient(
                        com.reelix.app.data.cloudpan.CloudPanCredentialStore.create(context, com.reelix.app.data.cloudpan.CloudPanKeys.CLOUD189_TV),
                    ),
                )
        }.ifEmpty { mapOf("alist" to AlistClient(baseUrl = settings.alistUrl)) })
    }
    // Emby authenticates with its API key; the others use user/password.
    val librarySourceCredentials = {
        buildMap {
            put("alist", settings.alistUser to settings.alistPass)
            put("webdav", settings.webdavUser to settings.webdavPass)
            put("emby", settings.embyUser to settings.embyApiKey)
            put("smb", settings.smbUser to settings.smbPass)
            put("pan115_web", "qr" to "qr")
            put(com.reelix.app.data.cloudpan.CloudPanKeys.QUARK_WEB, "qr" to "qr")
            put(com.reelix.app.data.cloudpan.CloudPanKeys.UC_WEB, "qr" to "qr")
            put(com.reelix.app.data.cloudpan.CloudPanKeys.CLOUD189_TV, "qr" to "qr")
        }
    }
    val librarySourceAddresses = {
        buildMap {
            put("alist", settings.alistUrl)
            put("webdav", settings.webdavUrl)
            put("emby", settings.embyUrl)
            put("smb", if (settings.smbHost.isBlank()) "" else "smb://${settings.smbHost}/${settings.smbShare}")
            put("pan115_web", "https://webapi.115.com")
            put(com.reelix.app.data.cloudpan.CloudPanKeys.QUARK_WEB, "https://pan.quark.cn")
            put(com.reelix.app.data.cloudpan.CloudPanKeys.UC_WEB, "https://drive.uc.cn")
            put(com.reelix.app.data.cloudpan.CloudPanKeys.CLOUD189_TV, "https://api.cloud.189.cn")
        }
    }
    val libraryState by libraryRepo.state.collectAsStateWithLifecycle()
    var homeCollection by remember(libraryRepo) { mutableStateOf(emptyList<HomeCollectionItem>()) }
    LaunchedEffect(libraryState, libraryRepo) {
        (libraryState as? LibraryRepository.LibraryState.Ready)?.let { ready ->
            homeCollection = ready.entries.map { entry -> HomeCollectionItem(entry.item,
                entry.files.map { it.firstSeenAt }.filter { it > 0 }.minOrNull() ?: 0L, entry.activityAt) }
        }
    }
    val libraryScanProgress by libraryRepo.scanProgress.collectAsStateWithLifecycle()
    val libraryTaskStatus by libraryRepo.scanStatus.collectAsStateWithLifecycle()
    var libraryRefreshRequested by remember(libraryRepo) { mutableStateOf(false) }
    var libraryRefreshResult by remember(libraryRepo) { mutableStateOf<String?>(null) }
    LaunchedEffect(libraryRefreshResult, libraryScanProgress) {
        val result = libraryRefreshResult ?: return@LaunchedEffect
        if (libraryScanProgress != null) return@LaunchedEffect
        kotlinx.coroutines.delay(6_000)
        if (libraryRefreshResult == result) libraryRefreshResult = null
    }
    var libraryArtworkTick by remember(libraryRepo) { mutableStateOf(0) }
    // 片库换图是异步完成的（对话框先关、后台再写盘），
    // 成功后必须让详情页重新取一次资料，否则只有海报变、简介/演职员还是旧的。
    androidx.compose.runtime.DisposableEffect(libraryRepo) {
        val downloads = com.reelix.app.data.image.LibraryArtworkDownloads.get(context)
        // setCover 已经写入了新的 binding；这里只需要让详情页的资料 effect 重跑。
        downloads.onSucceeded = { libraryArtworkTick++ }
        onDispose { downloads.onSucceeded = null }
    }
    var libraryArtworkProgress by remember(libraryRepo) { mutableStateOf<String?>(null) }
    val refreshLibrary by androidx.compose.runtime.rememberUpdatedState<() -> Unit>({
        if (!libraryRefreshRequested && libraryScanProgress == null) {
            libraryRefreshRequested = true
            libraryRefreshResult = null
            scope.launch {
                try {
                    val result = libraryRepo.load(
                        username = libraryUser, password = libraryPass,
                        root = settings.alistScanRoot.ifBlank { "/" },
                        messages = libraryLoadingMessages(context), force = true,
                        cacheContext = context, serverUrl = libraryUrl,
                        sourceCredentials = librarySourceCredentials(),
                        sourceAddresses = librarySourceAddresses(),
                    )
                    if (result.isSuccess) {
                        val entries = (libraryRepo.state.value as? LibraryRepository.LibraryState.Ready)?.entries.orEmpty()
                        val failures = libraryRepo.currentScan?.failures.orEmpty()
                        libraryRefreshResult = if (failures.isEmpty()) context.getString(R.string.library_refresh_done, entries.size)
                            else context.getString(R.string.library_scan_partial, entries.size, failures.size,
                                failures.take(3).joinToString("\n") { "${it.path}: ${it.message}" })
                        Toast.makeText(context, libraryRefreshResult, Toast.LENGTH_LONG).show()
                        // Scanning is complete; image scraping must not block another manual refresh.
                        libraryArtworkTick++
                    } else {
                        libraryRefreshResult = context.getString(R.string.library_error, result.exceptionOrNull()?.message.orEmpty())
                        Toast.makeText(context, context.getString(R.string.library_error,
                            result.exceptionOrNull()?.message.orEmpty()), Toast.LENGTH_LONG).show()
                    }
                } finally {
                    libraryRefreshRequested = false
                }
            }
        }
    })
    val libraryStats by libraryRepo.stats.collectAsStateWithLifecycle()
    val posterRevision by PosterFetcher.revision.collectAsState()
    val manageLibraryDirectories by androidx.compose.runtime.rememberUpdatedState<() -> Unit>({
        com.reelix.app.ui.screen.library.LibraryDialogs.directories(context, libraryRepo, settings.alistScanRoot.ifBlank { "/" })
    })

    // ---- 在线源（TVBox jar，由 OnlineViewModel 持有单一实例） ----
    val onlineCache = onlineVm.onlineCache
    val sourceManager = onlineVm.sourceManager
    val sourceState by sourceManager.state.collectAsStateWithLifecycle()
    val libraryArtworkLoader = remember(context) { com.reelix.app.data.image.LibraryArtworkLoader(context) }
    val artworkTaskStatus by libraryArtworkLoader.batchStatus.collectAsStateWithLifecycle()
    val libraryArtworkItems = (libraryState as? LibraryRepository.LibraryState.Ready)?.entries?.map { it.item }.orEmpty()
    val artworkIdentity: List<List<Any?>> = libraryArtworkItems.map { listOf(it.id, it.title, it.year, it.kind) }
    var restoredArtworkIdentity by remember(libraryRepo) { mutableStateOf<List<List<Any?>>?>(null) }
    LaunchedEffect(libraryRepo, artworkIdentity) {
        libraryArtworkLoader.restore(libraryArtworkItems) { id, cover -> libraryRepo.setAutomaticCover(id, cover) }
        restoredArtworkIdentity = artworkIdentity
    }
    val artworkSite = (sourceState as? SourceManager.State.Ready)?.sites?.firstOrNull { it.site.key == onlineSiteKey }
    val changeLibraryArtwork by androidx.compose.runtime.rememberUpdatedState<(MediaItem) -> Unit>({ item ->
        if (item.fromLibrary) {
            com.reelix.app.ui.screen.library.LibraryDialogs.artwork(
                context, libraryRepo, item,
                searchCandidates = { query ->
                    val current = settingsRepo.current
                    libraryArtworkLoader.searchManualUpdates(query, artworkSite, current.tmdbApiKey,
                        current.tmdbEnabled, current.tmdbLanguage,
                        channels = current.artworkChannels,
                        order = current.artworkOrder)
                },
                filterSources = com.reelix.app.data.image.manualArtworkFilterSources(
                    tmdbEnabled = settingsRepo.current.tmdbEnabled,
                    apiKey = settingsRepo.current.tmdbApiKey,
                    onlineAvailable = artworkSite != null,
                    channels = settingsRepo.current.artworkChannels,
                    order = settingsRepo.current.artworkOrder,
                ),
            )
        } else {
            // Online items: poster-only override, keyed by source + vod id.
            com.reelix.app.ui.screen.library.LibraryDialogs.artwork(
                context, libraryRepo, item,
                searchCandidates = { query ->
                    val current = settingsRepo.current
                    libraryArtworkLoader.searchManualUpdates(query, artworkSite, current.tmdbApiKey,
                        current.tmdbEnabled, current.tmdbLanguage,
                        channels = current.artworkChannels,
                        order = current.artworkOrder)
                },
                onlineOnly = true,
                filterSources = com.reelix.app.data.image.manualArtworkFilterSources(
                    tmdbEnabled = settingsRepo.current.tmdbEnabled,
                    apiKey = settingsRepo.current.tmdbApiKey,
                    onlineAvailable = artworkSite != null,
                    channels = settingsRepo.current.artworkChannels,
                    order = settingsRepo.current.artworkOrder,
                ),
                onOnlineApplied = { identity ->
                    val updated = libraryRepo.effectiveArtwork(item)
                    detailItem = updated
                    onlineVm.refreshDetailArtwork { detailItem -> libraryRepo.effectiveArtwork(detailItem) }
                    // 有作品身份才按新作品重取资料；没有身份就只换图，
                    // 绝不再拿旧片名去猜一份“资料”。
                    if (identity != null) {
                        com.reelix.app.data.image.OnlineMetadataStore.remove(item)
                        libraryArtworkTick++
                    }
                    onlineViewRef?.refreshPosters()
                },
            )
        }
    })
    LaunchedEffect(libraryRepo, artworkIdentity, restoredArtworkIdentity, artworkSite, sourceState::class, settings.tvboxConfigUrl,
        settings.tmdbApiKey, settings.tmdbEnabled, settings.tmdbLanguage, settings.artworkChannels,
        settings.artworkOrder, libraryArtworkTick) {
        if (libraryArtworkItems.isEmpty()) return@LaunchedEffect
        if (restoredArtworkIdentity != artworkIdentity) return@LaunchedEffect
        // Wait for the chosen online source before batch artwork lookup.
        if (settings.tvboxConfigUrl.isNotBlank() && sourceState !is SourceManager.State.Ready && sourceState !is SourceManager.State.Error) return@LaunchedEffect
        if ((sourceState as? SourceManager.State.Ready)?.sites?.isNotEmpty() == true && onlineSiteKey.isBlank()) return@LaunchedEffect
        try {
            libraryArtworkLoader.load(libraryArtworkItems, artworkSite, settings.tvboxConfigUrl,
                if (settings.tmdbEnabled) settings.tmdbApiKey else "", settings.tmdbLanguage,
                channels = settings.artworkChannels,
                order = settings.artworkOrder,
                progress = { done, total ->
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        libraryArtworkProgress = context.getString(R.string.library_artwork_progress, done, total)
                    }
                }, apply = { id, cover -> libraryRepo.setAutomaticCover(id, cover) })
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { android.util.Log.w("LibraryArtwork", "Automatic artwork deferred", e) }
        finally { libraryArtworkProgress = null }
    }
    // 订阅就绪后由 OnlineViewModel 平滑切换缓存站点 → 实时站点。
    LaunchedEffect(sourceState) {
        val ready = sourceState as? SourceManager.State.Ready ?: return@LaunchedEffect
        onlineVm.onSourceReady(ready.sites)
    }
    // 站点实测结果：加载完自动探一遍，让用户知道哪些源真的能用
    var probeResults by remember { mutableStateOf<List<SourceProbe.Result>>(emptyList()) }
    var probing by remember { mutableStateOf(false) }

    // ---- 播放进度（Room） ----
    // 搜索历史已挪到 ReelboxApp.onCreate 里初始化（这里是 composable 主体，
    // 每次重组都会执行，不该放 Application 级初始化）。

    val progressRepo = remember { ProgressRepository.create(context) }
    LaunchedEffect(progressRepo) {
        if (BuildConfig.COEXIST_TEST) {
            runCatching { com.reelix.app.data.repo.DemoHistory.seedIfEmpty(progressRepo) }
        }
    }
    val mediaCacheRepo = remember(progressRepo, libraryRepo) {
        MediaCacheRepository(context, progressRepo, libraryRepo)
    }

    /**
     * A deleted episode must not erase the whole work from history.
     * If it was the resume point, move to the nearest surviving episode; otherwise do nothing.
     */
    suspend fun advanceHistoryPastDeleted(
        entry: com.reelix.app.data.alist.AlistLibraryBuilder.LibraryEntry,
        deleted: com.reelix.app.data.model.Episode,
    ) {
        val record = runCatching { progressRepo.find(entry.item.id) }.getOrNull() ?: return
        val ordered = entry.episodes
        val deletedAt = ordered.indexOfFirst { it.playId == deleted.playId }
        if (deletedAt < 0) return
        val wasCurrent = record.sourceId == deleted.playId ||
            (record.routeName == "片库" && record.episodeIndex == deleted.index)
        if (!wasCurrent) return
        val replacement = ordered.getOrNull(deletedAt + 1) ?: ordered.getOrNull(deletedAt - 1)
        if (replacement == null) {
            runCatching { progressRepo.delete(entry.item.id) }
        } else {
            runCatching {
                progressRepo.save(
                    item = entry.item.copy(sourceId = replacement.playId),
                    episodeIndex = replacement.index,
                    episodeName = replacement.displayName,
                    routeName = record.routeName,
                    positionMs = 0,
                    durationMs = 0,
                    force = true,
                )
            }
        }
    }
    // Startup restores the last history list before Room's Flow can deliver its first value.
    // ★ 读快照必须发生在本次 composition 的 remember 计算里；
    //   放进 LaunchedEffect 会晚一帧，首页 Hero 就会先空出来再出现。
    val initialHistory = remember { HistorySnapshotStore.load(context) }
    var historySnapshot by remember { mutableStateOf(initialHistory) }
    var firstHistoryReady by remember { mutableStateOf(historySnapshot != null) }
    // First frame uses a direct query; the Flow then keeps it current.
    LaunchedEffect(progressRepo) {
        // ★ 已有快照就**不要再查库**（2026-11-06）。
        //
        //   原来的写法是无条件 `historySnapshot = snapshotAll()`：快照明明已经
        //   能画首屏，却在首帧后几十毫秒被全表查询结果再覆盖一次，触发首页
        //   整页重建（比首帧本身还贵）。
        //   现在只在本机还没快照（首次安装 / 快照损坏）时兜底查一次。
        if (historySnapshot == null) {
            historySnapshot = runCatching { progressRepo.snapshotAll() }.getOrDefault(emptyList())
        }
    }
    // 首页是「播放历史页」，要显示全部记录（不设上限），不能像原来那样只取 20 条
    // Null means Room has not emitted yet; an emitted empty list means the last history entry was deleted.
    val observedHistory = remember(progressRepo) {
        progressRepo.observeAllHistory().map { records -> records as List<com.reelix.app.data.db.PlayProgressEntity>? }
    }
    val historyFlow by observedHistory.collectAsStateWithLifecycle(initialValue = null)
    val history = historyFlow ?: historySnapshot.orEmpty()

    val currentLibraryEntriesForSetup = (libraryState as? LibraryRepository.LibraryState.Ready)?.entries.orEmpty()
    val hasConfiguredSources = hasAnyMediaSourceConfigured(
        tvboxConfigUrl = settings.tvboxConfigUrl,
        alistEnabled = settings.alistEnabled,
        alistUrl = settings.alistUrl,
        webdavEnabled = settings.webdavEnabled,
        webdavUrl = settings.webdavUrl,
        embyEnabled = settings.embyEnabled,
        embyUrl = settings.embyUrl,
        smbEnabled = settings.smbEnabled,
        smbHost = settings.smbHost,
        smbShare = settings.smbShare,
        onlineSiteCount = sourceManager.sites().size,
        libraryItemCount = currentLibraryEntriesForSetup.size,
    )
    val isHomeSetupVisible = dest == TopDest.HOME &&
        detailItem == null &&
        playing == null &&
        !showPanLogin &&
        !showPanAuth &&
        com.reelix.app.ui.screen.home.resolveHomeEmptyMode(
            hasHistory = history.isNotEmpty(),
            initialLoading = !firstHistoryReady,
            deleteMode = false,
            hasConfiguredSources = hasConfiguredSources,
        ) == com.reelix.app.ui.screen.home.HomeEmptyMode.NEEDS_SETUP
    val shouldRunWebServer = shouldRunSettingsWebServer(
        showSettings = showSettings,
        isHomeSetupVisible = isHomeSetupVisible,
    )
    DisposableEffect(shouldRunWebServer) {
        if (shouldRunWebServer) {
            settingsWebServer.start()
            settingsServerUrl = if (settingsWebServer.isRunning()) settingsWebServer.accessUrl() else null
        } else {
            settingsWebServer.stop()
            settingsServerUrl = null
        }
        onDispose {
            settingsWebServer.stop()
            settingsServerUrl = null
        }
    }

    // 冷启动的默认焦点：首次未配置任何片源且无历史时，直接聚焦首页扫码引导的「我已填写，刷新开始」；
    // 否则默认聚焦顶部导航栏「首页」。请求只发一次，避免之后从设置/详情返回时又被拉回。
    LaunchedEffect(
        topBarInitialFocusPending,
        topBarViewRef,
        homeViewRef,
        firstHistoryReady,
        history.size,
        settings.tvboxConfigUrl,
        settings.alistEnabled,
        settings.alistUrl,
        settings.webdavEnabled,
        settings.webdavUrl,
        settings.embyEnabled,
        settings.embyUrl,
        settings.smbEnabled,
        settings.smbHost,
        settings.smbShare,
        dest,
        showSettings,
        showPanLogin,
        showPanAuth,
        detailItem,
        playing,
    ) {
        if (!topBarInitialFocusPending || showSettings || showPanLogin || showPanAuth || detailItem != null || playing != null) return@LaunchedEffect
        val configured = hasAnyMediaSourceConfigured(
            tvboxConfigUrl = settings.tvboxConfigUrl,
            alistEnabled = settings.alistEnabled,
            alistUrl = settings.alistUrl,
            webdavEnabled = settings.webdavEnabled,
            webdavUrl = settings.webdavUrl,
            embyEnabled = settings.embyEnabled,
            embyUrl = settings.embyUrl,
            smbEnabled = settings.smbEnabled,
            smbHost = settings.smbHost,
            smbShare = settings.smbShare,
            onlineSiteCount = sourceManager.sites().size,
        )
        if (!configured && !firstHistoryReady) return@LaunchedEffect
        if (!configured && history.isEmpty() && dest == TopDest.HOME) {
            val view = homeViewRef ?: return@LaunchedEffect
            view.doOnLayout {
                view.post {
                    val eligible = homeViewRef === view && view.isAttachedToWindow && topBarInitialFocusPending &&
                        !showSettings && !showPanLogin && !showPanAuth && detailItem == null && playing == null
                    if (eligible && view.focusFirst()) {
                        topBarInitialFocusPending = false
                    }
                }
            }
            return@LaunchedEffect
        }
        val view = topBarViewRef ?: return@LaunchedEffect
        view.doOnLayout {
            view.post {
                val eligible = topBarViewRef === view && view.isAttachedToWindow && topBarInitialFocusPending &&
                    !showSettings && !showPanLogin && !showPanAuth && detailItem == null && playing == null
                val ok = eligible && view.focusHome()
                if (ok) topBarInitialFocusPending = false
            }
        }
    }

    // ---- 海报缓存：每天一次，在「App 进入后台」时清掉 7 天没看过的图 ----
    //
    // 为什么放 onStop 而不是启动时：
    //   清理要逐个 remove 文件，几百毫秒到 2 秒。启动时跑会和首屏海报加载抢
    //   电视那点 eMMC 带宽；切后台时用户已经不看屏幕了，随便它跑。
    // 为什么必须等数据就绪：
    //   保护名单 = 历史 + 片库。这两个都是异步加载的，片库还要连 Alist 扫描。
    //   名单不完整时清理 = 随机删图，所以宁可这一轮不清。
    val latestHistoryForCache by androidx.compose.runtime.rememberUpdatedState(history)
    val latestLibStateForCache by androidx.compose.runtime.rememberUpdatedState(libraryState)
    val latestHistoryReady by androidx.compose.runtime.rememberUpdatedState(firstHistoryReady)
    val latestOnlineHomeForCache by androidx.compose.runtime.rememberUpdatedState(onlineHome)
    val latestOnlineCategoryForCache by androidx.compose.runtime.rememberUpdatedState(onlineCategory)
    val latestOnlineSearchForCache by androidx.compose.runtime.rememberUpdatedState(onlineSearch)
    val cacheLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(cacheLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event != androidx.lifecycle.Lifecycle.Event.ON_STOP) return@LifecycleEventObserver
            val libState = latestLibStateForCache
            val libReady = libState is LibraryRepository.LibraryState.Ready ||
                libState is LibraryRepository.LibraryState.Idle
            if (!latestHistoryReady || !libReady) return@LifecycleEventObserver

            val libEntries = (libState as? LibraryRepository.LibraryState.Ready)?.entries.orEmpty()
            scope.launch {
                mediaCacheRepo.purgeStaleArtworkIfDue(
                    history = latestHistoryForCache,
                    libraryEntries = libEntries,
                    onlineHome = latestOnlineHomeForCache,
                    onlineCategory = latestOnlineCategoryForCache,
                    onlineSearch = latestOnlineSearchForCache,
                )
            }
        }
        cacheLifecycle.lifecycle.addObserver(observer)
        onDispose { cacheLifecycle.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(historySnapshot, historyFlow) {
        if (historyFlow != null) {
            historySnapshot = historyFlow
            firstHistoryReady = true
        }
    }
    val progressMap by progressRepo.observeProgressMap()
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    LaunchedEffect(libraryRepo, libraryState) {
        val entries = (libraryState as? LibraryRepository.LibraryState.Ready)?.entries ?: return@LaunchedEffect
        runCatching { progressRepo.migrateLibrary(context, entries) }
            .onFailure { android.util.Log.e("LibraryHistory", "History migration deferred; original records retained", it) }
    }
    LaunchedEffect(historySnapshot) {
        val snap = historySnapshot ?: return@LaunchedEffect
        // ★ 必须丢到 IO：encode + 写盘是阻塞操作，原来在 LaunchedEffect 里
        //   直接调 = 在主线程跑，每次历史变化都会卡一下（启动时历史刚从 Room
        //   回来，正好撞上首帧）。
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            HistorySnapshotStore.save(context, snap)
        }
    }

    // ★ 本地恢复不受自动扫描开关控制，也不能因切换导航而取消。
    var libraryOpened by remember(libraryRepo) { mutableStateOf(false) }
    LaunchedEffect(dest, libraryRepo) {
        if (dest == TopDest.LIBRARY || dest == TopDest.SEARCH) libraryOpened = true
    }
    LaunchedEffect(
        libraryRepo,
        libraryOpened,
        settings.autoScan,
    ) {
        val libraryNeedsLoad =
            libraryState is LibraryRepository.LibraryState.Idle ||
                libraryState is LibraryRepository.LibraryState.Error
        if (!settings.autoScan) libraryRepo.resetAutomaticCheck()
        if (libraryNeedsLoad || (libraryOpened && settings.autoScan)) {
            // 进页面时**优先用缓存**（force = false）：
            // 有缓存就秒开，没缓存才完整扫描。
            // 用户手动点「刷新」时传 force = true。
            libraryRepo.load(
                username = libraryUser,
                password = libraryPass,
                root = settings.alistScanRoot.ifBlank { "/" },
                messages = libraryLoadingMessages(context),
                force = false,
                cacheContext = context,
                serverUrl = libraryUrl,
                sourceCredentials = librarySourceCredentials(),
                sourceAddresses = librarySourceAddresses(),
                allowScan = libraryOpened && settings.autoScan && settings.libraryAutoRefresh,
                checkForUpdates = libraryOpened && settings.autoScan && settings.libraryAutoRefresh,
            )
        }
    }

    // 清理过期进度（一次性）
    LaunchedEffect(Unit) {
        runCatching { progressRepo.purgeOld() }
    }

    /** 启动时自动加载订阅 —— 由 OnlineViewModel 负责去重与缓存恢复。 */
    LaunchedEffect(settings.tvboxConfigUrl) {
        onlineVm.loadSubscription(settings.tvboxConfigUrl, sourceState)
    }

    LaunchedEffect(dest, onlineSiteKey, sourceState, onlineBrowseState.cacheTick) {
        if (dest != TopDest.ONLINE) return@LaunchedEffect
        onlineVm.loadHome(sourceState)
    }

    LaunchedEffect(dest, onlineSiteKey, onlineCategoryId, sourceState, onlineBrowseState.cacheTick) {
        if (dest != TopDest.ONLINE) return@LaunchedEffect
        onlineVm.loadCategory()
    }

    BackHandler(enabled = showSettings && !showPanAuth && !showPanLogin) {
        nativeSettingsViewRef?.handleBack()
    }
    BackHandler(enabled = !showSettings && (playing != null || detailItem != null || showPanLogin || showPanAuth)) {
        when {
            showPanAuth -> {
                showPanAuth = false
                pendingPanProvider = null
            }
            showPanLogin -> showPanLogin = false
            // 播放页自己处理了 BackHandler（要存进度），这里只兜底。
            // 兜底路径同样要置恢复标记，否则返回后焦点会留在顶部播放键。
            playing != null -> {
                playing = null
                playbackVm.resetResolveState()
                if (detailItem != null) restoreDetailEpisodeFocus = true
            }
            detailItem != null -> {
                // 返回时按“进入详情的来源页”恢复焦点，而不是按数据来源判断。
                when (detailOrigin) {
                    TopDest.HOME -> restoreHomePosterFocus = true
                    TopDest.LIBRARY -> restoreLibraryPosterFocus = true
                    TopDest.SEARCH -> restoreSearchPosterFocus = true
                    TopDest.ONLINE -> restoreOnlinePosterFocus = true
                    null -> Unit
                }
                detailOrigin = null
                detailItem = null
                detailSource = null
                onlineVm.clearOnlineDetail()
            }
        }
    }

    // 一级页面（首页/在线/片库/搜索）的 BACK 路由：
    // 页内先自消化 → 焦点在内容区则先回到对应顶部导航项 → 已在顶部导航栏才弹退出确认弹窗。
    val atRootPage = playing == null && detailItem == null &&
        !showSettings && !showPanLogin && !showPanAuth
    BackHandler(enabled = atRootPage && !showExitConfirm) {
        val pageHandled = (dest == TopDest.HOME && homeViewRef?.handleBack() == true) ||
            (dest == TopDest.SEARCH && searchViewRef?.handleBack() == true)
        val topBarFocused = topBarViewRef?.hasFocus() == true
        when (KeyRouting.rootBack(pageHandled = pageHandled, topBarFocused = topBarFocused)) {
            KeyRouting.RootBackAction.PAGE_HANDLED -> return@BackHandler
            KeyRouting.RootBackAction.FOCUS_TOP_BAR -> {
                if (topBarViewRef?.focusCurrent() == true) return@BackHandler
            }
            KeyRouting.RootBackAction.SHOW_EXIT_CONFIRM -> Unit
        }
        exitReturnToTopBar = topBarFocused
        exitReturnFocusView = if (exitReturnToTopBar) null else hostRootView.findFocus()
        if (!exitReturnToTopBar) {
            when (dest) {
                TopDest.HOME -> {
                    homePosterIndex[0] = homeViewRef?.saveFocusIndex() ?: 0
                    homeReturnRegion = homeViewRef?.focusRegion() ?: "hero"
                }
                TopDest.LIBRARY -> libraryPosterIndex[0] = libraryViewRef?.saveFocusIndex() ?: 0
                TopDest.ONLINE -> onlinePosterIndex[0] = onlineViewRef?.saveFocusIndex() ?: 0
                TopDest.SEARCH -> searchPosterIndex[0] = searchViewRef?.saveFocusIndex() ?: 0
            }
        }
        homeViewRef?.freezeFocusReset = true
        showExitConfirm = true
    }

    suspend fun evictUnusedHistoryArtwork(posterUrl: String?, backdropUrl: String?, title: String?) {
        val libraryReady = libraryTitlesKnown(
            libraryState,
            settings.alistEnabled || settings.webdavEnabled || settings.embyEnabled || settings.smbEnabled,
        )
        mediaCacheRepo.evictUnusedHistoryArtwork(
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            title = title,
            onlineHome = onlineHome,
            onlineCategory = onlineCategory,
            onlineSearch = onlineSearch,
            forgetTitle = libraryReady,
        )
    }

    /** 清空历史时批量清理：引用名单只算一次，避免每条记录都回查一次库。 */
    suspend fun evictUnusedHistoryArtwork(removed: List<PlayProgressEntity>) {
        val libraryReady = libraryTitlesKnown(
            libraryState,
            settings.alistEnabled || settings.webdavEnabled || settings.embyEnabled || settings.smbEnabled,
        )
        mediaCacheRepo.evictUnusedHistoryArtwork(
            removed = removed,
            onlineHome = onlineHome,
            onlineCategory = onlineCategory,
            onlineSearch = onlineSearch,
            forgetTitle = libraryReady,
        )
    }

    Box(Modifier.fillMaxSize().background(RxColors.Backdrop)) {
        val target = playing
        val currentDetail = detailItem
        // configured() 会读 CookieManager（同步 IPC），不能放在每次重组的 update 里。
        val panProviders = remember(panAuthTick, showSettings) {
            PanCookieStore.configured(context).map { it.name }.toSet()
        }

        when {
            // ---------- ⓪-a 网盘授权页（填 Cookie） ----------
            showPanAuth -> {
                PanAuthScreen(
                    initialProvider = pendingPanProvider,
                    onBack = {
                        showPanAuth = false
                        pendingPanProvider = null
                    },
                )
            }

            // ---------- ⓪-a 网盘扫码页 ----------
            showPanLogin -> {
                PanLoginScreen(
                    onBack = { showPanLogin = false },
                    onAuthorized = {
                        showPanLogin = false
                        // 授权后重建 spider 实例，让 jar 读到新写入的凭据
                        scope.launch {
                            sourceManager.loadFromUrl(settings.tvboxConfigUrl)
                        }
                    },
                )
            }

            // ---------- ⓪ 设置页（最上层） ----------
            showSettings -> {
                SettingsHost(
                    context = context,
                    scope = scope,
                    session = nativeSettingsSession,
                    settings = settings,
                    settingsRepo = settingsRepo,
                    sourceState = sourceState,
                    sourceManager = sourceManager,
                    libraryRepo = libraryRepo,
                    libraryTaskStatus = libraryTaskStatus,
                    libraryScanProgress = libraryScanProgress,
                    artworkTaskStatus = artworkTaskStatus,
                    historyCount = history.size,
                    panProviders = panProviders,
                    settingsServerUrl = settingsServerUrl,
                    progressRepo = progressRepo,
                    mediaCacheRepo = mediaCacheRepo,
                    onRetryArtwork = {
                        scope.launch {
                            withContext(Dispatchers.IO) { libraryArtworkLoader.retryMissing() }
                            libraryArtworkTick++
                        }
                    },
                    onEvictClearedHistory = ::evictUnusedHistoryArtwork,
                    onRefreshLibrary = { refreshLibrary() },
                    onOpenAuth = { provider -> pendingPanProvider = provider; showPanAuth = true },
                    onClearAuth = { provider ->
                        com.reelix.app.data.pan.WebLoginHelper.clearCookie(context, provider)
                        panAuthTick++
                    },
                    onProbeResults = { probeResults = it },
                    onProbingChange = { probing = it },
                    onClose = {
                        restoreSettingsButtonFocus = true
                        showSettings = false
                    },
                    onViewRef = { nativeSettingsViewRef = it },
                )
            }

            // ---------- ① 播放页 ----------
            target != null -> {
                PlayerHost(
                    context = context,
                    target = target,
                    settings = settings,
                    sourceState = sourceState,
                    sourceManager = sourceManager,
                    libraryRepo = libraryRepo,
                    progressRepo = progressRepo,
                    playbackVm = playbackVm,
                    playResolveState = playResolveState,
                    onSubtitleSizeChange = { size ->
                        settingsRepo.update { it.copy(subtitleSize = size) }
                    },
                    onBack = {
                        playing = null
                        restoreDetailEpisodeFocus = true
                    },
                )
            }

            // ---------- ② 详情页 ----------
            currentDetail != null -> {
                DetailHost(
                    context = context,
                    scope = scope,
                    currentDetail = currentDetail,
                    detailSource = detailSource,
                    onlineDetail = onlineDetail,
                    onlineDetailLoading = onlineDetailLoading,
                    onlineVm = onlineVm,
                    sourceState = sourceState,
                    cachedSiteKeys = cachedSiteKeys,
                    artworkSite = artworkSite,
                    libraryRepo = libraryRepo,
                    libraryState = libraryState,
                    libraryArtworkLoader = libraryArtworkLoader,
                    libraryArtworkTick = libraryArtworkTick,
                    onBumpArtworkTick = { libraryArtworkTick++ },
                    settings = settings,
                    settingsRepo = settingsRepo,
                    progressMap = progressMap,
                    progressRepo = progressRepo,
                    nativeTheme = nonHomeTheme,
                    onExitUp = { topBarViewRef?.focusCurrent() },
                    onPlay = { playing = it },
                    onOpenItem = {
                        detailItem = it
                        onlineVm.clearOnlineDetail()
                    },
                    onChangeArtwork = { changeLibraryArtwork(it) },
                    onAdvanceHistoryPastDeleted = { entry, ep -> advanceHistoryPastDeleted(entry, ep) },
                    onViewRef = {
                        it?.onEpisodeFocusRestoreCancelled = { restoreDetailEpisodeFocus = false }
                        detailViewRef = it
                    },
                )
            }

            // ---------- ③ 首页 / 片库 ----------
            else -> {
                val contentEntry = remember(dest) { androidx.compose.ui.focus.FocusRequester() }
                // ★ 首页不要包 focusGroup：焦点组在“焦点不在组内”时会自行把
                //   首个子节点拉进来，实机表现为 Hero 被自动滚动或焦点被拖回顶部。
                //   片库/搜索仍保留原有分组，避免改坏既有的 D-pad 走位。
                Box(
                    Modifier.fillMaxSize().focusRequester(contentEntry).then(
                        if (dest == TopDest.HOME) Modifier else Modifier.focusGroup()
                    ).then(if (nativeTheme?.id == NativeThemeId.SIDEBAR && dest != TopDest.HOME)
                        Modifier.padding(start = 56.5.dp) else Modifier)
                ) {
                when (dest) {
                    TopDest.HOME -> {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                HomeView(
                                    context = ctx,
                                    theme = nativeTheme,
                                    browse = homeBrowse,
                                    initialColumns = settings.appearance.posterColumns,
                                    onPlay = { entry ->
                                        homePosterIndex[0] = homeViewRef?.saveFocusIndex() ?: 0
                                        homeReturnRegion = homeViewRef?.focusRegion() ?: "hero"
                                        detailOrigin = TopDest.HOME
                                        val item = entry.toMediaItem()
                                        detailItem = item
                                        detailSource = if (!item.fromLibrary && item.sourceKey.isNotBlank()) {
                                            DetailSource.Online
                                        } else {
                                            DetailSource.Library
                                        }
                                    },
                                    onOpenDetail = { entry ->
                                        homePosterIndex[0] = homeViewRef?.saveFocusIndex() ?: 0
                                        homeReturnRegion = homeViewRef?.focusRegion() ?: "hero"
                                        detailOrigin = TopDest.HOME
                                        val item = entry.toMediaItem()
                                        detailItem = item
                                        detailSource = if (!item.fromLibrary && item.sourceKey.isNotBlank()) {
                                            DetailSource.Online
                                        } else {
                                            DetailSource.Library
                                        }
                                    },
                                    onDelete = { mediaId, completed ->
                                        scope.launch {
                                            val deleted = runCatching { progressRepo.deleteAndGet(mediaId) }
                                            completed(deleted.isSuccess)
                                            deleted.onSuccess { entry ->
                                                runCatching {
                                                    evictUnusedHistoryArtwork(
                                                        entry?.posterUrl,
                                                        entry?.backdropUrl,
                                                        entry?.title,
                                                    )
                                                }
                                            }.onFailure { android.util.Log.e("ReelixHistory", "Delete failed", it) }
                                        }
                                    },
                                    onGoOnline = { dest = TopDest.ONLINE },
                                    onGoLibrary = { dest = TopDest.LIBRARY },
                                    onOpenLibraryItem = { item ->
                                        homePosterIndex[0] = homeViewRef?.saveFocusIndex() ?: 0
                                        homeReturnRegion = homeViewRef?.focusRegion() ?: "hero"
                                        detailOrigin = TopDest.HOME
                                        detailItem = item
                                        detailSource = DetailSource.Library
                                        onlineVm.clearOnlineDetail()
                                    },
                                    onExitTop = { topBarViewRef?.focusCurrent() },
                                    onRefreshSetup = {
                                        val latest = settingsRepo.current
                                        val hasOnline = latest.tvboxConfigUrl.isNotBlank() || sourceManager.sites().isNotEmpty()
                                        val currentLibraryEntries = (libraryState as? LibraryRepository.LibraryState.Ready)?.entries.orEmpty()
                                        val hasLib = (latest.alistEnabled && latest.alistUrl.isNotBlank()) ||
                                            (latest.webdavEnabled && latest.webdavUrl.isNotBlank()) ||
                                            (latest.embyEnabled && latest.embyUrl.isNotBlank()) ||
                                            (latest.smbEnabled && latest.smbHost.isNotBlank() && latest.smbShare.isNotBlank()) ||
                                            currentLibraryEntries.isNotEmpty()
                                        if (!hasOnline && !hasLib) {
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.home_setup_not_configured),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        } else {
                                            if (latest.tvboxConfigUrl.isNotBlank() && sourceManager.sites().isEmpty()) {
                                                scope.launch { sourceManager.loadFromUrl(latest.tvboxConfigUrl) }
                                            }
                                            if (hasLib) refreshLibrary()
                                            dest = when {
                                                hasOnline && "ONLINE" in latest.appearance.visible -> TopDest.ONLINE
                                                hasLib && "LIBRARY" in latest.appearance.visible -> TopDest.LIBRARY
                                                else -> TopDest.HOME
                                            }
                                        }
                                    },
                                    onOpenSetupSettings = {
                                        val preferred = if ("ONLINE" in settingsRepo.current.appearance.visible) {
                                            NativeSettingsSection.ONLINE
                                        } else {
                                            NativeSettingsSection.LIBRARY
                                        }
                                        nativeSettingsSession.section = preferred
                                        nativeSettingsSession.inContent = true
                                        nativeSettingsSession.focusKey = "rail:${preferred.name}"
                                        settingsReturnKey = topBarViewRef?.lastSettingsKey ?: "settings"
                                        restoreSettingsButtonFocus = false
                                        showSettings = true
                                    },
                                ).also { homeViewRef = it }
                            },
                            update = { view ->
                                val currentLibraryEntries = (libraryState as? LibraryRepository.LibraryState.Ready)?.entries.orEmpty()
                                val hasConfiguredSources = hasAnyMediaSourceConfigured(
                                    tvboxConfigUrl = settings.tvboxConfigUrl,
                                    alistEnabled = settings.alistEnabled,
                                    alistUrl = settings.alistUrl,
                                    webdavEnabled = settings.webdavEnabled,
                                    webdavUrl = settings.webdavUrl,
                                    embyEnabled = settings.embyEnabled,
                                    embyUrl = settings.embyUrl,
                                    smbEnabled = settings.smbEnabled,
                                    smbHost = settings.smbHost,
                                    smbShare = settings.smbShare,
                                    onlineSiteCount = sourceManager.sites().size,
                                    libraryItemCount = currentLibraryEntries.size,
                                )
                                view.setAppearance(settings.appearance)
                                view.setSetupState(hasConfiguredSources, settingsServerUrl)
                                view.render(history.map { it.withEffectiveArtwork(libraryRepo) },
                                    initialLoading = !firstHistoryReady, collection = homeCollection)
                            },
                        )
                    }

                    TopDest.ONLINE -> {
                        val liveSites = (sourceState as? SourceManager.State.Ready)?.sites.orEmpty()
                        val snapshotSites = cachedSiteKeys.map { snapshot ->
                            SourceManager.SiteEntry(
                                site = com.reelix.app.data.source.TvBoxSite(
                                    key = snapshot.key,
                                    name = snapshot.name,
                                    type = snapshot.type,
                                    api = snapshot.api,
                                    ext = snapshot.ext,
                                    searchable = snapshot.searchable,
                                ),
                                spider = null,
                                fromJar = snapshot.fromJar,
                            )
                        }
                        // Snapshot order stays authoritative for the remembered index.
                        // Once the live list exists it must win: snapshot entries carry
                        // spider=null and cannot fetch anything.
                        val sites = liveSites.ifEmpty { snapshotSites }
                        val currentSiteIndex = sites.indexOfFirst { it.site.key == onlineSiteKey }
                            .takeIf { it >= 0 } ?: onlineSiteIndex
                        val currentSites = rememberUpdatedState(sites)
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                OnlineView(
                                    context = ctx,
                                    initialColumns = settings.appearance.posterColumns,
                                    onSelectSite = { idx ->
                                        onlineVm.selectSite(idx, currentSites.value, cachedSiteKeys)
                                    },
                                    onSelectCategory = { cid ->
                                        onlineVm.selectCategory(cid)
                                    },
                                    onOpenItem = { item ->
                                        // 配置类条目和“切源”入口不能进详情页。
                                        // ★ 先按 ID 认，认不出再按标题认：有些源把 vod_id
                                        //   写成序号，只有标题是「清除嘟嘟Cookie」这种中文别名。
                                        val cfg = PanAuthItem.match(item.sourceId)
                                            ?: PanAuthItem.matchTitle(item.title)
                                        if (item.sourceId.startsWith("msearch:") ||
                                            item.title == "点我切源"
                                        ) {
                                            Toast.makeText(
                                                context,
                                                "这是切源入口，请在「搜索」里搜片名",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        } else if (cfg?.action == PanAuthItem.Action.CLEAR) {
                                            // 和 TVBox 一致：点「清除 X Cookie」直接清，不进二级页。
                                            val provider = cfg.provider
                                            if (provider != null) {
                                                com.reelix.app.data.pan.WebLoginHelper.clearCookie(context, provider)
                                                panAuthTick++
                                                Toast.makeText(
                                                    context,
                                                    "${provider.label} 凭据已清除",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            } else {
                                                Toast.makeText(
                                                    context,
                                                    "无法识别要清除哪个网盘",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        } else if (cfg != null) {
                                            pendingPanProvider = cfg.provider
                                            showPanAuth = true
                                        } else {
                                            detailOrigin = TopDest.ONLINE
                                            detailItem = item
                                            detailSource = DetailSource.Online
                                        }
                                    },
                                    onExitTop = { topBarViewRef?.focusCurrent() },
                                    onPosterIndexChange = { onlinePosterIndex[0] = it },
                                    onRequestCategoryPage = { page -> onlineVm.requestCategoryPage(page) },
                                ).also { onlineViewRef = it }
                            },
                            update = { view ->
                                view.setPosterSize(settings.appearance.posterColumns)
                                view.render(
                                    OnlineViewState(
                                        sites = sites,
                                        currentSiteIndex = currentSiteIndex,
                                        home = onlineHome,
                                        category = onlineCategory,
                                        selectedCategoryId = onlineCategoryId,
                                        loading = onlineLoading,
                                        error = onlineError,
                                        refreshing = onlineCategoryLoading || onlineContentLoading,
                                        refreshingDetail = when {
                                            onlineContentLoading -> "正在更新分类内容…"
                                            onlineCategoryLoading -> "正在更新分类与推荐…"
                                            else -> null
                                        },
                                        loadingSites = sites.isEmpty(),
                                        posterMemory = onlineBrowse.getOrPut(
                                            "$onlineSiteKey|$onlineCategoryId",
                                        ) { com.reelix.app.ui.component.PosterGridMemory() },
                                        currentPage = onlineBrowseState.categoryPage,
                                        targetPage = onlineBrowseState.categoryTargetPage,
                                        pageSizeHint = onlineBrowseState.categoryPageSizeHint,
                                        hasMore = onlineBrowseState.categoryHasMore,
                                        loadingMore = onlineBrowseState.loadingMore,
                                        unlockedImages = onlineBrowseState.categoryUnlockedImages,
                                    ),
                                )
                                if (restoreOnlinePosterFocus) {
                                    view.restoreFocus(onlinePosterIndex[0])
                                    restoreOnlinePosterFocus = false
                                }
                            },
                            onRelease = { view ->
                                if (onlineViewRef === view) onlineViewRef = null
                            },
                        )
                    }

                    TopDest.LIBRARY -> {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                LibraryView(
                                    context = ctx,
                                    initialColumns = settings.appearance.posterColumns,
                                    browse = libraryBrowse,
                                    onOpenItem = { item ->
                                        libraryPosterIndex[0] = libraryViewRef?.saveFocusIndex() ?: 0
                                        detailOrigin = TopDest.LIBRARY
                                        detailItem = item
                                        detailSource = DetailSource.Library
                                    },
                                    onRefresh = { refreshLibrary() },
                                    onManageDirectories = { manageLibraryDirectories() },
                                    onExitTop = { topBarViewRef?.focusCurrent() },
                                    onDeleteEntry = { entry ->
                                        val nonVideo = (entry.files.size - entry.episodes.size).coerceAtLeast(0)
                                        val totalBytes = entry.files.sumOf { it.sizeBytes }
                                        com.reelix.app.ui.screen.library.LibraryDialogs.deleteConfirm(
                                            context = context,
                                            heading = context.getString(
                                                if (entry.files.size > 1 || entry.directory.isNotBlank())
                                                    R.string.library_delete_heading_work
                                                else R.string.library_delete_heading_file),
                                            workName = entry.item.title,
                                            path = entry.directory.ifBlank { entry.files.firstOrNull()?.path.orEmpty() },
                                            stats = listOfNotNull(
                                                context.getString(R.string.library_delete_videos, entry.episodes.size),
                                                if (nonVideo > 0) context.getString(R.string.library_delete_others, nonVideo) else null,
                                                context.getString(R.string.library_delete_size,
                                                    com.reelix.app.ui.component.formatMediaSize(totalBytes)),
                                                context.getString(R.string.library_delete_source,
                                                    com.reelix.app.ui.screen.library.librarySourceLabel(entry.item.sourceKey)),
                                            ),
                                            twice = entry.files.size > 1 || entry.directory.isNotBlank(),
                                        ) {
                                            // Same optimistic pattern as single episodes: hide it now,
                                            // talk to the drive in the background.
                                            val ids = entry.episodes.mapNotNull { ep ->
                                                (libraryState as? LibraryRepository.LibraryState.Ready)
                                                    ?.entries?.firstOrNull { it.episodes.any { e -> e.playId == ep.playId } }?.item?.id
                                            }.toSet() + entry.item.id
                                            ids.forEach { id -> runCatching { progressRepo.delete(id) } }
                                            libraryRepo.forgetDeleted(entry.item.id, entry.directory)
                                            libraryRepo.removePathsFromSnapshot(entry.files.map { it.path }.toSet())
                                            scope.launch {
                                                libraryRepo.persistSnapshotCache()
                                                val result = libraryRepo.deleteEntry(entry)
                                                val failure = result.exceptionOrNull()
                                                if (failure != null) {
                                                    android.util.Log.w("ReelixDelete",
                                                        "remote delete failed, item will reappear after rescan " +
                                                            "source=${entry.item.sourceKey} " +
                                                            "path=${entry.directory.ifBlank { entry.files.firstOrNull()?.path.orEmpty() }}",
                                                        failure)
                                                    Toast.makeText(context, R.string.library_delete_drive_failed,
                                                        Toast.LENGTH_LONG).show()
                                                }
                                            }
                                            null
                                        }
                                    },
                                ).also { libraryViewRef = it }
                            },
                            update = { view ->
                                view.setPosterSize(settings.appearance.posterColumns)
                                view.render(
                                    state = libraryState,
                                    stats = libraryStats,
                                    progress = progressMap,
                                    posterRevision = posterRevision,
                                    refreshMessage = libraryScanProgress,
                                    artworkMessage = libraryArtworkProgress,
                                    refreshResult = libraryRefreshResult,
                                )
                                if (restoreLibraryPosterFocus) {
                                    view.restoreFocus(libraryPosterIndex[0])
                                    restoreLibraryPosterFocus = false
                                }
                            },
                        )
                    }

                    TopDest.SEARCH -> {
                        // 搜索对象 = 片库里的片子。
                        // 2026-11-09：原来片库为空时会退回内置演示条目（9 部假电影），
                        // 现在演示数据已整体移除，空就是空。
                        val searchable = remember(libraryState) {
                            (libraryState as? LibraryRepository.LibraryState.Ready)
                                ?.entries?.map { it.item }.orEmpty()
                        }
                        val searchSiteOrder = remember(sourceState) {
                            (sourceState as? SourceManager.State.Ready)?.sites
                                ?.map { it.site.key }
                                .orEmpty()
                        }
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                SearchView(
                                    context = ctx,
                                    onSearchOnline = { kw ->
                                        val sites = (sourceState as? SourceManager.State.Ready)
                                            ?.sites.orEmpty()
                                        onlineVm.searchOnline(kw, sites, onlineSiteKey)
                                    },
                                    onOpenItem = { item ->
                                        searchPosterIndex[0] = searchViewRef?.saveFocusIndex() ?: 0
                                        detailOrigin = TopDest.SEARCH
                                        detailItem = item
                                        detailSource = when {
                                            item.fromLibrary -> DetailSource.Library
                                            item.sourceKey.isNotBlank() -> DetailSource.Online
                                            else -> DetailSource.Mock
                                        }
                                    },
                                    onExitTop = { topBarViewRef?.focusCurrent() },
                                    session = searchSession,
                                ).also { searchViewRef = it }
                            },
                            update = { view ->
                                view.setPosterSize(settings.appearance.posterColumns)
                                view.render(
                                    candidates = searchable,
                                    online = onlineSearch,
                                    siteOrder = searchSiteOrder,
                                )
                                if (restoreSearchPosterFocus) {
                                    view.restoreFocus(searchPosterIndex[0])
                                    restoreSearchPosterFocus = false
                                }
                            },
                        )
                    }
                }

                } // content focus group

            }
        }
        if (playing == null && !showSettings && !showPanLogin && !showPanAuth &&
            com.reelix.app.ui.theme.layout.showTopNavigation(detailItem != null, nonHomeTheme?.id)) {
            val chromeShape = remember {
                GenericShape { size, _ ->
                    addRect(Rect(0f, 0f, size.width, (size.width * 112f / 1920f).coerceAtMost(size.height)))
                    addRect(Rect(0f, 0f, size.width * 113f / 1920f, size.height))
                }
            }
            AndroidView(
                modifier = Modifier.align(Alignment.TopStart).then(if (nativeTheme?.id == NativeThemeId.SIDEBAR)
                    Modifier.fillMaxSize().graphicsLayer { clip = true; shape = chromeShape } else Modifier.fillMaxWidth()),
                factory = { ctx ->
                    TopBarView(ctx,
                        onSelect = { destination ->
                            detailItem = null
                            detailSource = null
                            detailOrigin = null
                            onlineVm.clearOnlineDetail()
                            restoreHomePosterFocus = false
                            homeReturnRegion = "hero"
                            restoreLibraryPosterFocus = false
                            restoreSearchPosterFocus = false
                            restoreOnlinePosterFocus = false
                            dest = destination
                        },
                        onEnterContent = {
                            if (detailItem != null) detailViewRef?.focusFirst() ?: false else when (dest) {
                                TopDest.HOME -> homeViewRef?.focusFirst() ?: false
                                TopDest.LIBRARY -> libraryViewRef?.focusFirst() ?: false
                                TopDest.SEARCH -> searchViewRef?.focusFirst() ?: false
                                TopDest.ONLINE -> onlineViewRef?.focusFirst() ?: false
                            }
                        },
                        onOpenSettings = {
                            settingsReturnKey = topBarViewRef?.lastSettingsKey ?: "settings"
                            restoreSettingsButtonFocus = false
                            showSettings = true
                        },
                    ).also { topBarViewRef = it }
                },
                onRelease = { view -> if (topBarViewRef === view) topBarViewRef = null },
                update = { view ->
                    view.setTheme(nonHomeTheme)
                    view.setAppearance(settings.appearance)
                    view.setCurrent(dest)
                    view.focusSwitchEnabled = detailItem == null && playing == null && !showSettings && !showExitConfirm
                    if (restoreSettingsButtonFocus) view.post {
                        if (topBarViewRef === view && view.isAttachedToWindow && !showSettings &&
                            !showPanLogin && !showPanAuth && !showExitConfirm && playing == null &&
                            view.focusSettings(settingsReturnKey)) restoreSettingsButtonFocus = false
                    }
                },
            )
        }

        if (showExitConfirm) {
            ExitConfirmDialog(
                hostRootView = hostRootView,
                onConfirmExit = {
                    showExitConfirm = false
                    homeViewRef?.freezeFocusReset = false
                    exitReturnFocusView = null
                    (context as? android.app.Activity)?.finish()
                },
                onDismiss = {
                    val returnTop = exitReturnToTopBar
                    val returnView = exitReturnFocusView
                    exitReturnFocusView = null
                    // 先同步恢复底层视图的 descendantFocusability，避免 post 先于重组执行时 requestFocus 被拦截。
                    val after = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
                    topBarViewRef?.descendantFocusability = after
                    homeViewRef?.descendantFocusability = after
                    libraryViewRef?.descendantFocusability = after
                    onlineViewRef?.descendantFocusability = after
                    searchViewRef?.descendantFocusability = after
                    showExitConfirm = false
                    hostRootView.post {
                        if (returnTop) {
                            topBarViewRef?.focusCurrent()
                        } else {
                            val focusedDirect = returnView != null &&
                                returnView.isAttachedToWindow &&
                                returnView.isFocusable &&
                                returnView.requestFocus()
                            if (!focusedDirect) {
                                when (dest) {
                                    TopDest.HOME -> {
                                        val restored = homeViewRef?.restoreFocusChecked(
                                            homePosterIndex[0],
                                            homeReturnRegion,
                                        ) == true
                                        if (!restored) homeViewRef?.focusFirst()
                                    }
                                    TopDest.LIBRARY -> libraryViewRef?.restoreFocus(libraryPosterIndex[0])
                                    TopDest.ONLINE -> onlineViewRef?.restoreFocus(onlinePosterIndex[0])
                                    TopDest.SEARCH -> searchViewRef?.restoreFocus(searchPosterIndex[0])
                                }
                            }
                        }
                        homeViewRef?.freezeFocusReset = false
                    }
                },
            )
        }
        availableUpdate?.let { release ->
            var downloading by remember(release.tagName) { mutableStateOf(false) }
            var statusMsg by remember(release.tagName) { mutableStateOf("") }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { if (!downloading) availableUpdate = null },
                title = {
                    androidx.compose.material3.Text(
                        context.getString(R.string.update_dialog_title, release.tagName),
                    )
                },
                text = {
                    androidx.compose.foundation.layout.Column {
                        androidx.compose.material3.Text(
                            release.notes.ifBlank { release.title }.take(600),
                        )
                        if (statusMsg.isNotBlank()) {
                            androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(10.dp))
                            androidx.compose.material3.Text(
                                text = statusMsg,
                                color = com.reelix.app.ui.theme.RxColors.Accent,
                            )
                        }
                    }
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        enabled = !downloading,
                        onClick = {
                            if (!com.reelix.app.data.update.AppUpdateInstaller.canInstallPackages(context)) {
                                statusMsg = context.getString(R.string.update_install_permission_hint)
                                com.reelix.app.data.update.AppUpdateInstaller.openInstallPermissionSettings(context)
                                return@TextButton
                            }
                            downloading = true
                            statusMsg = context.getString(R.string.update_downloading, 0)
                            scope.launch {
                                val res = com.reelix.app.data.update.AppUpdateInstaller.downloadApk(context, release) { pct ->
                                    statusMsg = context.getString(R.string.update_downloading, pct)
                                }
                                downloading = false
                                res.onSuccess { file ->
                                    com.reelix.app.data.update.AppUpdateInstaller.launchInstaller(context, file)
                                        .onSuccess { availableUpdate = null }
                                        .onFailure { err ->
                                            statusMsg = context.getString(
                                                R.string.settings_check_update_failed,
                                                err.message?.take(60).orEmpty(),
                                            )
                                        }
                                }.onFailure { err ->
                                    statusMsg = context.getString(
                                        R.string.settings_check_update_failed,
                                        err.message?.take(60).orEmpty(),
                                    )
                                }
                            }
                        },
                    ) {
                        androidx.compose.material3.Text(context.getString(R.string.update_dialog_now))
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(
                        enabled = !downloading,
                        onClick = { availableUpdate = null },
                    ) {
                        androidx.compose.material3.Text(context.getString(R.string.update_dialog_later))
                    }
                },
            )
        }
    }

    // 退出确认弹窗打开时屏蔽底层所有原生 AndroidView 的子孙焦点，避免方向键继续操作底下列表。
    LaunchedEffect(showExitConfirm, topBarViewRef, homeViewRef, libraryViewRef, onlineViewRef, searchViewRef) {
        val mode = if (showExitConfirm) {
            android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        } else {
            android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        topBarViewRef?.descendantFocusability = mode
        homeViewRef?.descendantFocusability = mode
        libraryViewRef?.descendantFocusability = mode
        onlineViewRef?.descendantFocusability = mode
        searchViewRef?.descendantFocusability = mode
        if (showExitConfirm) {
            hostRootView.clearFocus()
        }
    }
}

@Composable
private fun ExitConfirmDialog(
    hostRootView: android.view.View,
    onConfirmExit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val confirmFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    var focusedButton by remember { mutableIntStateOf(0) }
    var confirmOwned by remember { mutableStateOf(false) }

    BackHandler(enabled = true) {
        onDismiss()
    }

    LaunchedEffect(Unit) {
        hostRootView.clearFocus()
        confirmFocus.requestFocus()
        hostRootView.post { confirmFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB3000000))
            .onPreviewKeyEvent { event ->
                val isKeyDown = event.type == KeyEventType.KeyDown
                val confirm = event.key == Key.DirectionCenter ||
                    event.key == Key.Enter ||
                    event.key == Key.NumPadEnter
                val vertical = event.key == Key.DirectionUp || event.key == Key.DirectionDown
                val left = event.key == Key.DirectionLeft
                val right = event.key == Key.DirectionRight
                val horizontal = left || right
                val repeatCount = event.nativeKeyEvent.repeatCount

                if (confirm && isKeyDown && repeatCount == 0) confirmOwned = true

                val action = KeyRouting.exitConfirmDialogKey(
                    isKeyDown = isKeyDown,
                    back = false,
                    confirm = confirm,
                    vertical = vertical,
                    horizontal = horizontal,
                    backOwned = false,
                    confirmOwned = confirmOwned,
                    repeatCount = repeatCount,
                )
                if (confirm && !isKeyDown) confirmOwned = false

                if (horizontal && isKeyDown && repeatCount == 0) {
                    val next = KeyRouting.exitConfirmDialogMove(focusedButton, left = left, right = right)
                    focusedButton = next
                    if (next == 0) confirmFocus.requestFocus() else cancelFocus.requestFocus()
                }

                when (action) {
                    KeyRouting.ChoiceAction.APPLY -> {
                        if (focusedButton == 0) onConfirmExit() else onDismiss()
                        true
                    }
                    KeyRouting.ChoiceAction.CONSUME -> true
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(440.dp)
                .background(RxColors.Surface, RoundedCornerShape(16.dp))
                .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(16.dp))
                .padding(horizontal = 32.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.exit_confirm_title),
                style = RxType.Section,
                color = RxColors.TextPrimary,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.exit_confirm_message),
                style = RxType.Body,
                color = RxColors.TextSecondary,
            )
            Spacer(Modifier.height(24.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FocusableSurface(
                    onClick = onConfirmExit,
                    focusLevel = FocusLevel.LIFT,
                    focusScale = 1f,
                    background = Color(0x26FFFFFF),
                    focusBackground = RxColors.Accent,
                    focusRequester = confirmFocus,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .onFocusChanged { if (it.isFocused) focusedButton = 0 },
                ) { focused ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.exit_confirm_action),
                            style = RxType.Button,
                            color = if (focused) Color.Black else RxColors.TextPrimary,
                        )
                    }
                }
                FocusableSurface(
                    onClick = onDismiss,
                    focusLevel = FocusLevel.LIFT,
                    focusScale = 1f,
                    background = Color(0x1AFFFFFF),
                    focusBackground = Color(0x33FFFFFF),
                    focusRequester = cancelFocus,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .onFocusChanged { if (it.isFocused) focusedButton = 1 },
                ) { _ ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            style = RxType.Button,
                            color = RxColors.TextPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceholderScreen(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.placeholder_pending, name),
            style = RxType.Body,
            color = RxColors.TextTertiary
        )
    }
}

/** 片库线路名（内部标识，同上） */
private object LibraryRouteNames {
    const val LIBRARY = "片库"
}

/**
 * 把扫描提示文案从资源里读出来，交给仓库层。
 *
 * 仓库层（`LibraryRepository`）故意不持 Context —— 它是纯逻辑，
 * 单测里可以直接 new。文案在 MainActivity 这一层注入，两边都干净。
 */
private fun libraryLoadingMessages(context: android.content.Context) =
    LibraryRepository.LoadingMessages(
        loggingIn = context.getString(R.string.library_logging_in),
        scanning = context.getString(R.string.library_scanning),
        building = context.getString(R.string.library_building),
        noVideos = context.getString(R.string.library_no_videos),
        unknownError = context.getString(R.string.library_unknown_error),
        scanned = { dirs, current ->
            context.getString(R.string.library_scanned, dirs, current.takeLast(40))
        },
    )

