package com.naruto.minipet

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*

class MainActivity : Activity() {
    private lateinit var cfg: PetConfig
    private lateinit var body: LinearLayout
    private lateinit var root: LinearLayout
    private var pageKey = ""
    private var pageScroll: ScrollView? = null
    private var tab = "Home"
    private var dancePage = false
    private var resumed = false
    private var stage: GardenStage? = null
    private var musicLabel: TextView? = null
    private var previewing = false
    private var audioState = MusicState()
    private var stageStatus: TextView? = null
    private var quickStripScrollX = 0
    private var pendingZipStyle = CharacterStyle.NARUTO
    private fun stageStatusText() = if (previewing || audioState.dancing) "Dancing" else "Idle"

    private val observer: (MusicState) -> Unit = {
        audioState = it
        musicLabel?.text = it.status
        stageStatus?.text = stageStatusText()
        stage?.playback(it.dancing, it.beatTempo)
    }
    private val endPreview = Runnable { previewing = false; stage?.preview(false); render() }
    private val handler = Handler(Looper.getMainLooper())
    private val ink get() = ink(cfg)
    private val sub get() = if (cfg.dark()) 0xffd6c8da.toInt() else 0xff695c73.toInt()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val initialTab = saved?.getString("tab") ?: intent.getStringExtra("tab") ?: "Home"
        tab = if (initialTab in tabs) initialTab else if (initialTab == "Pet Studio") "Settings" else "Home"
        dancePage = saved?.getBoolean("dancePage") ?: false
    }

    override fun onNewIntent(value: Intent) {
        super.onNewIntent(value)
        setIntent(value)
        val next = value.getStringExtra("tab") ?: tab
        tab = if (next in tabs) next else if (next == "Pet Studio") "Settings" else tab
        dancePage = false
        if (resumed) render()
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putString("tab", tab)
        state.putBoolean("dancePage", dancePage)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        PetService.onStateChanged = ::serviceChanged
        render()
        MusicMonitor.watch(this, observer)
        MusicMonitor.accessChanged()
    }

    override fun onPause() {
        resumed = false
        stage?.active(false)
        previewing = false
        handler.removeCallbacks(endPreview)
        MusicMonitor.leave(observer)
        PetService.onStateChanged = null
        PetService.petOverlay?.studio(false)
        super.onPause()
    }

    private fun serviceChanged() {
        if (resumed) render()
    }

    private fun chooseTab(value: String) {
        if (value == tab && !dancePage) return
        val direction = tabs.indexOf(value) - tabs.indexOf(tab)
        tab = value
        dancePage = false
        previewing = false
        handler.removeCallbacks(endPreview)
        render()
        body.translationX = dp(34) * (if (direction < 0) -1f else 1f)
        body.animate().translationX(0f).setDuration(210).start()
    }

    @Deprecated("Android callback")
    override fun onBackPressed() {
        if (dancePage) {
            dancePage = false
            render()
        } else if (tab != "Home") {
            chooseTab("Home")
        } else {
            super.onBackPressed()
        }
    }

    private fun detail(section: String) {
        startActivity(Intent(this, StudioActivity::class.java).putExtra("section", section).putExtra("parentTab", tab))
    }

    private fun skin() {
        SkinGallery(
            this,
            PetConfig(this),
            onPickZip = { style ->
                pendingZipStyle = style
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("*/*")
                        .putExtra(
                            Intent.EXTRA_MIME_TYPES,
                            arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
                        ),
                    88
                )
            }
        ) { render() }.show()
    }

    private fun setting(action: String, uri: Uri? = null) {
        runCatching { startActivity(Intent(action, uri)) }
            .onFailure { Toast.makeText(this, "This settings screen is unavailable.", Toast.LENGTH_SHORT).show() }
    }

    private fun floating() {
        if (!Settings.canDrawOverlays(this)) {
            setting(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            return
        }
        if (PetService.petOverlay?.hidden == true) {
            PetService.petOverlay?.showHidden()
            return
        }
        if (PetService.running) stopService(Intent(this, PetService::class.java))
        else runCatching { startForegroundService(Intent(this, PetService::class.java)) }
            .onFailure { Toast.makeText(this, "Could not start the floating pet.", Toast.LENGTH_SHORT).show() }
    }

    private fun floatAction() = when {
        !Settings.canDrawOverlays(this) -> "Allow floating pet"
        PetService.petOverlay?.hidden == true -> "Show floating pet"
        PetService.running -> "Stop floating pet"
        else -> "Start floating pet"
    }

    private fun render() {
        if (!resumed) return
        val nextKey = "$tab/$dancePage"
        val position = if (pageKey == nextKey) pageScroll?.scrollY ?: 0 else 0
        pageKey = nextKey
        cfg = PetConfig(this)
        stage?.active(false)
        stage = null
        musicLabel = null
        stageStatus = null

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glaze(
                if (cfg.dark()) intArrayOf(0xff221e30.toInt(), 0xff373044.toInt(), 0xff262534.toInt())
                else intArrayOf(0xfffcf0ed.toInt(), 0xfff3edf9.toInt(), 0xffe4e6f8.toInt()),
                0,
                0
            )
            setOnApplyWindowInsetsListener { v, i ->
                @Suppress("DEPRECATION")
                v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
                i
            }
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (cfg.dark()) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val sc = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
        }
        pageScroll = sc
        sc.addView(body)
        root.addView(sc, LinearLayout.LayoutParams(-1, 0, 1f))
        val nav = navigation(cfg, tab, ::chooseTab)
        root.addView(nav, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(6)) })
        setContentView(root)

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            type(
                when {
                    dancePage -> "Music & Dance"
                    tab == "Home" -> "Naruto Dance Studio"
                    else -> tab
                },
                30f,
                ink,
                true
            ).apply { typeface = Typeface.create("serif", Typeface.NORMAL) },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        val portrait = ImageView(this).apply {
            ThumbnailCache.load(this@MainActivity, cfg.character, this)
            background = glassShape(this@MainActivity, cfg.color("color", cfg.character.accentHex), cfg.dark(), 90, 50)
            contentDescription = "Choose character · ${cfg.skinName}"
            setOnClickListener { skin() }
        }
        header.addView(portrait, dp(48), dp(48))
        body.addView(header)
        if (tab == "Home" && !dancePage) {
            body.addView(type("Live stage · ${cfg.cast.size}/4 dancers", 13f, sub))
        }

        when {
            dancePage -> danceSettings()
            tab == "Home" -> {
                homeStageHero()
                characterQuickStrip()
                section("Companion")
                card("moon", floatAction(), null, ::floating)
                card("music", "Music & Dance", Routine.valueOf(cfg.character.name).title) {
                    dancePage = true
                    render()
                }
                val convCount = AiConversationStore.list(this).size
                val aiBadge = if (convCount > 0) "$convCount chats" else null
                card("chat", "AI Chat", aiBadge) { startActivity(Intent(this, AiChatActivity::class.java)) }
            }
            tab == "Controller" -> {
                body.addView(View(this), LinearLayout.LayoutParams(-1, dp(12)))
                card("app", "Radial Menu", cfg.str("layout", "Radial")) {
                    detail("Floating Controller")
                }
                card("star", "Shortcuts", "${cfg.buttons.length()}") {
                    detail("Shortcuts")
                }
                card("music", "Music Controller", null) {
                    startActivity(Intent(this, QuickActivity::class.java).putExtra("page", "music"))
                }
                card("system", "Device Controls", null) {
                    startActivity(Intent(this, QuickActivity::class.java))
                }
                card("cpu", "Performance", cfg.performance.label) {
                    if (PetService.petOverlay != null) {
                        PetService.petOverlay?.openPerformanceFromApp()
                    } else {
                        openInAppPerformance()
                    }
                }
            }
            else -> {
                body.addView(View(this), LinearLayout.LayoutParams(-1, dp(12)))
                card("star", "Appearance", cfg.str("theme", "System")) { detail("Appearance") }
                card("cpu", "Performance", cfg.performance.label) { chooseProfile() }

                val advExpanded = cfg.on("advancedSettingsExpanded", false)
                card("system", "Advanced Settings", if (advExpanded) "Expanded" else "Collapsed") {
                    PetConfig(this).put("advancedSettingsExpanded", !advExpanded)
                    render()
                }

                if (advExpanded) {
                    section("Advanced")
                    card("walk", "Movement Speed", "${cfg.int("speed", 100, 40..220)}%") {
                        detail("Movement")
                    }
                    card("app", "Overlay Access", if (Settings.canDrawOverlays(this)) "Allowed" else "Required") {
                        setting(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                    }
                    card("moon", "Notifications", null) {
                        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                        } else {
                            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                        }
                    }
                    card("system", "Battery Optimization", null) {
                        runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                            .onFailure { Toast.makeText(this, "Battery settings unavailable.", Toast.LENGTH_SHORT).show() }
                    }
                    card("system", "Backup & Reset", null) {
                        detail("Advanced")
                    }
                }
            }
        }

        PetService.petOverlay?.studio(tab != "Controller")
        stage?.active(true)
        stage?.playback(audioState.dancing, audioState.beatTempo)
        if (position > 0) sc.post { sc.scrollTo(0, position) }
        body.alpha = .7f
        body.animate().alpha(1f).setDuration(190).start()
    }

    private fun section(title: String) {
        body.addView(type(title, 18f, ink, true).apply { setPadding(dp(3), dp(16), 0, dp(7)) })
    }

    private fun card(icon: String, title: String, value: String? = null, click: () -> Unit) {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(58)
            background = glassShape(this@MainActivity, cfg.color("color", "#D6C7EF"), cfg.dark(), 90, 18)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isFocusable = true
            setOnClickListener { click() }
        }
        row.addView(
            symbol(icon, if (cfg.dark()) 0xffeee1ff.toInt() else 0xff665176.toInt()).apply {
                background = glaze(
                    if (cfg.dark()) intArrayOf(0xff685976.toInt(), 0xff554967.toInt())
                    else intArrayOf(0xffebd8ef.toInt(), 0xffded9f4.toInt()),
                    14
                )
                setPadding(dp(8), dp(8), dp(8), dp(8))
            },
            dp(36),
            dp(36)
        )
        row.addView(
            type(title, 15.5f, ink, true).apply {
                setPadding(dp(12), 0, dp(8), 0)
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        if (!value.isNullOrBlank()) {
            row.addView(
                type(value, 12.5f, sub, true).apply {
                    setPadding(0, 0, dp(6), 0)
                    setSingleLine()
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
            )
        }
        row.addView(type("›", 22f, sub))
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    }

    private fun homeStageHero() {
        val accent = android.graphics.Color.parseColor(cfg.character.accentHex)
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = glassShape(this@MainActivity, cfg.color("color", "#D6C7EF"), cfg.dark(), 92, 24, accent, 1)
            elevation = dp(4).toFloat()
        }

        val view = GardenStage(this, cfg)
        stage = view
        val hDp = if (resources.configuration.orientation == 2) 224 else (resources.configuration.screenHeightDp * .40f).toInt().coerceIn(270, 410)
        hero.addView(view, LinearLayout.LayoutParams(-1, dp(hDp)))
        if (previewing) view.preview(true)

        val strip = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(6))
        }
        strip.addView(
            type(cfg.cast.joinToString(" · ") { it.label }, if (cfg.cast.size > 2) 15f else 18f, ink, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        val badge = type(stageStatusText(), 11.5f, ink, true).apply {
            stageStatus = this
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = glassShape(
                this@MainActivity,
                if (previewing || audioState.dancing) accent else cfg.color("color", "#CDBBEC"),
                cfg.dark(),
                90,
                14
            )
        }
        strip.addView(badge)
        hero.addView(strip)

        // Quick inline stage controls: Preview Dance, Backdrop, and Cast.
        val quickRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(8))
        }
        fun stageChip(label: String, highlighted: Boolean = false, click: () -> Unit): TextView {
            return type(label, 12f, ink, true).apply {
                gravity = Gravity.CENTER
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(8), dp(7), dp(8), dp(7))
                background = glassShape(
                    this@MainActivity,
                    if (highlighted) accent else cfg.color("color", "#CDBBEC"),
                    cfg.dark(),
                    if (highlighted) 96 else 84,
                    14,
                    if (highlighted) accent else null,
                    if (highlighted) 2 else 1
                )
                isFocusable = true
                setOnClickListener { click() }
            }
        }
        quickRow.addView(
            stageChip(if (previewing) "Stop Dance" else "Preview Dance", previewing) {
                previewing = !previewing
                handler.removeCallbacks(endPreview)
                if (previewing) handler.postDelayed(endPreview, 12000)
                render()
            },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }
        )
        quickRow.addView(
            stageChip(cfg.str("stageBackdrop", "Konoha festival")) { chooseBackdrop() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }
        )
        quickRow.addView(
            stageChip("Cast (${cfg.cast.size}/4)") { chooseCast() },
            LinearLayout.LayoutParams(0, -2, 0.85f)
        )
        hero.addView(quickRow)

        // Inline MediaTransport + live playback badge.
        val mediaRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(4), 0)
        }
        val statusCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(8), 0)
        }
        statusCol.addView(type("Live Playback", 11.5f, sub, true))
        musicLabel = type(audioState.status, 12.5f, ink, true).apply {
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        statusCol.addView(musicLabel)
        mediaRow.addView(statusCol, LinearLayout.LayoutParams(0, -2, 1f))
        mediaRow.addView(MediaTransport(this, cfg, showStatus = false) {}, LinearLayout.LayoutParams(-2, -2))
        hero.addView(mediaRow)

        body.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun characterQuickStrip() {
        val stripHeader = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(14), dp(3), dp(6))
        }
        stripHeader.addView(type("Quick Switch", 16f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        stripHeader.addView(
            type("All 15 ›", 12.5f, sub, true).apply {
                setOnClickListener { skin() }
            }
        )
        body.addView(stripHeader)

        val scroller = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        for (style in CharacterStyle.entries) {
            val active = style == cfg.character
            val accent = android.graphics.Color.parseColor(style.accentHex)
            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(6), dp(8), dp(6))
                contentDescription = style.label
                isFocusable = true
                background = glassShape(
                    this@MainActivity,
                    if (active) accent else cfg.color("color", "#CDBBEC"),
                    cfg.dark(),
                    if (active) 96 else 78,
                    16,
                    if (active) accent else null,
                    if (active) 2 else 1
                )
                setOnClickListener {
                    quickStripScrollX = scroller.scrollX
                    if (!active) {
                        PetConfig(this@MainActivity).put("skin", style.label)
                        render()
                    } else {
                        skin()
                    }
                }
            }
            val thumb = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            ThumbnailCache.load(this, style, thumb)
            pill.addView(thumb, dp(42), dp(42))
            pill.addView(
                type(style.label, 10.5f, ink, active).apply {
                    gravity = Gravity.CENTER
                    setSingleLine()
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(dp(60), -2).apply { topMargin = dp(2) }
            )
            row.addView(pill, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        }
        scroller.addView(row)
        body.addView(scroller)
        if (quickStripScrollX > 0) scroller.post { scroller.scrollTo(quickStripScrollX, 0) }
    }

    private fun playground() {
        val view = GardenStage(this, cfg)
        stage = view
        val hDp = if (resources.configuration.orientation == 2) 236 else (resources.configuration.screenHeightDp * .45f).toInt().coerceIn(300, 445)
        body.addView(view, LinearLayout.LayoutParams(-1, dp(hDp)).apply { topMargin = dp(10) })
        val strip = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), 0)
        }
        strip.addView(
            type(cfg.cast.joinToString(" · ") { it.label }, if (cfg.cast.size > 2) 16f else 20f, ink, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        strip.addView(type(stageStatusText(), 12f, sub).also { stageStatus = it })
        body.addView(strip)
        if (previewing) view.preview(true)
    }

    private fun choice(key: String, title: String, values: List<String>, default: String) {
        val current = cfg.str(key, default)
        card("music", title, current) {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(values.toTypedArray(), values.indexOf(current)) { d, i ->
                    PetConfig(this).put(key, values[i])
                    d.dismiss()
                    render()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun range(key: String, title: String, limits: IntRange) {
        card("volume", title, "${cfg.int(key, 100, limits)}%") {
            val slider = SeekBar(this).apply {
                max = limits.last - limits.first
                progress = cfg.int(key, 100, limits) - limits.first
            }
            val dialog = AlertDialog.Builder(this)
                .setTitle("$title · ${slider.progress + limits.first}%")
                .setView(slider)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply") { _, _ ->
                    PetConfig(this).put(key, limits.first + slider.progress)
                    render()
                }
                .create()
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) {
                    dialog.setTitle("$title · ${limits.first + v}%")
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
            dialog.show()
        }
    }

    private fun openInAppPerformance() {
        lateinit var dialog: AlertDialog
        val panel = PerformancePanel(this, cfg.performance, { dialog.dismiss() }) { profile ->
            PetConfig(this).put("performance", profile.name)
            render()
        }
        dialog = AlertDialog.Builder(this)
            .setView(panel)
            .create()
            .apply {
                window?.setBackgroundDrawableResource(android.R.color.transparent)
                show()
            }
    }

    private fun chooseProfile() {
        val profiles = PetProfile.entries
        AlertDialog.Builder(this)
            .setTitle("Pet performance profile")
            .setSingleChoiceItems(profiles.map { it.label }.toTypedArray(), cfg.performance.ordinal) { d, i ->
                PetConfig(this).put("performance", profiles[i].name)
                d.dismiss()
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseBackdrop() {
        val options = StageBackdrop.builtIn.toMutableList()
        if (StageBackdrop.available(this)) options += "Custom photo"
        options += "Import JPG or PNG…"
        AlertDialog.Builder(this).setTitle("Stage background").setItems(options.toTypedArray()) { _, i ->
            if (i == options.lastIndex) {
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/png", "image/jpeg"))
                        .addCategory(Intent.CATEGORY_OPENABLE),
                    87
                )
            } else {
                PetConfig(this).put("stageBackdrop", options[i])
                render()
            }
        }.show()
    }

    private fun danceSettings() {
        playground()
        musicLabel = type(audioState.status, 13.5f, sub).apply {
            setPadding(dp(4), dp(8), 0, dp(5))
            body.addView(this)
        }
        card("music", if (previewing) "Stop Dance" else "Preview Dance", Routine.valueOf(cfg.character.name).title) {
            previewing = !previewing
            handler.removeCallbacks(endPreview)
            if (previewing) handler.postDelayed(endPreview, 12000)
            render()
        }
        fun toggle(key: String, title: String) {
            val icon = if (key == "stageSpeakers") "speaker" else "music"
            card(icon, title, if (cfg.on(key, key != "danceEconomy")) "On" else "Off") {
                PetConfig(this).put(key, !cfg.on(key, key != "danceEconomy"))
                render()
            }
        }
        section("Stage")
        card("heart", "Stage Dancers", "${cfg.cast.size}/4") { chooseCast() }
        card("star", "Stage Background", cfg.str("stageBackdrop", "Konoha festival")) { chooseBackdrop() }
        toggle("stageSpeakers", "Stage Speakers")

        section("Playback & Routine")
        toggle("dance", "Automatic Dance")
        range("danceSpeed", "Dance Speed", 50..175)
        range("danceIntensity", "Dance Intensity", 30..140)
        choice("danceStyle", "Dance Style", listOf("Signature", "Soft", "Expressive"), "Signature")
        choice("danceResume", "When Playback Resumes", listOf("Continue phrase", "Restart phrase"), "Continue phrase")
        toggle("danceEconomy", "Power-Saving Playback")

        val enabledPlayers = Player.entries.count { cfg.on("player_${it.name}", true) }
        card("music", "Supported Players", "$enabledPlayers/${Player.entries.size}") {
            showSupportedPlayersDialog()
        }
    }

    private fun showSupportedPlayersDialog() {
        val players = Player.entries
        val names = players.map { if (it == Player.YOUTUBE) "YouTube videos" else it.title }.toTypedArray()
        val checked = BooleanArray(players.size) { cfg.on("player_${players[it].name}", true) }
        AlertDialog.Builder(this)
            .setTitle("Supported Players")
            .setMultiChoiceItems(names, checked) { _, idx, on -> checked[idx] = on }
            .setNeutralButton("App Access") { _, _ -> setting(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ ->
                val fresh = PetConfig(this)
                players.forEachIndexed { idx, p -> fresh.data.put("player_${p.name}", checked[idx]) }
                fresh.save()
                render()
            }
            .show()
    }

    private fun chooseCast() {
        val list = CharacterStyle.entries
        val checked = BooleanArray(list.size) { list[it] in cfg.cast }
        val labels = list.map { it.label + if (it == cfg.character) " · lead" else "" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Stage dancers · up to four")
            .setMultiChoiceItems(labels, checked) { dialog, i, on ->
                val view = (dialog as AlertDialog).listView
                if (list[i] == cfg.character) {
                    checked[i] = true
                    view.setItemChecked(i, true)
                } else if (on && checked.count { it } > 4) {
                    checked[i] = false
                    view.setItemChecked(i, false)
                    Toast.makeText(this, "Choose up to four dancers.", Toast.LENGTH_SHORT).show()
                }
            }
            .setPositiveButton("Apply") { _, _ ->
                PetConfig(this).put(
                    "stageCast",
                    org.json.JSONArray(list.filterIndexed { i, it -> checked[i] && it != cfg.character }.map { it.name })
                )
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @Deprecated("Android callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == 87) {
            Thread {
                val result = runCatching { StageBackdrop.import(this, uri) }
                runOnUiThread {
                    if (result.isSuccess) PetConfig(this).put("stageBackdrop", "Custom photo")
                    else Toast.makeText(this, "Choose a readable JPG or PNG image.", Toast.LENGTH_LONG).show()
                    if (!isDestroyed) render()
                }
            }.start()
        } else if (requestCode == 88) {
            openZipImportDialog(uri, pendingZipStyle)
        }
    }

    private fun openZipImportDialog(uri: Uri, style: CharacterStyle) {
        var removeBg = true
        var preview: ZipPackPreview? = null
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(4))
        }
        val statusText = type("Reading ZIP sprite pack...", 13f, sub)
        val stripScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val strip = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        stripScroll.addView(strip)
        val bgCheck = CheckBox(this).apply {
            text = "Remove solid background"
            isChecked = true
        }
        box.addView(statusText)
        box.addView(stripScroll, -1, dp(76))
        box.addView(bgCheck)

        fun reload() {
            Thread {
                val res = runCatching { CustomSheetStore.inspectZip(this, uri, removeBg) }
                runOnUiThread {
                    if (isDestroyed) {
                        res.getOrNull()?.recycle()
                        return@runOnUiThread
                    }
                    strip.removeAllViews()
                    res.onSuccess { pack ->
                        preview?.recycle()
                        preview = pack
                        statusText.text = "${style.label}: ${pack.summary}"
                        val shown = pack.roamFrames.ifEmpty { pack.danceFrames }.take(8)
                        shown.forEach { bmp ->
                            strip.addView(
                                ImageView(this).apply {
                                    setImageBitmap(bmp)
                                    setPadding(dp(4), dp(4), dp(4), dp(4))
                                },
                                dp(64),
                                dp(64)
                            )
                        }
                    }.onFailure { err ->
                        preview?.recycle()
                        preview = null
                        statusText.text = err.message ?: "Could not read ZIP pack."
                    }
                }
            }.start()
        }

        bgCheck.setOnCheckedChangeListener { _, checked ->
            removeBg = checked
            reload()
        }
        reload()

        AlertDialog.Builder(this)
            .setTitle("Import ZIP Pet Pack")
            .setView(box)
            .setNegativeButton("Cancel") { _, _ -> preview?.recycle() }
            .setPositiveButton("Apply") { _, _ ->
                val pack = preview
                if (pack == null || (pack.roamFrames.isEmpty() && pack.danceFrames.isEmpty())) {
                    pack?.recycle()
                    Toast.makeText(this, "No valid sprite frames found in ZIP.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (pack.roamFrames.isNotEmpty()) {
                    CustomSheetStore.saveCustomFrames(this, style, SheetKind.ROAM, pack.roamFrames)
                }
                if (pack.danceFrames.isNotEmpty()) {
                    CustomSheetStore.saveCustomFrames(this, style, SheetKind.DANCE, pack.danceFrames)
                }
                pack.recycle()
                PetConfig(this).put("skin", style.label)
                PetService.petOverlay?.refresh()
                Toast.makeText(this, "Imported ZIP pack for ${style.label}.", Toast.LENGTH_SHORT).show()
                render()
            }
            .apply {
                if (CustomSheetStore.hasAnyCustom(this@MainActivity, style)) {
                    setNeutralButton("Restore Built-in") { _, _ ->
                        preview?.recycle()
                        CustomSheetStore.clear(this@MainActivity, style)
                        PetService.petOverlay?.refresh()
                        render()
                    }
                }
            }
            .show()
    }

    private var swipeX = 0f
    private var swipeY = 0f
    private var swipeAllowed = false

    private fun sliderAt(v: View, x: Int, y: Int): Boolean {
        val r = android.graphics.Rect()
        if (!v.isShown || !v.getGlobalVisibleRect(r) || !r.contains(x, y)) return false
        if (v is SeekBar || v is EditText || v is HorizontalScrollView) return true
        return v is ViewGroup && (0 until v.childCount).any { sliderAt(v.getChildAt(it), x, y) }
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val dx = e.rawX - swipeX
        val dy = e.rawY - swipeY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeX = e.rawX
                swipeY = e.rawY
                swipeAllowed = ::root.isInitialized && !sliderAt(root, e.rawX.toInt(), e.rawY.toInt())
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> swipeAllowed = false
            MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(dy) > dp(14) && kotlin.math.abs(dy) > kotlin.math.abs(dx)) swipeAllowed = false
            MotionEvent.ACTION_UP -> if (swipeAllowed && kotlin.math.abs(dx) > dp(56) && kotlin.math.abs(dx) > 1.8f * kotlin.math.abs(dy)) {
                swipeAllowed = false
                val next = tabs.indexOf(tab) + (if (dx < 0) 1 else -1)
                if (next in tabs.indices) {
                    val cancel = MotionEvent.obtain(e)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    chooseTab(tabs[next])
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }
}


