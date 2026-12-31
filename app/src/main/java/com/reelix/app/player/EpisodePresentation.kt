package com.reelix.app.player

import com.reelix.app.data.model.Episode
import com.reelix.app.data.model.PlayRoute

fun episodeKey(episode: Episode): String = "${episode.flag}|${episode.playId}|${episode.index}"
fun episodeSlotKey(episode: Episode): String = "${episode.flag}|${episode.index}|${episode.name}"

fun sameEpisodeSlotStructure(old: List<Episode>, new: List<Episode>): Boolean {
    if (old.size != new.size) return false
    if (old.indices.all { episodeKey(old[it]) == episodeKey(new[it]) }) return true
    val oldSlots = old.map(::episodeSlotKey)
    val newSlots = new.map(::episodeSlotKey)
    if (oldSlots.size != oldSlots.toHashSet().size || newSlots.size != newSlots.toHashSet().size) {
        return false
    }
    return oldSlots.indices.all { oldSlots[it] == newSlots[it] }
}

fun resolveEpisodePositionByTarget(
    episodes: List<Episode>,
    key: String?,
    slotKey: String? = null,
    episodeIndex: Int? = null,
): Int {
    if (episodes.isEmpty()) return -1
    if (!key.isNullOrBlank()) {
        val byKey = episodes.indexOfFirst { episodeKey(it) == key }
        if (byKey >= 0) return byKey
    }
    if (!slotKey.isNullOrBlank()) {
        val bySlot = episodes.indexOfFirst { episodeSlotKey(it) == slotKey }
        if (bySlot >= 0) return bySlot
    }
    if (episodeIndex != null) {
        val byIndex = episodes.indexOfFirst { it.index == episodeIndex }
        if (byIndex >= 0) return byIndex
    }
    return -1
}

fun resolvePreservedEpisodePosition(
    episodes: List<Episode>,
    previousEpisode: Episode?,
    previousIndex: Int,
    wasFocused: Boolean,
    fallbackIndex: Int,
): Int {
    if (episodes.isEmpty()) return 0
    if (previousEpisode != null) {
        val prevKey = episodeKey(previousEpisode)
        val byKey = episodes.indexOfFirst { episodeKey(it) == prevKey }
        if (byKey >= 0) return byKey
        val prevSlot = episodeSlotKey(previousEpisode)
        val bySlot = episodes.indexOfFirst { episodeSlotKey(it) == prevSlot }
        if (bySlot >= 0) return bySlot
        val byFlagIndex = episodes.indexOfFirst {
            it.flag == previousEpisode.flag && it.index == previousEpisode.index
        }
        if (byFlagIndex >= 0) return byFlagIndex
    }
    val target = if (wasFocused) previousIndex else fallbackIndex
    return target.coerceIn(0, episodes.lastIndex)
}

fun episodePresentation(episodes: List<Episode>, reversed: Boolean): List<Episode> =
    if (reversed) episodes.asReversed() else episodes
fun episodePosition(episodes: List<Episode>, key: String?, fallback: Int): Int =
    episodes.indexOfFirst { episodeKey(it) == key }.takeIf { it >= 0 }
        ?: fallback.coerceIn(0, episodes.lastIndex.coerceAtLeast(0))

/** Shared only for this process/session; no global sort preference or change to playback order. */
object EpisodeOrderSession {
    private val orders = mutableMapOf<String, Boolean>()
    fun reversed(workId: String): Boolean = orders[workId] == true
    fun set(workId: String, reversed: Boolean) { orders[workId] = reversed }
}

data class EpisodeFocusTarget(
    val episodeKey: String,
    val routeName: String? = null,
    val folderId: String? = null,
    val slotKey: String? = null,
    val episodeIndex: Int? = null,
)

/**
 * Remembers which episode card opened the player, so BACK can put focus there.
 *
 * 只对"从选集卡进播放器再返回"生效：播放页销毁后详情页会重建，实例字段留不住，
 * 所以按作品 id 记在进程内；`forget` 在焦点真正落回卡片后清理，下次重新进详情页仍回到「继续观看」。
 * 同时记录线路名与片库目录 id，避免播放失败未写历史时跳回上次成功播放的线路/目录。
 */
