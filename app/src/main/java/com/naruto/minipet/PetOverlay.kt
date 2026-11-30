package com.naruto.minipet

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.*
import kotlin.math.roundToInt

class PetOverlay(private val context: Context, private val onAccessLost: () -> Unit) {
    private val wm = requireNotNull(context.getSystemService(WindowManager::class.java))
    private fun dp(n: Int) = (context.resources.displayMetrics.density * n).roundToInt()
    private var config = PetConfig(context)
    private var size = dp(config.int("petSize", 84, 48..132))
    private val type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    private val petParams = WindowManager.LayoutParams(
        size,
        size,
        type,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT
    ).apply {
        setTitle("Naruto pet")
        gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= 30) {
            setFitInsetsTypes(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            setFitInsetsIgnoringVisibility(true)
        }
    }

    private var petAdded = false
    private val controls = Controls(context) { state ->
        torchLabel?.invoke(state)
        menuView?.updateTorchState(state)
    }
    private var controlDownTime = -1L
    private var petDownTime = -1L
    private var performance: PerformancePanel? = null
    private var transport: View? = null
    private var slider: View? = null
    private var sliderControl: String? = null
    private var characterSwitcher: View? = null
    private var volumeStream = android.media.AudioManager.STREAM_MUSIC
    private var torchLabel: ((String) -> Unit)? = null
    private var menuView: AdaptiveMenuView? = null
    private var leavingMenu: AdaptiveMenuView? = null
    private var menuLayoutSpec: AdaptiveMenuLayout? = null
    private val buttons = mutableListOf<View>()
    private val leaving = mutableSetOf<View>()
    private val pet: SpriteView = SpriteView(context, ::placePet, { closeMenu(false); aiChat.dismissPromptOnly() })
    private val aiChat: AiChatOverlay = AiChatOverlay(
        context = context,
        wm = wm,
        onChatStateChanged = { state, faceRight -> pet.setChatState(state, faceRight) },
        onTypingPulse = { pet.notifyTypingPulse() },
        onAnswerArrived = { pet.wave() },
        onAccessLost = onAccessLost
    )

    private fun isMenuOpen() = menuView != null || buttons.isNotEmpty()

    private fun isPointInActiveUi(rawX: Float, rawY: Float): Boolean {
        val targets = buildList {
            addAll(buttons)
            menuView?.let { add(it) }
            add(pet)
            listOfNotNull(slider, performance, transport, characterSwitcher).forEach { add(it) }
        }
        return targets.any { view ->
            if (!view.isAttachedToWindow) return@any false
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            rawX >= loc[0] && rawX < loc[0] + view.width &&
                rawY >= loc[1] && rawY < loc[1] + view.height
        }
    }

    private fun handleOutsideTouch(event: MotionEvent) {
        if (!isMenuOpen()) return
        val time = event.downTime
        if (!isPointInActiveUi(event.rawX, event.rawY)) {
            pet.postDelayed({
                if (time != controlDownTime && time != petDownTime && isMenuOpen()) {
                    closeMenu(true)
                }
            }, 100)
        }
    }

    var hidden = false
        private set

    private fun placePet(x: Int, y: Int) {
        if (petParams.x == x && petParams.y == y) return
        petParams.x = x
        petParams.y = y
        if (petAdded) updateWindow(pet, petParams)
    }

    private var picker: View? = null
    private val area = Point()
    private val legacyFrame = Rect()

    private fun updateWindow(view: View, params: WindowManager.LayoutParams) {
        try {
            wm.updateViewLayout(view, params)
        } catch (_: WindowManager.BadTokenException) {
            onAccessLost()
        } catch (_: SecurityException) {
            onAccessLost()
        }
    }

