package com.naruto.minipet

import kotlin.math.*

internal enum class Routine(
    val title: String,
    val steps: String,
    val beat: Float,
    val sway: Float,
    val lift: Float,
    val lean: Float
) {
    HINATA("Moonlit sway", "wgwwgshw", .79f, .028f, .018f, 5f),
    MIKASA("Blade step", "skkwsksg", 1.12f, .048f, .034f, 8f),
    ALYA("Ribbon waltz", "wgsgwgsh", .9f, .048f, .025f, 7f),
    SAKURA("Petal punch", "ksghkshh", 1.08f, .035f, .065f, 9f),
    INO("Flower turn", "gwshgwgw", 1f, .067f, .030f, 11f),
    NARUTO("Shinobi bounce", "hkhshkkh", 1.25f, .055f, .093f, 12f),
    LEVI("Precision shuffle", "sksksggk", 1.24f, .063f, .023f, 6f),
    EREN("Forward stomp", "kshkkhgs", 1.11f, .037f, .064f, 13f),
    SASUKE("Shadow glide", "sskgsswg", .96f, .081f, .019f, 7f),
    SHIKAMARU("Cloud drift", "ggwggsgw", .65f, .026f, .012f, 4f),
    AYANOKOJI("Quiet two-step", "sgsgsswg", .84f, .042f, .016f, 3f),
    GOJO("Infinity swing", "whsgkhgw", 1.05f, .088f, .050f, 14f),
    SUKUNA("Crimson strut", "kkgskwks", 1.02f, .052f, .043f, 15f),
    YUJI("Tiger hop", "hskhhwkh", 1.18f, .065f, .084f, 10f),
    EDWARD("Alchemy shuffle", "kswhskhg", 1.14f, .066f, .057f, 12f)
}

internal data class DanceFrame(
    val pose: Pose,
    val index: Int,
    val x: Float,
    val y: Float,
    val angle: Float,
    val squash: Float
)

internal fun Routine.frame(time: Long, speed: Float, intensity: Float, style: String): DanceFrame {
    val beats = time / 480.0 * beat * speed
    val step = steps[beats.toLong().mod(steps.length)]
    val phase = (beats % 1) * Math.PI
    val swing = sin(beats * Math.PI).toFloat()
    val pulse = sin(phase).toFloat()
    val strength = intensity * when (style) {
        "Soft" -> .68f
        "Expressive" -> 1.18f
        else -> 1f
    }
    val pose = when (step) {
        'k' -> Pose.RUN
        'h' -> Pose.HAPPY
        'w' -> Pose.WAVE
        's' -> Pose.WALK
        else -> Pose.IDLE
    }
    return DanceFrame(
        pose = pose,
        index = (beats * 3).toLong().mod(6),
        x = swing * sway * strength,
        y = -pulse * lift * (if (step == 'h') 1.35f else .8f) * strength,
        angle = swing * lean * strength,
        squash = cos(phase * 2).toFloat() * .026f * strength
    )
}

internal enum class Player(val title: String, val packages: Set<String>) {
    YTM("YouTube Music", setOf("com.google.android.apps.youtube.music")),
    YOUTUBE("YouTube", setOf("com.google.android.youtube")),
    AMAZON("Amazon / Prime Music", setOf("com.amazon.mp3", "com.amazon.music")),
    LOCAL(
        "Phone music player",
        setOf(
            "com.android.bbkmusic",
            "com.vivo.musicmixcard",
            "com.google.android.music",
            "com.sec.android.app.music",
            "com.miui.player"
        )
    )
}

internal fun canDance(known: Player?, identified: Boolean, active: Boolean, allowed: Set<Player>): Boolean =
    active && if (known != null) known in allowed else allowed.size == Player.entries.size
