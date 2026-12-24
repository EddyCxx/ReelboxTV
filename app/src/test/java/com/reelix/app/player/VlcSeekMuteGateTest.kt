package com.reelix.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VlcSeekMuteGateTest {

    @Test
    fun `ignores leftover pre-seek frames during buffer and drain, releases on 2 new frames`() {
        val gate = VlcSeekMuteGate()
        val token = gate.begin(nowMs = 1_000L, isResume = false)
        assertTrue(gate.active)

        // Buffering starts and old queue drains 211 leftover frames before Buffering=100%
        gate.onBuffering(pct = 0, nowMs = 1_050L, generationToken = token)
        assertNull(gate.poll(nowMs = 1_200L, displayedPictures = 211, generationToken = token))

        // Buffering reaches 100% -> enters 200ms drain window
        gate.onBuffering(pct = 100, nowMs = 1_380L, generationToken = token)
        assertNull(gate.poll(nowMs = 1_500L, displayedPictures = 211, generationToken = token))

        // Drain finishes at +200ms (1580ms) -> snapshots baseDisp=211, still frozen at 211
        assertNull(gate.poll(nowMs = 1_600L, displayedPictures = 211, generationToken = token))
        assertNull(gate.poll(nowMs = 3_500L, displayedPictures = 211, generationToken = token))

        // Only 1 new frame -> still waiting
        assertNull(gate.poll(nowMs = 3_800L, displayedPictures = 212, generationToken = token))

        // 2 new frames displayed -> immediately releases!
        assertEquals(
            GateReleaseReason.FRAMES_READY,
            gate.poll(nowMs = 3_900L, displayedPictures = 213, generationToken = token),
        )
        assertFalse(gate.active)
    }

    @Test
    fun `falls back to frame waiting when local or cached seek never emits Buffering`() {
        val gate = VlcSeekMuteGate()
        val token = gate.begin(nowMs = 1_000L, isResume = false)

        // Before 350ms fallback window, still waiting for possible Buffering event
        assertNull(gate.poll(nowMs = 1_200L, displayedPictures = 50, generationToken = token))

        // At +350ms with no Buffering seen, snapshots baseDisp=55 and enters WAITING_FRAMES
        assertNull(gate.poll(nowMs = 1_360L, displayedPictures = 55, generationToken = token))

        // 2 new frames after snapshot -> releases
        assertEquals(
            GateReleaseReason.FRAMES_READY,
            gate.poll(nowMs = 1_450L, displayedPictures = 57, generationToken = token),
        )
        assertFalse(gate.active)
    }

    @Test
    fun `stale generation token cannot release newer seek`() {
        val gate = VlcSeekMuteGate()
        val token1 = gate.begin(nowMs = 1_000L, isResume = false)
        val token2 = gate.begin(nowMs = 1_500L, isResume = false)
        assertTrue(token2 > token1)

        gate.onBuffering(pct = 100, nowMs = 1_600L, generationToken = token1)
        assertNull(gate.poll(nowMs = 9_000L, displayedPictures = 999, generationToken = token1))
        assertTrue(gate.active)

        gate.onBuffering(pct = 100, nowMs = 1_700L, generationToken = token2)
        assertNull(gate.poll(nowMs = 1_950L, displayedPictures = 100, generationToken = token2))
        assertEquals(
            GateReleaseReason.FRAMES_READY,
            gate.poll(nowMs = 2_050L, displayedPictures = 102, generationToken = token2),
        )
        assertFalse(gate.active)
    }

    @Test
    fun `times out safely at 7s and cancel stops waiting`() {
        val gate = VlcSeekMuteGate()
        val token = gate.begin(nowMs = 1_000L, isResume = true)
        gate.onBuffering(pct = 100, nowMs = 1_300L, generationToken = token)
        assertNull(gate.poll(nowMs = 7_900L, displayedPictures = 0, generationToken = token))
        assertEquals(
            GateReleaseReason.TIMEOUT,
            gate.poll(nowMs = 8_000L, displayedPictures = 0, generationToken = token),
        )
        assertFalse(gate.active)

        val token2 = gate.begin(nowMs = 10_000L, isResume = false)
        assertTrue(gate.cancel())
        assertFalse(gate.active)
        assertNull(gate.poll(nowMs = 20_000L, displayedPictures = 500, generationToken = token2))
    }

    @Test
    fun `shouldRestoreVlcOnHostStart only triggers when detached and layout+url exist`() {
        assertTrue(shouldRestoreVlcOnHostStart(released = false, viewsAttached = false, hasLayout = true, hasLastUrl = true))
        assertFalse(shouldRestoreVlcOnHostStart(released = true, viewsAttached = false, hasLayout = true, hasLastUrl = true))
        assertFalse(shouldRestoreVlcOnHostStart(released = false, viewsAttached = true, hasLayout = true, hasLastUrl = true))
        assertFalse(shouldRestoreVlcOnHostStart(released = false, viewsAttached = false, hasLayout = false, hasLastUrl = true))
        assertFalse(shouldRestoreVlcOnHostStart(released = false, viewsAttached = false, hasLayout = true, hasLastUrl = false))
    }
}
