package com.naruto.minipet

import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Adaptive frosted anime menu overlay supporting:
 * - Centered circular radial wheel around the pet when away from edges
 * - Slim vertical edge dock when near the left or right screen edge
 * - Slim horizontal edge dock when near the top or bottom screen edge
 * Handles both direct taps and continuous quick-wheel swipe-and-release selection.
 */
internal class AdaptiveMenuView(
    context: Context,
    private var menuLayout: AdaptiveMenuLayout,
    private val entries: List<JSONObject>,
    private var config: PetConfig,
    private val torchStateProvider: () -> String?,
    private val onSelect: (JSONObject) -> Unit,
    private val onOutsideTouch: (MotionEvent) -> Unit,
    private val onDismiss: () -> Unit
) : FrameLayout(context) {

    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    private fun dpf(n: Float) = resources.displayMetrics.density * n

    private val dark get() = config.dark()
    private val accentColor = config.color("color", "#CDBBEC")
    private val highlightRim = if (dark) 0xFFAEF2FF.toInt() else 0xFF7B5AC8.toInt()
    private val torchAmber = 0xFFFFD88A.toInt()
    private val itemViews = mutableListOf<LinearLayout>()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var highlightedIndex = -1
    private var downX = 0f
    private var downY = 0f
    private var startedSwipe = false
    private var downInCenter = false
    private var animatingOut = false

    private val ringAuraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ringCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val activeArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val wheelOval = RectF()
    private var torchIndex = -1
    private var lastTorchState: String? = null

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        buildMenuViews(animateIn = true)
    }

    fun currentRect() = Rect(
        menuLayout.panel.x,
        menuLayout.panel.y,
        menuLayout.panel.right,
        menuLayout.panel.bottom
    )

    fun buttonViews(): List<View> = itemViews

    fun updateTorchState(state: String?) {
        lastTorchState = state
        if (torchIndex !in itemViews.indices) return
        val view = itemViews[torchIndex]
        val active = when (state) {
            "On" -> true
            "Off" -> false
            else -> null
        }
        val compact = menuLayout.mode != AdaptiveMode.WHEEL
        applyItemVisual(view, torchIndex, selected = torchIndex == highlightedIndex, torchActive = active, compact = compact)
        view.contentDescription = entries[torchIndex].optString("label") + " · " + (state ?: "Unavailable")
    }

    fun updatePauseState(paused: Boolean) {
        val idx = entries.indexOfFirst { it.optString("action") == "pause" }
        if (idx !in itemViews.indices) return
        val view = itemViews[idx]
        if (menuLayout.mode == AdaptiveMode.WHEEL) {
            (view.getChildAt(1) as? TextView)?.text = if (paused) "Paused" else "Roam on"
        }
        applyItemVisual(view, idx, selected = idx == highlightedIndex, explicitActive = !paused, compact = menuLayout.mode != AdaptiveMode.WHEEL)
    }

    fun updateLayout(nextLayout: AdaptiveMenuLayout, nextConfig: PetConfig) {
        menuLayout = nextLayout
        config = nextConfig
        removeAllViews()
        itemViews.clear()
        highlightedIndex = -1
        buildMenuViews(animateIn = false)
        invalidate()
    }

    private fun buildMenuViews(animateIn: Boolean) {
        val isEdge = menuLayout.mode != AdaptiveMode.WHEEL
        if (isEdge) {
            background = glassShape(
                context,
                accentColor,
                dark,
                opacity = config.int("opacity", 93, 55..100).coerceAtLeast(86),
                radius = 34,
                strokeColor = if (dark) 0x80FFFFFF.toInt() else 0xF0FFFFFF.toInt(),
                strokeWidthDp = 1
            )
            elevation = dpf(6f)
        } else {
            background = null
            elevation = 0f
        }

        torchIndex = entries.indexOfFirst { it.optString("action") == "torch" }
        val btn = menuLayout.buttonSize
        val showLabel = !isEdge
        val iconSize = (btn * (if (isEdge) 0.54f else 0.40f)).roundToInt()
            .coerceIn(dp(14), dp(28))
        val innerPad = if (isEdge) dp(2) else (btn * 0.06f).roundToInt().coerceIn(dp(2), dp(5))
        val minTextPx = (btn * 0.10f).roundToInt().coerceAtLeast(8)
        val maxTextPx = (btn * 0.18f).roundToInt().coerceAtLeast(minTextPx + 2)

        entries.zip(menuLayout.slotsInPanel).forEachIndexed { index, (entry, slot) ->
            val action = entry.optString("action")
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                tag = action
                contentDescription = entry.optString("label")
                setPadding(innerPad, innerPad / 2, innerPad, innerPad / 2)
                isClickable = false
                isFocusable = true
                if (!isEdge) {
                    clipToOutline = true
                    elevation = dpf(4f)
                }
            }
            val icon = iconView(context, entry, config).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            item.addView(icon, iconSize, iconSize)
            if (showLabel) {
                item.addView(
                    TextView(context).apply {
                        text = compactLabel(entry.optString("label"))
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                        setSingleLine()
                        setAutoSizeTextTypeUniformWithConfiguration(
                            minTextPx,
                            maxTextPx,
                            1,
                            android.util.TypedValue.COMPLEX_UNIT_PX
                        )
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(0, 0, 0, 0)
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        setTextColor(if (dark) Color.WHITE else 0xff362f46.toInt())
                    },
                    (btn * 0.78f).roundToInt().coerceAtLeast(dp(24)),
                    (btn * 0.28f).roundToInt().coerceAtLeast(dp(10))
                )
            }

            itemViews += item
            addView(
                item,
                LayoutParams(btn, btn).apply {
                    leftMargin = slot.x
                    topMargin = slot.y
                }
            )
            applyItemVisual(item, index, selected = false, compact = isEdge)

            if (action == "wifi" || action == "bluetooth") {
                val poller = object : Runnable {
                    override fun run() {
                        if (!item.isAttachedToWindow) return
                        val state = Controls(context).state(action)
                        val active = when (state) {
                            "On" -> true
                            "Off" -> false
                            else -> null
                        }
                        if (highlightedIndex != index) {
                            applyItemVisual(item, index, selected = false, explicitActive = active, compact = isEdge)
                        }
                        item.contentDescription = listOfNotNull(entry.optString("label"), state).joinToString(" · ")
                        item.postDelayed(this, 650)
                    }
                }
                item.post(poller)
            }

            if (animateIn && config.str("opening", "Spring") != "None") {
                item.alpha = 0f
                if (config.str("opening", "Spring") == "Spring") {
                    item.scaleX = 0.65f
                    item.scaleY = 0.65f
                }
                item.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(190)
                    .setStartDelay(index * 10L)
                    .setInterpolator(OvershootInterpolator(1.1f))
                    .start()
            }
        }

        lastTorchState = torchStateProvider()
        if (torchIndex >= 0) updateTorchState(lastTorchState)
        if (entries.any { it.optString("action") == "pause" }) {
            updatePauseState(config.on("paused", false))
        }

        if (animateIn && isEdge && config.str("opening", "Spring") != "None") {
            alpha = 0f
            scaleX = 0.90f
            scaleY = 0.90f
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    private fun applyItemVisual(
        view: LinearLayout,
        index: Int,
        selected: Boolean,
        torchActive: Boolean? = null,
        explicitActive: Boolean? = null,
        compact: Boolean = menuLayout.mode != AdaptiveMode.WHEEL
    ) {
        val entry = entries[index]
        val action = entry.optString("action")
        val baseTint = runCatching { Color.parseColor(entry.getString("color")) }.getOrDefault(accentColor)
        val icon = view.getChildAt(0) as? ImageView
        val label = view.getChildAt(1) as? TextView
        val radius = 60

        val isTorch = action == "torch"
        val resolvedTorch = torchActive ?: when (lastTorchState) {
            "On" -> true
            "Off" -> false
            else -> null
        }

        when {
            selected -> {
                val activeTint = if (isTorch && resolvedTorch == true) torchAmber else highlightRim
                view.background = glassShape(
                    context,
                    activeTint,
                    dark,
                    opacity = 98,
                    radius = radius,
                    strokeColor = if (dark) 0xFFFFFFFF.toInt() else highlightRim,
                    strokeWidthDp = 2
                )
                icon?.alpha = 1f
                if (dark) icon?.setColorFilter(Color.WHITE) else icon?.setColorFilter(0xFF281E42.toInt())
                label?.alpha = 1f
                label?.setTextColor(if (dark) Color.WHITE else 0xFF211738.toInt())
                view.animate().scaleX(1.18f).scaleY(1.18f).setDuration(90)
                    .setInterpolator(DecelerateInterpolator()).start()
                if (Build.VERSION.SDK_INT >= 21) view.z = dpf(8f)
            }
            isTorch -> {
                setGlassButtonState(view, resolvedTorch, config, torchAmber, labelText = if (compact) null else compactLabel(entry.optString("label")))
                if (compact && resolvedTorch == false) {
                    view.background = glassShape(
                        context,
                        if (dark) 0xFF3E384B.toInt() else 0xFFE8E2F2.toInt(),
                        dark,
                        78,
                        radius
                    )
                }
                view.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                if (Build.VERSION.SDK_INT >= 21) view.z = 0f
            }
            explicitActive != null -> {
                setGlassButtonState(view, explicitActive, config, baseTint)
                view.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                if (Build.VERSION.SDK_INT >= 21) view.z = 0f
            }
            else -> {
                val op = config.int("opacity", 93, 55..100)
                view.background = if (compact) {
                    glassShape(
                        context,
                        baseTint,
                        dark,
                        opacity = (op - 8).coerceIn(60, 96),
                        radius = radius,
                        strokeColor = if (dark) 0x48FFFFFF else 0xB8FFFFFF.toInt(),
                        strokeWidthDp = 1
                    )
                } else {
                    glassShape(context, baseTint, dark, op, radius)
                }
                icon?.alpha = 1f
                icon?.setColorFilter(if (dark) Color.WHITE else 0xFF433953.toInt())
                label?.alpha = 1f
                label?.setTextColor(if (dark) Color.WHITE else 0xFF362F46.toInt())
                view.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                if (Build.VERSION.SDK_INT >= 21) view.z = 0f
            }
        }
    }

    private fun setHighlighted(next: Int, triggerHaptic: Boolean) {
        if (next == highlightedIndex) return
        val prev = highlightedIndex
        highlightedIndex = next
        if (prev in itemViews.indices) {
            applyItemVisual(itemViews[prev], prev, selected = false)
        }
        if (next in itemViews.indices) {
            applyItemVisual(itemViews[next], next, selected = true)
            if (triggerHaptic) {
                val flag = if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.VIRTUAL_KEY
                performHapticFeedback(flag)
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (menuLayout.mode != AdaptiveMode.WHEEL || menuLayout.wheelRadius <= 0) return

        val cx = menuLayout.petCenterInPanel.x.toFloat()
        val cy = menuLayout.petCenterInPanel.y.toFloat()
        val r = menuLayout.wheelRadius.toFloat()
        wheelOval.set(cx - r, cy - r, cx + r, cy + r)

        // Subtle glowing anime chakra halo behind the 8 circular wheel controls (pet center stays hollow/clear).
        ringAuraPaint.color = if (dark) 0x38AEF2FF else 0x44CDBBEC
        ringAuraPaint.strokeWidth = dpf(14f)
        canvas.drawCircle(cx, cy, r, ringAuraPaint)

        ringCorePaint.color = if (dark) 0x72FFFFFF else 0xCCFFFFFF.toInt()
        ringCorePaint.strokeWidth = dpf(2.2f)
        canvas.drawCircle(cx, cy, r, ringCorePaint)

        if (highlightedIndex in menuLayout.slotsInPanel.indices) {
            val slot = menuLayout.slotsInPanel[highlightedIndex]
            val sx = slot.x + menuLayout.buttonSize / 2f - cx
            val sy = slot.y + menuLayout.buttonSize / 2f - cy
            val sweepDeg = (360f / menuLayout.slotsInPanel.size.coerceAtLeast(1)).coerceAtLeast(30f)
            val centerDeg = Math.toDegrees(atan2(sy.toDouble(), sx.toDouble())).toFloat()
            activeArcPaint.color = highlightRim
            activeArcPaint.strokeWidth = dpf(4.5f)
            canvas.drawArc(wheelOval, centerDeg - sweepDeg * 0.45f, sweepDeg * 0.90f, false, activeArcPaint)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (animatingOut) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> {
                onOutsideTouch(event)
                return true
            }
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                startedSwipe = false
                val idx = hitTestAdaptiveMenu(menuLayout, event.x, event.y)
                downInCenter = menuLayout.mode == AdaptiveMode.WHEEL && idx < 0 &&
                    hypot(event.x - menuLayout.petCenterInPanel.x, event.y - menuLayout.petCenterInPanel.y) <
                    (menuLayout.wheelRadius - menuLayout.buttonSize * 0.45f)
                setHighlighted(idx, triggerHaptic = idx >= 0)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!startedSwipe && hypot(event.x - downX, event.y - downY) >= touchSlop * 0.65f) {
                    startedSwipe = true
                }
                val idx = hitTestAdaptiveMenu(menuLayout, event.x, event.y)
                setHighlighted(idx, triggerHaptic = true)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val hit = if (startedSwipe) highlightedIndex else hitTestAdaptiveMenu(menuLayout, event.x, event.y).takeIf { it >= 0 } ?: highlightedIndex
                if (hit in entries.indices) {
                    if (config.on("haptic", false)) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    }
                    setHighlighted(-1, triggerHaptic = false)
                    onSelect(entries[hit])
                } else if (!startedSwipe && downInCenter) {
                    onDismiss()
                } else {
                    setHighlighted(-1, triggerHaptic = false)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                setHighlighted(-1, triggerHaptic = false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    fun dismissAnimated(onDone: () -> Unit) {
        if (animatingOut) return
        animatingOut = true
        setHighlighted(-1, triggerHaptic = false)
        animate().cancel()
        if (config.str("opening", "Spring") == "None") {
            onDone()
            return
        }
        animate()
            .alpha(0f)
            .scaleX(0.86f)
            .scaleY(0.86f)
            .setDuration(110)
            .withEndAction(onDone)
            .start()
    }
}
