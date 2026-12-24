package com.reelix.app.ui.screen.player

import com.reelix.app.data.model.Episode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextEpisodeAutoPlayTest {

    private fun ep(index: Int, name: String = "第${index}集", playId: String = "id-$index", flag: String = "main") =
        Episode(index = index, name = name, playId = playId, flag = flag)

    @Test
    fun `nextEpisodeInRoute returns next episode in ascending canonical order`() {
        val e1 = ep(1, "第01集")
        val e2 = ep(2, "第02集")
        val e3 = ep(3, "第03集")
        // Even if source stores episodes out of order, auto-next follows canonical ascending order.
        val route = listOf(e3, e1, e2)

        assertEquals(e2, nextEpisodeInRoute(e1, route))
        assertEquals(e3, nextEpisodeInRoute(e2, route))
        assertNull(nextEpisodeInRoute(e3, route))
    }

    @Test
    fun `nextEpisodeInRoute returns null for single-episode movie or missing current`() {
        val movie = ep(1, "正片")
        assertNull(nextEpisodeInRoute(movie, listOf(movie)))
        assertNull(nextEpisodeInRoute(null, listOf(movie)))
        assertNull(nextEpisodeInRoute(ep(9, "不存在"), listOf(movie)))
    }

    @Test
    fun `resolveAutoNextKey handles confirm to play now and back to cancel`() {
        assertEquals(
            AutoNextKeyAction.PLAY_NOW,
            resolveAutoNextKey(countdownActive = true, isKeyDown = true, isConfirm = true, isBack = false),
        )
        assertEquals(
            AutoNextKeyAction.CANCEL,
            resolveAutoNextKey(countdownActive = true, isKeyDown = true, isConfirm = false, isBack = true),
        )
        assertEquals(
            AutoNextKeyAction.IGNORE,
            resolveAutoNextKey(countdownActive = false, isKeyDown = true, isConfirm = true, isBack = false),
        )
        assertEquals(
            AutoNextKeyAction.IGNORE,
            resolveAutoNextKey(countdownActive = true, isKeyDown = false, isConfirm = true, isBack = false),
        )
        assertEquals(
            AutoNextKeyAction.IGNORE,
            resolveAutoNextKey(countdownActive = true, isKeyDown = true, isConfirm = true, isBack = false, repeatCount = 1),
        )
    }
}
