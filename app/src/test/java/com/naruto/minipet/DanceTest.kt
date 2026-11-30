package com.naruto.minipet

import org.junit.Assert.*
import org.junit.Test

class DanceTest {

    private val allPlayers = Player.entries.toSet()

    @Test
    fun canDanceAllowsKnownPlayerWhenEnabled() {
        assertTrue(canDance(Player.YTM, identified = true, active = true, allowed = setOf(Player.YTM)))
        assertFalse(canDance(Player.YTM, identified = true, active = true, allowed = setOf(Player.YOUTUBE)))
    }

    @Test
    fun canDanceAllowsUnlistedAppWhenAllPlayersEnabled() {
        assertTrue(canDance(known = null, identified = true, active = true, allowed = allPlayers))
        assertFalse(canDance(known = null, identified = true, active = true, allowed = setOf(Player.YTM, Player.YOUTUBE)))
    }

    @Test
    fun canDanceFallbackRequiresAllPlayersAndActivePlayback() {
        assertTrue(canDance(known = null, identified = false, active = true, allowed = allPlayers))
        assertFalse(canDance(known = null, identified = false, active = true, allowed = setOf(Player.LOCAL)))
        assertFalse(canDance(known = Player.YTM, identified = true, active = false, allowed = allPlayers))
    }

    @Test
    fun routineFrameProducesValidDanceFrameAndScalesWithStyle() {
        for (routine in Routine.entries) {
            val soft = routine.frame(480L, speed = 1f, intensity = 1f, style = "Soft")
            val sig = routine.frame(480L, speed = 1f, intensity = 1f, style = "Signature")
            val expr = routine.frame(480L, speed = 1f, intensity = 1f, style = "Expressive")
            assertTrue(soft.index in 0..5)
            assertTrue(sig.index in 0..5)
            assertTrue(expr.index in 0..5)
            assertTrue(kotlin.math.abs(expr.angle) >= kotlin.math.abs(soft.angle))
        }
    }
}