object EpisodeFocusSession {
    private val lastPlayed = mutableMapOf<String, EpisodeFocusTarget>()

    @Synchronized
    fun remember(
        workId: String,
        key: String,
        routeName: String? = null,
        folderId: String? = null,
        slotKey: String? = null,
        episodeIndex: Int? = null,
    ) {
        lastPlayed[workId] = EpisodeFocusTarget(key, routeName, folderId, slotKey, episodeIndex)
    }

    @Synchronized
    fun forget(workId: String) {
        lastPlayed.remove(workId)
    }

    @Synchronized
    fun last(workId: String): String? = lastPlayed[workId]?.episodeKey

    @Synchronized
    fun lastTarget(workId: String): EpisodeFocusTarget? = lastPlayed[workId]
}

/**
 * 在线详情首次渲染时线路列表往往为空；必须等到线路真正到达且用户尚未手动切换过线路时，
 * 才执行一次初始线路恢复并标记已完成，避免被首次空列表锁死在第 1 条线路。
 */
fun shouldRestoreInitialRoute(
    alreadyRestored: Boolean,
    userSelectedRoute: Boolean,
    routeCount: Int,
): Boolean = !alreadyRestored && !userSelectedRoute && routeCount > 0

/**
 * 详情页重建时的初始线路下标：优先恢复刚点击进播放器的那条线路，
 * 避免点失败未写播放记录时被历史记录拉回上次成功的线路。
 */
fun resolveInitialRouteIndex(
    routes: List<PlayRoute>,
    focusTarget: EpisodeFocusTarget?,
    progressRouteName: String?,
    fromLibrary: Boolean,
): Int {
    if (fromLibrary || routes.isEmpty()) return 0
    if (focusTarget != null) {
        focusTarget.routeName?.takeIf { it.isNotBlank() }?.let { name ->
            val byName = routes.indexOfFirst { it.name == name }
            if (byName >= 0) return byName
        }
        val byEpisode = routes.indexOfFirst { route ->
            resolveEpisodePositionByTarget(
                route.episodes,
                focusTarget.episodeKey,
                focusTarget.slotKey,
                focusTarget.episodeIndex,
            ) >= 0
        }
        if (byEpisode >= 0) return byEpisode
    }
    if (!progressRouteName.isNullOrBlank()) {
        val byProgress = routes.indexOfFirst { it.name == progressRouteName }
        if (byProgress >= 0) return byProgress
    }
    return 0
}

/**
 * 详情页选集行提交数据时的初始选中下标：
 * 若存在刚点击返回待恢复的选集卡，必须直接定位到该卡，避免先滚到上次成功的选集卡导致焦点落空。
 */
fun resolveInitialEpisodeSelectIndex(
    shown: List<Episode>,
    focusEpisodeKey: String?,
    preferredEpisodeKey: String?,
    currentEpisodeIndex: Int?,
    lastEpisodeIndex: Int?,
    focusSlotKey: String? = null,
    focusEpisodeIndex: Int? = null,
): Int {
    if (shown.isEmpty()) return 0
    if (!focusEpisodeKey.isNullOrBlank() || !focusSlotKey.isNullOrBlank() || focusEpisodeIndex != null) {
        val byFocus = resolveEpisodePositionByTarget(shown, focusEpisodeKey, focusSlotKey, focusEpisodeIndex)
        if (byFocus >= 0) return byFocus
    }
    if (!preferredEpisodeKey.isNullOrBlank()) {
        val byPreferred = shown.indexOfFirst { episodeKey(it) == preferredEpisodeKey }
        if (byPreferred >= 0) return byPreferred
    }
    val targetIndex = currentEpisodeIndex ?: lastEpisodeIndex
    return shown.indexOfFirst { it.index == targetIndex }.coerceAtLeast(0)
}
