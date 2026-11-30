package com.naruto.minipet

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PetBehaviorTest {

    private fun newBehavior(seed: Int = 42): PetBehavior {
        val frames = Pose.entries.associateWith { 6 }
        return PetBehavior(density = 2f, frames = frames, random = Random(seed)).apply {
            resize(400, 600)
            awake = true
        }
    }

    @Test
    fun dragUpdatesFacingAndVelocityAndDecaysOnHold() {
        val b = newBehavior()
        b.startAt(200f, 300f)
        b.touching = true
        b.pickup()
        assertEquals(Pose.PICKED, b.pose)

        b.dragTo(260f, 300f, 16L)
        assertTrue(b.facingRight)
        assertTrue(b.dragVelocityX > 0f)

        b.dragTo(180f, 300f, 16L)
        assertFalse(b.facingRight)
        assertTrue(b.dragVelocityX < 0f)

        val beforeDecay = kotlin.math.abs(b.dragVelocityX)
        b.advance(64L)
        assertTrue(kotlin.math.abs(b.dragVelocityX) < beforeDecay)
    }

    @Test
    fun releaseNearEdgeWithClimbingClingsToWall() {
        val b = newBehavior()
        b.climbing = true
        b.gravity = true
        b.startAt(200f, 400f)
        b.touching = true
        b.pickup()
        b.dragTo(10f, 400f, 16L)
        b.touching = false
        b.release()

        assertEquals(0f, b.x, 0.01f)
        assertEquals(Pose.CLIMB, b.pose)
        assertEquals(-1, b.wallSide)
    }

    @Test
    fun releaseNearTopCornerDescendsWall() {
        val b = newBehavior()
        b.climbing = true
        b.startAt(395f, 0f)
        b.touching = true
        b.pickup()
        b.release()

        assertEquals(400f, b.x, 0.01f)
        assertEquals(Pose.DESCEND, b.pose)
        assertEquals(1, b.wallSide)
    }

    @Test
    fun releaseInCenterWithGravityFallsThenLands() {
        val b = newBehavior()
        b.gravity = true
        b.startAt(200f, 100f)
        b.touching = true
        b.pickup()
        b.touching = false
        b.release()

        assertEquals(Pose.FALL, b.pose)
        repeat(60) {
            if (b.pose == Pose.FALL) b.advance(32L)
        }
        assertEquals(600f, b.y, 0.01f)
        assertEquals(Pose.LAND, b.pose)
    }

    @Test
    fun edgeClimbingCrossesCeilingAndDescends() {
        val b = newBehavior()
        b.climbing = true
        b.startAt(10f, 20f)
        b.destination(0f, 20f)
        // Walk/destination to left edge -> enters IDLE; let's test explicit walk to edge via release near edge
        b.touching = true
        b.pickup()
        b.dragTo(0f, 40f, 16L)
        b.touching = false
        b.release()
        assertEquals(Pose.CLIMB, b.pose)

        // Advance until it reaches top corner and starts crossing ceiling (wallSide == 2)
        var sawCeiling = false
        repeat(200) {
            b.advance(32L)
            if (b.wallSide == 2) sawCeiling = true
        }
        assertTrue(sawCeiling)
    }

    @Test
    fun disabledIdlePoseFallsBackToIdle() {
        val b = newBehavior()
        b.disabledIdle = setOf(Pose.WAVE)
        b.wave()
        assertEquals(Pose.IDLE, b.pose)
    }
}