    fun show() {
        pet.configure()
        resize()
        pet.onDoubleTap = {
            closeMenu(false)
            aiChat.openPrompt(area.x, area.y, petParams.x, petParams.y, size, config.character) {
                petParams.x to petParams.y
            }
        }
        pet.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) petDownTime = event.downTime
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE && isMenuOpen()) {
                handleOutsideTouch(event)
                true
            } else false
        }
        pet.setOnClickListener {
            try {
                aiChat.dismissPromptOnly()
                if (!isMenuOpen()) openMenu() else closeMenu(true)
            } catch (_: WindowManager.BadTokenException) {
                onAccessLost()
            } catch (_: SecurityException) {
                onAccessLost()
            }
        }
        pet.setOnApplyWindowInsetsListener { _, insets ->
            resize()
            insets
        }
        wm.addView(pet, petParams)
        petAdded = true
    }

    @Suppress("DEPRECATION")
    fun resize() {
        val oldWidth = area.x
        val oldHeight = area.y
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.currentWindowMetrics
            val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            area.set(
                metrics.bounds.width() - bars.left - bars.right,
                metrics.bounds.height() - bars.top - bars.bottom
            )
        } else {
            wm.defaultDisplay.getSize(area)
            if (pet.isAttachedToWindow) {
                pet.getWindowVisibleDisplayFrame(legacyFrame)
                if (!legacyFrame.isEmpty) area.set(legacyFrame.width(), legacyFrame.height())
            }
        }
        if (area.x == oldWidth && area.y == oldHeight) return
        pet.resize(area.x - size, area.y - size)
        cancelPicker()
        menuView?.let { activeMenu ->
            val count = activeMenu.buttonViews().size.coerceAtLeast(1)
            val spec = buildAdaptiveLayout(count)
            menuLayoutSpec = spec
            val lp = activeMenu.layoutParams as WindowManager.LayoutParams
            lp.x = spec.panel.x
            lp.y = spec.panel.y
            lp.width = spec.panel.width
            lp.height = spec.panel.height
            updateWindow(activeMenu, lp)
            activeMenu.updateLayout(spec, config)
        }
        if (buttons.isNotEmpty()) {
            val side = dp(config.int("buttonSize", 62, 48..78))
            val slots = menuSlots(
                area.x, area.y, Slot(petParams.x, petParams.y), size, side,
                dp(config.int("gap", 6, 0..16)), buttons.size,
                config.str("layout", "Radial"), config.str("position", "Auto")
            )
            if (slots.size != buttons.size) {
                openMenu(fullMenu)
                return
            }
            buttons.zip(slots).forEach { (view, slot) ->
                val lp = view.layoutParams as WindowManager.LayoutParams
                lp.x = slot.x
                lp.y = slot.y
                updateWindow(view, lp)
            }
        }
        if (isMenuOpen()) {
            transport?.let { updateWindow(it, musicParams()) }
            slider?.let { updateWindow(it, sliderParams()) }
            performance?.let { updateWindow(it, performanceParams()) }
            characterSwitcher?.let { updateWindow(it, characterParams()) }
        }
    }

    fun refresh() {
        config = PetConfig(context)
        closeMenu(false)
        aiChat.dismiss()
        size = dp(config.int("petSize", 84, 48..132))
        petParams.width = size
        petParams.height = size
        pet.configure()
        pet.resize(area.x - size, area.y - size)
        if (petAdded) updateWindow(pet, petParams)
    }

    private var studioVisible = false
    fun studio(visible: Boolean) {
        studioVisible = visible
        closeMenu(false)
        aiChat.dismiss()
        pet.visibility = if (hidden || visible) View.GONE else View.VISIBLE
        pet.setAwake(
            !visible && !hidden &&
                requireNotNull(context.getSystemService(android.os.PowerManager::class.java)).isInteractive
        )
    }

    fun showHidden() {
        hidden = false
        pet.visibility = View.VISIBLE
        pet.setAwake(requireNotNull(context.getSystemService(android.os.PowerManager::class.java)).isInteractive)
        PetService.onStateChanged?.invoke()
    }

    fun panel(open: Boolean) {
        pet.setMenu(open || isMenuOpen())
    }

    private fun removePerformance() {
        performance?.let { if (it.isAttachedToWindow) wm.removeViewImmediate(it) }
        performance = null
    }

    private fun performanceParams() = panelParams(345, 290, "Naruto control performance panel")

    fun openPerformanceFromApp() {
        if (hidden) showHidden()
        aiChat.dismiss()
        if (!isMenuOpen()) openMenu()
        if (performance == null) showPerformance()
    }

    private fun showPerformance() {
        if (performance != null) {
            removePerformance()
            return
        }
        removeTransport()
        removeSlider()
        removeCharacterSwitcher()
        val view = PerformancePanel(context, config.performance, ::removePerformance) { profile ->
            config.data.put("performance", profile.name)
            config.save(false)
            pet.configure()
        }
        wm.addView(view, performanceParams())
        performance = view
    }

    private fun removeSlider() {
        slider?.let { if (it.isAttachedToWindow) wm.removeViewImmediate(it) }
        slider = null
        sliderControl = null
    }

    private fun showSlider(id: String) {
        if (sliderControl == id) {
            removeSlider()
            return
        }
        removeTransport()
        removePerformance()
        removeCharacterSwitcher()
        removeSlider()
        val inline = InlineSlider(context, id, config, { controls.run(buttonSpec(id, id)) }) { controlDownTime = it }
        if (id == "volume") inline.setVolumeStream(volumeStream)
        wm.addView(inline, sliderParams())
        slider = inline
        sliderControl = id
    }

    private fun musicParams() = panelParams(224, 78, "Naruto control media transport")
    private fun removeTransport() {
        transport?.let { if (it.isAttachedToWindow) wm.removeViewImmediate(it) }
        transport = null
    }

    private fun showTransport() {
        if (transport != null) {
            removeTransport()
            return
        }
        removeSlider()
        removePerformance()
        removeCharacterSwitcher()
        val view = MediaTransport(context, config) { controlDownTime = it }
        wm.addView(view, musicParams())
        transport = view
    }

    private fun sliderParams() = panelParams(264, 92, "Naruto control slider")

    private fun characterParams() = panelParams(310, 268, "Naruto control character switcher")

    private fun removeCharacterSwitcher() {
        characterSwitcher?.let { if (it.isAttachedToWindow) wm.removeViewImmediate(it) }
        characterSwitcher = null
    }

    private fun showCharacterSwitcher() {
        if (characterSwitcher != null) {
            removeCharacterSwitcher()
            return
        }
        removeSlider()
        removePerformance()
        removeTransport()
        val c = context
        val dark = config.dark()
        val ink = c.ink(config)
        val panel = object : LinearLayout(c) {
            override fun dispatchTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) controlDownTime = e.downTime
                return super.dispatchTouchEvent(e)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = glassShape(c, config.color("color", "#CDBBEC"), dark, 97, 22)
        }
        val header = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            c.type("Switch Character", 14f, ink, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        header.addView(
            c.type(config.skinName, 11f, if (dark) 0xFFD9CBEF.toInt() else 0xFF635478.toInt(), true).apply {
                setPadding(0, 0, dp(8), 0)
            }
        )
        header.addView(
            c.type("✕", 14f, ink, true).apply {
                gravity = Gravity.CENTER
                contentDescription = "Close character switcher"
                setOnClickListener { removeCharacterSwitcher() }
            },
            dp(28),
            dp(28)
        )
        panel.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val scroll = ScrollView(c).apply { isVerticalScrollBarEnabled = false }
        val grid = GridLayout(c).apply { columnCount = 3 }
        val panelW = minOf(dp(310), area.x.coerceAtLeast(dp(220)))
        val tileW = ((panelW - dp(24)) / 3 - dp(4)).coerceAtLeast(dp(64))
        var activeTile: LinearLayout? = null
        val cast = config.cast
        for (style in CharacterStyle.entries) {
            val active = style == config.character
            val inCast = style in cast
            val accent = android.graphics.Color.parseColor(style.accentHex)
            val tile = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(5), dp(4), dp(5))
                contentDescription = style.label
                isFocusable = true
                background = glassShape(
                    c,
                    if (active) accent else config.color("color", "#CDBBEC"),
                    dark,
                    if (active) 96 else 72,
                    14,
                    if (active) accent else if (inCast) (accent and 0x00FFFFFF) or 0x88000000.toInt() else null,
                    if (active) 2 else 1
                )
                setOnClickListener {
                    removeCharacterSwitcher()
                    PetConfig(c).put("skin", style.label)
                    pet.wave()
                }
            }
            if (active) activeTile = tile
            val thumb = ImageView(c).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            ThumbnailCache.load(c, style, thumb)
            tile.addView(thumb, dp(36), dp(36))
            tile.addView(
                c.type(style.label, 10.5f, ink, active).apply {
                    gravity = Gravity.CENTER
                    setSingleLine()
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }
            )
            if (active || inCast) {
                tile.addView(
                    c.type(if (active) "LEAD" else "CAST", 8.5f, ink, true).apply {
                        gravity = Gravity.CENTER
                        alpha = if (active) 0.9f else 0.7f
                    }
                )
            }
            grid.addView(
                tile,
                GridLayout.LayoutParams().apply {
                    width = tileW
                    height = dp(86)
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                }
            )
        }
        scroll.addView(grid)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        wm.addView(panel, characterParams())
        characterSwitcher = panel
        activeTile?.let { target ->
            scroll.post { scroll.smoothScrollTo(0, (target.top - dp(12)).coerceAtLeast(0)) }
        }
    }

    private fun panelParams(widthDp: Int, heightDp: Int, title: String): WindowManager.LayoutParams {
        val pad = dp(8)
        val w = minOf(dp(widthDp), (area.x - pad * 2).coerceAtLeast(dp(180)).coerceAtMost(area.x))
        val h = minOf(dp(heightDp), (area.y - pad * 2).coerceAtLeast(dp(140)).coerceAtMost(area.y))
        val minX = pad.coerceAtMost((area.x - w).coerceAtLeast(0))
        val maxX = (area.x - w - pad).coerceAtLeast(minX)
        val minY = pad.coerceAtMost((area.y - h).coerceAtLeast(0))
        val maxY = (area.y - h - pad).coerceAtLeast(minY)
        val occupied = buildList {
            buttons.forEach {
                val p = it.layoutParams as WindowManager.LayoutParams
                add(Rect(p.x, p.y, p.x + p.width, p.y + p.height))
            }
            menuView?.let { add(it.currentRect()) }
            add(Rect(petParams.x, petParams.y, petParams.x + petParams.width, petParams.y + petParams.height))
        }
        val xs = listOf((petParams.x + size / 2 - w / 2).coerceIn(minX, maxX), minX, maxX).distinct()
        val ys = ((minY..maxY step dp(8)).toList() + maxY).distinct()
            .sortedBy { kotlin.math.abs(it - petParams.y) }
        val target = ys.flatMap { y -> xs.map { x -> Rect(x, y, x + w, y + h) } }.minByOrNull { r ->
            occupied.sumOf { o ->
                maxOf(0, minOf(r.right, o.right) - maxOf(r.left, o.left)) *
                    maxOf(0, minOf(r.bottom, o.bottom) - maxOf(r.top, o.top))
            }
        } ?: Rect(minX, minY, minX + w, minY + h)
        return WindowManager.LayoutParams().apply {
            copyFrom(petParams)
            width = w
            height = h
            x = target.left
            y = target.top
            flags = flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
            setTitle(title)
        }
    }

    private var fullMenu = false

    private fun buildAdaptiveLayout(count: Int, cfg: PetConfig = config): AdaptiveMenuLayout {
        val wheelBtn = dp(cfg.int("buttonSize", 62, 48..78).coerceIn(48, 68))
        val edgeBtn = dp(40)
        return computeAdaptiveMenu(
            areaW = area.x,
            areaH = area.y,
            pet = Slot(petParams.x, petParams.y),
            petSize = size,
            wheelButtonSize = wheelBtn,
            edgeButtonSize = edgeBtn,
            count = count,
            gap = dp(cfg.int("gap", 6, 0..16).coerceIn(4, 10)),
            edgePad = dp(8),
            capsulePadding = dp(5),
            wheelGlowPad = dp(6)
        )
    }

    private fun primaryWheelEntries() = listOf(
        buttonSpec("studio", "Settings").put("icon", "system"),
        buttonSpec("cpu", "CPU"),
        buttonSpec("character", "Character").put("icon", "heart"),
        buttonSpec("torch", "Light").put("icon", "torch"),
        buttonSpec("volume", "Volume"),
        buttonSpec("brightness", "Brightness"),
        buttonSpec("music", "Music"),
        buttonSpec("all", "Controls").put("icon", "app")
    )

    private fun primaryEdgeEntries() = listOf(
        buttonSpec("all", "Controls").put("icon", "app"),
        buttonSpec("studio", "Settings").put("icon", "system"),
        buttonSpec("cpu", "CPU"),
        buttonSpec("music", "Music"),
        buttonSpec("brightness", "Brightness"),
        buttonSpec("volume", "Volume"),
        buttonSpec("torch", "Light").put("icon", "torch"),
        buttonSpec("character", "Character").put("icon", "heart")
    )

    private fun secondaryEntries(cfg: PetConfig): List<org.json.JSONObject> {
        val list = mutableListOf<org.json.JSONObject>()
        list += buttonSpec("back", "Back").put("icon", "app")
        for (id in listOf("walk", "wifi", "data", "bluetooth", "pause", "favourites", "system", "hide")) {
            list += buttonSpec(id, actions.getValue(id)).also {
                if (id == "favourites") it.put("icon", "star")
            }
        }
        val custom = cfg.buttons
        for (i in 0 until custom.length()) {
            val item = custom.getJSONObject(i)
            if (item.optString("action") == "app") list += item
        }
        return list.take(12)
    }

    private fun executeMenuAction(entry: org.json.JSONObject, cfg: PetConfig, legacyView: android.widget.LinearLayout? = null) {
        val action = entry.optString("action")
        if (action == "character") { showCharacterSwitcher(); return }
        if (action == "music") { showTransport(); return }
        if (action == "cpu") { showPerformance(); return }
        if (action == "torch") { controls.run(entry); return }
        if (action == "brightness" || action == "volume") { showSlider(action); return }
        if (action == "pause") {
            pet.toggleRoaming()
            config = PetConfig(context)
            val paused = config.on("paused", false)
            menuView?.updatePauseState(paused)
            if (legacyView != null) {
                setGlassButtonState(legacyView, !paused, config, labelText = if (paused) "Paused" else "Roam on")
            }
            return
        }
        if (cfg.on("dismiss", true) || action in listOf("walk", "hide", "all", "back", "studio")) closeMenu(false)
        when (action) {
            "all" -> openMenu(true)
            "back" -> openMenu(false)
            "walk" -> pickDestination()
            "hide" -> {
                hidden = true
                pet.setAwake(false)
                pet.visibility = View.GONE
                Toast.makeText(context, "Open Naruto Mini Pet to show the pet.", Toast.LENGTH_SHORT).show()
                PetService.onStateChanged?.invoke()
            }
            else -> controls.run(entry)
        }
    }

    private fun openMenu(full: Boolean = false) {
        closeMenu(false)
        aiChat.dismissPromptOnly()
        val cfg = config
        fullMenu = full
        if (cfg.str("layout", "Radial") == "Radial") {
            openAdaptiveMenu(full, cfg)
        } else {
            openLegacyMenu(full, cfg)
        }
    }

    private fun openAdaptiveMenu(full: Boolean, cfg: PetConfig) {
        val entries = if (full) {
            secondaryEntries(cfg)
        } else {
            val probe = buildAdaptiveLayout(8, cfg)
            if (probe.mode == AdaptiveMode.WHEEL) primaryWheelEntries() else primaryEdgeEntries()
        }
        val spec = buildAdaptiveLayout(entries.size, cfg)
        if (spec.slotsInPanel.isEmpty()) return
        menuLayoutSpec = spec
        pet.setMenu(true)

        val view = AdaptiveMenuView(
            context = context,
            menuLayout = spec,
            entries = entries,
            config = cfg,
            torchStateProvider = { controls.state("torch") },
            onSelect = { entry -> executeMenuAction(entry, cfg) },
            onOutsideTouch = { event -> handleOutsideTouch(event) },
            onDismiss = { closeMenu(true) }
        )
        val lp = WindowManager.LayoutParams().apply {
            copyFrom(petParams)
            width = spec.panel.width
            height = spec.panel.height
            x = spec.panel.x
            y = spec.panel.y
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }
        lp.setTitle("Naruto adaptive menu")
        wm.addView(view, lp)
        menuView = view

        petParams.flags = petParams.flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        updateWindow(pet, petParams)
    }

    private fun openLegacyMenu(full: Boolean, cfg: PetConfig) {
        val entries = if (full) {
            secondaryEntries(cfg)
        } else {
            primaryEdgeEntries()
        }
        val side = dp(cfg.int("buttonSize", 62, 48..78))
        val slots = menuSlots(
            area.x, area.y, Slot(petParams.x, petParams.y), size, side,
            dp(cfg.int("gap", 6, 0..16)), entries.size,
            cfg.str("layout", "Radial"), cfg.str("position", "Auto")
        )
        pet.setMenu(true)
        entries.zip(slots).forEachIndexed { index, (entry, slot) ->
            val view = glassButton(context, entry, cfg)
            val action = entry.optString("action")
            if (action in listOf("wifi", "bluetooth")) {
                val readState = object : Runnable {
                    override fun run() {
                        val state = controls.state(action)
                        val active = when (state) {
                            "On" -> true
                            "Off" -> false
                            else -> null
                        }
                        setGlassButtonState(view, active, cfg, labelText = compactLabel(entry.optString("label")))
                        view.contentDescription = listOfNotNull(entry.optString("label"), state).joinToString(" · ")
                        if (view.isAttachedToWindow) view.postDelayed(this, 600)
                    }
                }
                view.post(readState)
            }
            if (action == "pause") {
                val paused = cfg.on("paused", false)
                setGlassButtonState(view, !paused, cfg, labelText = if (paused) "Paused" else "Roam on")
            }
            val lp = WindowManager.LayoutParams().apply {
                copyFrom(petParams)
                width = side
                height = side
                x = slot.x
                y = slot.y
            }
            lp.setTitle("Naruto control " + entry.optString("label"))
            wm.addView(view, lp)
            buttons += view
            val animation = cfg.str("opening", "Spring")
            if (animation != "None") {
                view.alpha = 0f
                if (animation == "Spring") {
                    view.scaleX = .65f
                    view.scaleY = .65f
                }
                view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(190)
                    .setStartDelay(index * 12L)
                    .setInterpolator(android.view.animation.OvershootInterpolator(1.1f)).start()
            }
            if (action == "torch") {
                torchLabel = { state ->
                    val labelText = when (state) {
                        "On" -> "Light on"
                        "Off" -> "Light off"
                        else -> "N/A"
                    }
                    val active = when (state) {
                        "On" -> true
                        "Off" -> false
                        else -> null
                    }
                    setGlassButtonState(view, active, cfg, 0xFFFFD88A.toInt(), labelText)
                    view.contentDescription = entry.optString("label") + " · " + state
                }
                torchLabel?.invoke(controls.state(action) ?: "Unavailable")
            }
            view.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) controlDownTime = e.downTime
                false
            }
            view.setOnClickListener {
                if (cfg.on("haptic", false)) view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                executeMenuAction(entry, cfg, view)
            }
        }
        if (buttons.isEmpty()) pet.setMenu(false) else {
            petParams.flags = petParams.flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            updateWindow(pet, petParams)
        }
    }

    private fun closeMenu(animate: Boolean) {
        torchLabel = null
        removeSlider()
        removePerformance()
        removeTransport()
        removeCharacterSwitcher()
        leavingMenu?.let {
            it.animate().cancel()
            if (it.isAttachedToWindow) wm.removeViewImmediate(it)
        }
        leavingMenu = null
        menuView?.let { active ->
            menuView = null
            menuLayoutSpec = null
            if (animate && config.str("opening", "Spring") != "None") {
                leavingMenu = active
                active.dismissAnimated {
                    if (leavingMenu === active) leavingMenu = null
                    if (active.isAttachedToWindow) runCatching { wm.removeViewImmediate(active) }
                }
            } else {
                active.animate().cancel()
                if (active.isAttachedToWindow) runCatching { wm.removeViewImmediate(active) }
            }
        }
        menuLayoutSpec = null
        leaving.toList().forEach {
            it.animate().cancel()
            if (it.isAttachedToWindow) wm.removeViewImmediate(it)
        }
        leaving.clear()
        if (buttons.isNotEmpty()) {
            buttons.toList().forEach { view ->
                view.animate().cancel()
                view.isClickable = false
                if (animate && config.str("opening", "Spring") != "None") {
                    leaving += view
                    view.animate().alpha(0f).scaleX(.82f).scaleY(.82f).setStartDelay(0).setDuration(100)
                        .withEndAction {
                            if (leaving.remove(view) && view.isAttachedToWindow) wm.removeViewImmediate(view)
                        }.start()
                } else {
                    wm.removeViewImmediate(view)
                }
            }
            buttons.clear()
        }
        petParams.flags = petParams.flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
        if (petAdded) updateWindow(pet, petParams)
        pet.setMenu(false)
    }

    fun pickDestination() {
        cancelPicker()
        val target = View(context)
        val params = WindowManager.LayoutParams(
            -1, -1, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        )
        target.contentDescription = "Tap a destination for ${config.skinName}"
        target.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val origin = IntArray(2)
                pet.getLocationOnScreen(origin)
                val x = event.rawX - origin[0] + petParams.x - size / 2
                val y = event.rawY - origin[1] + petParams.y - size / 2
                cancelPicker()
                pet.destination(x, y)
            } else if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                cancelPicker()
            }
            true
        }
        try {
            wm.addView(target, params)
            picker = target
            target.postDelayed({ if (picker === target) cancelPicker() }, 10000)
            Toast.makeText(context, "Tap where ${config.skinName} should walk", Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            onAccessLost()
        } catch (_: WindowManager.BadTokenException) {
            onAccessLost()
        }
    }

    private fun cancelPicker() {
        picker?.let { wm.removeViewImmediate(it) }
        picker = null
    }

    fun setAwake(awake: Boolean) {
        pet.setAwake(awake && !hidden && !studioVisible)
        if (!awake) {
            cancelPicker()
            closeMenu(false)
            aiChat.dismiss()
        }
    }

    internal fun describeState() =
        "${pet.contentDescription} | visible=${pet.isShown} | ring=${isMenuOpen()} | ai=${aiChat.isOpen} | menu=${menuLayoutSpec?.mode?.name?.lowercase() ?: "closed"}"

    fun close() {
        closeMenu(false)
        aiChat.dismiss()
        controls.close()
        pet.setAwake(false)
        cancelPicker()
        if (petAdded) wm.removeViewImmediate(pet)
        petAdded = false
    }
}
