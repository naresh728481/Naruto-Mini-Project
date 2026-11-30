package com.naruto.minipet

import org.junit.Assert.*
import org.junit.Test

class PetPressTest {

    @Test
    fun tapWithinSlopAndBeforeDeadlineStaysTap() {
        val press = PetPress(downX = 100f, downY = 200f, windowX = 50f, windowY = 60f, deadline = 500L, slop = 16)
        assertFalse(press.update(108f, 205f, 200L))
        assertTrue(press.canTap)
        assertFalse(press.dragging)
    }

    @Test
    fun moveBeyondSlopCancelsTapAndDeadlineStartsDrag() {
        val press = PetPress(downX = 100f, downY = 200f, windowX = 50f, windowY = 60f, deadline = 500L, slop = 16)
        assertFalse(press.update(130f, 200f, 200L))
        assertFalse(press.canTap)
        assertFalse(press.dragging)

        assertTrue(press.update(135f, 200f, 500L))
        assertTrue(press.dragging)
        assertEquals(85f, press.targetX(135f), 0.01f)
        assertEquals(60f, press.targetY(200f), 0.01f)
    }

    @Test
    fun beginDragIsIdempotent() {
        val press = PetPress(0f, 0f, 0f, 0f, 300L, 12)
        assertTrue(press.beginDrag())
        assertFalse(press.beginDrag())
        assertFalse(press.canTap)
        assertTrue(press.dragging)
    }

    @Test
    fun tapClassifierDetectsDoubleTapWithinWindowAndSlop() {
        val classifier = TapClassifier(doubleTapWindowMs = 260L, slop = 24)
        assertFalse(classifier.registerTap(100L, 50f, 50f))
        assertTrue(classifier.registerTap(300L, 65f, 55f))
        // Resets after double-tap
        assertFalse(classifier.registerTap(350L, 65f, 55f))
    }

    @Test
    fun tapClassifierRejectsDoubleTapWhenTooSlowOrTooFar() {
        val classifier = TapClassifier(doubleTapWindowMs = 260L, slop = 24)
        assertFalse(classifier.registerTap(100L, 50f, 50f))
        assertFalse(classifier.registerTap(500L, 50f, 50f))
        assertFalse(classifier.registerTap(550L, 200f, 50f))
    }
}
