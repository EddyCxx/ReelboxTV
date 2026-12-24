package com.reelix.app.player

const val VLC_SEEK_DRAIN_MS = 200L
const val VLC_SEEK_NO_BUFFERING_FALLBACK_MS = 350L
const val VLC_SEEK_REQUIRED_NEW_FRAMES = 2
const val VLC_SEEK_MUTE_TIMEOUT_MS = 7_000L

enum class GateReleaseReason {
    FRAMES_READY,
    TIMEOUT,
}

/**
 * VLC seek / 续播「有画面再出声」状态机（纯逻辑，便于 JVM 单测）。
 *
 * 状态流转：
 * IDLE -> WAITING_BUFFER（seek 时立刻静音并显示缓冲）
 *      -> DRAINING（收到 Buffering=100% 后等待 200ms 排空旧队列残余尾帧）
 *      -> WAITING_FRAMES（记录 baseDisp，待 displayedPictures >= baseDisp + 2 后释放恢复音量）
 *      -> IDLE
 *
 * 本地/已缓存片源若 350ms 内未收到任何 Buffering 事件，自动切入 WAITING_FRAMES；
 * 无论何种情况，超过 [timeoutMs]（默认 7 秒）必然超时释放，绝不永久静音。
 */
class VlcSeekMuteGate(
    private val drainMs: Long = VLC_SEEK_DRAIN_MS,
    private val noBufferingFallbackMs: Long = VLC_SEEK_NO_BUFFERING_FALLBACK_MS,
    private val requiredNewFrames: Int = VLC_SEEK_REQUIRED_NEW_FRAMES,
    private val timeoutMs: Long = VLC_SEEK_MUTE_TIMEOUT_MS,
) {
    private enum class Phase { IDLE, WAITING_BUFFER, DRAINING, WAITING_FRAMES }

    private var phase: Phase = Phase.IDLE
    private var startedAtMs: Long = 0L
    private var drainStartMs: Long = 0L
    private var sawBuffering: Boolean = false
    private var baseDisp: Int = 0
    var generation: Long = 0L
        private set
    var isResume: Boolean = false
        private set

    val active: Boolean get() = phase != Phase.IDLE
    val baselineDisplayedPictures: Int get() = baseDisp

    fun begin(nowMs: Long, isResume: Boolean): Long {
        generation++
        phase = Phase.WAITING_BUFFER
        startedAtMs = nowMs
        drainStartMs = 0L
        sawBuffering = false
        baseDisp = 0
        this.isResume = isResume
        return generation
    }

    fun onBuffering(pct: Int, nowMs: Long, generationToken: Long = generation) {
        if (!active || generationToken != generation) return
        sawBuffering = true
        when {
            pct >= 100 && phase == Phase.WAITING_BUFFER -> {
                phase = Phase.DRAINING
                drainStartMs = nowMs
            }
            pct < 100 && phase != Phase.WAITING_BUFFER -> {
                phase = Phase.WAITING_BUFFER
                drainStartMs = 0L
            }
        }
    }

    fun poll(
        nowMs: Long,
        displayedPictures: Int,
        generationToken: Long = generation,
    ): GateReleaseReason? {
        if (!active || generationToken != generation) return null
        if (nowMs - startedAtMs >= timeoutMs) {
            phase = Phase.IDLE
            return GateReleaseReason.TIMEOUT
        }
        when (phase) {
            Phase.WAITING_BUFFER -> {
                if (!sawBuffering && nowMs - startedAtMs >= noBufferingFallbackMs) {
                    baseDisp = displayedPictures
                    phase = Phase.WAITING_FRAMES
                }
            }
            Phase.DRAINING -> {
                if (nowMs - drainStartMs >= drainMs) {
                    baseDisp = displayedPictures
                    phase = Phase.WAITING_FRAMES
                }
            }
            Phase.WAITING_FRAMES -> {
                if (displayedPictures >= baseDisp + requiredNewFrames) {
                    phase = Phase.IDLE
                    return GateReleaseReason.FRAMES_READY
                }
            }
            Phase.IDLE -> return null
        }
        return null
    }

    fun cancel(): Boolean {
        if (!active) return false
        generation++
        phase = Phase.IDLE
        return true
    }
}

/** 宿主 Activity 从后台返回前台时，若 VLC 视图已卸载且存在上次播放地址，则需要重新挂载并恢复播放。 */
internal fun shouldRestoreVlcOnHostStart(
    released: Boolean,
    viewsAttached: Boolean,
    hasLayout: Boolean,
    hasLastUrl: Boolean,
): Boolean = !released && !viewsAttached && hasLayout && hasLastUrl
