package com.naruto.minipet

import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.widget.*
import org.json.JSONObject

internal val icons = mapOf(
    "home" to R.drawable.ic_home,
    "music" to R.drawable.ic_music,
    "cpu" to R.drawable.ic_cpu,
    "torch" to R.drawable.ic_torch,
    "wifi" to R.drawable.ic_wifi,
    "data" to R.drawable.ic_data,
    "bluetooth" to R.drawable.ic_bluetooth,
    "volume" to R.drawable.ic_volume,
    "brightness" to R.drawable.ic_brightness,
    "system" to R.drawable.ic_system,
    "walk" to R.drawable.ic_walk,
    "hide" to R.drawable.ic_hide,
    "app" to R.drawable.ic_app,
    "star" to R.drawable.ic_star,
    "heart" to R.drawable.ic_heart,
    "moon" to R.drawable.ic_moon,
    "chat" to R.drawable.ic_chat,
    "sparkle" to R.drawable.ic_sparkle,
    "sheet" to R.drawable.ic_sheet,
    "key" to R.drawable.ic_key,
    "speaker" to R.drawable.ic_speaker
)

internal fun glassShape(
    context: Context,
    tint: Int,
    dark: Boolean,
    opacity: Int,
    radius: Int,
    strokeColor: Int? = null,
    strokeWidthDp: Int = 1
): Drawable {
    fun mix(color: Int, fraction: Float): Int {
        fun channel(x: Int, y: Int) = (x * (1 - fraction) + y * fraction).toInt()
        return Color.argb(
            opacity * 255 / 100,
            channel(Color.red(tint), Color.red(color)),
            channel(Color.green(tint), Color.green(color)),
            channel(Color.blue(tint), Color.blue(color))
        )
    }
    val corner = context.dp(radius).toFloat()
    val shades = if (dark) {
        intArrayOf(mix(Color.BLACK, .50f), mix(Color.BLACK, .72f), mix(Color.BLACK, .62f))
    } else {
        intArrayOf(mix(Color.WHITE, .90f), mix(Color.WHITE, .58f), mix(Color.WHITE, .32f))
    }
    val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, shades).apply {
        cornerRadius = corner
        setStroke(context.dp(strokeWidthDp), strokeColor ?: if (dark) 0x78FFFFFF else 0xE6FFFFFF.toInt())
    }
    val sheen = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        if (dark) intArrayOf(0x2AFFFFFF, 0x06FFFFFF, 0x00000000)
        else intArrayOf(0x66FFFFFF, 0x16FFFFFF, 0x00FFFFFF)
    ).apply {
        cornerRadius = (corner - context.dp(1)).coerceAtLeast(0f)
    }
    val rim = GradientDrawable().apply {
        cornerRadius = (corner - context.dp(1)).coerceAtLeast(0f)
        setColor(Color.TRANSPARENT)
        setStroke(context.dp(1), if (dark) 0x26FFFFFF else 0x55FFFFFF)
    }
    return LayerDrawable(arrayOf(base, sheen, rim)).apply {
        val inset = context.dp(1)
        setLayerInset(1, inset, inset, inset, inset)
        setLayerInset(2, inset, inset, inset, inset)
    }
}

internal fun iconView(c: Context, item: JSONObject, config: PetConfig) = ImageView(c).apply {
    val action = item.optString("action")
    val custom = PetConfig.decodeIcon(item.optString("image"))
    val real = if (action == "app" && !item.has("icon")) runCatching {
        c.packageManager.getActivityIcon(requireNotNull(ComponentName.unflattenFromString(item.getString("component"))))
    }.getOrNull() else null
    when {
        custom != null -> setImageBitmap(custom)
        real != null -> setImageDrawable(real)
        else -> {
            setImageResource(icons[item.optString("icon", action)] ?: R.drawable.ic_app)
            val accent = config.str("pack", "Ink") == "Candy"
            val colors = listOf(0xff91466e.toInt(), 0xff526aaa.toInt(), 0xff37796f.toInt())
            setColorFilter(
                if (config.dark()) Color.WHITE
                else if (accent) colors[(action.hashCode() and Int.MAX_VALUE) % 3]
                else 0xff433953.toInt()
            )
            if (accent) background = glassShape(c, config.color("color", "#CDBBEC"), config.dark(), 85, 8)
        }
    }
}

