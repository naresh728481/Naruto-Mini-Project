package com.naruto.minipet

import android.graphics.*
import kotlin.math.*

/** Character-specific 2D Canvas special ability animations rendered during idle breaks (never interrupting dance). */
internal enum class Signature(val title: String, val shade: Int, val motif: String) {
    BYAKUGAN("Byakugan", 0xffd6cfff.toInt(), "eye"),
    PALMS("Gentle Fist", 0xff9adfff.toInt(), "palm"),
    SCARF("Scarf Sweep", 0xffd8586c.toInt(), "ribbon"),
    BLUSH("Shy Russian Blush", 0xffff9ebe.toInt(), "heart"),
    HEAL("Mystical Palm Healing", 0xff6effb4.toInt(), "heal"),
    BLOOM("Flower Flourish", 0xffeb93de.toInt(), "flower"),
    SAGE("Sage Mode", 0xffffaa54.toInt(), "eye"),
    CLOAK("Nine-Tails Chakra", 0xffff9f38.toInt(), "aura"),
    ORB("Rasengan", 0xff6ee6ff.toInt(), "orb"),
    SPIN("Ackerman Spin", 0xff9ee8dc.toInt(), "arc"),
    RESOLVE("Titan Spark", 0xfff7c65a.toInt(), "bolt"),
    SHARINGAN("Sharingan", 0xffff4f62.toInt(), "eye"),
    RINNEGAN("Rinnegan", 0xffc093ff.toInt(), "eye"),
    CHIDORI("Chidori", 0xff8ceaff.toInt(), "bolt"),
    SHADOW("Shadow Possession", 0xff66507a.toInt(), "shadow"),
    STUDY("Tactical Focus", 0xffa7d6f5.toInt(), "focus"),
    INFINITY("Limitless Infinity", 0xff82ccff.toInt(), "infinity"),
    PURPLE("Hollow Purple", 0xffbe7eff.toInt(), "purple"),
    SLASH("Malevolent Slash", 0xffff6a7a.toInt(), "slash"),
    FIST("Divergent Fist", 0xff63c8ff.toInt(), "fist"),
    ALCHEMY("Alchemy Transmutation", 0xff7ae0ff.toInt(), "seal");

