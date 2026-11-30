package com.naruto.minipet

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.*
import android.provider.Settings
import android.util.Log
import android.view.*
import android.widget.Toast

class PetService : Service() {
    companion object {
        internal var petOverlay: PetOverlay? = null
            private set
        var running = false
            private set
        var onStateChanged: (() -> Unit)? = null
        private const val CHANNEL = "floating_pet"
        private const val STOP = "com.naruto.minipet.STOP"
    }

    private var overlay: PetOverlay? = null
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            overlay?.setAwake(intent.action == Intent.ACTION_SCREEN_ON)
        }
    }
    private val main = Handler(Looper.getMainLooper())
    private val access = AppOpsManager.OnOpChangedListener { _, _ ->
        main.post {
            if (!Settings.canDrawOverlays(this)) stopSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        requireNotNull(getSystemService(NotificationManager::class.java)).createNotificationChannel(
            NotificationChannel(CHANNEL, "Naruto Floating Pet", NotificationManager.IMPORTANCE_LOW)
        )
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(screen, filter)
        requireNotNull(getSystemService(AppOpsManager::class.java)).startWatchingMode(
            AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, access
        )
    }

    private fun notification(): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = Intent(this, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, PetService::class.java).setAction(STOP), flags
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_app)
            .setContentTitle("Naruto Mini Pet")
            .setContentText("Floating pet active. Tap for controls, double tap for AI chat.")
            .setContentIntent(PendingIntent.getActivity(this, 1, open, flags))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop pet", stop).build())
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val note = notification()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(1, note)
            }
            check(Settings.canDrawOverlays(this)) { "Overlay access required" }
            if (overlay == null) {
                val base = if (Build.VERSION.SDK_INT >= 30) {
                    val display = requireNotNull(getSystemService(DisplayManager::class.java))
                        .getDisplay(Display.DEFAULT_DISPLAY)
                    createDisplayContext(requireNotNull(display)).createWindowContext(
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null
                    )
                } else this
                val themed = ContextThemeWrapper(base, android.R.style.Theme_Material_Light)
                val windows = PetOverlay(themed) { stopSelf() }
                overlay = windows
                windows.show()
                petOverlay = windows
                windows.setAwake(requireNotNull(getSystemService(PowerManager::class.java)).isInteractive)
                running = true
                onStateChanged?.invoke()
            }
        } catch (e: Exception) {
            Log.e("NarutoPet", "Could not start floating pet", e)
            Toast.makeText(this, "Pet could not start. Check overlay access.", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        overlay?.resize()
    }

    override fun onDestroy() {
        requireNotNull(getSystemService(AppOpsManager::class.java)).stopWatchingMode(access)
        main.removeCallbacksAndMessages(null)
        unregisterReceiver(screen)
        petOverlay = null
        overlay?.close()
        overlay = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        running = false
        onStateChanged?.invoke()
        super.onDestroy()
    }

    override fun dump(fd: java.io.FileDescriptor, writer: java.io.PrintWriter, args: Array<out String>) {
        super.dump(fd, writer, args)
        writer.println(overlay?.describeState() ?: "Pet stopped")
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
