package com.naruto.minipet

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject

internal class Controls(private val context: Context, private val changed: (String) -> Unit = {}) {
    private val camera = context.getSystemService(CameraManager::class.java)
    private val torches = mutableMapOf<String, Boolean>()
    private val unavailableTorches = mutableSetOf<String>()
    private val flashCameraIds: List<String> by lazy {
        val manager = camera ?: return@lazy emptyList()
        runCatching {
            manager.cameraIdList.mapNotNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                if (chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                    val rank = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                        CameraCharacteristics.LENS_FACING_BACK -> 0
                        CameraCharacteristics.LENS_FACING_FRONT -> 1
                        else -> 2
                    }
                    rank to id
                } else {
                    null
                }
            }.sortedBy { it.first }.map { it.second }
        }.getOrDefault(emptyList())
    }

    private fun activeFlashId(): String? =
        flashCameraIds.firstOrNull { it !in unavailableTorches } ?: flashCameraIds.firstOrNull()

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            unavailableTorches.remove(cameraId)
            torches[cameraId] = enabled
            changed(state("torch") ?: "Unavailable")
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            unavailableTorches.add(cameraId)
            torches.remove(cameraId)
            changed(state("torch") ?: "Unavailable")
        }
    }

    init {
        camera?.registerTorchCallback(callback, Handler(Looper.getMainLooper()))
    }

    fun close() {
        camera?.unregisterTorchCallback(callback)
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun state(id: String): String? = runCatching {
        when (id) {
            "torch" -> {
                val flash = activeFlashId() ?: return@runCatching "Unavailable"
                if (flash in unavailableTorches) "Unavailable"
                else if (torches[flash] == true) "On"
                else "Off"
            }
            "wifi" -> if (context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled == true) "On" else "Off"
            "bluetooth" -> {
                if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) null
                else context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.let { if (it.isEnabled) "On" else "Off" }
            }
            "data" -> {
                val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching null
                val caps = cm.getNetworkCapabilities(cm.activeNetwork)
                when {
                    caps == null -> "Off"
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> "On"
                    else -> "Off"
                }
            }
            else -> null
        }
    }.getOrNull()

    private fun startWithFallback(primary: Intent, fallback: Intent? = null) {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK
        try {
            context.startActivity(primary.addFlags(flags))
        } catch (e: ActivityNotFoundException) {
            if (fallback != null) context.startActivity(fallback.addFlags(flags)) else throw e
        }
    }

    fun run(item: JSONObject) {
        try {
            val panel = Build.VERSION.SDK_INT >= 29
            var fallback: Intent? = null
            val intent = when (item.optString("action")) {
                "studio" -> Intent(context, MainActivity::class.java)
                    .putExtra("tab", "Settings")
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                "wifi" -> {
                    if (panel) fallback = Intent(Settings.ACTION_WIFI_SETTINGS)
                    Intent(if (panel) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
                }
                "data" -> {
                    if (panel) fallback = Intent(Settings.ACTION_WIRELESS_SETTINGS)
                    Intent(if (panel) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS)
                }
                "bluetooth", "volume", "brightness", "favourites", "all" ->
                    Intent(context, QuickActivity::class.java)
                        .putExtra("page", item.optString("action"))
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                "dnd" -> {
                    if (Build.VERSION.SDK_INT >= 30) fallback = Intent(Settings.ACTION_SOUND_SETTINGS)
                    Intent(if (Build.VERSION.SDK_INT >= 30) Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS else Settings.ACTION_SOUND_SETTINGS)
                }
                "timeout", "rotation" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
                "battery" -> {
                    fallback = Intent(Settings.ACTION_SETTINGS)
                    Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
                }
                "petSize", "speed" -> Intent(context, StudioActivity::class.java)
                    .putExtra("section", if (item.optString("action") == "speed") "Movement" else "Appearance")
                "system" -> Intent(Settings.ACTION_SETTINGS)
                "app" -> {
                    val cn = ComponentName.unflattenFromString(item.getString("component"))
                    requireNotNull(cn)
                    val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(cn.packageName)
                    require(context.packageManager.queryIntentActivities(launch, 0).any {
                        it.activityInfo.name == cn.className && it.activityInfo.packageName == cn.packageName
                    }) { "This app shortcut is no longer available." }
                    Intent.makeMainActivity(cn)
                }
                "torch" -> {
                    val manager = camera ?: error("Flashlight unavailable on this device.")
                    val id = activeFlashId() ?: error("No flashlight found on this device.")
                    val next = torches[id] != true
                    manager.setTorchMode(id, next)
                    unavailableTorches.remove(id)
                    torches[id] = next
                    changed(state("torch") ?: if (next) "On" else "Off")
                    return
                }
                else -> return
            }
            startWithFallback(intent, fallback)
        } catch (e: CameraAccessException) {
            val message = when (e.reason) {
                CameraAccessException.CAMERA_IN_USE,
                CameraAccessException.MAX_CAMERAS_IN_USE -> "Flashlight unavailable: camera is in use."
                CameraAccessException.CAMERA_DISABLED -> "Flashlight is disabled by device policy."
                else -> "Flashlight hardware unavailable."
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(
                context,
                if (e is IllegalStateException || e is IllegalArgumentException) e.message else "Control unavailable on this device.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
