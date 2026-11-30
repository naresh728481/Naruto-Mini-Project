package com.naruto.minipet

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.AnimationDrawable
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import java.util.concurrent.Executors

/** Async, memory-cached static thumbnail loader so pickers never decode 15 full animation sheets on the UI thread. */
internal object ThumbnailCache {
    private val cache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val executor = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun load(context: Context, style: CharacterStyle, target: ImageView) {
        val key = "${style.asset}:${CustomSheetStore.version}:${CustomSheetStore.hasCustom(context, style, SheetKind.ROAM)}"
        target.tag = key
        cache.get(key)?.let {
            target.setImageBitmap(it)
            return
        }
        val app = context.applicationContext
        executor.execute {
            val bmp = runCatching { decodeStaticThumb(app, style) }.getOrNull() ?: return@execute
            cache.put(key, bmp)
            main.post {
                if (target.tag == key) target.setImageBitmap(bmp)
            }
        }
    }

    private fun decodeStaticThumb(c: Context, style: CharacterStyle): Bitmap? {
        CustomSheetStore.loadFrames(c, style, SheetKind.ROAM)?.firstOrNull()?.let { return it }
        return runCatching {
            if (style == CharacterStyle.HINATA) {
                c.assets.open("reference/wave/00.png").use(BitmapFactory::decodeStream)
            } else {
                c.assets.open("roster/${style.asset}.png").use { input ->
                    val sheet = BitmapFactory.decodeStream(input) ?: return@use null
                    val side = sheet.height
                    if (sheet.width >= side && side > 0) {
                        Bitmap.createBitmap(sheet, 0, 0, side, side).also { sheet.recycle() }
                    } else {
                        sheet
                    }
                }
            }
        }.getOrElse {
            SkinLibrary.proceduralFrames(style, isDance = false).firstOrNull()
        }
    }
}

