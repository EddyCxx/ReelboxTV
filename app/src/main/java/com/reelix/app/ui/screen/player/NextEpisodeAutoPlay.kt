package com.reelix.app.ui.screen.player

import com.reelix.app.data.model.Episode
import com.reelix.app.ui.component.sortedEpisodeCards

const val AUTO_NEXT_COUNTDOWN_SECONDS = 5

enum class AutoNextKeyAction { IGNORE, PLAY_NOW, CANCEL }

/** 按正序（清洗后集号顺序）返回当前线路的下一集；单集电影或已是最后一集返回 null。 */
fun nextEpisodeInRoute(current: Episode?, routeEpisodes: List<Episode>): Episode? {
    if (current == null || routeEpisodes.size <= 1) return null
    val ordered = sortedEpisodeCards(routeEpisodes, reversed = false)
    val currentKey = "${current.flag}|${current.playId}|${current.index}"
    val pos = ordered.indexOfFirst { "${it.flag}|${it.playId}|${it.index}" == currentKey }
        .takeIf { it >= 0 }
        ?: ordered.indexOfFirst { it.playId == current.playId && it.index == current.index }
    if (pos < 0 || pos + 1 >= ordered.size) return null
    return ordered[pos + 1]
}

/** 倒计时显示期间的按键路由：确认键立即播放下一集，返回键取消自动连播。 */
fun resolveAutoNextKey(
    countdownActive: Boolean,
    isKeyDown: Boolean,
    isConfirm: Boolean,
    isBack: Boolean,
    repeatCount: Int = 0,
): AutoNextKeyAction {
    if (!countdownActive || !isKeyDown || repeatCount != 0) return AutoNextKeyAction.IGNORE
    return when {
        isBack -> AutoNextKeyAction.CANCEL
        isConfirm -> AutoNextKeyAction.PLAY_NOW
        else -> AutoNextKeyAction.IGNORE
    }
}
