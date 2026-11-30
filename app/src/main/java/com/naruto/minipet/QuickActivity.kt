package com.naruto.minipet

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** User-initiated controller panels. All displayed values are read back from Android. */
class QuickActivity : Activity() {
    private lateinit var box: LinearLayout
    private lateinit var controls: Controls
    private val cfg by lazy { PetConfig(this) }
    private val handler = Handler(Looper.getMainLooper())
    private var sync: () -> Unit = {}
    private val update = object : Runnable {
        override fun run() {
            sync()
            handler.postDelayed(this, 500)
        }
    }
    private var page = ""
    private var volumeStream = AudioManager.STREAM_MUSIC

    private fun heading(text: String) {
        val ink = ink(cfg)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(8))
        }
        row.addView(
            TextView(this).apply {
                this.text = text
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(ink)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        row.addView(
            TextView(this).apply {
                this.text = "×"
                textSize = 22f
                gravity = Gravity.CENTER
                contentDescription = "Close controls"
                setTextColor(ink)
                isFocusable = true
                setOnClickListener { finish() }
            },
            LinearLayout.LayoutParams(dp(36), dp(36))
        )
        box.addView(row)
    }

    private fun actionRow(label: String, badgeText: String? = null, click: () -> Unit): TextView? {
        val ink = ink(cfg)
        val tint = cfg.color("color", "#CDBBEC")
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = glassShape(this@QuickActivity, tint, cfg.dark(), 74, 16)
            isFocusable = true
            setOnClickListener { click() }
        }
        row.addView(
            TextView(this).apply {
                text = label
                textSize = 15f
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(ink)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        val badge = if (badgeText != null) {
            TextView(this).apply {
                text = badgeText
                textSize = 12f
                setTextColor(ink)
                setPadding(dp(9), dp(3), dp(9), dp(3))
                background = glassShape(this@QuickActivity, tint, cfg.dark(), 92, 12)
            }.also { row.addView(it) }
        } else null
        box.addView(
            row,
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) }
        )
        return badge
    }

    override fun onCreate(state: Bundle?) {
        setTheme(if (cfg.dark()) android.R.style.Theme_Material_Dialog_NoActionBar else android.R.style.Theme_Material_Light_Dialog_NoActionBar)
        super.onCreate(state)
        controls = Controls(this)
        page = state?.getString("page") ?: intent.getStringExtra("page") ?: "all"
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        page = intent.getStringExtra("page") ?: "all"
        render()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("page", page)
    }

    private fun render() {
        sync = {}
        box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = glassShape(this@QuickActivity, cfg.color("color", "#CDBBEC"), cfg.dark(), 100, 22)
        }
        val scroll = ScrollView(this).apply {
            addView(box)
            isFillViewport = false
        }
        setContentView(scroll)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setLayout(minOf(dp(336), resources.displayMetrics.widthPixels - dp(20)), -2)
        when (page) {
            "volume", "brightness" -> slider()
            "music" -> {
                heading("Music")
                box.addView(
                    MediaTransport(this, cfg) {},
                    LinearLayout.LayoutParams(-1, dp(78)).apply { bottomMargin = dp(8) }
                )
            }
            "bluetooth" -> bluetoothPanel()
            "favourites" -> {
                heading("Favourite apps")
                val items = cfg.buttons
                var count = 0
                for (i in 0 until items.length()) {
                    val item = items.getJSONObject(i)
                    if (item.optString("action") == "app") {
                        count++
                        actionRow(item.getString("label")) { controls.run(item); finish() }
                    }
                }
                if (count == 0) {
                    box.addView(TextView(this).apply {
                        text = "No favourite apps pinned yet."
                        textSize = 14f
                        setTextColor(ink(cfg))
                        setPadding(0, dp(4), 0, dp(10))
                    })
                }
                actionRow("Choose apps") {
                    startActivity(Intent(this, StudioActivity::class.java).putExtra("shortcuts", true))
                    finish()
                }
            }
            else -> {
                heading("Naruto controls")
                val stateBadges = mutableListOf<Pair<TextView, String>>()
                listOf("torch", "data", "bluetooth", "wifi", "volume", "brightness", "music", "favourites", "system").forEach { id ->
                    val label = actions[id] ?: "Favourite apps"
                    val hasState = id in listOf("torch", "wifi", "bluetooth")
                    val badge = actionRow(label, if (hasState) "—" else null) {
                        if (id in listOf("bluetooth", "volume", "brightness", "music", "favourites")) {
                            page = id
                            render()
                        } else {
                            controls.run(buttonSpec(id, label))
                            if (id != "torch") finish()
                        }
                    }
                    if (badge != null) stateBadges += badge to id
                }
                sync = {
                    stateBadges.forEach { (badge, id) ->
                        badge.text = controls.state(id) ?: "Permission"
                    }
                }
            }
        }
        if (page !in listOf("volume", "brightness")) actionRow("Close controls") { finish() }
        sync()
    }

    private fun slider() {
        val sliderView = InlineSlider(this, page, cfg, {}, {})
        if (page == "volume") sliderView.setVolumeStream(volumeStream)
        box.addView(
            sliderView,
            LinearLayout.LayoutParams(-1, dp(88)).apply { bottomMargin = dp(8) }
        )
        actionRow("Close") { finish() }
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "System control unavailable.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bluetoothPanel() {
        heading("Bluetooth")
        val status = TextView(this).apply {
            textSize = 15f
            setTextColor(ink(cfg))
            setPadding(0, 0, 0, dp(10))
            box.addView(this)
        }
        var consentVisible = true
        val consentText = "Enable Bluetooth"
        val consentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = glassShape(this@QuickActivity, cfg.color("color", "#CDBBEC"), cfg.dark(), 74, 16)
            isFocusable = true
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 31)
                } else {
                    requestEnable()
                }
            }
            addView(TextView(this@QuickActivity).apply {
                text = consentText
                textSize = 15f
                setTextColor(ink(cfg))
            })
        }
        box.addView(consentRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        actionRow("Bluetooth settings") { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        sync = {
            val state = controls.state("bluetooth")
            status.text = when (state) {
                "On" -> "Bluetooth is On"
                "Off" -> "Bluetooth is Off"
                else -> "Allow nearby-device access to read Bluetooth state."
            }
            val show = state != "On"
            if (consentVisible != show) {
                consentVisible = show
                consentRow.visibility = if (show) View.VISIBLE else View.GONE
            }
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun requestEnable() {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter != null && !adapter.isEnabled) open(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
    }

    override fun onRequestPermissionsResult(request: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(request, permissions, results)
        if (request == 31 && results.firstOrNull() == PackageManager.PERMISSION_GRANTED) requestEnable()
    }

    override fun onResume() {
        super.onResume()
        PetService.petOverlay?.panel(true)
        handler.post(update)
    }

    override fun onPause() {
        handler.removeCallbacks(update)
        PetService.petOverlay?.panel(false)
        super.onPause()
    }

    override fun onDestroy() {
        controls.close()
        super.onDestroy()
    }
}
