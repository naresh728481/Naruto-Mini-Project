package com.naruto.minipet

import android.content.Context
import android.media.AudioManager
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView

internal class MediaTransport(
    c: Context,
    cfg: PetConfig,
    showStatus: Boolean = true,
    private val touched: (Long) -> Unit
) : LinearLayout(c) {
    private val audio = requireNotNull(c.getSystemService(AudioManager::class.java))
    private val playPauseButton: ImageButton
    private var statusLabel: TextView? = null
    private var lastState = MusicState()

    private val musicObserver: (MusicState) -> Unit = { state ->
        lastState = state
        syncUi(state)
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(c.dp(8), c.dp(4), c.dp(8), c.dp(4))
        background = glassShape(c, cfg.color("color", "#CDBBEC"), cfg.dark(), 98, 22)

        val row = LinearLayout(c).apply { gravity = Gravity.CENTER }
        val keys = listOf(
            Triple("Previous track", android.R.drawable.ic_media_previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS),
            Triple("Play or pause", android.R.drawable.ic_media_play, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
            Triple("Next track", android.R.drawable.ic_media_next, KeyEvent.KEYCODE_MEDIA_NEXT)
        )
        var playBtn: ImageButton? = null
        for ((name, icon, key) in keys) {
            val button = ImageButton(c).apply {
                contentDescription = name
                setImageResource(icon)
                setColorFilter(c.ink(cfg))
                background = glassShape(c, cfg.color("color", "#CDBBEC"), cfg.dark(), 70, 22)
                setOnClickListener {
                    MusicMonitor.dispatchTransport(context, key)
                    if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                        postDelayed({ syncUi(lastState) }, 220)
                    }
                }
            }
            if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) playBtn = button
            row.addView(button, LayoutParams(c.dp(46), c.dp(44)).apply { setMargins(c.dp(3), 0, c.dp(3), 0) })
        }
        playPauseButton = requireNotNull(playBtn)
        addView(row, LayoutParams(-1, -2))

        if (showStatus) {
            statusLabel = TextView(c).apply {
                textSize = 11f
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(c.ink(cfg))
                alpha = 0.85f
                setPadding(c.dp(4), c.dp(2), c.dp(4), 0)
            }.also { addView(it, LayoutParams(-1, -2)) }
        }
        syncUi(lastState)
    }

    private fun syncUi(state: MusicState) {
        val playing = state.dancing || audio.isMusicActive
        playPauseButton.setImageResource(
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
        statusLabel?.text = when {
            state.dancing -> state.status
            audio.isMusicActive -> "Playing · device audio"
            else -> state.status
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        MusicMonitor.watch(context, musicObserver)
    }

    override fun onDetachedFromWindow() {
        MusicMonitor.leave(musicObserver)
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) touched(e.downTime)
        return super.dispatchTouchEvent(e)
    }
}
