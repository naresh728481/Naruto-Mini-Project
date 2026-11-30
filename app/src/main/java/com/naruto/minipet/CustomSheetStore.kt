package com.naruto.minipet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class SheetKind(val key: String, val label: String) {
    ROAM("roam", "Roaming sprite sheet"),
    DANCE("dance", "Dance sprite sheet")
}

internal data class ZipPackPreview(
    val roamFrames: List<Bitmap>,
    val danceFrames: List<Bitmap>,
    val summary: String
) {
    fun recycle() {
        roamFrames.forEach { it.recycle() }
        danceFrames.forEach { it.recycle() }
    }
}

/** Manages user-imported 2D sprite sheets and ZIP pet packs for any character slot. */
internal object CustomSheetStore {
    private const val MAX_BYTES = 16_000_000
    private const val MAX_ZIP_BYTES = 24_000_000
    private const val MAX_ZIP_ENTRIES = 64
    private const val CELL_SIZE = 200
    var version = 0
        private set

    internal fun classifyZipEntry(rawPath: String): Pair<SheetKind, String>? {
        val clean = rawPath.replace('\\', '/').trim()
        if (clean.isEmpty() || clean.endsWith('/')) return null
        val lower = clean.lowercase()
        if (lower.startsWith("__macosx/") || clean.substringAfterLast('/').startsWith('.')) return null
        if (!(lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp"))) return null
        val kind = if ("dance" in lower) SheetKind.DANCE else SheetKind.ROAM
        return kind to lower
    }

    internal fun inferSpriteGrid(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        val ratio = width.toFloat() / height
        if (width >= height * 2) {
            val cols = ratio.roundToInt().coerceIn(2, 12)
            if (abs(ratio - cols) <= 0.38f) return cols to 1
        }
        if (ratio in 1.35f..1.72f && width >= 300 && height >= 200) return 3 to 2
        return 1 to 1
    }

    private fun dir(c: Context) = File(c.filesDir, "custom_sheets").apply { mkdirs() }
    private fun sheetFile(c: Context, style: CharacterStyle, kind: SheetKind) =
        File(dir(c), "${style.asset}_${kind.key}.png")

    private fun metaFile(c: Context, style: CharacterStyle, kind: SheetKind) =
        File(dir(c), "${style.asset}_${kind.key}.json")

    fun hasCustom(c: Context, style: CharacterStyle, kind: SheetKind) =
        sheetFile(c, style, kind).isFile && metaFile(c, style, kind).isFile

    fun hasAnyCustom(c: Context, style: CharacterStyle) =
        hasCustom(c, style, SheetKind.ROAM) || hasCustom(c, style, SheetKind.DANCE)

    fun loadFrames(c: Context, style: CharacterStyle, kind: SheetKind): List<Bitmap>? {
        val png = sheetFile(c, style, kind)
        val meta = metaFile(c, style, kind)
        if (!png.isFile || !meta.isFile) return null
        return runCatching {
            val count = JSONObject(meta.readText()).optInt("frames", 0)
            require(count in 1..24)
            val atlas = BitmapFactory.decodeFile(png.absolutePath) ?: return null
            val side = atlas.height
            require(side > 0 && atlas.width >= count * side)
            List(count) { i -> Bitmap.createBitmap(atlas, i * side, 0, side, side) }
                .also { atlas.recycle() }
        }.getOrNull()
    }

    fun slicePreview(
        c: Context,
        uri: Uri,
        cols: Int,
        rows: Int,
        removeBg: Boolean
    ): List<Bitmap> {
        val bytes = requireNotNull(c.contentResolver.openInputStream(uri)).limited(MAX_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image file." }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (max(bounds.outWidth, bounds.outHeight) / inSampleSize > 2400) inSampleSize *= 2
        }
        val raw = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts))
        try {
            return sliceBitmap(raw, cols.coerceIn(1, 12), rows.coerceIn(1, 6), removeBg)
        } finally {
            raw.recycle()
        }
    }

