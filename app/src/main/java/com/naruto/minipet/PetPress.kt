package com.naruto.minipet

import kotlin.math.hypot

/** One single-finger press in raw screen coordinates, supporting drag, single-tap, and double-tap. */
internal class PetPress(
    val downX: Float,
    val downY: Float,
    private val windowX: Float,
    private val windowY: Float,
    val deadline: Long,
    private val slop: Int
) {
    var dragging = false
        private set
    var canTap = true
        private set

    fun update(rawX: Float, rawY: Float, time: Long): Boolean {
        if (hypot(rawX - downX, rawY - downY) > slop) canTap = false
        return time >= deadline && beginDrag()
    }

    fun beginDrag(): Boolean {
        if (dragging) return false
        canTap = false
        dragging = true
        return true
    }

    fun targetX(rawX: Float) = windowX + (rawX - downX)
    fun targetY(rawY: Float) = windowY + (rawY - downY)
}

/** Classifies clean taps into single-tap (radial menu) vs double-tap (AI chat input). */
internal class TapClassifier(
    private val doubleTapWindowMs: Long = 260L,
    private val slop: Int = 24
) {
    private var lastTapAt = -1L
    private var lastTapX = 0f
    private var lastTapY = 0f

    /** Returns true if this tap completes a double-tap; false if it is the first tap. */
    fun registerTap(upTimeMs: Long, x: Float, y: Float): Boolean {
        val isSecond = lastTapAt >= 0L &&
            (upTimeMs - lastTapAt) <= doubleTapWindowMs &&
            hypot(x - lastTapX, y - lastTapY) <= slop * 3f
        if (isSecond) {
            reset()
            return true
        }
        lastTapAt = upTimeMs
        lastTapX = x
        lastTapY = y
        return false
    }

    fun reset() {
        lastTapAt = -1L
    }
}
