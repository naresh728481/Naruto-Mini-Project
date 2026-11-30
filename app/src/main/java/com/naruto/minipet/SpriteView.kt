package com.naruto.minipet

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal class SpriteView(
    context: Context,
    private val place: (Int, Int) -> Unit,
    private val grabbed: () -> Unit,
    private val stageStyle: CharacterStyle? = null
) : View(context) {
    private var config = PetConfig(context)
    private val selected get() = stageStyle ?: config.character
    private var danceArt = SkinLibrary.dance(context, selected)
    private var special: Signature? = null
    private var specialAt = 0L
    private var nextSpecial = 0L
    private var signatureNumber = 0
    private var travelX = 0
    private var travelY = 0
    private var skin = ""
    var surfaceName = "Floating pet"
    var onMusicStatus: ((String) -> Unit)? = null
    var onDoubleTap: (() -> Unit)? = null
    private var music = MusicState()
    private var manual = false
    private var menu = false
    private var chatState = PetChatState.NONE
    private var lastTypingPulseAt = 0L
    private var danceTime = 0L
    private var mix = 0f
    private var watching = false
    private var wasDancing = false
    private var reactingUntil = 0L
    private var described = ""
    private val debug = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val wantsDance
        get() = behavior.awake && !menu && chatState == PetChatState.NONE && !behavior.touching && behavior.animated &&
            (manual || music.dancing) && SystemClock.uptimeMillis() >= reactingUntil

    private val musicChange: (MusicState) -> Unit = { next ->
        if (!next.dancing && music.dancing && config.str("danceResume", "Continue phrase") == "Restart phrase") {
            danceTime = 0
        }
        music = next
        if (next.dancing) special = null
        onMusicStatus?.invoke(next.status)
        restartClock()
    }

    fun previewDance(on: Boolean) {
        manual = on
        if (on) {
            danceTime = 0
            special = null
        }
        restartClock()
    }

    fun wave() {
        reactingUntil = SystemClock.uptimeMillis() + 900
        mix = 0f
        behavior.wave()
        restartClock()
    }

    fun startAt(x: Float, y: Float) {
        if (stageStyle != null) {
            behavior.walking = false
            behavior.climbing = false
            behavior.jumping = false
            behavior.gravity = false
            behavior.paused = false
            behavior.startAt(x, y, faceRight = true)
        } else {
            behavior.startAt(x, y)
        }
        updatePosition()
        restartClock()
    }

    fun setChatState(state: PetChatState, faceRight: Boolean? = null) {
        chatState = state
        if (state != PetChatState.NONE) {
            mix = 0f
            special = null
        }
        behavior.setChatState(state, faceRight)
        restartClock()
    }

    fun notifyTypingPulse() {
        lastTypingPulseAt = SystemClock.uptimeMillis()
        if (chatState == PetChatState.READING) invalidate()
    }

    fun setThinking(active: Boolean) {
        setChatState(if (active) PetChatState.THINKING else PetChatState.NONE)
    }

    private fun observe() {
        val enabled = behavior.awake && isAttachedToWindow && config.on("dance")
        if (enabled == watching) return
        watching = enabled
        if (enabled) MusicMonitor.watch(context, musicChange)
        else {
            MusicMonitor.leave(musicChange)
            music = MusicState()
            mix = 0f
        }
    }

    private fun describe() {
        val action = when {
            behavior.touching && behavior.pose == Pose.PICKED -> "Dragging"
            chatState == PetChatState.READING -> "Reading"
            chatState == PetChatState.THINKING -> "Thinking"
            wantsDance -> "Dancing"
            special != null -> special!!.title
            else -> behavior.pose.folder
        }
        val label = "$surfaceName · ${behavior.style.label} · $action"
        if (described != label) {
            if (debug && (action == "Dancing" || described.endsWith("Dancing") || action == "Dragging" || action == "wave")) {
                android.util.Log.i("NarutoPet", label)
            }
            contentDescription = label
            described = label
        }
    }

    private fun readClips() = Pose.entries.associateWith { SkinLibrary.frames(context, selected, it) }
    private var clips = readClips()
    private val walkingPoses = setOf(Pose.WALK, Pose.RUN, Pose.DESTINATION)
    private val leftGait by lazy {
        runCatching {
            List(6) { i -> context.assets.open("reference/left/0$i.png").use { BitmapFactory.decodeStream(it) } }
        }.getOrElse {
            SkinLibrary.frames(context, selected, Pose.WALK)
        }
    }
    private val behavior = PetBehavior(resources.displayMetrics.density, clips.mapValues { it.value.size })
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val zzzPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xffe4d6ff.toInt()
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val target = RectF()
    private val shadowRect = RectF()
    private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastTick = 0L
    private var lastMoveTime = 0L
    private var dragTilt = 0f
    private val tick = Runnable { advance() }

    private fun advance() {
        val now = SystemClock.uptimeMillis()
        val pose = behavior.pose
        val frame = behavior.frame
        val delta = (now - lastTick).coerceIn(0L, 100L)
        val dancingNow = wantsDance
        if (wasDancing && !dancingNow) {
            if (stageStyle != null) {
                behavior.startAt(travelX * .5f, travelY * .88f, faceRight = true)
            } else if (!behavior.touching && !menu &&
                behavior.pose in setOf(Pose.JUMP, Pose.FALL, Pose.CLIMB, Pose.DESCEND)
            ) {
                behavior.release()
            }
        }
        wasDancing = dancingNow
        if (dancingNow || mix > 0f) {
            mix = (mix + (if (dancingNow) 1 else -1) * delta / 180f).coerceIn(0f, 1f)
            danceTime += delta
            invalidate()
        }
        // Special attacks NEVER interrupt dancing or menu interaction.
        if (menu || behavior.touching || dancingNow || !behavior.animated || !behavior.idleActions) special = null
        if (special != null && now - specialAt >= 1250) {
            special = null
            invalidate()
        }
        if (!menu && !behavior.touching && !dancingNow && mix == 0f && behavior.animated &&
            behavior.idleActions && now >= nextSpecial && behavior.pose in signaturePoses
        ) {
            nextSpecial = now + config.int("specialCooldown", 18, 3..120) * 1000L
            if (kotlin.random.Random.nextInt(100) < config.int("specialFrequency", 55, 0..100)) {
                val choices = Signature.forStyle(selected)
                special = choices[(signatureNumber++).mod(choices.size)]
                specialAt = now
            }
        }
        if (special != null) invalidate() else if (!dancingNow) behavior.advance(now - lastTick)
        describe()
        lastTick = now
        updatePosition()
        if (behavior.animated || pose != behavior.pose || frame != behavior.frame) invalidate()
        schedule()
    }

    private fun schedule() {
        if (isAttachedToWindow && behavior.awake) {
            val delay = if (behavior.animated || wantsDance || mix > 0f || special != null || chatState != PetChatState.NONE) {
                behavior.profile.tickMs
            } else {
                behavior.nextDelayMs
            }
            delay?.let { postDelayed(tick, it.coerceAtLeast(1)) }
        }
    }

    private fun restartClock() {
        removeCallbacks(tick)
        lastTick = SystemClock.uptimeMillis()
        describe()
        invalidate()
        schedule()
    }

    private fun updatePosition() {
        if (stageStyle != null) {
            place((travelX * .5f).roundToInt(), (travelY * .88f).roundToInt())
            return
        }
        place(behavior.x.roundToInt(), behavior.y.roundToInt())
    }

    fun resize(horizontalTravel: Int, verticalTravel: Int) {
        cancelTouch()
        travelX = horizontalTravel.coerceAtLeast(0)
        travelY = verticalTravel.coerceAtLeast(0)
        behavior.resize(horizontalTravel, verticalTravel)
        updatePosition()
        restartClock()
    }

    fun destination(x: Float, y: Float) {
        behavior.destination(x, y)
        restartClock()
    }

    fun toggleRoaming() {
        behavior.paused = !behavior.paused
        config.data.put("paused", behavior.paused)
        config.save(false)
        android.widget.Toast.makeText(
            context,
            if (behavior.paused) "Roaming paused" else "Roaming enabled",
            android.widget.Toast.LENGTH_SHORT
        ).show()
        restartClock()
    }

    fun configure() {
        config = PetConfig(context)
        val key = selected.label
        if (skin != key) {
            signatureNumber = 0
            special = null
        }
        nextSpecial = SystemClock.uptimeMillis() + config.int("specialCooldown", 18, 3..120) * 1000L
        clips = readClips()
        danceArt = SkinLibrary.dance(context, selected)
        if (skin.isNotEmpty() && skin != key) {
            previousFrame = null
            paintedFrame = null
        }
        skin = key
        behavior.apply {
            val isStage = stageStyle != null
            style = selected
            personality = config.on("personality")
            profile = config.performance
            movementRate = config.int("speed", 100, 40..220) / 100f
            animationRate = config.int("tempo", 100, 50..200) / 100f
            roamRate = config.int("roam", 100, 25..200) / 100f
            disabledIdle = if (isStage) emptySet() else listOf(Pose.BLINK, Pose.WAVE, Pose.SITTING, Pose.HAPPY)
                .filterNot { config.on(it.folder) }.toSet()
            paused = if (isStage) false else config.on("paused", false)
            climbRate = config.int("climbSpeed", 100, 40..220) / 100f
            walking = !isStage && config.on("walk")
            climbing = !isStage && config.on("climb")
            jumping = !isStage && config.on("jump")
            gravity = !isStage && config.on("gravity", false)
            idleActions = if (isStage) true else config.on("idle")
            animated = if (isStage) true else config.on("frames")
            sleepChance = if (isStage) 0 else config.int("sleep", 50, 0..100)
        }
        if (stageStyle != null) {
            behavior.startAt(travelX * .5f, travelY * .88f, faceRight = true)
        }
        observe()
        restartClock()
    }

    fun setMenu(open: Boolean) {
        menu = open
        if (open) {
            mix = 0f
            special = null
        }
        behavior.setMenu(open)
        restartClock()
    }

    fun setAwake(value: Boolean) {
        behavior.awake = value
        if (!value) cancelTouch()
        observe()
        restartClock()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        observe()
        restartClock()
    }

    override fun onDetachedFromWindow() {
        cancelTouch()
        removeCallbacks(pendingSingleTap)
        if (watching) {
            watching = false
            MusicMonitor.leave(musicChange)
        }
        manual = false
        mix = 0f
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private var paintedPose = Pose.IDLE
    private var paintedFrame: Bitmap? = null
    private var previousFrame: Bitmap? = null
    private var transitionStart = 0L

    override fun onDraw(canvas: Canvas) {
        val side = behavior.wallSide
        val style = behavior.style
        val now = SystemClock.uptimeMillis()
        val blinkInThinking = chatState == PetChatState.THINKING && ((now % 2100L) in 1740L..2040L)
        val classic = style == CharacterStyle.HINATA && !CustomSheetStore.hasCustom(context, style, SheetKind.ROAM)
        val nativeLeft = classic && !behavior.facingRight && behavior.pose in walkingPoses
        val frame = when {
            special != null -> clips.getValue(Pose.HAPPY)[((now - specialAt) / 190).toInt().coerceIn(0, 5)]
            blinkInThinking -> {
                val blinkClips = clips.getValue(Pose.BLINK)
                blinkClips[((now % 2100L - 1740L) / 80L).toInt().coerceIn(0, blinkClips.lastIndex)]
            }
            nativeLeft -> leftGait[behavior.frame]
            else -> clips.getValue(behavior.pose)[behavior.frame]
        }
        val scale = min(width.toFloat() / frame.width, height.toFloat() / frame.height)
        val w = frame.width * scale
        val h = frame.height * scale
        target.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)

        val wallRotation = when {
            classic || side == 0 -> 0f
            side == 2 -> 180f
            side == 1 -> -90f
            else -> 90f
        }
        val movingLeftInSheet = style in leftFacingArt && behavior.pose.speed > 0
        val mirror = when {
            classic && side != 0 -> side == -1
            side == 2 -> behavior.facingRight != movingLeftInSheet
            side != 0 -> ((side == 1) == (behavior.pose == Pose.DESCEND)) != movingLeftInSheet
            else -> (!behavior.facingRight && !nativeLeft) != movingLeftInSheet
        }
        if (side != 0) {
            val bounds = SkinLibrary.bounds(frame)
            if (wallRotation != 0f) target.offset(0f, height - target.top - bounds.bottom * scale)
            else if (side == 2) target.offset(0f, -target.top - bounds.top * scale)
            else if (side == 1 || mirror) target.offset(width - target.left - bounds.right * scale, 0f)
            else target.offset(-target.left - bounds.left * scale, 0f)
        }

        val nowDraw = SystemClock.uptimeMillis()
        // Subtle floor shadow under grounded pet (not on walls, ceiling, or while picked/falling).
        if (side == 0 && behavior.pose != Pose.PICKED && behavior.pose != Pose.FALL && mix < 1f) {
            val jumpFade = if (behavior.pose == Pose.JUMP) 0.45f else 1f
            val shadowScale = (if (behavior.pose == Pose.JUMP) 0.72f else 1f) * (1f - mix)
            shadowRect.set(
                width * 0.5f - w * 0.27f * shadowScale,
                height * 0.87f,
                width * 0.5f + w * 0.27f * shadowScale,
                height * 0.94f
            )
            paint.color = 0x30000000
            paint.alpha = (0x30 * jumpFade * (1f - mix)).toInt().coerceIn(0, 255)
            canvas.drawOval(shadowRect, paint)
            paint.color = Color.WHITE
            paint.alpha = 255
        }

        // Sub-frame procedural 2D transforms (breathing, stride bob/lean, jump stretch, land squash, wall shimmy, drag dangle).
        var procScaleX = 1f
        var procScaleY = 1f
        var procAngle = 0f
        var procOffsetY = 0f
        var pivotY = height * 0.88f
        if (behavior.animated && mix < 1f) {
            val subPhase = ((behavior.frame + behavior.framePhase) / 6f) * (2f * Math.PI.toFloat())
            val timePhase = (now % 2400L) / 2400f * (2f * Math.PI.toFloat())
            when {
                behavior.pose == Pose.PICKED -> {
                    val targetTilt = (-behavior.dragVelocityX * 0.065f).coerceIn(-24f, 24f)
                    dragTilt += (targetTilt - dragTilt) * 0.35f
                    procAngle = dragTilt + sin(timePhase * 2f) * 2.5f
                    pivotY = height * 0.18f
                }
                side != 0 -> {
                    dragTilt = 0f
                    procAngle = sin(subPhase * 2f) * 3.5f
                    procOffsetY = -abs(sin(subPhase * 2f)) * h * 0.02f
                    pivotY = height * 0.5f
                }
                behavior.pose in walkingPoses -> {
                    dragTilt = 0f
                    val isRun = behavior.pose == Pose.RUN
                    val bob = abs(sin(subPhase * 2f)) * (if (isRun) 0.045f else 0.026f) * style.bounce
                    procOffsetY = -h * bob
                    procAngle = (if (behavior.facingRight) 1f else -1f) * (if (isRun) 7.5f else 3.8f)
                }
                behavior.pose == Pose.JUMP -> {
                    dragTilt = 0f
                    procScaleX = 0.94f
                    procScaleY = 1.07f
                }
                behavior.pose == Pose.FALL -> {
                    dragTilt = 0f
                    procScaleX = 0.96f
                    procScaleY = 1.04f
                    procAngle = sin(timePhase * 3f) * 4f
                    pivotY = height * 0.5f
                }
                behavior.pose == Pose.LAND -> {
                    dragTilt = 0f
                    val squash = ((1f - (behavior.frame + behavior.framePhase) / 6f) * 0.09f).coerceAtLeast(0f)
                    procScaleX = 1f + squash * 0.8f
                    procScaleY = 1f - squash
                }
                chatState == PetChatState.THINKING -> {
                    dragTilt = 0f
                    val ponderWave = sin(nowDraw / 540.0).toFloat()
                    procAngle = ponderWave * 9.5f
                    procOffsetY = -abs(sin(nowDraw / 420.0)).toFloat() * h * 0.025f
                    val sway = sin(nowDraw / 680.0).toFloat() * 0.024f
                    procScaleY = 1f + sway
                    procScaleX = 1f - sway * 0.5f
                    pivotY = height * 0.78f
                }
                chatState == PetChatState.READING -> {
                    dragTilt = 0f
                    val typingBoost = (1f - ((nowDraw - lastTypingPulseAt).coerceIn(0L, 480L) / 480f))
                    val dir = if (behavior.facingRight) 1f else -1f
                    procAngle = dir * (4.5f + typingBoost * 4f)
                    procOffsetY = -sin(timePhase * 2f) * h * 0.012f - typingBoost * h * 0.022f
                    procScaleY = 1f + 0.018f + typingBoost * 0.025f
                    pivotY = height * 0.85f
                }
                else -> {
                    dragTilt = 0f
                    val breath = sin(timePhase) * (if (behavior.pose == Pose.SLEEP) 0.022f else 0.014f) * style.bounce.coerceIn(0.6f, 1.3f)
                    procScaleY = 1f + breath
                    procScaleX = 1f - breath * 0.5f
                    if (behavior.pose == Pose.IDLE) procAngle = sin(timePhase * 0.5f) * 1.4f
                }
            }
        } else {
            dragTilt = 0f
        }

        canvas.save()
        val activeWallRot = if (mix > 0f) wallRotation * (1f - mix) else wallRotation
        if (activeWallRot != 0f) canvas.rotate(activeWallRot, width / 2f, height / 2f)
        if (procOffsetY != 0f) canvas.translate(0f, procOffsetY)
        if (procAngle != 0f) canvas.rotate(procAngle, width / 2f, pivotY)
        if (procScaleX != 1f || procScaleY != 1f) canvas.scale(procScaleX, procScaleY, width / 2f, height * 0.9f)
        if (mirror) canvas.scale(-1f, 1f, width / 2f, height / 2f)
        if (paintedPose != behavior.pose) {
            previousFrame = paintedFrame
            paintedPose = behavior.pose
            transitionStart = now
        }
        val blend = ((now - transitionStart) / 100f).coerceIn(0f, 1f)
        val previous = previousFrame
        if (previous != null && blend < 1f && behavior.awake && side == 0 && mix < 1f) {
            paint.alpha = ((1f - blend) * (1f - mix) * 255).roundToInt().coerceIn(0, 255)
            canvas.drawBitmap(previous, null, target, paint)
            paint.alpha = (blend * 255).roundToInt()
            postInvalidateOnAnimation()
        } else {
            previousFrame = null
        }
        if (mix < 1f) {
            paint.alpha = (paint.alpha * (1f - mix)).toInt()
            canvas.drawBitmap(frame, null, target, paint)
        }
        paint.alpha = 255
        paintedFrame = frame
        canvas.restore()

        // Sleep Zzz floating animation for sleeping pets.
        if (behavior.pose == Pose.SLEEP && !classic && mix == 0f && behavior.animated) {
            val t = (now % 1800L) / 1800f
            for (i in 0..2) {
                val p = (t + i * 0.33f) % 1f
                zzzPaint.alpha = (sin(p * Math.PI).toFloat() * 220f).roundToInt().coerceIn(0, 255)
                zzzPaint.textSize = (width * (.08f + .03f * i)).coerceAtLeast(10f)
                canvas.drawText(
                    if (i % 2 == 0) "z" else "Z",
                    width * .72f + i * width * .05f,
                    height * (.34f - .22f * p),
                    zzzPaint
                )
            }
        }

        // Attentive reading/listening indicator while typing in the floating chat prompt.
        if (chatState == PetChatState.READING) {
            val activeType = (nowDraw - lastTypingPulseAt) <= 650L
            val gazeX = if (behavior.facingRight) width * 0.78f else width * 0.22f
            val pulse = if (activeType) (sin(nowDraw / 110.0).toFloat() * 0.35f + 0.65f) else 0.45f
            sparklePaint.color = runCatching { Color.parseColor(style.accentHex) }.getOrDefault(0xffCDBBEC.toInt())
            for (rStep in 0..1) {
                sparklePaint.alpha = ((175 - rStep * 65) * pulse).toInt().coerceIn(30, 230)
                val rad = width * (0.045f + rStep * 0.045f)
                sparklePaint.style = Paint.Style.STROKE
                sparklePaint.strokeWidth = (width * 0.016f).coerceAtLeast(2f)
                canvas.drawArc(
                    gazeX - rad, height * 0.24f - rad,
                    gazeX + rad, height * 0.24f + rad,
                    if (behavior.facingRight) -40f else 140f,
                    80f,
                    false,
                    sparklePaint
                )
            }
            sparklePaint.style = Paint.Style.FILL
            postInvalidateOnAnimation()
        }

        // Genuine pondering thought cloud animation (paired with blinking & head tilt) while awaiting AI reply.
        if (chatState == PetChatState.THINKING) {
            val drift = sin(nowDraw / 360.0).toFloat()
            val accent = runCatching { Color.parseColor(style.accentHex) }.getOrDefault(0xffCDBBEC.toInt())
            val anchorX = if (behavior.facingRight) width * 0.72f else width * 0.28f
            val dirSign = if (behavior.facingRight) 1f else -1f
            paint.color = Color.WHITE
            paint.alpha = 215
            canvas.drawCircle(anchorX, height * 0.22f, width * 0.022f, paint)
            canvas.drawCircle(anchorX + dirSign * width * 0.055f, height * (0.16f + drift * 0.012f), width * 0.036f, paint)
            val cloudX = anchorX + dirSign * width * 0.12f
            val cloudY = height * (0.095f + drift * 0.015f)
            canvas.drawCircle(cloudX, cloudY, width * 0.072f, paint)
            sparklePaint.color = accent
            sparklePaint.alpha = 180
            canvas.drawCircle(cloudX, cloudY, width * 0.044f, sparklePaint)
            paint.alpha = 255
            postInvalidateOnAnimation()
        }

        special?.draw(canvas, paint, width, height, ((now - specialAt) / 1250f).coerceIn(0f, 1f))

        if (mix > 0f) {
            val routine = Routine.valueOf(style.name)
            val effectiveSpeed = config.int("danceSpeed", 100, 50..175) / 100f * music.beatTempo.coerceIn(0.6f, 1.8f)
            val beat = routine.frame(
                danceTime,
                effectiveSpeed,
                config.int("danceIntensity", 100, 30..140) / 100f,
                config.str("danceStyle", "Signature")
            )
            // Main stage uses full 0.96x dance amplitude; floating pet uses smaller 0.40x compact motion.
            val amp = if (stageStyle != null) 0.96f else 0.40f
            val downbeat = if (beat.pose == Pose.HAPPY || beat.pose == Pose.RUN) 1.15f else 1f
            val sprite = danceArt[beat.index.mod(danceArt.size)]
            val pad = if (stageStyle != null) .05f else .11f
            val accentColor = runCatching { Color.parseColor(style.accentHex) }.getOrDefault(0xffCDBBEC.toInt())

            // Subtle beat-reactive floor glow.
            val glowAlpha = ((0.22f + abs(beat.y) * 1.8f) * 255 * mix).toInt().coerceIn(0, 120)
            sparklePaint.color = accentColor
            sparklePaint.alpha = glowAlpha
            shadowRect.set(width * 0.22f, height * 0.85f, width * 0.78f, height * 0.94f)
            canvas.drawOval(shadowRect, sparklePaint)

            // Pastel music sparkles and floating notes around the dancing pet.
            zzzPaint.color = accentColor
            for (i in 0..2) {
                val p = ((danceTime / 1200f) + i * 0.33f) % 1f
                val sx = width * (0.18f + i * 0.31f) + sin(p * 6.28f) * width * 0.045f
                val sy = height * (0.34f - 0.22f * p)
                val alpha = (sin(p * Math.PI).toFloat() * 200 * mix).toInt().coerceIn(0, 255)
                if (i == 1 && mix > 0.25f) {
                    zzzPaint.alpha = alpha
                    zzzPaint.textSize = (width * 0.11f).coerceAtLeast(11f)
                    canvas.drawText(if ((danceTime / 900L) % 2L == 0L) "♪" else "♫", sx, sy, zzzPaint)
                } else {
                    sparklePaint.alpha = alpha
                    val r = width * (0.018f + 0.008f * (i % 2))
                    canvas.drawCircle(sx, sy, r, sparklePaint)
                }
            }
            zzzPaint.color = 0xffe4d6ff.toInt()

            canvas.save()
            val maxUp = if (stageStyle != null) -height * 0.13f else -height * pad * 0.95f
            val clampedY = (height * beat.y * amp * downbeat).coerceAtLeast(maxUp)
            canvas.translate(width * beat.x * amp, clampedY)
            canvas.rotate(beat.angle * amp, width * .5f, height * .82f)
            canvas.scale(1f + beat.squash * amp, 1f - beat.squash * amp, width * .5f, height * .85f)
            target.set(width * pad, height * (pad + .01f), width * (1f - pad), height * (1f - pad + .02f))
            paint.alpha = (255 * mix).toInt()
            canvas.drawBitmap(sprite, null, target, paint)
            paint.alpha = 255
            canvas.restore()
        }
    }

    private companion object {
        val signaturePoses = setOf(Pose.IDLE, Pose.REST, Pose.SITTING, Pose.HAPPY, Pose.WAVE)
        val leftFacingArt = setOf(CharacterStyle.MIKASA, CharacterStyle.NARUTO, CharacterStyle.LEVI)
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val tapClassifier = TapClassifier(260L, slop)
    private var press: PetPress? = null
    private val longPress = Runnable {
        if (press?.beginDrag() == true) {
            tapClassifier.reset()
            removeCallbacks(pendingSingleTap)
            onDragStarted()
        }
    }
    private val pendingSingleTap = Runnable {
        tapClassifier.reset()
        performClick()
    }

    private fun onDragStarted() {
        grabbed()
        behavior.pickup()
        restartClock()
        invalidate()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    init {
        isClickable = stageStyle == null
        contentDescription = "Floating pet. Tap for controls, double tap for AI chat, hold to move."
    }

    private fun cancelTouch() {
        removeCallbacks(longPress)
        if (behavior.pose == Pose.PICKED) behavior.release()
        parent?.requestDisallowInterceptTouchEvent(false)
        behavior.touching = false
        press = null
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!behavior.awake || stageStyle != null) return false
        val x = event.rawX
        val y = event.rawY
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelTouch()
                removeCallbacks(pendingSingleTap)
                parent?.requestDisallowInterceptTouchEvent(true)
                mix = 0f
                special = null
                behavior.touching = true
                lastMoveTime = event.eventTime
                val deadline = event.downTime + (ViewConfiguration.getLongPressTimeout() * config.int("hold", 100, 60..160) / 100)
                press = PetPress(x, y, behavior.x, behavior.y, deadline, slop)
                restartClock()
                if (config.on("drag")) postDelayed(longPress, (deadline - SystemClock.uptimeMillis()).coerceAtLeast(0L))
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val active = press
                if (active != null) {
                    if (active.update(x, y, event.eventTime) && config.on("drag")) {
                        tapClassifier.reset()
                        removeCallbacks(pendingSingleTap)
                        onDragStarted()
                    }
                    if (active.dragging && config.on("drag")) {
                        val deltaMs = (event.eventTime - lastMoveTime).coerceIn(4L, 64L)
                        lastMoveTime = event.eventTime
                        behavior.dragTo(active.targetX(x), active.targetY(y), deltaMs)
                        updatePosition()
                        invalidate()
                    }
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val click = active?.canTap == true
                    cancelTouch()
                    if (click) {
                        if (menu || onDoubleTap == null) {
                            removeCallbacks(pendingSingleTap)
                            tapClassifier.reset()
                            performClick()
                        } else if (tapClassifier.registerTap(event.eventTime, x, y)) {
                            removeCallbacks(pendingSingleTap)
                            onDoubleTap?.invoke()
                        } else {
                            removeCallbacks(pendingSingleTap)
                            postDelayed(pendingSingleTap, 260L)
                        }
                    }
                    restartClock()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (behavior.pose == Pose.PICKED) behavior.release()
                removeCallbacks(longPress)
                removeCallbacks(pendingSingleTap)
                tapClassifier.reset()
                press = null
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTouch()
                restartClock()
            }
        }
        return true
    }
}
