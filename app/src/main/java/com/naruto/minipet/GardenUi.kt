package com.naruto.minipet

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*

internal val tabs = listOf("Home", "Controller", "Settings")

internal fun Context.ink(cfg: PetConfig) =
    if (cfg.dark()) 0xfff7f0fa.toInt() else 0xff332b46.toInt()

internal fun Context.glaze(colors: IntArray, radius: Int, stroke: Int = 0x88ffffff.toInt()) =
    GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), stroke)
    }

internal fun Context.type(value: String, size: Float, color: Int, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    }

internal fun Context.symbol(id: String, color: Int) = ImageView(this).apply {
    setImageResource(icons[id] ?: R.drawable.ic_heart)
    setColorFilter(color)
}

internal fun Context.navigation(cfg: PetConfig, current: String, select: (String) -> Unit) =
    LinearLayout(this).apply {
        val ink = ink(cfg)
        background = glassShape(context, cfg.color("color", "#CDBBEC"), cfg.dark(), 98, 24)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        elevation = dp(3).toFloat()
        tabs.forEachIndexed { i, name ->
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isSelected = name == current
                if (isSelected) {
                    background = glaze(
                        if (cfg.dark()) intArrayOf(0xff706079.toInt(), 0xff50485e.toInt())
                        else intArrayOf(0xffe9d5f5.toInt(), 0xffdcd4f4.toInt()),
                        20
                    )
                }
                addView(symbol(listOf("home", "app", "system")[i], ink), dp(21), dp(21))
                addView(type(name, 12f, ink, name == current).apply { gravity = Gravity.CENTER })
                contentDescription = name
                isFocusable = true
                setOnClickListener { select(name) }
            }
            addView(item, LinearLayout.LayoutParams(0, dp(51), 1f))
        }
    }

internal class GardenStage(c: Context, cfg: PetConfig) : FrameLayout(c) {
    private val cast = cfg.cast
    private val leadRoutineBeat = Routine.valueOf(cfg.character.name).beat
    private val danceSpeed = cfg.int("danceSpeed", 100, 50..175) / 100f
    private val lights = StageLights(c, cfg.performance, cfg.on("stageSpeakers", true)).apply {
        intensity = cfg.int("danceIntensity", 100, 30..140) / 100f
        backdrop = cfg.str("stageBackdrop", "Konoha festival")
        beatRate = leadRoutineBeat * danceSpeed
    }
    private val dancers = mutableListOf<SpriteView>()
    private var awake = false
    private var manual = false
    private var audio = false

    init {
        background = c.glaze(intArrayOf(0xff484064.toInt(), 0xffb199ce.toInt()), 26)
        clipToOutline = true
        clipChildren = false
        clipToPadding = false
        addView(
            ImageView(c).apply {
                StageBackdrop.show(this, cfg.str("stageBackdrop", "Konoha festival"))
                scaleType = ImageView.ScaleType.CENTER_CROP
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LayoutParams(-1, -1)
        )
        addView(lights, LayoutParams(-1, -1))
        cast.forEachIndexed { i, style ->
            val pet = SpriteView(
                c,
                { x, y -> dancers[i].translationX = x.toFloat(); dancers[i].translationY = y.toFloat() },
                {},
                style
            )
            dancers.add(pet)
            pet.surfaceName = "Playground pet"
            pet.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(pet, LayoutParams(1, 1))
            pet.configure()
        }
        contentDescription = "Dance stage"
    }

    private fun refreshLights() {
        lights.playing = awake && (manual || audio)
    }

    fun playback(on: Boolean, beatTempo: Float = 1f) {
        audio = on
        lights.beatRate = leadRoutineBeat * danceSpeed * beatTempo.coerceIn(0.6f, 1.6f)
        refreshLights()
    }

    fun active(on: Boolean) {
        awake = on
        dancers.forEach { it.setAwake(on) }
        refreshLights()
    }

    fun preview(on: Boolean) {
        manual = on
        dancers.forEach { it.previewDance(on) }
        refreshLights()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val count = cast.size.coerceAtLeast(1)
        val stageLeft = (w * .135f).toInt()
        val stageW = (w * .73f).toInt().coerceAtLeast(1)
        val side = when (count) {
            1 -> minOf((h * .64f).toInt(), (stageW * .58f).toInt(), context.dp(178))
            2 -> minOf((h * .56f).toInt(), (stageW * .44f).toInt(), context.dp(150))
            else -> minOf((h * .48f).toInt(), (stageW / count * 1.12f).toInt(), context.dp(132))
        }.coerceIn(1, minOf(w, h).coerceAtLeast(1))

        dancers.forEachIndexed { i, pet ->
            val lp = pet.layoutParams as LayoutParams
            lp.width = side
            lp.height = side
            lp.gravity = Gravity.TOP or Gravity.LEFT
            val slotCenter = stageLeft + stageW * (i + 0.5f) / count
            lp.leftMargin = (slotCenter - side / 2f).toInt().coerceIn(0, (w - side).coerceAtLeast(0))
            val depthLift = if (count >= 3 && i % 2 == 1) h * .055f else 0f
            lp.topMargin = (h * .94f - side - depthLift).toInt().coerceIn(0, (h - side).coerceAtLeast(0))
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        dancers.forEach { pet ->
            pet.resize(0, 0)
            pet.startAt(0f, 0f)
        }
    }
}
