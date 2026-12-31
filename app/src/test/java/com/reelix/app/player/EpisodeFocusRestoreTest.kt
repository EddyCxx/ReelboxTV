package com.reelix.app.player

import com.reelix.app.data.model.Episode
import com.reelix.app.data.model.PlayRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeFocusRestoreTest {

    private fun ep(index: Int, flag: String = "r1") = Episode(
        index = index,
        name = "第${index}集",
        playId = "$flag-ep-$index",
        flag = flag,
    )

    @Test
    fun `播放失败返回详情页时优先恢复刚点击的线路而非上次播放成功的线路`() {
        val routeA = PlayRoute(name = "线路A", episodes = listOf(ep(1, "a"), ep(2, "a")))
        val routeB = PlayRoute(name = "线路B", episodes = listOf(ep(1, "b"), ep(5, "b")))
        val clicked = EpisodeFocusTarget(
            episodeKey = episodeKey(routeB.episodes[1]),
            routeName = "线路B",
            folderId = null,
        )

        val idx = resolveInitialRouteIndex(
            routes = listOf(routeA, routeB),
            focusTarget = clicked,
            progressRouteName = "线路A",
            fromLibrary = false,
        )
        assertEquals(1, idx)
    }

    @Test
    fun `同一线路下点选第 5 集失败返回时初始选集下标应落在第 5 集而非上次成功的第 2 集`() {
        val shown = (1..8).map { ep(it) }
        val ep5Key = episodeKey(shown[4])
        val ep2Key = episodeKey(shown[1])

        val selected = resolveInitialEpisodeSelectIndex(
            shown = shown,
            focusEpisodeKey = ep5Key,
            preferredEpisodeKey = ep2Key,
            currentEpisodeIndex = 2,
            lastEpisodeIndex = 2,
        )
        assertEquals(4, selected)
    }

    @Test
    fun `没有点击选集记录时按原有历史进度恢复选集下标`() {
        val shown = (1..8).map { ep(it) }
        val selected = resolveInitialEpisodeSelectIndex(
            shown = shown,
            focusEpisodeKey = null,
            preferredEpisodeKey = null,
            currentEpisodeIndex = 3,
            lastEpisodeIndex = 1,
        )
        assertEquals(2, selected)
    }

    @Test
    fun `EpisodeFocusSession 记录线路和目录并在 forget 后清除`() {
        EpisodeFocusSession.remember("work-1", "r2|id-5|5", routeName = "线路B", folderId = "season-2")
        val target = EpisodeFocusSession.lastTarget("work-1")
        assertEquals("r2|id-5|5", target?.episodeKey)
        assertEquals("线路B", target?.routeName)
        assertEquals("season-2", target?.folderId)
        EpisodeFocusSession.forget("work-1")
        assertEquals(null, EpisodeFocusSession.lastTarget("work-1"))
    }

    @Test
    fun `在线详情首次渲染线路为空时不标记已恢复，线路到达后应触发一次恢复`() {
        org.junit.Assert.assertFalse(
            shouldRestoreInitialRoute(
                alreadyRestored = false,
                userSelectedRoute = false,
                routeCount = 0,
            ),
        )
        org.junit.Assert.assertTrue(
            shouldRestoreInitialRoute(
                alreadyRestored = false,
                userSelectedRoute = false,
                routeCount = 3,
            ),
        )
        org.junit.Assert.assertFalse(
            shouldRestoreInitialRoute(
                alreadyRestored = true,
                userSelectedRoute = false,
                routeCount = 3,
            ),
        )
        org.junit.Assert.assertFalse(
            shouldRestoreInitialRoute(
                alreadyRestored = false,
                userSelectedRoute = true,
                routeCount = 3,
            ),
        )
    }

    @Test
    fun `在线源 70 集动态 playId 令牌变化时 sameEpisodeSlotStructure 应为 true`() {
        val oldList = (1..70).map { i ->
            Episode(index = i, name = "第${i}集", flag = "r1", playId = "id-$i?ut=tokenOld$i")
        }
        val newList = (1..70).map { i ->
            Episode(index = i, name = "第${i}集", flag = "r1", playId = "id-$i?ut=tokenNew$i")
        }
        org.junit.Assert.assertTrue(sameEpisodeSlotStructure(oldList, newList))
        val preserved = resolvePreservedEpisodePosition(
            episodes = newList,
            previousEpisode = oldList[21],
            previousIndex = 21,
            wasFocused = true,
            fallbackIndex = 0,
        )
        assertEquals(21, preserved)
    }

    @Test
    fun `片库同名同集号多版本场景下 slotKey 不唯一时不会误合并`() {
        val oldList = listOf(
            Episode(index = 1, name = "第1集", flag = "lib", playId = "file-4k"),
            Episode(index = 1, name = "第1集", flag = "lib", playId = "file-1080p"),
        )
        val newList = listOf(
            Episode(index = 1, name = "第1集", flag = "lib", playId = "file-4k-v2"),
            Episode(index = 1, name = "第1集", flag = "lib", playId = "file-1080p-v2"),
        )
        org.junit.Assert.assertFalse(sameEpisodeSlotStructure(oldList, newList))
    }

    @Test
    fun `结构真实增减时 resolvePreservedEpisodePosition 保住当前焦点卡且令牌变化后可按 slotKey 或 index 找回`() {
        val oldList = (1..10).map { ep(it) }
        val newList = (1..12).map { i ->
            Episode(index = i, name = "第${i}集", flag = "r1", playId = "r1-ep-$i-newToken")
        }
        // 已聚焦时即使找不到精确 key/slot/(flag,index)，也截断保留 previousIndex 而不是回弹到 fallbackIndex
        val missingFocused = resolvePreservedEpisodePosition(
            episodes = listOf(ep(100), ep(101), ep(102)),
            previousEpisode = oldList[4],
            previousIndex = 4,
            wasFocused = true,
            fallbackIndex = 0,
        )
        assertEquals(2, missingFocused)

        // 未聚焦时才使用 fallbackIndex
        val missingUnfocused = resolvePreservedEpisodePosition(
            episodes = listOf(ep(100), ep(101), ep(102)),
            previousEpisode = oldList[4],
            previousIndex = 4,
            wasFocused = false,
            fallbackIndex = 1,
        )
        assertEquals(1, missingUnfocused)

        // EpisodeFocusSession 在 playId 变化后仍能按 slotKey/index 找回刚播集
        EpisodeFocusSession.remember(
            workId = "work-token",
            key = episodeKey(oldList[6]),
            routeName = "线路1",
            slotKey = episodeSlotKey(oldList[6]),
            episodeIndex = oldList[6].index,
        )
        val target = EpisodeFocusSession.lastTarget("work-token")
        val selected = resolveInitialEpisodeSelectIndex(
            shown = newList,
            focusEpisodeKey = target?.episodeKey,
            preferredEpisodeKey = episodeKey(newList[0]),
            currentEpisodeIndex = 1,
            lastEpisodeIndex = 1,
            focusSlotKey = target?.slotKey,
            focusEpisodeIndex = target?.episodeIndex,
        )
        assertEquals(6, selected)
        EpisodeFocusSession.forget("work-token")
    }
}
