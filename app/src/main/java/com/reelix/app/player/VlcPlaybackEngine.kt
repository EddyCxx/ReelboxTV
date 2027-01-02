package com.reelix.app.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.View
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

@UnstableApi
class VlcPlaybackEngine(
    context: Context,
    private val mode: DecoderMode,
    subtitleSize: Int = com.reelix.app.ui.screen.player.SUBTITLE_SIZE_DEFAULT,
) : PlaybackEngine {
    private val lib = LibVLC(
        context.applicationContext,
        arrayListOf(
            "--no-video-title-show",
            "--network-caching=1500",
            "--drop-late-frames",
            "--skip-frames",
            "--sub-text-scale=${com.reelix.app.ui.screen.player.vlcSubtitleTextScalePercent(subtitleSize)}",
        ),
    )
    private val vlc = MediaPlayer(lib)
    private val listeners = linkedSetOf<PlaybackEngine.Listener>()
    private var released = false
    private var media: Media? = null
    private var state = Player.STATE_IDLE
    private var desiredPlay = true
    private var autoAudio = true
    private var pendingAudio: AudioPreference? = null
    private var pendingPosition: Long? = null
    private var speed = 1f
    private var initialAudioId: Int? = null
    private var appliedScale: String? = null
    private var attachedLayout: VLCVideoLayout? = null
    private var viewsAttached: Boolean = false
    private var lastUrl: String? = null
    private var lastHeaders: Map<String, String> = emptyMap()
    private var detachedPositionMs: Long? = null
    private var logicalEnd = false
    private var hlsProxy: HlsStreamProxy? = null
    private var headerProxy: LocalHeaderStreamProxy? = null
    private var sourceKindLabel: String = "UNKNOWN"
    private var seekSeq: Int = 0
    private var activeSeekId: Int = 0
    private var activeSeekStartedAt: Long = 0L
    private var activeSeekTargetMs: Long = 0L
    private var unmutedVolume: Int = 100
    private val muteGate = VlcSeekMuteGate()
    private var activeGateToken: Long = 0L
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val gatePollRunnable = object : Runnable {
        override fun run() {
            if (released || !muteGate.active) return
            val token = activeGateToken
            enforceMuteIfGating()
            val now = SystemClock.elapsedRealtime()
            val disp = media?.stats?.displayedPictures ?: 0
            val reason = muteGate.poll(nowMs = now, displayedPictures = disp, generationToken = token)
            if (reason != null) {
                releaseSeekMuteGate(reason, disp)
            } else {
                mainHandler.postDelayed(this, 80L)
            }
        }
    }
    override val kind = EngineKind.VLC
    override var networkMeter = NetworkSpeedMeter(SystemClock.elapsedRealtime())
        private set
    override val currentPosition get() = if (released) 0L else if (logicalEnd) duration else vlc.time.coerceAtLeast(0)
    override val duration get() = if (released) 0L else vlc.length.coerceAtLeast(0)
    // libVLC's buffering percentage describes its start threshold, not the buffered video timeline.
    override val bufferedPosition get() = currentPosition
    override val isPlaying get() = !released && vlc.isPlaying
    override val playbackState get() = state
    override var playWhenReady: Boolean
        get() = desiredPlay
        set(value) { desiredPlay = value; if (value) play() else pause() }
    override val audioAutomatic get() = autoAudio
    override val subtitleTracks: List<SubtitleChoice> get() {
        val descriptions = vlc.spuTracks.orEmpty().filter { it.id >= 0 }
        if (descriptions.isEmpty()) return listOf(SubtitleChoice("off", "关闭字幕", true))
        return listOf(SubtitleChoice("off", "关闭字幕", vlc.spuTrack < 0)) + descriptions.map { description ->
            val label = listOfNotNull(description.name)
                .distinct().joinToString(" · ").ifBlank { "字幕轨 ${description.id}" }
            SubtitleChoice("vlc-spu:${description.id}", label, description.id == vlc.spuTrack)
        }
    }
    override val audioTracks: List<AudioChoice> get() = if (released) emptyList() else
        vlc.audioTracks.orEmpty().filter { it.id >= 0 }.map { description ->
            val info = media?.let { source -> (0 until source.trackCount).mapNotNull { source.getTrack(it) }
                .filterIsInstance<org.videolan.libvlc.interfaces.IMedia.AudioTrack>().firstOrNull { it.id == description.id } }
            AudioChoice("vlc:${description.id}", description.name.orEmpty(), info?.language.orEmpty(),
                info?.channels ?: 0, description.id == vlc.audioTrack)
        }
    override val videoResolution: VideoResolution?
        get() {
            if (released) return null
            val source = media ?: return null
            val tracks = (0 until source.trackCount).mapNotNull { source.getTrack(it) }
                .filterIsInstance<IMedia.VideoTrack>()
            val track = tracks.firstOrNull { it.id == vlc.videoTrack } ?: tracks.firstOrNull() ?: return null
            val ratio = if (track.sarNum > 0 && track.sarDen > 0) {
                track.sarNum.toFloat() / track.sarDen
            } else 1f
            return videoResolutionOf(track.width, track.height, ratio, track.orientation)
        }
    override val videoBitrate: Int?
        get() {
            if (released) return null
            val source = media ?: return null
            val tracks = (0 until source.trackCount).mapNotNull { source.getTrack(it) }
                .filterIsInstance<IMedia.VideoTrack>()
            val track = tracks.firstOrNull { it.id == vlc.videoTrack } ?: tracks.firstOrNull() ?: return null
            return track.bitrate.takeIf { it > 0 }
        }

    init {
        vlc.setEventListener { event ->
            if (!released) when (event.type) {
                MediaPlayer.Event.Opening -> {
                    enforceMuteIfGating()
                    changeState(Player.STATE_BUFFERING)
                }
                MediaPlayer.Event.Buffering -> {
                    enforceMuteIfGating()
                    val pct = event.buffering.toInt()
                    if (muteGate.active) {
                        muteGate.onBuffering(pct, SystemClock.elapsedRealtime(), activeGateToken)
                        changeState(Player.STATE_BUFFERING)
                    } else if (pct < 100) {
                        changeState(Player.STATE_BUFFERING)
                    } else if (state != Player.STATE_ENDED) {
                        changeState(Player.STATE_READY)
                    }
                }
                MediaPlayer.Event.Playing -> {
                    enforceMuteIfGating()
                    if (!muteGate.active) changeState(Player.STATE_READY)
                    applyPendingPositionIfReady()
                    vlc.setRate(speed)
                    if (initialAudioId == null && vlc.audioTrack >= 0) initialAudioId = vlc.audioTrack
                    pendingAudio?.let { preference ->
                        if (audioTracks.isNotEmpty()) {
                            pendingAudio = null
                            matchAudioPreference(audioTracks, preference)?.let(::selectAudio)
                        }
                    }
                    if (!desiredPlay) vlc.pause()
                    listeners.toList().forEach {
                        it.onIsPlayingChanged(desiredPlay)
                        it.onAudioChanged()
                        it.onSubtitlesChanged()
                        it.onVideoSizeChanged()
                    }
                }
                MediaPlayer.Event.Vout -> {
                    listeners.toList().forEach {
                        it.onVideoSizeChanged()
                        it.onFirstFrameRendered()
                    }
                }
                MediaPlayer.Event.SeekableChanged, MediaPlayer.Event.LengthChanged -> {
                    applyPendingPositionIfReady()
                }
                MediaPlayer.Event.Paused -> {
                    listeners.toList().forEach { it.onIsPlayingChanged(false) }
                }
                MediaPlayer.Event.EndReached -> {
                    cancelSeekMuteGate("ended")
                    listeners.toList().forEach { it.onIsPlayingChanged(false) }
                    changeState(Player.STATE_ENDED)
                }
                MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESSelected -> {
                    enforceMuteIfGating()
                    pendingAudio?.let { preference ->
                        matchAudioPreference(audioTracks, preference)?.let { key -> pendingAudio = null; selectAudio(key) }
                    }
                    listeners.toList().forEach {
                        it.onAudioChanged()
                        it.onSubtitlesChanged()
                        it.onVideoSizeChanged()
                    }
                }
                MediaPlayer.Event.EncounteredError -> {
                    cancelSeekMuteGate("error")
                    changeState(Player.STATE_IDLE)
                    listeners.toList().forEach {
                        it.onIsPlayingChanged(false)
                        it.onPlayerError(PlaybackException(context.getString(com.reelix.app.R.string.player_vlc_failed),
                            null, PlaybackException.ERROR_CODE_UNSPECIFIED))
                    }
                }
            }
        }
        android.util.Log.i("ReelixDecoder", "engine=VLC version=${LibVLC.version()} mode=$mode")
    }

    private fun classifySourceKind(url: String, isHls: Boolean): String {
        val ext = url.substringBefore('?')
            .substringAfterLast('/', "")
            .substringAfterLast('.', "")
            .lowercase()
            .takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
            ?.uppercase()
        return when {
            isHls -> "HLS"
            url.startsWith("http://127.0.0.1:", true) && url.contains("/smb/") ->
                if (ext != null) "SMB_$ext" else "SMB"
            url.startsWith("http", true) ->
                if (ext != null) "HTTP_$ext" else "HTTP"
            else ->
                if (ext != null) "LOCAL_$ext" else "LOCAL"
        }
    }

    private fun muteForSeek() {
        if (!muteGate.active) {
            val currentVol = vlc.volume
            if (currentVol > 0) unmutedVolume = currentVol
        }
        vlc.volume = 0
    }

    private fun enforceMuteIfGating() {
        if (!released && muteGate.active && vlc.volume != 0) {
            vlc.volume = 0
        }
    }

    private fun restoreVolumeFromGate() {
        if (!released) {
            vlc.volume = unmutedVolume.coerceIn(1, 200)
        }
    }

    private fun startSeekMuteGate(kind: String, fromMs: Long, targetMs: Long) {
        if (!desiredPlay) {
            cancelSeekMuteGate("paused_seek")
            return
        }
        val now = SystemClock.elapsedRealtime()
        val id = ++seekSeq
        activeSeekId = id
        activeSeekStartedAt = now
        activeSeekTargetMs = targetMs
        muteForSeek()
        activeGateToken = muteGate.begin(nowMs = now, isResume = kind.startsWith("resume"))
        changeState(Player.STATE_BUFFERING)
        mainHandler.removeCallbacks(gatePollRunnable)
        mainHandler.postDelayed(gatePollRunnable, 80L)
        val delta = targetMs - fromMs
        val dir = if (delta >= 0L) "FWD" else "BWD"
        android.util.Log.i(
            "VlcSeekDiag",
            "seek#$id start variant=D_MUTE_GATE kind=$kind from=${fromMs}ms target=${targetMs}ms " +
                "delta=$dir:${kotlin.math.abs(delta)}ms speed=$speed mode=$mode source=$sourceKindLabel " +
                "playing=${vlc.isPlaying} desiredPlay=$desiredPlay",
        )
    }

    private fun releaseSeekMuteGate(reason: GateReleaseReason, disp: Int) {
        mainHandler.removeCallbacks(gatePollRunnable)
        restoreVolumeFromGate()
        val elapsed = SystemClock.elapsedRealtime() - activeSeekStartedAt
        val curTime = vlc.time
        android.util.Log.i(
            "VlcSeekDiag",
            "seek#$activeSeekId +${elapsed}ms GATE_RELEASE reason=$reason disp=$disp " +
                "baseDisp=${muteGate.baselineDisplayedPictures} vlcTime=${curTime}ms " +
                "target=${activeSeekTargetMs}ms err=${curTime - activeSeekTargetMs}ms playing=${vlc.isPlaying}",
        )
        if (!desiredPlay && vlc.isPlaying) {
            vlc.pause()
        }
        if (state != Player.STATE_ENDED) {
            changeState(Player.STATE_READY)
        }
    }

    private fun cancelSeekMuteGate(reason: String) {
        mainHandler.removeCallbacks(gatePollRunnable)
        val wasActive = muteGate.cancel()
        if (wasActive) {
            restoreVolumeFromGate()
            val elapsed = SystemClock.elapsedRealtime() - activeSeekStartedAt
            android.util.Log.i(
                "VlcSeekDiag",
                "seek#$activeSeekId +${elapsed}ms GATE_CANCEL reason=$reason",
            )
            if (state == Player.STATE_BUFFERING && reason == "pause") {
                changeState(Player.STATE_READY)
            }
        }
    }

    private fun applyPendingPositionIfReady() {
        val target = resolveVlcPendingSeekTarget(
            pendingMs = pendingPosition,
            seekable = vlc.isSeekable,
            durationMs = vlc.length,
            currentMs = vlc.time.coerceAtLeast(0L),
        ) ?: return
        pendingPosition = null
        val cur = vlc.time.coerceAtLeast(0L)
        if (shouldSeekToResumePosition(cur, target)) {
            startSeekMuteGate("resume", cur, target)
            vlc.setTime(target, false)
        }
    }

    private fun changeState(next: Int) {
        if (state == next) return
        state = next
        listeners.toList().forEach { it.onPlaybackStateChanged(next) }
    }

    override fun prepare(url: String, headers: Map<String, String>, resume: PlaybackResume?) {
        cancelSeekMuteGate("prepare")
        lastUrl = url
        lastHeaders = headers
        detachedPositionMs = null
        vlc.stop()
        hlsProxy?.close()
        hlsProxy = null
        headerProxy?.close()
        headerProxy = null
        media?.release()
        media = null
        initialAudioId = null
        logicalEnd = false
        autoAudio = true
        pendingAudio = resume?.audio
        pendingPosition = resume?.positionMs?.takeIf { it > 0 }
        desiredPlay = resume?.playWhenReady ?: true
        val remote = url.startsWith("http", true)
        val isHls = remote && PlayerFactory.isHlsUrl(url, headers)
        sourceKindLabel = classifySourceKind(url, isHls)
        activeSeekId = 0
        val playbackUrl = if (isHls) {
            var created: HlsStreamProxy? = null
            runCatching {
                created = HlsStreamProxy(headers)
                created!!.url(url)
            }.onFailure { created?.close(); created = null }.getOrElse { url }.also { hlsProxy = created }
        } else if (remote && LocalHeaderStreamProxy.needsProxy(headers)) {
            var created: LocalHeaderStreamProxy? = null
            runCatching {
                created = LocalHeaderStreamProxy(headers)
                created!!.url(url)
            }.onFailure { created?.close(); created = null }.getOrElse { url }.also { headerProxy = created }
        } else url
        val playbackHeaders = headers
        networkMeter = NetworkSpeedMeter(SystemClock.elapsedRealtime()).apply {
            begin(SystemClock.elapsedRealtime(), observable = remote, local = !remote)
        }
        // No relay: TrafficStats measures the app process, so arbitrary headers are no longer worth a local proxy.
        val source = Media(lib, Uri.parse(playbackUrl)).apply {
            setHWDecoderEnabled(mode != DecoderMode.SOFTWARE, mode == DecoderMode.HARDWARE)
            pendingPosition?.takeIf { it > 0L }?.let { startMs ->
                // 让 libVLC 从起播阶段就按续播时间拉流；若封装不支持，再用 applyPendingPositionIfReady 兜底。
                addOption(String.format(java.util.Locale.US, ":start-time=%.3f", startMs / 1000.0))
            }
            playbackHeaders.forEach { (name, value) ->
                when (name.lowercase()) {
                    "user-agent" -> addOption(":http-user-agent=$value")
                    "referer", "referrer" -> addOption(":http-referrer=$value")
                }
            }
        }
        media = source
        vlc.media = source
        changeState(Player.STATE_BUFFERING)
        // 续播起播也走「有画面再出声」保护，避免 :start-time 落点后音频先跑、画面黑屏数秒。
        pendingPosition?.takeIf { it > 0L && desiredPlay }?.let { resumeMs ->
            startSeekMuteGate("resume_start", 0L, resumeMs)
        }
        // VLC needs to start its demuxer before it can seek; Playing applies pause/resume preferences.
        vlc.play()
    }

    override fun play() { if (!released) { desiredPlay = true; vlc.play() } }
    override fun pause() {
        if (!released) {
            desiredPlay = false
            cancelSeekMuteGate("pause")
            vlc.pause()
        }
    }
    override fun seekTo(positionMs: Long) {
        if (released) return
        val target = positionMs.coerceAtLeast(0)
        if (duration > 0 && target >= duration) {
            cancelSeekMuteGate("seek_end")
            // Native demuxers may clamp a seek at duration before EOF. Make outro completion deterministic.
            vlc.pause()
            logicalEnd = true
            listeners.toList().forEach { it.onIsPlayingChanged(false) }
            changeState(Player.STATE_ENDED)
        } else {
            logicalEnd = false
            if (state == Player.STATE_ENDED) changeState(Player.STATE_READY)
            if (vlc.isSeekable && duration > 0L) {
                val fromMs = vlc.time.coerceAtLeast(0L)
                pendingPosition = null
                startSeekMuteGate("user", fromMs, target)
                vlc.setTime(target, false)
            } else {
                pendingPosition = target
            }
        }
    }
    override fun setPlaybackSpeed(speed: Float) { this.speed = speed; if (!released) vlc.setRate(speed) }
    override fun selectAudio(key: String?) {
        if (released) return
        autoAudio = key == null
        val id = key?.removePrefix("vlc:")?.toIntOrNull() ?: initialAudioId ?: vlc.audioTracks.orEmpty().firstOrNull { it.id >= 0 }?.id
        if (id != null) vlc.audioTrack = id
        listeners.toList().forEach { it.onAudioChanged() }
    }
    override fun selectSubtitle(key: String?) {
        if (released) return
        vlc.spuTrack = if (com.reelix.app.ui.screen.player.isSubtitleDisabledKey(key)) {
            -1
        } else {
            key?.removePrefix("vlc-spu:")?.toIntOrNull() ?: -1
        }
        listeners.toList().forEach { it.onSubtitlesChanged() }
    }
    override fun setSubtitleDelayMs(delayMs: Long) {
        if (!released) vlc.setSpuDelay(delayMs * 1_000L)
    }
    override fun createView(context: Context): View = VLCVideoLayout(context).apply {
        keepScreenOn = true
        setBackgroundColor(android.graphics.Color.BLACK)
        attachedLayout = this
        vlc.attachViews(this, null, true, false)
        viewsAttached = true
        appliedScale = null
    }
    override fun onHostStop() {
        if (released || !viewsAttached) return
        // ★ 退后台（如切到电视系统设置）会销毁 SurfaceView：必须先停解码器再卸载视图，
        //   否则 HEVC MediaCodec 会报 thread_get_buffer() failed 并永久黑屏。
        val pos = currentPosition.takeIf { it > 0L } ?: pendingPosition
        if (pos != null && pos > 0L) detachedPositionMs = pos
        cancelSeekMuteGate("host_stop")
        vlc.stop()
        vlc.detachViews()
        viewsAttached = false
    }
    override fun onHostStart() {
        if (!shouldRestoreVlcOnHostStart(released, viewsAttached, attachedLayout != null, lastUrl != null)) return
        val layout = attachedLayout ?: return
        val url = lastUrl ?: return
        vlc.attachViews(layout, null, true, false)
        viewsAttached = true
        appliedScale = null
        val resumePos = detachedPositionMs ?: 0L
        detachedPositionMs = null
        prepare(url, lastHeaders, PlaybackResume(positionMs = resumePos, playWhenReady = true, audio = pendingAudio))
    }
    override fun updateView(view: View, scale: String, controlsVisible: Boolean) {
        if (released || appliedScale == scale) return
        appliedScale = scale
        vlc.setVideoScale(when (scale) {
            "FILL" -> MediaPlayer.ScaleType.SURFACE_FILL
            "CROP" -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
            "ORIGINAL" -> MediaPlayer.ScaleType.SURFACE_ORIGINAL
            else -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
        })
    }
    override fun addListener(listener: PlaybackEngine.Listener) { listeners += listener }
    override fun removeListener(listener: PlaybackEngine.Listener) { listeners -= listener }
    override fun release() {
        if (released) return
        released = true
        mainHandler.removeCallbacks(gatePollRunnable)
        muteGate.cancel()
        listeners.clear()
        vlc.setEventListener(null)
        vlc.stop()
        if (viewsAttached) {
            vlc.detachViews()
            viewsAttached = false
        }
        attachedLayout = null
        vlc.release()
        media?.release()
        media = null
        hlsProxy?.close()
        hlsProxy = null
        headerProxy?.close()
        headerProxy = null
        lib.release()
    }
}