    internal fun sliceBitmap(
        source: Bitmap,
        cols: Int,
        rows: Int,
        removeBg: Boolean
    ): List<Bitmap> {
        val frames = mutableListOf<Bitmap>()
        val cellW = max(1, source.width / cols)
        val cellH = max(1, source.height / rows)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (r in 0 until rows) {
            for (col in 0 until cols) {
                val x0 = col * cellW
                val y0 = r * cellH
                val w = if (col == cols - 1) source.width - x0 else cellW
                val h = if (r == rows - 1) source.height - y0 else cellH
                if (w <= 0 || h <= 0) continue
                val cell = Bitmap.createBitmap(source, x0, y0, w, h)
                val cleaned = if (removeBg) floodClearCorners(cell) else cell
                if (cleaned !== cell) cell.recycle()
                val normalized = Bitmap.createBitmap(CELL_SIZE, CELL_SIZE, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(normalized)
                val scale = min((CELL_SIZE - 8f) / cleaned.width, (CELL_SIZE - 8f) / cleaned.height)
                val dw = cleaned.width * scale
                val dh = cleaned.height * scale
                val dst = android.graphics.RectF(
                    (CELL_SIZE - dw) / 2f,
                    CELL_SIZE - 4f - dh,
                    (CELL_SIZE + dw) / 2f,
                    CELL_SIZE - 4f
                )
                canvas.drawBitmap(cleaned, null, dst, paint)
                cleaned.recycle()
                if (hasVisiblePixels(normalized)) frames += normalized
                else normalized.recycle()
            }
        }
        require(frames.isNotEmpty()) { "No visible sprite frames found in the selected grid." }
        return frames
    }

    fun saveCustomFrames(
        c: Context,
        style: CharacterStyle,
        kind: SheetKind,
        frames: List<Bitmap>
    ) {
        require(frames.isNotEmpty())
        val count = frames.size.coerceAtMost(24)
        val atlas = Bitmap.createBitmap(count * CELL_SIZE, CELL_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(atlas)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (i in 0 until count) {
            canvas.drawBitmap(
                frames[i],
                null,
                android.graphics.Rect(i * CELL_SIZE, 0, (i + 1) * CELL_SIZE, CELL_SIZE),
                paint
            )
        }
        val atomicPng = AtomicFile(sheetFile(c, style, kind))
        val out = atomicPng.startWrite()
        try {
            check(atlas.compress(Bitmap.CompressFormat.PNG, 100, out))
            atomicPng.finishWrite(out)
        } catch (e: Exception) {
            atomicPng.failWrite(out)
            throw e
        } finally {
            atlas.recycle()
        }
        metaFile(c, style, kind).writeText(
            JSONObject().put("frames", count).put("kind", kind.key).toString()
        )
        version++
        SkinLibrary.clearCache()
    }

    fun inspectZip(c: Context, uri: Uri, removeBg: Boolean): ZipPackPreview {
        val roamPairs = mutableListOf<Pair<String, Bitmap>>()
        val dancePairs = mutableListOf<Pair<String, Bitmap>>()
        var totalBytes = 0
        var entriesSeen = 0
        try {
            val rawStream = requireNotNull(c.contentResolver.openInputStream(uri)) { "Could not open ZIP file." }
            ZipInputStream(rawStream).use { zip ->
                val chunk = ByteArray(8192)
                while (entriesSeen < MAX_ZIP_ENTRIES) {
                    val entry = zip.nextEntry ?: break
                    entriesSeen++
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }
                    val classified = classifyZipEntry(entry.name)
                    if (classified == null) {
                        zip.closeEntry()
                        continue
                    }
                    val out = ByteArrayOutputStream()
                    while (true) {
                        val n = zip.read(chunk)
                        if (n < 0) break
                        totalBytes += n
                        require(totalBytes <= MAX_ZIP_BYTES) { "ZIP archive exceeds 24 MB uncompressed limit." }
                        out.write(chunk, 0, n)
                    }
                    zip.closeEntry()
                    val data = out.toByteArray()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = 1
                        while (max(bounds.outWidth, bounds.outHeight) / inSampleSize > 2400) inSampleSize *= 2
                    }
                    val bmp = BitmapFactory.decodeByteArray(data, 0, data.size, decodeOpts) ?: continue
                    val (kind, key) = classified
                    if (kind == SheetKind.DANCE) dancePairs += key to bmp else roamPairs += key to bmp
                }
            }
            fun extractFrames(items: List<Pair<String, Bitmap>>): List<Bitmap> {
                val sorted = items.sortedBy { it.first }
                if (sorted.isEmpty()) return emptyList()
                if (sorted.size == 1) {
                    val bmp = sorted[0].second
                    val (cols, rows) = inferSpriteGrid(bmp.width, bmp.height)
                    return sliceBitmap(bmp, cols, rows, removeBg)
                }
                return sorted.take(24).flatMap { (_, bmp) ->
                    runCatching { sliceBitmap(bmp, 1, 1, removeBg) }.getOrDefault(emptyList())
                }.take(24)
            }
            val roamFrames = extractFrames(roamPairs)
            val danceFrames = extractFrames(dancePairs)
            require(roamFrames.isNotEmpty() || danceFrames.isNotEmpty()) {
                "No valid PNG or JPG pet sprites found inside this ZIP."
            }
            val summary = buildList {
                if (roamFrames.isNotEmpty()) add("${roamFrames.size} roam")
                if (danceFrames.isNotEmpty()) add("${danceFrames.size} dance")
            }.joinToString(" · ")
            return ZipPackPreview(roamFrames, danceFrames, summary)
        } finally {
            roamPairs.forEach { it.second.recycle() }
            dancePairs.forEach { it.second.recycle() }
        }
    }

