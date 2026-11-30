package com.naruto.minipet

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Process
import android.os.SystemClock
import android.view.Gravity
import android.widget.*
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

internal fun formatCpuPercent(cpuDeltaMs: Long, wallDeltaMs: Long, cores: Int): Pair<Int, String> {
    if (wallDeltaMs <= 0L || cpuDeltaMs <= 0L) return 0 to "0%"
    val pct = (100.0 * cpuDeltaMs / wallDeltaMs / cores.coerceAtLeast(1)).coerceIn(0.0, 100.0)
    val arc = if (pct > 0.0 && pct < 1.0) 1 else pct.roundToInt()
    val label = when {
        pct < 0.05 -> "0%"
        pct < 10.0 -> String.format(Locale.US, "%.1f%%", pct)
        else -> "${pct.roundToInt()}%"
    }
    return arc to label
}

internal fun formatRamSummary(availBytes: Long, totalBytes: Long): Pair<Int, String> {
    if (totalBytes <= 0L) return 0 to "Unavailable"
    val usedBytes = (totalBytes - availBytes).coerceAtLeast(0L)
    val pct = (100.0 * usedBytes / totalBytes).roundToInt().coerceIn(0, 100)
    val gb = 1024.0 * 1024.0 * 1024.0
    return pct to String.format(Locale.US, "%.1f/%.1f GB", usedBytes / gb, totalBytes / gb)
}

private fun Context.caption(value: String, sp: Float, color: Int = Color.WHITE) = TextView(this).apply {
    text = value
    textSize = sp
    setTextColor(color)
    gravity = Gravity.CENTER
}

private class Gauge(c: Context, title: String, private val accent: Int) : FrameLayout(c) {
    private val value = c.caption("—", 19f)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var reading: Int? = null

    init {
        setWillNotDraw(false)
        val stack = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        stack.addView(c.caption(title, 11f, 0xffe3d9f2.toInt()))
        stack.addView(value)
        addView(stack, LayoutParams(-1, -1))
    }

    fun update(percent: Int?, display: String? = null, fallback: String = "—") {
        reading = percent
        val text = display ?: percent?.let { "$it%" } ?: fallback
        value.text = text
        value.textSize = when {
            percent == null && fallback.length > 2 -> 11f
            text.length > 3 -> 16f
            else -> 19f
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = min(width, height) * .43f
        val x = width / 2f
        val y = height / 2f
        ink.strokeWidth = context.dp(5).toFloat()
        ink.color = 0x44796d93
        canvas.drawCircle(x, y, radius, ink)
        reading?.let {
            ink.color = accent
            canvas.drawArc(x - radius, y - radius, x + radius, y + radius, -90f, 3.6f * it.coerceIn(0, 100), false, ink)
        }
    }
}

/** Performance dashboard showing real CPU, RAM, battery, and temperature readings (unavailable GPU hidden). */
internal class PerformancePanel(
    c: Context,
    @Volatile private var profile: PetProfile,
    close: () -> Unit,
    private val select: (PetProfile) -> Unit
) : ScrollView(c) {
    private val cpu = Gauge(c, "Pet CPU", 0xffccadff.toInt())
    private val ram = Gauge(c, "Device RAM", 0xffe6a3ed.toInt())
    private val ramDetail = c.caption("—", 12f, 0xffe3d9f2.toInt())
    private val battery = c.caption("", 14f)
    private val temperature = c.caption("", 14f)
    private val modes = mutableMapOf<PetProfile, TextView>()
    private val memory = ActivityManager.MemoryInfo()
    private val manager = requireNotNull(c.getSystemService(ActivityManager::class.java))
    private var lastCpu = 0L
    private var lastTime = 0L

    private fun shape(fill: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = context.dp(radius).toFloat()
        setStroke(context.dp(1), 0x448f80a9)
    }

    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun weighted() = LinearLayout.LayoutParams(0, -1, 1f).apply {
        marginStart = context.dp(2)
        marginEnd = context.dp(2)
    }

    init {
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xf752435f.toInt(), 0xfa2d273c.toInt(), 0xf83d334c.toInt())
        ).apply {
            cornerRadius = c.dp(23).toFloat()
            setStroke(c.dp(1), 0xffa89bb8.toInt())
        }
        clipToOutline = true
        isFillViewport = true

