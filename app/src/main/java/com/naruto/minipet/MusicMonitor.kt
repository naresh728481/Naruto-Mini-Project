package com.naruto.minipet

import android.app.NotificationManager
import android.content.*
import android.media.*
import android.media.session.*
import android.os.*
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.KeyEvent

class MusicSessionAccess : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        MusicMonitor.accessChanged()
    }

    override fun onListenerDisconnected() {
        MusicMonitor.accessChanged()
        super.onListenerDisconnected()
    }
}

internal data class MusicState(
    val dancing: Boolean = false,
    val status: String = "Waiting for playback",
    val beatTempo: Float = 1f
)

internal fun clampBeatTempo(playbackSpeed: Float?): Float {
    if (playbackSpeed == null || playbackSpeed.isNaN() || playbackSpeed <= 0f) return 1f
    return playbackSpeed.coerceIn(0.75f, 1.35f)
}

/** One main-thread monitor shared by visible pet surfaces. No tracks, notification contents or audio are collected. */
internal object MusicMonitor {
    private val handler = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private val observers = linkedSetOf<(MusicState) -> Unit>()
    private lateinit var config: PetConfig
    private lateinit var audio: AudioManager
    private lateinit var sessions: MediaSessionManager
    private var listening = false
    private var identified = false
    private var controllers = emptyList<MediaController>()
    private var state = MusicState()
    private var defaultPlayer: String? = null
    private val settled = Runnable { refresh() }

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
            refresh()
            handler.removeCallbacks(settled)
            handler.postDelayed(settled, 350)
        }
    }

    private val changes = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            refresh()
        }

        override fun onSessionDestroyed() {
            accessChanged()
        }
    }

    private val listChanged = MediaSessionManager.OnActiveSessionsChangedListener {
        setControllers(it.orEmpty())
        refresh()
    }

    private val fallback = object : Runnable {
        override fun run() {
            if (app != null && !identified) {
                refresh()
                handler.postDelayed(this, if (config.on("danceEconomy", false)) 6000 else 1800)
            }
        }
    }

    private val preferences = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        app?.let {
            if (key == "profile") {
                val wasEnabled = config.on("dance")
                config = PetConfig(it)
                if (wasEnabled != config.on("dance")) bind() else refresh()
            }
        }
    }

    fun watch(c: Context, observer: (MusicState) -> Unit) {
        if (!observers.add(observer)) return
        if (app == null) {
            app = c.applicationContext
            config = PetConfig(c)
            audio = requireNotNull(c.getSystemService(AudioManager::class.java))
            sessions = requireNotNull(c.getSystemService(MediaSessionManager::class.java))
            c.getSharedPreferences(PetConfig.PREFS_NAME, 0).registerOnSharedPreferenceChangeListener(preferences)
            bind()
        }
        observer(state)
    }

    fun leave(observer: (MusicState) -> Unit) {
        observers.remove(observer)
        if (observers.isNotEmpty()) return
        val c = app ?: return
        c.getSharedPreferences(PetConfig.PREFS_NAME, 0).unregisterOnSharedPreferenceChangeListener(preferences)
        unbind()
        app = null
        state = MusicState()
    }

    fun accessChanged() {
        handler.post { if (app != null) bind() }
    }

    private fun unbind() {
        handler.removeCallbacks(settled)
        handler.removeCallbacks(fallback)
        if (listening) {
            audio.unregisterAudioPlaybackCallback(playback)
            listening = false
        }
        if (identified) runCatching { sessions.removeOnActiveSessionsChangedListener(listChanged) }
        identified = false
        setControllers(emptyList())
    }

    private fun hasNotificationAccess(c: Context, component: ComponentName = ComponentName(c, MusicSessionAccess::class.java)): Boolean =
        if (Build.VERSION.SDK_INT >= 27) {
            requireNotNull(c.getSystemService(NotificationManager::class.java))
                .isNotificationListenerAccessGranted(component)
        } else {
            Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners")
                .orEmpty().split(':').contains(component.flattenToString())
        }

    fun dispatchTransport(c: Context, keyCode: Int): Boolean {
        val appContext = c.applicationContext
        val component = ComponentName(appContext, MusicSessionAccess::class.java)
        if (hasNotificationAccess(appContext, component)) {
            val activeControllers = controllers.ifEmpty {
                runCatching {
                    appContext.getSystemService(MediaSessionManager::class.java)?.getActiveSessions(component)
                }.getOrNull().orEmpty()
            }
            val target = activeControllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: activeControllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED }
                ?: activeControllers.firstOrNull()
            if (target != null) {
                val tc = target.transportControls
                val handled = when (keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (target.playbackState?.state == PlaybackState.STATE_PLAYING) tc.pause() else tc.play()
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { tc.play(); true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { tc.pause(); true }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> { tc.skipToNext(); true }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { tc.skipToPrevious(); true }
                    else -> false
                }
                if (handled) {
                    if (app != null) handler.postDelayed(settled, 150)
                    return true
                }
            }
        }
        val audioManager = appContext.getSystemService(AudioManager::class.java) ?: return false
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, SystemClock.uptimeMillis(), action, keyCode, 0))
        }
        if (app != null) handler.postDelayed(settled, 200)
        return true
    }

    private fun bind() {
        val c = app ?: return
        unbind()
        if (!config.on("dance")) {
            refresh()
            return
        }
        audio.registerAudioPlaybackCallback(playback, handler)
        listening = true
        defaultPlayer = c.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
            0
        )?.activityInfo?.packageName
        val component = ComponentName(c, MusicSessionAccess::class.java)
        if (hasNotificationAccess(c, component)) {
            try {
                sessions.addOnActiveSessionsChangedListener(listChanged, component, handler)
                identified = true
                setControllers(sessions.getActiveSessions(component))
            } catch (_: SecurityException) {
                unbind()
            }
        }
        if (!identified) handler.post(fallback)
        refresh()
    }

    private fun setControllers(items: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(changes) }
        controllers = items
        controllers.forEach { it.registerCallback(changes, handler) }
    }

    private fun refresh() {
        if (app == null) return
        val allowed = Player.entries.filter { config.on("player_" + it.name) }.toSet()
        val session = controllers.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val matchingController = session.firstOrNull { controller ->
            val player = Player.entries.firstOrNull { controller.packageName in it.packages }
                ?: Player.LOCAL.takeIf { controller.packageName == defaultPlayer }
            player != null && player in allowed
        }
        val known = matchingController?.let { controller ->
            Player.entries.firstOrNull { controller.packageName in it.packages }
                ?: Player.LOCAL.takeIf { controller.packageName == defaultPlayer }
        }

        val attributed = identified && session.isNotEmpty()
        val active = attributed || audio.isMusicActive
        val dance = config.on("dance") && canDance(known, attributed, active, allowed)
        val tempo = if (dance) {
            clampBeatTempo((matchingController ?: session.firstOrNull())?.playbackState?.playbackSpeed)
        } else 1f
        val label = when {
            !config.on("dance") -> "Automatic dance off"
            dance && attributed -> "Playing · ${known?.title ?: "device audio"}"
            dance -> "Playing · device audio"
            !attributed && active && allowed.size < Player.entries.size ->
                if (identified) "Audio active · player filters on" else "App filters need notification access"
            attributed && active -> "Player excluded"
            else -> "Waiting for playback"
        }
        val next = MusicState(dance, label, tempo)
        if (next != state) {
            state = next
            observers.toList().forEach { it(next) }
        }
    }
}