    fun clear(c: Context, style: CharacterStyle) {
        SheetKind.entries.forEach { kind ->
            sheetFile(c, style, kind).delete()
            metaFile(c, style, kind).delete()
        }
        version++
        SkinLibrary.clearCache()
    }

    private fun hasVisiblePixels(bmp: Bitmap): Boolean {
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return pixels.any { (it ushr 24) >= 24 }
    }

    private fun floodClearCorners(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val corner = pixels[0]
        if ((corner ushr 24) < 200) return src
        val bgR = Color.red(corner)
        val bgG = Color.green(corner)
        val bgB = Color.blue(corner)
        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0
        fun matches(rgb: Int): Boolean {
            val a = rgb ushr 24
            if (a < 30) return true
            val dr = abs(Color.red(rgb) - bgR)
            val dg = abs(Color.green(rgb) - bgG)
            val db = abs(Color.blue(rgb) - bgB)
            return dr <= 28 && dg <= 28 && db <= 28
        }
        for (i in pixels.indices) {
            val x = i % w
            val y = i / w
            if ((x == 0 || y == 0 || x == w - 1 || y == h - 1) && matches(pixels[i])) {
                visited[i] = true
                queue[tail++] = i
            }
        }
        while (head < tail) {
            val p = queue[head++]
            pixels[p] = 0
            val x = p % w
            val y = p / w
            if (x > 0 && !visited[p - 1] && matches(pixels[p - 1])) { visited[p - 1] = true; queue[tail++] = p - 1 }
            if (x + 1 < w && !visited[p + 1] && matches(pixels[p + 1])) { visited[p + 1] = true; queue[tail++] = p + 1 }
            if (y > 0 && !visited[p - w] && matches(pixels[p - w])) { visited[p - w] = true; queue[tail++] = p - w }
            if (y + 1 < h && !visited[p + w] && matches(pixels[p + w])) { visited[p + w] = true; queue[tail++] = p + w }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}
