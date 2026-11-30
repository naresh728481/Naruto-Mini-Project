package com.naruto.minipet

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.SystemClock
import android.util.AtomicFile
import android.view.View
import android.widget.ImageView
import java.io.File
import kotlin.math.*

internal object StageBackdrop {
    val builtIn = listOf(
        "Konoha festival",
        "Concert hall",
        "Moon garden",
        "Sakura dusk",
        "Uchiha night",
        "Chakra dawn"
    )

    private fun file(c: Context) = AtomicFile(File(c.filesDir, "stage-photo.jpg"))
    fun available(c: Context) = file(c).baseFile.isFile

    fun show(view: ImageView, kind: String) {
        if (kind == "Custom photo" && available(view.context)) {
            val image = runCatching { file(view.context).openRead().use(BitmapFactory::decodeStream) }.getOrNull()
            if (image != null) {
                view.setImageBitmap(image)
                return
            }
        }
        when (kind) {
            else -> view.setImageDrawable(ProceduralStageDrawable(kind))
        }
    }

    fun import(c: Context, uri: Uri) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        require(opts.outMimeType in listOf("image/png", "image/jpeg") && opts.outWidth > 0 && opts.outHeight > 0)
        opts.inJustDecodeBounds = false
        opts.inSampleSize = 1
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1800) opts.inSampleSize *= 2
        val image = requireNotNull(c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) })
        try {
            val target = file(c)
            val out = target.startWrite()
            try {
                check(image.compress(Bitmap.CompressFormat.JPEG, 90, out))
                target.finishWrite(out)
            } catch (e: Exception) {
                target.failWrite(out)
                throw e
            }
        } finally {
            image.recycle()
        }
    }
}