internal class SkinGallery(
    private val activity: Activity,
    private val cfg: PetConfig,
    private val onPickZip: ((CharacterStyle) -> Unit)? = null,
    private val applied: () -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private val animExecutor = Executors.newSingleThreadExecutor()

    fun show() {
        val c = activity
        val dark = cfg.dark()
        val ink = c.ink(cfg)
        val sub = if (dark) 0xFFD6C8DA.toInt() else 0xFF695C73.toInt()

        var lead = cfg.character
        val castSet = cfg.cast.toMutableSet()
        var selected = cfg.character
        var playing: AnimationDrawable? = null
        var dismissed = false

        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(12), c.dp(10), c.dp(12), c.dp(6))
            background = c.glaze(
                if (dark) intArrayOf(0xFF262135.toInt(), 0xFF342D46.toInt())
                else intArrayOf(0xFFFAF2F7.toInt(), 0xFFEEEAF8.toInt()),
                20,
                0
            )
        }

        // Hero Liquid Glass preview card for the currently selected character.
        val heroCard = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(12), c.dp(12), c.dp(12), c.dp(10))
        }
        val heroTop = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        val previewFrame = FrameLayout(c).apply {
            setPadding(c.dp(4), c.dp(4), c.dp(4), c.dp(4))
        }
        val preview = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        previewFrame.addView(preview, FrameLayout.LayoutParams(-1, -1))
        heroTop.addView(previewFrame, LinearLayout.LayoutParams(c.dp(82), c.dp(82)))

        val heroMeta = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(12), 0, 0, 0)
        }
        val caption = c.type("", 18f, ink, true)
        val routineLine = c.type("", 12f, sub, true)
        val sigLine = c.type("", 11.5f, sub)
        val personaLine = c.type("", 11.5f, sub).apply { maxLines = 2 }
        heroMeta.addView(caption)
        heroMeta.addView(routineLine)
        heroMeta.addView(sigLine)
        heroMeta.addView(personaLine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(3) })
        heroTop.addView(heroMeta, LinearLayout.LayoutParams(0, -2, 1f))
        heroCard.addView(heroTop)

        val actionRow = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, c.dp(10), 0, 0)
        }
        val switchLeadBtn = c.type("Switch Lead", 12.5f, ink, true).apply {
            gravity = Gravity.CENTER
            setPadding(c.dp(10), c.dp(8), c.dp(10), c.dp(8))
            isFocusable = true
        }
        val toggleCastBtn = c.type("Add to Cast", 12.5f, ink, true).apply {
            gravity = Gravity.CENTER
            setPadding(c.dp(10), c.dp(8), c.dp(10), c.dp(8))
            isFocusable = true
        }
        actionRow.addView(switchLeadBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = c.dp(6) })
        actionRow.addView(toggleCastBtn, LinearLayout.LayoutParams(0, -2, 1f))
        heroCard.addView(actionRow)

        val castSummary = c.type("", 11.5f, sub, true).apply {
            setPadding(c.dp(2), c.dp(8), c.dp(2), 0)
        }
        heroCard.addView(castSummary)
        root.addView(heroCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = c.dp(10) })

        val scroll = ScrollView(c).apply { isVerticalScrollBarEnabled = false }
        val galleryWrap = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val grid = GridLayout(c).apply { columnCount = 3 }
        galleryWrap.addView(grid)
        scroll.addView(galleryWrap)
        root.addView(scroll, -1, minOf(c.dp(310), c.resources.displayMetrics.heightPixels / 3))

        val tiles = mutableMapOf<CharacterStyle, LinearLayout>()
        val badges = mutableMapOf<CharacterStyle, TextView>()
        var syncZipReset: (() -> Unit)? = null

        fun saveCastAndLead() {
            cfg.data.put("skin", lead.label)
            val extras = castSet.filter { it != lead }.take(3).map { it.name }
            cfg.data.put("stageCast", JSONArray(extras))
            cfg.save()
        }

        fun refreshBadges() {
            castSummary.text = "Stage Cast (${castSet.size}/4): ${castSet.joinToString(" · ") { it.label }}"
            CharacterStyle.entries.forEach { style ->
                val badge = badges.getValue(style)
                val tile = tiles.getValue(style)
                val accent = Color.parseColor(style.accentHex)
                val isSelected = style == selected
                val isLead = style == lead
                val inCast = style in castSet
                badge.text = when {
                    isLead -> "LEAD"
                    inCast -> "CAST"
                    else -> ""
                }
                badge.visibility = if (isLead || inCast) android.view.View.VISIBLE else android.view.View.INVISIBLE
                badge.setTextColor(if (isLead) ink else sub)
                tile.alpha = if (isSelected || isLead || inCast) 1f else .76f
                tile.background = glassShape(
                    c,
                    if (isSelected) accent else cfg.color("color", "#CDBBEC"),
                    dark,
                    if (isSelected) 95 else 72,
                    16,
                    if (isSelected) accent else if (inCast) (accent and 0x00FFFFFF) or 0x88000000.toInt() else null,
                    if (isSelected) 2 else 1
                )
            }
            val isLead = selected == lead
            val inCast = selected in castSet
            val accent = Color.parseColor(selected.accentHex)
            switchLeadBtn.text = if (isLead) "Current Lead" else "Switch Lead"
            switchLeadBtn.alpha = if (isLead) .65f else 1f
            switchLeadBtn.background = glassShape(c, accent, dark, if (isLead) 65 else 94, 14, accent, if (isLead) 1 else 2)
            toggleCastBtn.text = when {
                isLead -> "Lead on Stage"
                inCast -> "Remove from Cast"
                castSet.size >= 4 -> "Cast Full (4/4)"
                else -> "Add to Stage Cast"
            }
            toggleCastBtn.alpha = if (isLead || (!inCast && castSet.size >= 4)) .62f else 1f
            toggleCastBtn.background = glassShape(c, cfg.color("color", "#CDBBEC"), dark, 88, 14)
            syncZipReset?.invoke()
        }

        fun select(style: CharacterStyle) {
            selected = style
            val accent = Color.parseColor(style.accentHex)
            heroCard.background = glassShape(c, accent, dark, 92, 20, accent, 1)
            previewFrame.background = glassShape(c, accent, dark, 95, 42, accent, 2)
            caption.text = style.label
            routineLine.text = "Routine: ${Routine.valueOf(style.name).title}"
            sigLine.text = "Abilities: ${Signature.forStyle(style).joinToString(" · ") { it.title }}"
            personaLine.text = style.persona.replaceFirstChar { it.uppercase() }
            refreshBadges()

            playing?.stop()
            playing = null
            ThumbnailCache.load(c, style, preview)

            // Decode only the selected character's wave frames off the UI thread.
            val targetStyle = style
            if (!animExecutor.isShutdown) {
                animExecutor.execute {
                    val frames = runCatching { SkinLibrary.frames(c.applicationContext, targetStyle, Pose.WAVE) }.getOrNull()
                        ?: return@execute
                    main.post {
                        if (dismissed || selected != targetStyle) return@post
                        val animation = AnimationDrawable()
                        frames.forEach { animation.addFrame(BitmapDrawable(c.resources, it), 145) }
                        preview.setImageDrawable(animation)
                        playing = animation
                        animation.start()
                    }
                }
            }
        }

        switchLeadBtn.setOnClickListener {
            lead = selected
            castSet.add(lead)
            while (castSet.size > 4) {
                val drop = castSet.firstOrNull { it != lead } ?: break
                castSet.remove(drop)
            }
            saveCastAndLead()
            refreshBadges()
            applied()
        }

        toggleCastBtn.setOnClickListener {
            if (selected == lead) {
                Toast.makeText(c, "${lead.label} is the Lead and stays on stage.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (selected in castSet) {
                castSet.remove(selected)
            } else {
                if (castSet.size >= 4) {
                    Toast.makeText(c, "Stage cast holds up to 4 dancers.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                castSet.add(selected)
            }
            saveCastAndLead()
            refreshBadges()
            applied()
        }

        val tileWidth = (minOf(c.resources.displayMetrics.widthPixels, c.dp(510)) - c.dp(74)) / 3
        for (style in CharacterStyle.entries) {
            val accent = Color.parseColor(style.accentHex)
            val tile = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(c.dp(4), c.dp(5), c.dp(4), c.dp(5))
                contentDescription = style.label
                isFocusable = true
            }
            val badge = c.type("", 9f, accent, true).apply {
                gravity = Gravity.CENTER
            }
            val ring = FrameLayout(c).apply {
                setPadding(c.dp(3), c.dp(3), c.dp(3), c.dp(3))
                background = glassShape(c, accent, dark, 88, 28, accent, 1)
            }
            val thumb = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            ThumbnailCache.load(c, style, thumb)
            ring.addView(thumb, FrameLayout.LayoutParams(-1, -1))
            tile.addView(badge)
            tile.addView(ring, c.dp(48), c.dp(48))
            tile.addView(
                c.type(style.label, 11.5f, ink, true).apply {
                    gravity = Gravity.CENTER
                    setSingleLine()
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(3) }
            )
            grid.addView(
                tile,
                GridLayout.LayoutParams().apply {
                    width = tileWidth
                    height = c.dp(92)
                    setMargins(c.dp(3), c.dp(3), c.dp(3), c.dp(3))
                }
            )
            tiles[style] = tile
            badges[style] = badge
            tile.setOnClickListener { select(style) }
        }

        if (onPickZip != null) {
            lateinit var dlgRef: AlertDialog
            val zipRow = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(c.dp(4), c.dp(8), c.dp(4), c.dp(2))
            }
            val zipBtn = LinearLayout(c).apply {
                gravity = Gravity.CENTER
                setPadding(c.dp(12), c.dp(10), c.dp(12), c.dp(10))
                background = glassShape(c, cfg.color("color", "#CDBBEC"), dark, 88, 16)
                isFocusable = true
                addView(
                    ImageView(c).apply {
                        setImageResource(R.drawable.ic_sheet)
                        setColorFilter(ink)
                    },
                    c.dp(18),
                    c.dp(18)
                )
                addView(
                    c.type("Add from ZIP", 13f, ink, true).apply {
                        setPadding(c.dp(8), 0, 0, 0)
                    }
                )
                setOnClickListener {
                    dlgRef.dismiss()
                    onPickZip.invoke(selected)
                }
            }
            val resetZipBtn = c.type("Reset", 12.5f, ink, true).apply {
                gravity = Gravity.CENTER
                setPadding(c.dp(12), c.dp(10), c.dp(12), c.dp(10))
                background = glassShape(c, cfg.color("color", "#CDBBEC"), dark, 78, 16)
                isFocusable = true
                setOnClickListener {
                    CustomSheetStore.clear(c, selected)
                    ThumbnailCache.load(c, selected, preview)
                    tiles.forEach { (st, _) ->
                        val ring = tiles.getValue(st).getChildAt(1) as? FrameLayout
                        val iv = ring?.getChildAt(0) as? ImageView
                        if (iv != null) ThumbnailCache.load(c, st, iv)
                    }
                    PetService.petOverlay?.refresh()
                    applied()
                    select(selected)
                }
            }
            syncZipReset = {
                resetZipBtn.visibility = if (CustomSheetStore.hasAnyCustom(c, selected)) android.view.View.VISIBLE else android.view.View.GONE
            }
            zipRow.addView(zipBtn, LinearLayout.LayoutParams(0, -2, 1f))
            zipRow.addView(resetZipBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = c.dp(6) })
            galleryWrap.addView(zipRow)

            select(selected)
            dlgRef = AlertDialog.Builder(c)
                .setTitle("Anime Character Studio")
                .setView(root)
                .setNegativeButton("Close", null)
                .setPositiveButton("Set Lead & Apply") { _, _ ->
                    lead = selected
                    castSet.add(lead)
                    while (castSet.size > 4) {
                        val drop = castSet.firstOrNull { it != lead } ?: break
                        castSet.remove(drop)
                    }
                    saveCastAndLead()
                    applied()
                }
                .create()
            dlgRef.setOnDismissListener {
                dismissed = true
                playing?.stop()
                animExecutor.shutdownNow()
            }
            dlgRef.show()
            return
        }

        select(selected)
        AlertDialog.Builder(c)
            .setTitle("Anime Character Studio")
            .setView(root)
            .setNegativeButton("Close", null)
            .setPositiveButton("Set Lead & Apply") { _, _ ->
                lead = selected
                castSet.add(lead)
                while (castSet.size > 4) {
                    val drop = castSet.firstOrNull { it != lead } ?: break
                    castSet.remove(drop)
                }
                saveCastAndLead()
                applied()
            }
            .create()
            .apply {
                setOnDismissListener {
                    dismissed = true
                    playing?.stop()
                    animExecutor.shutdownNow()
                }
                show()
            }
    }
}
