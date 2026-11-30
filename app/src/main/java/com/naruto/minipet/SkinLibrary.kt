package com.naruto.minipet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.LruCache
import java.util.WeakHashMap

internal object SkinLibrary {
    private val clips = object : LruCache<String, List<Bitmap>>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: List<Bitmap>) = value.sumOf { it.allocationByteCount }
    }
    private val extents = WeakHashMap<Bitmap, Rect>()

    fun clearCache() {
        clips.evictAll()
        extents.clear()
    }

    fun dance(c: Context, style: CharacterStyle): List<Bitmap> {
        CustomSheetStore.loadFrames(c, style, SheetKind.DANCE)?.let { custom ->
            return if (custom.size >= 6) custom.take(6) else List(6) { custom[it % custom.size] }
        }
        val path = "dance/${style.asset}.png"
        return clips.get(path) ?: runCatching {
            c.assets.open(path).use {
                val atlas = BitmapFactory.decodeStream(it)
                val size = atlas.height
                require(atlas.width == 6 * size)
                List(6) { i -> Bitmap.createBitmap(atlas, i * size, 0, size, size) }
                    .also { frames -> atlas.recycle(); clips.put(path, frames) }
            }
        }.getOrElse {
            proceduralFrames(style, isDance = true).also { clips.put(path, it) }
        }
    }

    fun frames(c: Context, style: CharacterStyle, pose: Pose): List<Bitmap> {
        CustomSheetStore.loadFrames(c, style, SheetKind.ROAM)?.let { custom ->
            val n = custom.size
            return when (n) {
                1 -> List(6) { custom[0] }
                5 -> cycleFivePoses(c, style, custom, pose, "custom/${style.asset}")
                else -> when (pose) {
                    Pose.IDLE, Pose.REST, Pose.SITTING, Pose.SLEEP -> List(6) { custom[0] }
                    Pose.WAVE, Pose.HAPPY -> List(6) { custom[minOf(it % 2, n - 1)] }
                    else -> List(6) { custom[it % n] }
                }
            }
        }
        if (style == CharacterStyle.HINATA) {
            val path = "reference/${pose.folder}"
            clips.get(path)?.let { return it }
            return runCatching {
                List(6) { i -> c.assets.open("$path/0$i.png").use(BitmapFactory::decodeStream) }
                    .also { clips.put(path, it) }
            }.getOrElse {
                proceduralFrames(style, isDance = false).also { clips.put(path, it) }
            }
        }
        val path = "roster/${style.asset}.png"
        val poses = clips.get(path) ?: runCatching {
            c.assets.open(path).use { input ->
                val sheet = BitmapFactory.decodeStream(input)
                val side = sheet.height
                require(sheet.width == 5 * side)
                List(5) { Bitmap.createBitmap(sheet, it * side, 0, side, side) }
                    .also { sheet.recycle(); clips.put(path, it) }
            }
        }.getOrElse {
            proceduralFrames(style, isDance = false).take(5).also { clips.put(path, it) }
        }
        return cycleFivePoses(c, style, poses, pose, path)
    }

    internal fun proceduralFrames(style: CharacterStyle, isDance: Boolean): List<Bitmap> {
        val size = 160
        return List(6) { frame ->
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val bounce = if (isDance) kotlin.math.sin(frame * Math.PI / 3.0).toFloat() * 10f else (frame % 2) * 3f
            val tilt = if (isDance) kotlin.math.cos(frame * Math.PI / 3.0).toFloat() * 8f else 0f
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.parseColor(style.accentHex) }
            val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xff1e2436.toInt()
                this.style = Paint.Style.STROKE
                strokeWidth = 5f
            }
            val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xffffe5d4.toInt() }
            val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff1e2436.toInt() }

            canvas.save()
            canvas.translate(size / 2f, size * 0.56f - bounce)
            canvas.rotate(tilt)

            // Body
            canvas.drawRoundRect(-28f, 8f, 28f, 54f, 18f, 18f, bodyPaint)
            canvas.drawRoundRect(-28f, 8f, 28f, 54f, 18f, 18f, outlinePaint)

            // Head
            canvas.drawCircle(0f, -18f, 34f, facePaint)
            canvas.drawCircle(0f, -18f, 34f, outlinePaint)

            // Hair / headband accent
            canvas.drawArc(-35f, -53f, 35f, 17f, 185f, 170f, true, bodyPaint)
            canvas.drawArc(-35f, -53f, 35f, 17f, 185f, 170f, false, outlinePaint)

            // Eyes (blink on frame 3)
            if (frame == 3) {
                canvas.drawLine(-16f, -16f, -6f, -16f, outlinePaint)
                canvas.drawLine(6f, -16f, 16f, -16f, outlinePaint)
            } else {
                canvas.drawCircle(-11f, -16f, 4f, eyePaint)
                canvas.drawCircle(11f, -16f, 4f, eyePaint)
            }
            canvas.restore()
            bmp
        }
    }

    private fun cycleFivePoses(
        c: Context,
        style: CharacterStyle,
        poses: List<Bitmap>,
        pose: Pose,
        cacheKey: String
    ): List<Bitmap> {
        if (pose == Pose.BLINK && style != CharacterStyle.GOJO && !CustomSheetStore.hasCustom(c, style, SheetKind.ROAM)) {
            val key = "$cacheKey/blink"
            clips.get(key)?.let { return it }
            val neutral = poses.first()
            val shut = closedEyes(style, neutral)
            return listOf(neutral, neutral, shut, shut, neutral, neutral).also { clips.put(key, it) }
        }
        // Blend 5-frame roster sheets with 6-frame dance keyframes so locomotion & idle poses flow smoothly.
        val d = runCatching { dance(c, style) }.getOrNull()
        val cycle = when (pose) {
            Pose.WALK, Pose.DESTINATION -> listOf(poses[1], poses[0], poses[2], poses[1], poses[0], poses[2])
            Pose.RUN -> listOf(poses[1], poses[2], poses[2], poses[1], poses[2], poses[1])
            Pose.CLIMB -> listOf(poses[1], poses[2], poses[1], poses[2], poses[1], poses[0])
            Pose.DESCEND -> listOf(poses[2], poses[1], poses[0], poses[2], poses[1], poses[4])
            Pose.JUMP -> if (d != null) listOf(d[0], poses[2], d[3], d[3], poses[2], d[3]) else listOf(poses[0], poses[2], poses[1], poses[2], poses[1], poses[0])
            Pose.FALL -> if (d != null) listOf(d[3], poses[2], d[3], poses[1], d[3], poses[2]) else listOf(poses[2], poses[1], poses[2], poses[0], poses[2], poses[1])
            Pose.PICKED -> if (d != null) List(6) { d[3] } else listOf(poses[2], poses[1], poses[2], poses[0], poses[2], poses[1])
            Pose.LAND -> if (d != null) listOf(d[0], poses[4], poses[0], poses[0], poses[0], poses[0]) else listOf(poses[4], poses[1], poses[0], poses[0], poses[0], poses[0])
            Pose.SITTING -> List(6) { poses[4] }
            Pose.REST -> listOf(poses[4], poses[4], poses[4], poses[0], poses[4], poses[4])
            Pose.SLEEP -> List(6) { poses[4] }
            Pose.WAVE, Pose.HAPPY -> if (d != null) listOf(poses[0], poses[3], d[5], poses[3], d[5], poses[0]) else listOf(poses[0], poses[3], poses[2], poses[3], poses[3], poses[0])
            else -> List(6) { poses[0] }
        }
        return cycle
    }

    // Eye centers in the 176 px standing pose. Ino's fringe covers one eye.
    private fun closedEyes(style: CharacterStyle, image: Bitmap): Bitmap {
        val points = when (style) {
            CharacterStyle.ALYA -> intArrayOf(73, 77, 101, 77)
            CharacterStyle.AYANOKOJI -> intArrayOf(72, 71, 103, 71)
            CharacterStyle.EDWARD -> intArrayOf(70, 72, 98, 71)
            CharacterStyle.EREN -> intArrayOf(60, 69, 91, 69)
            CharacterStyle.INO -> intArrayOf(94, 71)
            CharacterStyle.LEVI -> intArrayOf(73, 68, 102, 68)
            CharacterStyle.MIKASA -> intArrayOf(73, 68, 102, 68)
            CharacterStyle.NARUTO -> intArrayOf(74, 72, 102, 72)
            CharacterStyle.SAKURA -> intArrayOf(73, 66, 101, 66)
            CharacterStyle.SASUKE -> intArrayOf(65, 73, 94, 72)
            CharacterStyle.SHIKAMARU -> intArrayOf(74, 77, 100, 77)
            CharacterStyle.SUKUNA -> intArrayOf(73, 72, 101, 72)
            CharacterStyle.YUJI -> intArrayOf(71, 74, 100, 74)
            else -> return image
        }
        val blink = image.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(blink)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in points.indices step 2) {
            val px = points[i]
            val py = points[i + 1]
            if (px !in 0 until blink.width || (py + 8) !in 0 until blink.height) continue
            val x = px.toFloat()
            val y = py.toFloat()
            paint.style = Paint.Style.FILL
            paint.color = image.getPixel(px, py + 8)
            canvas.drawOval(x - 7.4f, y - 6.6f, x + 7.4f, y + 6f, paint)
            paint.color = 0xff59404a.toInt()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.35f
            canvas.drawArc(x - 6f, y - 3f, x + 6f, y + 2f, 12f, 156f, false, paint)
        }
        return blink
    }

    fun bounds(b: Bitmap): Rect = extents.getOrPut(b) {
        val w = b.width
        val h = b.height
        val pixels = IntArray(w * h)
        b.getPixels(pixels, 0, w, 0, 0, w, h)
        var l = w
        var r = 0
        var t = h
        var bottom = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                if ((pixels[y * w + x] ushr 24) >= 32) {
                    l = minOf(l, x)
                    r = maxOf(r, x + 1)
                    t = minOf(t, y)
                    bottom = maxOf(bottom, y + 1)
                }
            }
        }
        if (r > l) Rect(l, t, r, bottom) else Rect(0, 0, w, h)
    }
}