internal fun glassButton(c: Context, item: JSONObject, config: PetConfig): LinearLayout {
    val dark = config.dark()
    val tint = runCatching { Color.parseColor(item.getString("color")) }
        .getOrElse { config.color("color", "#CDBBEC") }
    return LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = glassShape(c, tint, dark, config.int("opacity", 93, 55..100), 60)
        elevation = c.dp(4).toFloat()
        val diameter = config.int("buttonSize", 62, 48..78)
        val btnPx = c.dp(diameter)
        val innerPad = (btnPx * 0.06f).toInt().coerceIn(c.dp(2), c.dp(5))
        setPadding(innerPad, innerPad / 2, innerPad, innerPad / 2)
        clipToOutline = true
        val maxIconDp = (diameter * 40 / 100).coerceAtLeast(16)
        val size = c.dp(item.optInt("size", config.int("iconSize", 24, 16..32)).coerceIn(14, maxIconDp))
        addView(iconView(c, item, config), size, size)
        val minTextPx = (btnPx * 0.10f).toInt().coerceAtLeast(8)
        val maxTextPx = (btnPx * 0.18f).toInt().coerceAtLeast(minTextPx + 2)
        addView(
            TextView(c).apply {
                text = compactLabel(item.optString("label"))
                gravity = Gravity.CENTER
                includeFontPadding = false
                setSingleLine()
                setAutoSizeTextTypeUniformWithConfiguration(
                    minTextPx,
                    maxTextPx,
                    1,
                    android.util.TypedValue.COMPLEX_UNIT_PX
                )
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, 0, 0, 0)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (dark) Color.WHITE else 0xff362f46.toInt())
            },
            (btnPx * 0.78f).toInt().coerceAtLeast(c.dp(24)),
            (btnPx * 0.28f).toInt().coerceAtLeast(c.dp(10))
        )
        contentDescription = item.optString("label")
        isFocusable = true
    }
}

/** Updates a glass button's rim, tint, and icon/label clarity to reflect an active/inactive toggle state. */
internal fun setGlassButtonState(
    view: LinearLayout,
    active: Boolean?,
    config: PetConfig,
    accentTint: Int = config.color("color", "#CDBBEC"),
    labelText: String? = null
) {
    val dark = config.dark()
    val opacity = config.int("opacity", 93, 55..100)
    val icon = view.getChildAt(0) as? ImageView
    val label = view.getChildAt(1) as? TextView
    if (labelText != null) label?.text = labelText
    when (active) {
        true -> {
            val rim = if (dark) 0xEE9EF0FF.toInt() else 0xFF7B5AC8.toInt()
            view.background = glassShape(view.context, accentTint, dark, maxOf(opacity, 95), 60, rim, 2)
            icon?.alpha = 1f
            label?.alpha = 1f
            label?.setTextColor(if (dark) 0xFFFFFFFF.toInt() else 0xFF281E42.toInt())
        }
        false -> {
            val mutedTint = if (dark) 0xFF3A3447.toInt() else 0xFFD9D4E2.toInt()
            val rim = if (dark) 0x38FFFFFF else 0x70FFFFFF
            view.background = glassShape(view.context, mutedTint, dark, (opacity - 12).coerceAtLeast(55), 60, rim, 1)
            icon?.alpha = 0.56f
            label?.alpha = 0.70f
            label?.setTextColor(if (dark) 0xFFCEC7DC.toInt() else 0xFF5D5370.toInt())
        }
        null -> {
            view.background = glassShape(view.context, accentTint, dark, opacity, 60)
            icon?.alpha = 1f
            label?.alpha = 1f
        }
    }
}

internal fun compactLabel(label: String) = when (label) {
    "Flashlight" -> "Light"
    "Brightness" -> "Bright"
    "Bluetooth" -> "BT"
    "Favourite apps" -> "Apps"
    "Android settings" -> "System"
    "Music controller" -> "Music"
    "Do Not Disturb settings" -> "DND"
    "Rotation settings" -> "Rotate"
    "Timeout settings" -> "Display"
    "Battery settings" -> "Battery"
    "Pause / resume" -> "Roam"
    "Walk here" -> "Walk"
    "Switch character" -> "Character"
    else -> label
}
