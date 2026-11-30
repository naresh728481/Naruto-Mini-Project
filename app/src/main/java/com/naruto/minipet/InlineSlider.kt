package com.naruto.minipet

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

internal fun resolveBrightnessBounds(resMin: Int?, resMax: Int?, current: Int): Pair<Int, Int> {
    var max = (resMax ?: 255).coerceAtLeast(255)
    if (current > max) {
        max = when {
            current <= 1023 -> 1023
            current <= 2047 -> 2047
            current <= 4095 -> 4095
            else -> current
        }
    }
    val min = (resMin ?: 1).coerceIn(0, max - 1)
    return min to max
}

internal fun brightnessPercent(value: Int, min: Int, max: Int): Int {
    if (max <= min) return 0
    return (100f * (value - min).coerceIn(0, max - min) / (max - min)).roundToInt()
}

internal class InlineSlider(
    c: Context,
    val control: String,
    private val cfg: PetConfig,
    private val access: () -> Unit,
    private val touched: (Long) -> Unit
) : LinearLayout(c) {
    private val volume = control == "volume"
    private val audio = requireNotNull(c.getSystemService(AudioManager::class.java))
    private var stream = AudioManager.STREAM_MUSIC
    private val resMin = if (volume) null else readSystemInt("config_screenBrightnessSettingMinimum")
    private val resMax = if (volume) null else readSystemInt("config_screenBrightnessSettingMaximum")
    private var min = 1
    private var max = 255
    private var lastNonZeroVolume = 0

    private val title = TextView(c)
    private val bar = SeekBar(c)
    private var tracking = false

    private fun readSystemInt(name: String): Int? {
        val id = resources.getIdentifier(name, "integer", "android")
        return if (id != 0) runCatching { resources.getInteger(id) }.getOrNull() else null
    }

    private fun streamLabel(streamType: Int) = when (streamType) {
        AudioManager.STREAM_RING -> "Ring"
        AudioManager.STREAM_ALARM -> "Alarm"
        else -> "Media"
    }

    fun setVolumeStream(streamType: Int) {
        if (!volume || stream == streamType) return
        stream = streamType
        lastNonZeroVolume = 0
        refresh()
    }

    private fun current(): Int = if (volume) {
        audio.getStreamVolume(stream)
    } else {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    }

    private fun auto(): Boolean =
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) ==
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC

    private fun canWriteBrightness(): Boolean = Settings.System.canWrite(context)

    private fun enabled(): Boolean =
        if (volume) !audio.isVolumeFixed else canWriteBrightness() && !auto()

    private fun syncBounds(value: Int) {
        if (volume) {
            min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
            max = audio.getStreamMaxVolume(stream).coerceAtLeast(min + 1)
        } else {
            val (bMin, bMax) = resolveBrightnessBounds(resMin, resMax, value)
            min = bMin
            max = bMax
        }
        val span = (max - min).coerceAtLeast(1)
        if (bar.max != span) bar.max = span
    }

    private fun write(value: Int) {
        if (!enabled()) return
        val clamped = value.coerceIn(min, max)
        runCatching {
            if (volume) {
                if (clamped > 0) lastNonZeroVolume = clamped
                audio.setStreamVolume(stream, clamped, 0)
            } else {
                check(Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, clamped))
            }
        }.onFailure {
            Toast.makeText(context, "Android declined the change.", Toast.LENGTH_SHORT).show()
        }
        refresh()
    }

    private fun refresh() {
        val value = current()
        syncBounds(value)
        if (volume) {
            val muted = value == 0 || audio.isStreamMute(stream)
            if (value > 0) lastNonZeroVolume = value
            title.text = if (muted) "Media volume · Muted" else "Media volume $value / $max"
        } else {
            val pct = brightnessPercent(value, min, max)
            val writable = canWriteBrightness()
            val isAuto = auto()
            title.text = when {
                !writable -> "Brightness · Locked"
                isAuto -> "Brightness $pct% · Auto"
                else -> "Brightness $pct%"
            }
        }
        if (!tracking) bar.progress = (value - min).coerceIn(0, (max - min).coerceAtLeast(1))
        bar.isEnabled = enabled()
        bar.alpha = if (bar.isEnabled) 1f else 0.45f
    }

    private val poll = object : Runnable {
        override fun run() {
            refresh()
            postDelayed(this, 650)
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(c.dp(10), c.dp(6), c.dp(10), c.dp(6))
        background = glassShape(c, cfg.color("color", "#CDBBEC"), cfg.dark(), 98, 23)

        val ink = c.ink(cfg)
        title.apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            textSize = 14.5f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(ink)
            setPadding(c.dp(4), 0, c.dp(4), 0)
        }
        addView(title, LayoutParams(-1, c.dp(28)))

        addView(bar, LayoutParams(-1, c.dp(40)))
        bar.keyProgressIncrement = 1
        bar.contentDescription = if (volume) "Volume slider" else "Brightness slider"
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(v: SeekBar) {
                tracking = true
            }

            override fun onStopTrackingTouch(v: SeekBar) {
                tracking = false
                refresh()
            }

            override fun onProgressChanged(v: SeekBar, p: Int, user: Boolean) {
                if (user) write(p + min)
            }
        })
        refresh()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) touched(event.downTime)
        return super.dispatchTouchEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(poll)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(poll)
        super.onDetachedFromWindow()
    }
}
