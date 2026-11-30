package com.naruto.minipet

import kotlin.math.*
import kotlin.random.Random

internal enum class Pose(val folder: String, val frameMs: Long, val speed: Int = 0) {
    IDLE("idle", 220),
    BLINK("blink", 75),
    WALK("walk", 125, 46),
    RUN("run", 80, 96),
    DESTINATION("destination", 110, 80),
    CLIMB("climb", 155, 48),
    DESCEND("descend", 140, 60),
    JUMP("jump", 90, 110),
    FALL("fall", 95, 145),
    SITTING("sit", 420),
    REST("rest", 520),
    SLEEP("sleep", 680),
    WAVE("wave", 145),
    HAPPY("happy", 130),
    PICKED("picked", 165),
    LAND("land", 85)
}

internal enum class PetChatState { NONE, READING, THINKING }

internal class PetBehavior(
    private val density: Float,
    private val frames: Map<Pose, Int>,
    private val random: Random = Random.Default
) {
    var x = 12f * density
        private set
    var y = 120f * density
        private set
    var pose = Pose.IDLE
        private set
    var facingRight = true
        private set
    var awake = false
    var touching = false
    private var menuOpen = false
    var chatState = PetChatState.NONE
        private set
    private var maxX = 0f
    private var maxY = 0f
    private var goalX = x
    private var goalY = y
    private var elapsed = 0L
    private var duration = 1200L
    private var firstWalk = true
    private var crossingCorner = false
    private var fallVelocity = 0f
    var dragVelocityX = 0f
        private set

    var style = CharacterStyle.NARUTO
    var personality = true
    private val motion get() = if (personality) style else CharacterStyle.NARUTO
    var profile = PetProfile.BALANCED
    var paused = false
    var climbRate = 1f
    val wallSide get() = if (pose != Pose.CLIMB && pose != Pose.DESCEND) 0 else if (crossingCorner) 2 else if (x <= maxX / 2f) -1 else 1
    var movementRate = 1f
    var animationRate = 1f
    var roamRate = 1f
    var walking = true
    var climbing = true
    var jumping = true
    var idleActions = true
    var gravity = false
    var sleepChance = 50
    var disabledIdle: Set<Pose> = emptySet()
    var animated = true

    private val frameTime
        get() = (pose.frameMs / (animationRate * motion.tempo * profile.animation)).toLong().coerceAtLeast(1)

    val frame
        get() = if (!animated) 0 else (elapsed / frameTime % frames.getValue(pose)).toInt()

    val framePhase
        get() = if (!animated || frameTime <= 0L) 0f else (elapsed % frameTime).toFloat() / frameTime

    private val active
        get() = awake && (!paused || touching || menuOpen || chatState != PetChatState.NONE) &&
            (!touching || pose == Pose.PICKED) &&
            (!menuOpen || pose in menuAnimations)

    val nextDelayMs: Long?
        get() = if (!active) null else min(
            if (pose.speed > 0) profile.tickMs
            else if (animated) frameTime - elapsed % frameTime
            else duration - elapsed,
            duration - elapsed
        )

    fun resize(horizontalTravel: Int, verticalTravel: Int) {
        val rightWall = wallSide == 1
        val goalOnRight = goalX == maxX
        val goalOnFloor = goalY == maxY
        maxX = horizontalTravel.coerceAtLeast(0).toFloat()
        maxY = verticalTravel.coerceAtLeast(0).toFloat()
        if (rightWall) x = maxX
        if (wallSide != 0 && goalOnRight) goalX = maxX
        if (pose == Pose.DESCEND && goalOnFloor) goalY = maxY
        x = x.coerceIn(0f, maxX)
        y = y.coerceIn(0f, maxY)
        goalX = goalX.coerceIn(0f, maxX)
        goalY = goalY.coerceIn(0f, maxY)
    }

    fun dragTo(targetX: Float, targetY: Float, deltaMs: Long = 16L) {
        if (!awake || !touching) return
        val nx = targetX.coerceIn(0f, maxX)
        val ny = targetY.coerceIn(0f, maxY)
        val dx = nx - x
        if (abs(dx) > 0.5f * density) {
            facingRight = dx > 0f
        }
        val dt = deltaMs.coerceIn(4L, 64L) / 1000f
        val instantVx = (dx / density) / dt
        dragVelocityX = (dragVelocityX * 0.65f + instantVx * 0.35f).coerceIn(-600f, 600f)
        x = nx
        y = ny
    }

    fun startAt(px: Float, py: Float, faceRight: Boolean? = null) {
        x = px.coerceIn(0f, maxX)
        y = py.coerceIn(0f, maxY)
        if (faceRight != null) facingRight = faceRight
        enter(Pose.IDLE)
    }

    fun wave() = enter(Pose.WAVE)
    fun pickup() = enter(Pose.PICKED)

    fun release() {
        dragVelocityX = 0f
        val edgeSnap = 14f * density
        if (!menuOpen && chatState == PetChatState.NONE && climbing && maxX > 0f && (x <= edgeSnap || x >= maxX - edgeSnap)) {
            x = if (x <= edgeSnap) 0f else maxX
            when {
                y <= 0f && maxY > 0f -> travel(Pose.DESCEND, x, maxY)
                y < maxY -> if (gravity && y < maxY * 0.4f) travel(Pose.DESCEND, x, maxY) else travel(Pose.CLIMB, x, 0f)
                else -> enter(Pose.LAND)
            }
            return
        }
        if (gravity && !menuOpen && chatState == PetChatState.NONE && y < maxY) travel(Pose.FALL, x, maxY)
        else enter(if (menuOpen || chatState != PetChatState.NONE) Pose.IDLE else Pose.LAND)
    }

    fun setMenu(open: Boolean) {
        menuOpen = open
        enter(if (open) Pose.WAVE else Pose.IDLE)
    }

    fun setChatState(state: PetChatState, faceRight: Boolean? = null) {
        chatState = state
        if (faceRight != null) facingRight = faceRight
        if (state != PetChatState.NONE) {
            goalX = x
            goalY = y
            enter(if (state == PetChatState.READING) Pose.REST else Pose.IDLE)
        } else if (!menuOpen && !touching) {
            enter(Pose.IDLE)
        }
    }

    fun destination(px: Float, py: Float) = travel(Pose.DESTINATION, px, py)

    private fun enter(next: Pose) {
        crossingCorner = false
        dragVelocityX = 0f
        if (next == Pose.FALL) fallVelocity = 35f
        pose = if (next in disabledIdle) Pose.IDLE else next
        elapsed = 0
        duration = when (pose) {
            Pose.IDLE -> (random.nextLong(800, 2300) / (roamRate * motion.initiative)).toLong()
            Pose.REST, Pose.SITTING, Pose.SLEEP -> random.nextLong(2600, 6500)
            else -> frameTime * frames.getValue(pose)
        }
    }

    private fun travel(next: Pose, px: Float, py: Float) {
        goalX = px.coerceIn(0f, maxX)
        goalY = py.coerceIn(0f, maxY)
        if (goalX != x) facingRight = goalX > x
        enter(next)
    }

    fun advance(deltaMs: Long) {
        if (!active || deltaMs <= 0) return
        val step = min(deltaMs, if (pose.speed > 0) 64L else duration - elapsed)
        elapsed += step
        if (pose.speed > 0) {
            val distance = hypot(goalX - x, goalY - y)
            if (pose == Pose.FALL) fallVelocity = min(pose.speed.toFloat(), fallVelocity + step * .28f)
            val stride = (if (pose == Pose.FALL) fallVelocity else pose.speed.toFloat()) *
                (if (wallSide != 0) climbRate * motion.climb else movementRate * motion.stride) *
                profile.travel * density * step / 1000f
            if (distance > stride) {
                x += (goalX - x) * stride / distance
                y += (goalY - y) * stride / distance
                elapsed %= duration
                return
            }
            x = goalX
            y = goalY
            when {
                pose == Pose.JUMP -> travel(Pose.FALL, x, min(maxY, y + 75 * density))
                pose == Pose.FALL || pose == Pose.DESCEND -> enter(Pose.LAND)
                climbing && (pose == Pose.WALK || pose == Pose.RUN) && (x == 0f || x == maxX) && y > 0f ->
                    travel(Pose.CLIMB, x, 0f)
                climbing && (pose == Pose.WALK || pose == Pose.RUN) && (x == 0f || x == maxX) && y == 0f && maxY > 0f ->
                    travel(Pose.DESCEND, x, maxY)
                pose == Pose.CLIMB && !crossingCorner && maxX > 0f -> {
                    travel(Pose.CLIMB, if (x == 0f) maxX else 0f, 0f)
                    crossingCorner = true
                }
                pose == Pose.CLIMB && y < maxY -> travel(Pose.DESCEND, x, maxY)
                pose == Pose.CLIMB -> enter(Pose.LAND)
                else -> enter(Pose.IDLE)
            }
        } else if (pose == Pose.PICKED) {
            dragVelocityX *= 0.85f.pow(step / 16f)
            if (elapsed >= duration) elapsed = 0
        } else if (elapsed >= duration) {
            when {
                pose in looping -> elapsed = 0
                chatState != PetChatState.NONE -> elapsed = 0
                pose == Pose.IDLE && !menuOpen -> chooseActivity()
                else -> enter(Pose.IDLE)
            }
        }
    }

    private fun chooseActivity() {
        val choice = if (firstWalk) 0 else motion.choose(random)
        firstWalk = false
        if ((!walking && choice <= 2) || (!jumping && choice == 3) || (!idleActions && choice > 3)) {
            enter(Pose.IDLE)
            return
        }
        when (choice) {
            0, 1, 2 -> {
                val edge = if (x == 0f || x != maxX && random.nextBoolean()) maxX else 0f
                travel(if (choice == 2) Pose.RUN else Pose.WALK, edge, y)
            }
            3 -> travel(Pose.JUMP, x + (if (facingRight) 35 else -35) * density, y - 75 * density)
            4 -> enter(Pose.SITTING)
            5 -> enter(if (random.nextInt(100) < sleepChance) Pose.SLEEP else Pose.BLINK)
            6 -> enter(Pose.WAVE)
            7 -> enter(Pose.BLINK)
            8 -> enter(Pose.HAPPY)
            else -> enter(Pose.REST)
        }
    }

    private companion object {
        val looping = setOf(Pose.PICKED)
        val menuAnimations = looping + setOf(Pose.WAVE, Pose.HAPPY)
    }
}
