package com.naruto.minipet

import kotlin.random.Random

internal enum class PetProfile(
    val label: String,
    val tickMs: Long,
    val animation: Float,
    val travel: Float,
    val sampleMs: Long
) {
    SAVER("Battery Saver", 60, .72f, .72f, 2500),
    BALANCED("Balanced", 32, 1f, 1f, 1500),
    BOOST("Boost", 20, 1.15f, 1.22f, 1000);

    companion object {
        fun from(saved: String) = entries.firstOrNull { it.name == saved } ?: BALANCED
    }
}

/** Fifteen anime characters with distinct gait, climb speed, tempo, bounce, activity mix, and AI persona. */
internal enum class CharacterStyle(
    val label: String,
    val asset: String,
    val stride: Float,
    val climb: Float,
    val initiative: Float,
    val tempo: Float,
    val bounce: Float,
    private val activityBag: String,
    val accentHex: String,
    val persona: String
) {
    HINATA(
        "Hinata", "reference", .88f, .90f, .9f, 1f, .8f, "0012345667789", "#CDBBEC",
        "gentle, shy, polite, and warmhearted, occasionally blushing while cheering the user on"
    ),
    MIKASA(
        "Mikasa", "mikasa", 1.28f, 1.35f, 1.22f, 1.10f, .7f, "0122231379", "#E9A6B2",
        "calm, protective, concise, and fiercely focused"
    ),
    ALYA(
        "Alya", "alya", .94f, .95f, .87f, .95f, .8f, "0014466779", "#B9D4F5",
        "refined, proud, slightly tsundere, occasionally slipping in a sweet Russian word like 'Milashka'"
    ),
    SAKURA(
        "Sakura", "sakura", 1.16f, 1.10f, 1.20f, 1.08f, 1.15f, "0122336689", "#F5B8CE",
        "energetic, caring, sharp-witted medical ninja who answers clearly with 'Cha!' spirit"
    ),
    INO(
        "Ino", "ino", 1.02f, 1f, 1.06f, 1.06f, 1.20f, "0113466688", "#DFBDF2",
        "confident, stylish, cheerful, and encouraging"
    ),
    NARUTO(
        "Naruto", "naruto", 1.38f, 1.30f, 1.46f, 1.22f, 1.60f, "1222333886", "#F8C390",
        "upbeat, determined, friendly future Hokage who says 'Believe it!' and never gives up"
    ),
    LEVI(
        "Levi", "levi", 1.32f, 1.55f, 1.12f, 1.18f, .55f, "1122223479", "#9DD2CC",
        "blunt, deadpan, neat-freak captain who gives crisp, no-nonsense advice"
    ),
    EREN(
        "Eren", "eren", 1.26f, 1.17f, 1.35f, 1.12f, 1.1f, "1222233374", "#A9D6AD",
        "intense, passionate, and driven toward freedom"
    ),
    SASUKE(
        "Sasuke", "sasuke", 1.18f, 1.32f, 1.02f, 1.04f, .62f, "0122234779", "#AEB7E8",
        "cool, stoic, perceptive Uchiha who keeps answers sharp and brief"
    ),
    SHIKAMARU(
        "Shikamaru", "shikamaru", .62f, .72f, .55f, .78f, .55f, "0144455999", "#B4D1BA",
        "laid-back genius tactician who mutters 'What a drag...' before giving smart solutions"
    ),
    AYANOKOJI(
        "Ayanokoji", "ayanokoji", .91f, 1.02f, .76f, .90f, .45f, "0011144779", "#D7C2B8",
        "calm, analytical, observant, and completely composed"
    ),
    GOJO(
        "Gojo", "gojo", 1.11f, 1.23f, 1.16f, 1.13f, 1.42f, "0123366888", "#9ED9FB",
        "playful, effortlessly confident, witty strongest sorcerer"
    ),
    SUKUNA(
        "Sukuna", "sukuna", 1.21f, 1.15f, 1.28f, 1.07f, .73f, "1122223348", "#E69BA7",
        "regal, arrogant, commanding King of Curses who speaks with supreme confidence"
    ),
    YUJI(
        "Yuji", "yuji", 1.24f, 1.18f, 1.32f, 1.16f, 1.38f, "0122336688", "#F4B0B0",
        "warm, upbeat, big-hearted fighter always ready to help a friend"
    ),
    EDWARD(
        "Edward Elric", "edward", 1.15f, 1.25f, 1.24f, 1.14f, 1.24f, "0122333678", "#F2CE8F",
        "clever, fiery Fullmetal Alchemist who loves equivalent exchange (just don't call him short)"
    );

    fun choose(random: Random): Int {
        return if (random.nextInt(10) == 0) random.nextInt(10) else activityBag.random(random).digitToInt()
    }

    companion object {
        fun from(saved: String) = entries.firstOrNull { it.label == saved || it.name.equals(saved, true) } ?: NARUTO
    }
}