        val body = column().apply { setPadding(c.dp(12), c.dp(6), c.dp(12), c.dp(8)) }
        addView(body)

        val heading = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(
            ImageView(c).apply {
                setImageResource(R.drawable.ic_cpu)
                setColorFilter(0xffd9b5ff.toInt())
            },
            c.dp(24),
            c.dp(24)
        )
        heading.addView(
            c.caption("Performance", 18f).apply {
                gravity = Gravity.START
                setPadding(c.dp(7), 0, 0, 0)
                setTypeface(typeface, Typeface.BOLD)
            },
            weighted().apply { height = -2 }
        )
        heading.addView(
            c.caption("×", 24f).apply {
                contentDescription = "Close performance panel"
                isFocusable = true
                setOnClickListener { close() }
            },
            c.dp(40),
            c.dp(40)
        )
        body.addView(heading)

        val gauges = LinearLayout(c)
        for (gauge in listOf(cpu, ram)) gauges.addView(gauge, weighted())
        body.addView(gauges, -1, c.dp(80))

        body.addView(
            ramDetail.apply {
                setPadding(0, c.dp(2), 0, c.dp(4))
            },
            -1,
            -2
        )

        val tiles = LinearLayout(c)
        for ((title, value) in listOf("Battery" to battery, "Battery temp" to temperature)) {
            tiles.addView(
                column().apply {
                    gravity = Gravity.CENTER
                    background = shape(0x334f4567, 13)
                    addView(c.caption(title, 11f, 0xffd7cce4.toInt()))
                    addView(value)
                },
                weighted()
            )
        }
        body.addView(tiles, -1, c.dp(44))

        val row = LinearLayout(c)
        for (mode in PetProfile.entries) {
            val item = c.caption(mode.label, 12f).apply {
                isFocusable = true
                setOnClickListener {
                    if (profile != mode) {
                        profile = mode
                        select(mode)
                        highlight()
                        removeCallbacks(sample)
                        sample.run()
                    }
                }
            }
            modes[mode] = item
            row.addView(item, weighted())
        }
        body.addView(row, LinearLayout.LayoutParams(-1, c.dp(40)).apply { topMargin = c.dp(6) })
        highlight()
    }

    private fun highlight() {
        modes.forEach { (mode, item) ->
            item.isSelected = profile == mode
            item.background = shape(if (item.isSelected) 0xffd4bbf4.toInt() else 0x335b5068, 16)
            item.setTextColor(if (item.isSelected) 0xff30243a.toInt() else Color.WHITE)
        }
    }

    private val sample = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val used = Process.getElapsedCpuTime()
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val hasBaseline = lastTime > 0 && now > lastTime
            if (hasBaseline) {
                val (arcPct, label) = formatCpuPercent(used - lastCpu, now - lastTime, cores)
                cpu.update(arcPct, label)
            } else {
                cpu.update(null)
            }
            lastTime = now
            lastCpu = used

            manager.getMemoryInfo(memory)
            val (ramPct, ramSummary) = if (memory.totalMem > 0) {
                formatRamSummary(memory.availMem, memory.totalMem)
            } else {
                null to "Unavailable"
            }
            val petPssMb = runCatching {
                manager.getProcessMemoryInfo(intArrayOf(Process.myPid())).firstOrNull()?.totalPss
            }.getOrNull()?.let { it / 1024 }
            ram.update(ramPct, ramPct?.let { "$it%" })
            ramDetail.text = if (petPssMb != null) "$ramSummary · Pet ${petPssMb} MB" else ramSummary

            val info = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = info?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = info?.getIntExtra(BatteryManager.EXTRA_SCALE, 0) ?: 0
            val status = info?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val plugged = (info?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val charging = plugged || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            battery.text = if (scale > 0 && level in 0..scale) {
                val pct = (level * 100.0 / scale).roundToInt()
                if (charging) "$pct% ⚡" else "$pct%"
            } else {
                "Unavailable"
            }
            temperature.text = if (info?.hasExtra(BatteryManager.EXTRA_TEMPERATURE) == true) {
                String.format(Locale.getDefault(), "%.1f °C", info.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0)
            } else {
                "Unavailable"
            }

            postDelayed(this, if (hasBaseline) profile.sampleMs else 250L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastTime = 0
        post(sample)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(sample)
        super.onDetachedFromWindow()
    }
}
