package com.naruto.minipet

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream

internal val actions = linkedMapOf(
    "character" to "Switch character",
    "music" to "Music controller",
    "torch" to "Flashlight",
    "wifi" to "Wi-Fi",
    "data" to "Internet",
    "bluetooth" to "Bluetooth",
    "volume" to "Volume",
    "brightness" to "Brightness",
    "dnd" to "Do Not Disturb settings",
    "timeout" to "Timeout settings",
    "rotation" to "Rotation settings",
    "battery" to "Battery settings",
    "pause" to "Pause / resume",
    "petSize" to "Pet size",
    "speed" to "Pet speed",
    "favourites" to "Favourite apps",
    "system" to "Android settings",
    "walk" to "Walk here",
    "hide" to "Hide pet"
)

internal val palettes = linkedMapOf(
    "Lavender" to "#CDBBEC",
    "Konoha Peach" to "#F5C6A5",
    "Rose" to "#F3BDCF",
    "Lagoon" to "#98D7DA",
    "Amber" to "#EEC892",
    "Slate" to "#AAB8D0"
)

internal fun Context.dp(n: Int) = (resources.displayMetrics.density * n + .5f).toInt()

internal fun buttonSpec(action: String, label: String) =
    JSONObject().put("action", action).put("label", label)

internal fun InputStream.limited(limit: Int): ByteArray = use { source ->
    val out = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val n = source.read(chunk)
        if (n < 0) break
        require(out.size() + n <= limit) { "File is too large." }
        out.write(chunk, 0, n)
    }
    out.toByteArray()
}

internal class PetConfig(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    var data = JSONObject(prefs.getString("profile", "{}") ?: "{}")
        private set

    init {
        if (deduplicate(data)) save(false)
    }

    fun containsShortcut(item: JSONObject) =
        (0 until buttons.length()).any { identity(buttons.getJSONObject(it)) == identity(item) }

    val buttons: JSONArray
        get() = data.optJSONArray("buttons") ?: JSONArray().apply {
            for (a in listOf("torch", "wifi", "volume", "brightness", "walk")) {
                put(buttonSpec(a, actions.getValue(a)))
            }
            data.put("buttons", this)
        }

    fun int(key: String, fallback: Int, range: IntRange) =
        data.optInt(key, fallback).coerceIn(range)

    fun on(key: String, fallback: Boolean = true) = data.optBoolean(key, fallback)

    fun str(key: String, fallback: String): String {
        val v = data.optString(key, "")
        return if (v.isEmpty()) fallback else v
    }

    fun color(key: String, fallback: String) =
        runCatching { Color.parseColor(str(key, fallback)) }
            .getOrDefault(Color.parseColor(fallback))

    fun put(key: String, value: Any) {
        data.put(key, value)
        save()
    }

    fun save(notifyOverlay: Boolean = true) {
        prefs.edit().putString("profile", data.toString()).apply()
        if (notifyOverlay) PetService.petOverlay?.refresh()
    }

    fun reset() {
        data = JSONObject()
        save()
    }

    val character get() = CharacterStyle.from(str("skin", "Naruto"))

    val cast: List<CharacterStyle>
        get() {
            val extra = data.optJSONArray("stageCast") ?: JSONArray()
            return (listOf(character) + (0 until extra.length()).mapNotNull { i ->
                CharacterStyle.entries.find { it.name == extra.optString(i) }
            }).distinct().take(4)
        }

    val skinName get() = character.label
    val performance get() = PetProfile.from(str("performance", ""))

    fun dark() = when (str("theme", "System")) {
        "Night" -> true
        "Day" -> false
        else -> (context.resources.configuration.uiMode and 48) == 32
    }

    /** Exports non-sensitive studio preferences. Never includes AI API credentials. */
    fun export(): String = JSONObject()
        .put("version", 1)
        .put("app", "Naruto Mini Pet")
        .put(
            "profile",
            JSONObject(data.toString()).apply {
                remove("atlas")
                remove("nvidiaApiKey")
                remove("aiApiKey")
                put("skin", skinName)
            }
        )
        .toString()

    fun restore(raw: String) {
        val envelope = JSONObject(raw)
        require(envelope.getInt("version") == 1)
        val profile = envelope.getJSONObject("profile")
        profile.remove("atlas")
        profile.remove("nvidiaApiKey")
        profile.remove("aiApiKey")
        profile.optJSONArray("buttons")?.let { list ->
            require(list.length() <= 32)
            for (i in 0 until list.length()) {
                val item = list.getJSONObject(i)
                require(item.getString("action") in actions || item.getString("action") == "app")
                require(item.getString("label").length in 1..48)
                if (item.has("image")) require(decodeIcon(item.getString("image")) != null)
            }
        }
        profile.put("skin", CharacterStyle.from(profile.optString("skin")).label)
        deduplicate(profile)
        data = profile
        save()
    }

    companion object {
        const val PREFS_NAME = "naruto_pet_studio"

        private fun identity(item: JSONObject): String {
            val action = item.optString("action")
            if (action != "app") return action
            val raw = item.optString("component")
            return "app/" + (ComponentName.unflattenFromString(raw)?.flattenToString() ?: raw)
        }

        internal fun deduplicate(profile: JSONObject): Boolean {
            val list = profile.optJSONArray("buttons") ?: return false
            val seen = mutableSetOf<String>()
            var i = 0
            var changed = false
            while (i < list.length()) {
                val item = list.optJSONObject(i)
                if (item != null && !seen.add(identity(item))) {
                    list.remove(i)
                    changed = true
                } else {
                    i++
                }
            }
            return changed
        }

        fun decodeIcon(encoded: String): Bitmap? = runCatching {
            if (encoded.isEmpty()) return null
            require(encoded.length <= 160000)
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
            require(info.outWidth in 1..128 && info.outHeight in 1..128)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }
}