    fun draw(c: Canvas, p: Paint, w: Int, h: Int, t: Float) {
        c.save()
        c.scale(w / 100f, h / 100f)
        val pulse = sin(t * PI).toFloat().coerceAtLeast(0f)
        p.color = shade
        p.alpha = (pulse * 240).toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.8f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND

        fun ring(x: Float, y: Float, r: Float) = c.drawCircle(x, y, r, p)
        fun glowStroke(width: Float = 4.2f, alphaScale: Float = 0.35f, draw: () -> Unit) {
            val prevW = p.strokeWidth
            val prevA = p.alpha
            p.strokeWidth = width
            p.alpha = (prevA * alphaScale).toInt().coerceIn(0, 255)
            draw()
            p.strokeWidth = prevW
            p.alpha = prevA
            draw()
        }

        when (motif) {
            "eye" -> {
                for (x in listOf(41f, 59f)) {
                    glowStroke { ring(x, 38f, 2.2f + 2.2f * pulse) }
                    if (this == RINNEGAN) {
                        ring(x, 38f, 1.4f + 1.4f * pulse)
                        ring(x, 38f, 0.7f + 0.7f * pulse)
                    } else if (this == SHARINGAN) {
                        ring(x, 38f, 1.1f + 1.1f * pulse)
                        p.style = Paint.Style.FILL
                        for (k in 0..2) {
                            val a = t * 6.28f + k * 2.094f
                            val r = 1.6f + 1.6f * pulse
                            c.drawCircle(x + r * cos(a), 38f + r * sin(a), 0.75f, p)
                        }
                        p.style = Paint.Style.STROKE
                    } else if (this == BYAKUGAN) {
                        for (k in -1..1) {
                            val sign = if (x < 50f) -1f else 1f
                            c.drawLine(x + sign * 3.5f, 38f + k * 1.8f, x + sign * (7f + 2f * pulse), 38f + k * 3.2f, p)
                        }
                    }
                    if (this == SAGE) {
                        p.style = Paint.Style.FILL
                        c.drawRect(x - 2.6f, 37.3f, x + 2.6f, 38.7f, p)
                        p.style = Paint.Style.STROKE
                    }
                }
            }
            "aura", "infinity" -> {
                for (i in 0..3) {
                    val r = (t + i / 4f) % 1f
                    p.alpha = ((1f - r) * 210 * pulse).toInt().coerceIn(0, 255)
                    c.drawOval(13f - r * 7, 8f - r * 5, 87f + r * 7, 93f + r * 4, p)
                }
            }
            "orb", "palm" -> {
                val x = 74f
                val y = 57f
                p.style = Paint.Style.FILL
                p.alpha = (pulse * 120).toInt()
                c.drawCircle(x, y, 5f + 7f * pulse, p)
                p.style = Paint.Style.STROKE
                p.alpha = (pulse * 245).toInt()
                ring(x, y, 4f + 8f * pulse)
                c.rotate(t * 360f, x, y)
                for (i in 0..2) {
                    c.rotate(60f, x, y)
                    c.drawOval(x - 11f * pulse, y - 4f * pulse, x + 11f * pulse, y + 4f * pulse, p)
                }
            }
            "purple" -> {
                val x = 50f
                val y = 52f
                val merge = (1f - t).coerceAtLeast(0f)
                p.style = Paint.Style.FILL
                p.color = 0xffff5f7d.toInt()
                p.alpha = (merge * 190).toInt()
                c.drawCircle(x - 22f * merge, y, 5f, p)
                p.color = 0xff5ebeff.toInt()
                c.drawCircle(x + 22f * merge, y, 5f, p)
                p.color = shade
                p.alpha = (pulse * 220).toInt()
                c.drawCircle(x, y, 5f + 12f * (1f - merge), p)
                p.style = Paint.Style.STROKE
                ring(x, y, 8f + 15f * pulse)
            }
            "heal" -> {
                for (i in 0..5) {
                    val y = 66f - 28f * ((t + i * .19f) % 1f)
                    val x = 52f + i * 5.2f
                    c.drawLine(x - 2.3f, y, x + 2.3f, y, p)
                    c.drawLine(x, y - 2.3f, x, y + 2.3f, p)
                }
            }
            "heart", "flower" -> {
                for (i in 0..4) {
                    val x = 22f + i * 13f
                    val y = 40f - 22f * ((t + i * .22f) % 1f)
                    if (motif == "flower") {
                        for (j in 0..4) {
                            val a = j * PI / 2.5
                            ring(x + 2.2f * cos(a).toFloat(), y + 2.2f * sin(a).toFloat(), 1.6f)
                        }
                    } else {
                        val path = Path().apply {
                            moveTo(x, y + 3f)
                            cubicTo(x - 9f, y - 2f, x - 3f, y - 7f, x, y - 3f)
                            cubicTo(x + 4f, y - 7f, x + 8f, y - 2f, x, y + 3f)
                        }
                        c.drawPath(path, p)
                    }
                }
            }
            "bolt" -> {
                for (i in 0..4) {
                    c.save()
                    c.rotate(i * 72f + t * 55f, 70f, 57f)
                    val path = Path().apply {
                        moveTo(70f, 57f)
                        lineTo(76f, 50f)
                        lineTo(73f, 49f)
                        lineTo(84f, 41f)
                    }
                    c.drawPath(path, p)
                    c.restore()
                }
            }
            "slash" -> {
                glowStroke(width = 4.8f) {
                    p.strokeWidth = 2.4f
                    c.drawLine(20f, 25f + 10f * t, 82f, 74f - 10f * t, p)
                    c.drawLine(82f, 24f + 10f * t, 20f, 75f - 10f * t, p)
                }
            }
            "fist" -> {
                val x = 72f
                val y = 56f
                ring(x, y, 5f + 11f * pulse)
                p.color = 0xff1f1926.toInt()
                p.strokeWidth = 2.4f
                ring(x, y, 3f + 7f * ((t * 1.4f) % 1f))
            }
            "shadow" -> {
                p.strokeWidth = 3.2f
                val path = Path().apply {
                    moveTo(49f, 90f)
                    cubicTo(4f, 90f, 84f, 78f, 90f - 14f * t, 70f)
                }
                c.drawPath(path, p)
            }
            "focus" -> {
                val x = 68f
                val y = 32f
                c.drawLine(x - 6f * pulse, y, x + 6f * pulse, y, p)
                c.drawLine(x, y - 6f * pulse, x, y + 6f * pulse, p)
                ring(x, y, 4.5f * pulse)
            }
            "seal" -> {
                val x = 50f
                val y = 63f
                glowStroke { ring(x, y, 19f * pulse) }
                c.rotate(90f * t, x, y)
                repeat(2) {
                    val path = Path().apply {
                        moveTo(x, y - 18f * pulse)
                        lineTo(x + 15.5f * pulse, y + 9f * pulse)
                        lineTo(x - 15.5f * pulse, y + 9f * pulse)
                        close()
                    }
                    c.drawPath(path, p)
                    c.rotate(180f, x, y)
                }
            }
            else -> {
                for (i in 0..2) {
                    c.drawArc(12f, 24f + i * 5, 90f, 76f + i * 4, t * 260f + i * 28f, 88f + pulse * 40f, false, p)
                }
            }
        }
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        p.alpha = 255
        c.restore()
    }

    companion object {
        fun forStyle(s: CharacterStyle) = when (s) {
            CharacterStyle.HINATA -> listOf(BYAKUGAN, PALMS)
            CharacterStyle.MIKASA -> listOf(SCARF, SPIN)
            CharacterStyle.ALYA -> listOf(BLUSH)
            CharacterStyle.SAKURA -> listOf(HEAL)
            CharacterStyle.INO -> listOf(BLOOM)
            CharacterStyle.NARUTO -> listOf(ORB, SAGE, CLOAK)
            CharacterStyle.LEVI -> listOf(SPIN)
            CharacterStyle.EREN -> listOf(RESOLVE)
            CharacterStyle.SASUKE -> listOf(CHIDORI, SHARINGAN, RINNEGAN)
            CharacterStyle.SHIKAMARU -> listOf(SHADOW)
            CharacterStyle.AYANOKOJI -> listOf(STUDY)
            CharacterStyle.GOJO -> listOf(INFINITY, PURPLE)
            CharacterStyle.SUKUNA -> listOf(SLASH)
            CharacterStyle.YUJI -> listOf(FIST)
            CharacterStyle.EDWARD -> listOf(ALCHEMY)
        }
    }
}