/** Rich procedural Canvas backdrop for Sakura dusk, Uchiha night, and Chakra dawn presets. */
private class ProceduralStageDrawable(private val kind: String) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ridge = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())

        val skyColors = when (kind) {
            "Uchiha night" -> intArrayOf(0xFF0C0B1B.toInt(), 0xFF211433.toInt(), 0xFF4B192B.toInt())
            "Chakra dawn" -> intArrayOf(0xFF1B2B4B.toInt(), 0xFF4772A8.toInt(), 0xFFF3BF7A.toInt())
            else -> intArrayOf(0xFF2E1B3A.toInt(), 0xFF7B4874.toInt(), 0xFFE69DB4.toInt())
        }
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.78f, skyColors, null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Celestial body (sun/moon) + atmospheric halo.
        val orbX = when (kind) {
            "Uchiha night" -> w * 0.72f
            "Chakra dawn" -> w * 0.50f
            else -> w * 0.28f
        }
        val orbY = when (kind) {
            "Uchiha night" -> h * 0.27f
            "Chakra dawn" -> h * 0.60f
            else -> h * 0.44f
        }
        val orbR = minOf(w, h) * when (kind) {
            "Uchiha night" -> 0.16f
            "Chakra dawn" -> 0.20f
            else -> 0.14f
        }
        val haloColor = when (kind) {
            "Uchiha night" -> 0x66FF4D6A
            "Chakra dawn" -> 0x77FFE09A
            else -> 0x66FFC6DF
        }
        paint.shader = RadialGradient(orbX, orbY, orbR * 2.6f, haloColor, 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawCircle(orbX, orbY, orbR * 2.6f, paint)
        paint.shader = null

        paint.color = when (kind) {
            "Uchiha night" -> 0xFFE94D65.toInt()
            "Chakra dawn" -> 0xFFFFEAB0.toInt()
            else -> 0xFFFFDFEC.toInt()
        }
        canvas.drawCircle(orbX, orbY, orbR, paint)

        // Distant mountain / roof silhouette ridge.
        ridge.reset()
        ridge.moveTo(0f, h * 0.74f)
        ridge.lineTo(w * 0.16f, h * 0.58f)
        ridge.lineTo(w * 0.34f, h * 0.67f)
        ridge.lineTo(w * 0.55f, h * 0.52f)
        ridge.lineTo(w * 0.76f, h * 0.65f)
        ridge.lineTo(w * 0.90f, h * 0.57f)
        ridge.lineTo(w, h * 0.66f)
        ridge.lineTo(w, h)
        ridge.lineTo(0f, h)
        ridge.close()
        paint.color = when (kind) {
            "Uchiha night" -> 0xCC161024.toInt()
            "Chakra dawn" -> 0xBB2C3D63.toInt()
            else -> 0xCC3B2344.toInt()
        }
        canvas.drawPath(ridge, paint)

        // Stage floor deck with subtle horizon rim highlight.
        val floorTop = h * 0.72f
        val floorColors = when (kind) {
            "Uchiha night" -> intArrayOf(0xFF1D182C.toInt(), 0xFF100C18.toInt())
            "Chakra dawn" -> intArrayOf(0xFF473F66.toInt(), 0xFF28223D.toInt())
            else -> intArrayOf(0xFF4D3254.toInt(), 0xFF281A30.toInt())
        }
        paint.shader = LinearGradient(0f, floorTop, 0f, h, floorColors, null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, floorTop, w, h, paint)
        paint.shader = null

        paint.color = when (kind) {
            "Uchiha night" -> 0x55FF6C85
            "Chakra dawn" -> 0x779EEBFF
            else -> 0x66FFB8D9
        }
        paint.strokeWidth = maxOf(2f, h * 0.008f)
        canvas.drawLine(0f, floorTop, w, floorTop, paint)

        // Subtle stage floor reflection pool.
        paint.shader = RadialGradient(
            w * 0.5f, h * 0.85f, w * 0.42f,
            when (kind) {
                "Uchiha night" -> 0x33FF5978
                "Chakra dawn" -> 0x337CE4FF
                else -> 0x38FFAED4
            },
            0x00000000,
            Shader.TileMode.CLAMP
        )
        canvas.drawOval(w * 0.12f, h * 0.75f, w * 0.88f, h * 0.96f, paint)
        paint.shader = null
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Drawable API")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Renders sweeping spotlights, beat particles, music notes, ambient backdrop particles, and animated speaker towers. */
internal class StageLights(
    c: Context,
    private val profile: PetProfile,
    private val showSpeakers: Boolean = true
) : View(c) {
    var playing = false
        set(value) {
            field = value
            invalidate()
        }
    var intensity = 1f
    var beatRate = 1f
    var backdrop: String = "Konoha festival"
        set(value) {
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val beam = Path()
    private val box = RectF()
    private val colors = intArrayOf(
        0xffff9ccd.toInt(),
        0xff9aeaff.toInt(),
        0xffffce8a.toInt(),
        0xffc9adff.toInt()
    )

    override fun onDraw(canvas: Canvas) {
        if (!isShown) return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val time = SystemClock.uptimeMillis() / 1000.0
        val rate = beatRate.coerceIn(0.6f, 1.6f)
        val beat = abs(sin(time * 5.2 * rate)).toFloat()
        val pump = if (playing) (0.75f + 0.25f * intensity) * beat else 0f

        // Subtle grounded stage floor shadow ellipse.
        paint.color = 0x38120B1E
        canvas.drawOval(w * .16f, h * .80f, w * .84f, h * .96f, paint)

        // Backdrop-matched ambient particles (sakura petals, fireflies, or festival sparks).
        drawAmbientParticles(canvas, w, h, time, beat)

        if (playing) {
            // Sweeping pastel concert beams + rising music notes & sparks.
            for (i in colors.indices) {
                val x = w * (i + .5f) / 4f
                val angle = sin(time * 1.45 + i) * .17 * w
                paint.color = colors[i]
                paint.alpha = (22 + 16 * beat).toInt().coerceIn(8, 52)
                beam.reset()
                beam.moveTo(x, 0f)
                beam.lineTo(x + angle.toFloat() - w * .13f, h)
                beam.lineTo(x + angle.toFloat() + w * .13f, h)
                beam.close()
                canvas.drawPath(beam, paint)

                for (j in 0..4) {
                    val phase = (time * .22 + j * .202 + i * .07) % 1
                    val px = (w * ((j * .211 + i * .267 + sin(time + i + j) * .018) % 1)).toFloat()
                    val py = (h * (1 - phase)).toFloat()
                    paint.alpha = (135 * sin(PI * phase)).toInt().coerceIn(0, 255)
                    if (j % 2 == 0) {
                        textPaint.color = colors[i]
                        textPaint.alpha = paint.alpha
                        textPaint.textSize = w * .030f
                        canvas.drawText(if (i % 2 == 0) "♪" else "♫", px, py, textPaint)
                    } else {
                        canvas.drawCircle(px, py, w * .0048f * (0.8f + 0.4f * beat), paint)
                    }
                }
            }

            // Soft floor beat pulse glow.
            paint.color = 0xffe4b8ff.toInt()
            paint.alpha = (28 + 30 * beat).toInt().coerceIn(0, 80)
            canvas.drawOval(w * .14f, h * .76f, w * .86f, h * .98f, paint)
        }

        if (showSpeakers) {
            drawSpeakerTower(canvas, w, h, leftSide = true, time = time, pump = pump)
            drawSpeakerTower(canvas, w, h, leftSide = false, time = time, pump = pump)
        }

        if (playing) postInvalidateDelayed(profile.tickMs.coerceAtLeast(32))
    }

    private fun drawAmbientParticles(canvas: Canvas, w: Float, h: Float, time: Double, beat: Float) {
        val count = if (playing) 10 else 6
        when (backdrop) {
            "Sakura dusk", "Moon garden" -> {
                val color = if (backdrop == "Sakura dusk") 0xFFFFB7D5.toInt() else 0xFFD9C7FF.toInt()
                for (i in 0 until count) {
                    val phase = (time * 0.14 + i * 0.137) % 1.0
                    val px = (w * ((i * 0.173 + sin(time * 0.9 + i) * 0.04) % 1.0)).toFloat().let { if (it < 0) it + w else it }
                    val py = (h * phase).toFloat()
                    paint.color = color
                    paint.alpha = (110 * sin(PI * phase)).toInt().coerceIn(20, 145)
                    canvas.save()
                    canvas.translate(px, py)
                    canvas.rotate(((time * 45 + i * 37) % 360).toFloat())
                    val rx = w * 0.008f
                    val ry = w * 0.0045f
                    canvas.drawOval(-rx, -ry, rx, ry, paint)
                    canvas.restore()
                }
            }
            "Uchiha night" -> {
                for (i in 0 until count) {
                    val phase = (time * 0.18 + i * 0.19) % 1.0
                    val px = (w * ((i * 0.191 + cos(time * 0.7 + i) * 0.03) % 1.0)).toFloat().let { if (it < 0) it + w else it }
                    val py = (h * (0.25 + 0.65 * ((i * 0.23 + sin(time * 0.4 + i) * 0.1) % 1.0))).toFloat()
                    paint.color = if (i % 3 == 0) 0xFFFF6B82.toInt() else 0xFF9EE8FF.toInt()
                    paint.alpha = (75 + 75 * sin(time * 2.5 + i)).toInt().coerceIn(20, 160)
                    canvas.drawCircle(px, py, w * 0.0055f * (0.85f + 0.3f * beat), paint)
                }
            }
            else -> {
                // Festival sparks / chakra motes rising gently.
                for (i in 0 until count) {
                    val phase = (time * 0.16 + i * 0.163) % 1.0
                    val px = (w * ((i * 0.187 + sin(time + i) * 0.025) % 1.0)).toFloat().let { if (it < 0) it + w else it }
                    val py = (h * (1.0 - phase)).toFloat()
                    paint.color = if (backdrop == "Chakra dawn") 0xFF9CEBFF.toInt() else 0xFFFFD48B.toInt()
                    paint.alpha = (105 * sin(PI * phase)).toInt().coerceIn(15, 140)
                    canvas.drawCircle(px, py, w * 0.0045f, paint)
                }
            }
        }
    }

    private fun drawSpeakerTower(
        canvas: Canvas,
        w: Float,
        h: Float,
        leftSide: Boolean,
        time: Double,
        pump: Float
    ) {
        val towerW = minOf(w * .118f, h * .24f).coerceAtLeast(28f)
        val towerH = (h * .44f).coerceAtLeast(70f)
        val margin = w * .018f
        val bounceY = -pump * towerH * .035f
        val left = if (leftSide) margin else w - margin - towerW
        val top = h - towerH - h * .055f + bounceY
        val radius = towerW * .20f

        box.set(left, top, left + towerW, top + towerH)
        paint.color = 0xcc251e34.toInt()
        canvas.drawRoundRect(box, radius, radius, paint)

        stroke.strokeWidth = maxOf(1.5f, towerW * .045f)
        stroke.color = if (playing) (if (leftSide) 0xffe5b8ff.toInt() else 0xffa6e8ff.toInt()) else 0x66b8a8d8
        canvas.drawRoundRect(box, radius, radius, stroke)

        val cx = box.centerX()
        val tweeterY = top + towerH * .24f
        val tweeterR = towerW * .22f * (1f + 0.12f * pump)
        paint.color = 0xff3b3150.toInt()
        canvas.drawCircle(cx, tweeterY, towerW * .27f, paint)
        paint.color = if (playing) 0xff9ee8ff.toInt() else 0xff706589.toInt()
        canvas.drawCircle(cx, tweeterY, tweeterR * .55f, paint)
        stroke.strokeWidth = maxOf(1f, towerW * .03f)
        stroke.color = 0x99ffffff.toInt()
        canvas.drawCircle(cx, tweeterY, tweeterR, stroke)

        val wooferY = top + towerH * .66f
        val baseWooferR = towerW * .35f
        val wooferR = baseWooferR * (1f + 0.17f * pump)
        paint.color = 0xff191326.toInt()
        canvas.drawCircle(cx, wooferY, baseWooferR * 1.12f, paint)
        paint.color = 0xff463964.toInt()
        canvas.drawCircle(cx, wooferY, wooferR, paint)
        stroke.color = if (playing) (if (leftSide) 0xffffa6d4.toInt() else 0xffb8a6ff.toInt()) else 0x669b8eb8
        stroke.strokeWidth = maxOf(1.5f, towerW * .045f)
        canvas.drawCircle(cx, wooferY, wooferR * .86f, stroke)
        paint.color = if (playing) 0xfff8e6ff.toInt() else 0xff8a7ea6.toInt()
        canvas.drawCircle(cx, wooferY, wooferR * .34f, paint)

        if (playing) {
            stroke.color = if (leftSide) 0x88ffa6d4.toInt() else 0x88a6e8ff.toInt()
            stroke.strokeWidth = maxOf(1f, towerW * .035f)
            canvas.drawCircle(cx, wooferY, baseWooferR * (1.12f + 0.25f * pump), stroke)
        }

        val eqX = if (leftSide) box.right - towerW * .14f else box.left + towerW * .14f
        val bars = 5
        val eqStep = towerH * .07f
        for (b in 0 until bars) {
            val activeLevel = if (!playing) 0f else ((sin(time * 7.0 + b * 0.9 + (if (leftSide) 0 else 2)) + 1.0) * 0.5).toFloat()
            val lit = activeLevel > (b / bars.toFloat())
            paint.color = if (lit) colors[(b + (if (leftSide) 0 else 2)) % colors.size] else 0x337a6f96
            canvas.drawCircle(eqX, top + towerH * .88f - b * eqStep, towerW * .048f, paint)
        }
    }
}
