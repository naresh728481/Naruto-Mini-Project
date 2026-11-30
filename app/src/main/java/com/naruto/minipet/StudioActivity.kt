package com.naruto.minipet

import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Base64
import android.view.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread
import kotlin.math.max

class StudioActivity : Activity() {
    private lateinit var cfg: PetConfig
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private var section = ""
    private var editing = -1
    private var needsResumeRefresh = false
    private val sections = listOf(
        "Appearance",
        "Movement",
        "Floating Controller",
        "Shortcuts",
        "Controls",
        "Advanced"
    )
    private val textInk get() = if (cfg.dark()) Color.WHITE else 0xff332c43.toInt()

    override fun onCreate(state: Bundle?) {
        cfg = PetConfig(this)
        setTheme(if (cfg.dark()) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(state)
        val requested = state?.getString("page") ?: if (intent.getBooleanExtra("shortcuts", false)) "Shortcuts" else intent.getStringExtra("section").orEmpty()
        section = if (requested in sections) requested else "Appearance"
        editing = state?.getInt("editing", -1) ?: -1
        render()
    }

    override fun onResume() {
        super.onResume()
        if (needsResumeRefresh) {
            needsResumeRefresh = false
            cfg = PetConfig(this)
            render()
        }
        PetService.petOverlay?.studio(true)
    }

    override fun onPause() {
        needsResumeRefresh = true
        PetService.petOverlay?.studio(false)
        super.onPause()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("page", section)
        out.putInt("editing", editing)
    }

    private fun label(value: String, sp: Float, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = sp
        setTextColor(textInk)
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun row(name: String, value: String = "›", click: () -> Unit): LinearLayout {
        val line = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(54)
            setPadding(dp(16), dp(8), dp(14), dp(8))
            background = glassShape(this@StudioActivity, cfg.color("color", "#CDBBEC"), cfg.dark(), 96, 16)
            addView(
                label(name, 15.5f, bold = true).apply {
                    setSingleLine()
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            addView(label(value, 13.5f, true))
            setOnClickListener { click() }
            isFocusable = true
        }
        body.addView(line, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        return line
    }

    private fun render() {
        val y = if (::scroll.isInitialized) scroll.scrollY else 0
        scroll = ScrollView(this)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(24))
        }
        scroll.addView(body)
        val parentTab = intent.getStringExtra("parentTab")
        val resolvedParent = if (parentTab in tabs) parentTab else "Settings"
        val shell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        shell.addView(
            navigation(cfg, resolvedParent!!) { page ->
                startActivity(
                    Intent(this, MainActivity::class.java).putExtra("tab", page)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                finish()
            }
        )
        shell.setOnApplyWindowInsetsListener { v, ins ->
            @Suppress("DEPRECATION")
            v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            ins
        }
        shell.setBackgroundColor(if (cfg.dark()) 0xff221e30.toInt() else 0xfff5eff8.toInt())
        setContentView(shell)

        val nav = label(if (section.isEmpty()) "‹  Naruto Mini Pet" else "‹  Back", 15f, true)
        nav.minHeight = dp(48)
        nav.setOnClickListener { back() }
        body.addView(nav)

        val hero = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(section.ifEmpty { "Pet studio" }, 30f, true), LinearLayout.LayoutParams(0, -2, 1f))
            val preview = ImageView(this@StudioActivity)
            ThumbnailCache.load(this@StudioActivity, cfg.character, preview)
            addView(preview, dp(78), dp(78))
        }
        if (section.isEmpty()) {
            hero.background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff433650.toInt(), 0xff746080.toInt(), 0xffa58698.toInt())
            ).apply { cornerRadius = dp(24).toFloat() }
            hero.setPadding(dp(19), dp(8), dp(8), dp(8))
            val title = hero.getChildAt(0) as TextView
            title.setTextColor(Color.WHITE)
            val caption = label(cfg.skinName, 14f).apply { setTextColor(0xffefdaec.toInt()) }
            val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            hero.removeView(title)
            stack.addView(title)
            stack.addView(caption)
            hero.addView(stack, 0, LinearLayout.LayoutParams(0, -2, 1f))
            hero.getChildAt(1).layoutParams = LinearLayout.LayoutParams(dp(110), dp(110))
        }
        body.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        when (section) {
            "Appearance" -> {
                slider("Pet size", "petSize", 84, 48..132, "dp")
                choice("Theme", "theme", "System", listOf("System", "Day", "Night"))
                choice("Icon pack", "pack", "Ink", listOf("Ink", "Candy"))
                row("Glass tint", cfg.str("color", "#CDBBEC")) { color { cfg.put("color", it); render() } }
                slider("Glass opacity", "opacity", 93, 55..100, "%")
            }
            "Movement" -> {
                slider("Movement speed", "speed", 100, 40..220, "%")
            }
            "Floating Controller" -> {
                toggle("Close after launching a shortcut", "dismiss")
                toggle("Haptic feedback", "haptic", false)
                choice("Layout", "layout", "Radial", listOf("Radial", "Arc", "Grid", "Dock"))
                choice("Placement", "position", "Auto", listOf("Auto", "Above", "Below"))
                choice("Opening motion", "opening", "Spring", listOf("Spring", "Fade", "None"))
                slider("Visible shortcuts", "count", 5, 1..8, "")
                slider("Button size", "buttonSize", 62, 48..78, "dp")
                slider("Icon size", "iconSize", 24, 16..32, "dp")
                slider("Spacing", "gap", 6, 0..16, "dp")
                row("Restore default menu") {
                    confirm("Restore the default controller layout and shortcuts?") {
                        listOf("layout", "buttons", "position", "opening", "count", "gap", "buttonSize", "iconSize", "dismiss", "haptic")
                            .forEach { cfg.data.remove(it) }
                        cfg.save()
                        render()
                    }
                }
            }
            "Shortcuts", "Controls" -> editor()
            else -> {
                row("Battery optimization") {
                    runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                        .onFailure { message("Battery settings unavailable.") }
                }
                row("Export settings", "JSON") {
                    startActivityForResult(
                        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "Naruto-Mini-Pet-studio.json"),
                        4
                    )
                }
                row("Import settings", "JSON") { pick(5, "*/*") }
                row("Restore defaults") {
                    confirm("Restore default pet and menu settings?") {
                        cfg.reset()
                        recreate()
                    }
                }
            }
        }
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun back() {
        if (section.isEmpty() || intent.hasExtra("parentTab")) finish()
        else {
            section = ""
            render()
            scroll.post { scroll.scrollTo(0, 0) }
        }
    }

    @Deprecated("Android callback")
    override fun onBackPressed() = back()

    private fun message(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    private fun confirm(title: String, chosen: () -> Unit) {
        AlertDialog.Builder(this)
            .setMessage(title)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ -> chosen() }
            .show()
    }

    private fun choose(title: String, values: List<String>, selected: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(values.toTypedArray()) { _, i -> selected(i) }.show()
    }

    private fun choice(name: String, key: String, default: String, values: List<String>) {
        row(name, cfg.str(key, default)) {
            choose(name, values) {
                cfg.put(key, values[it])
                if (key == "theme") recreate() else render()
            }
        }
    }

    private fun toggle(name: String, key: String, default: Boolean = true) {
        row(name, if (cfg.on(key, default)) "On" else "Off") {
            cfg.put(key, !cfg.on(key, default))
            render()
        }
    }

    private fun number(title: String, initial: Int, range: IntRange, unit: String, done: (Int) -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(12), dp(22), dp(8))
        }
        val value = label("$initial $unit", 18f)
        val bar = SeekBar(this).apply {
            max = range.last - range.first
            progress = initial - range.first
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(v: SeekBar?, p: Int, user: Boolean) { value.text = "${range.first + p} $unit" }
            override fun onStartTrackingTouch(v: SeekBar?) {}
            override fun onStopTrackingTouch(v: SeekBar?) {}
        })
        box.addView(value)
        box.addView(bar, -1, dp(48))
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { _, _ -> done(range.first + bar.progress) }
            .show()
    }

    private fun slider(name: String, key: String, default: Int, range: IntRange, unit: String) {
        val value = cfg.int(key, default, range)
        row(name, "$value $unit") { number(name, value, range, unit) { cfg.put(key, it); render() } }
    }

    private fun color(done: (String) -> Unit) =
        choose("Glass color", palettes.keys.toList()) { done(palettes.values.toList()[it]) }

    private fun pick(code: Int, mime: String) =
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime), code)

    private fun editor() {
        if (section == "Shortcuts") row("Add app", "+") { appPicker() }
        row("Add control", "+") {
            val available = actions.entries.filterNot { (id, label) ->
                cfg.containsShortcut(buttonSpec(id, label))
            }
            if (available.isEmpty()) {
                message("All controls are already in your menu.")
            } else {
                choose("Choose a control", available.map { it.value }) { idx ->
                    val entry = available[idx]
                    add(buttonSpec(entry.key, entry.value))
                }
            }
        }
        val all = cfg.buttons
        for (i in 0 until all.length()) {
            val item = all.getJSONObject(i)
            if (section == "Controls" && item.optString("action") == "app") continue
            val view = row(item.optString("label"), "☰") { edit(i) }
            view.addView(iconView(this, item, cfg), 0, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(10) })
            view.setOnLongClickListener {
                it.startDragAndDrop(ClipData.newPlainText("shortcut", ""), View.DragShadowBuilder(it), i, 0)
            }
            view.setOnDragListener { _, e ->
                when (e.action) {
                    DragEvent.ACTION_DRAG_STARTED -> e.localState is Int
                    DragEvent.ACTION_DROP -> {
                        (e.localState as? Int)?.let { from -> move(from, i) }
                        true
                    }
                    else -> true
                }
            }
        }
    }

    private fun add(item: JSONObject) {
        if (cfg.containsShortcut(item)) {
            message("This shortcut is already in your menu.")
            return
        }
        if (cfg.buttons.length() >= 32) {
            message("Menu limit is 32 shortcuts.")
            return
        }
        val newOrder = JSONArray().put(item)
        for (i in 0 until cfg.buttons.length()) newOrder.put(cfg.buttons.getJSONObject(i))
        cfg.put("buttons", newOrder)
        render()
    }

    private fun move(from: Int, to: Int) {
        val all = cfg.buttons
        if (from !in 0 until all.length() || to !in 0 until all.length()) return
        val list = MutableList(all.length()) { all.getJSONObject(it) }
        list.add(to, list.removeAt(from))
        cfg.put("buttons", JSONArray(list))
        render()
    }

    private fun edit(i: Int) {
        val item = cfg.buttons.getJSONObject(i)
        fun apply() { cfg.save(); render() }
        choose(item.getString("label"), listOf("Rename", "Choose icon", "Import image", "Icon size", "Glass color", "Move up", "Move down", "Remove")) { action ->
            when (action) {
                0 -> {
                    val input = EditText(this).apply { setSingleLine(); setText(item.getString("label")); selectAll() }
                    AlertDialog.Builder(this)
                        .setTitle("Shortcut label")
                        .setView(input)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Save") { _, _ ->
                            val name = input.text.toString().trim().take(48)
                            if (name.isNotEmpty()) { item.put("label", name); apply() }
                        }
                        .show()
                }
                1 -> {
                    val options = listOf("Default") + icons.keys
                    choose("Shortcut icon", options) { index ->
                        item.remove("image")
                        if (index == 0) item.remove("icon") else item.put("icon", options[index])
                        apply()
                    }
                }
                2 -> { editing = i; pick(2, "image/*") }
                3 -> number("Icon size", item.optInt("size", 24), 16..32, "dp") { item.put("size", it); apply() }
                4 -> color { item.put("color", it); apply() }
                5 -> move(i, i - 1)
                6 -> move(i, i + 1)
                7 -> { cfg.buttons.remove(i); apply() }
            }
        }
    }

    private fun appPicker() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), 0) }
        val search = EditText(this).apply { hint = "Search installed apps"; setSingleLine() }
        val list = ListView(this)
        box.addView(search)
        box.addView(list)
        val dialog = AlertDialog.Builder(this).setTitle("Add app").setView(box).setNegativeButton("Cancel", null).show()
        thread {
            val entries = packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).filter { app ->
                val cn = ComponentName(app.activityInfo.packageName, app.activityInfo.name)
                !cfg.containsShortcut(buttonSpec("app", app.loadLabel(packageManager).toString()).put("component", cn.flattenToString()))
            }.map { it.loadLabel(packageManager).toString() to it }.sortedBy { it.first.lowercase() }
            runOnUiThread {
                if (isDestroyed || !dialog.isShowing) return@runOnUiThread
                fun filter(q: String) {
                    val filtered = entries.filter {
                        it.first.contains(q, true) || it.second.activityInfo.packageName.contains(q, true)
                    }
                    list.adapter = object : BaseAdapter() {
                        override fun getCount() = filtered.size
                        override fun getItem(i: Int) = filtered[i]
                        override fun getItemId(i: Int) = i.toLong()
                        override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
                            val (name, app) = filtered[i]
                            return label(name, 16f).apply {
                                minHeight = dp(54)
                                val d = app.loadIcon(packageManager)
                                d.setBounds(0, 0, dp(32), dp(32))
                                setCompoundDrawables(d, null, null, null)
                                compoundDrawablePadding = dp(12)
                            }
                        }
                    }
                    list.setOnItemClickListener { _, _, i, _ ->
                        val (name, app) = filtered[i]
                        val cn = ComponentName(app.activityInfo.packageName, app.activityInfo.name)
                        add(buttonSpec("app", name.take(48)).put("component", cn.flattenToString()))
                        dialog.dismiss()
                    }
                }
                filter("")
                search.addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) = filter(s.toString())
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                })
            }
        }
    }

    @Deprecated("Android callback")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        try {
            when (request) {
                2 -> {
                    val bytes = requireNotNull(contentResolver.openInputStream(uri)).limited(8_000_000)
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    require(o.outWidth > 0 && o.outHeight > 0)
                    o.inJustDecodeBounds = false
                    o.inSampleSize = 1
                    while (max(o.outWidth, o.outHeight) / o.inSampleSize > 256) o.inSampleSize *= 2
                    val b = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o))
                    val scale = 128f / max(b.width, b.height)
                    val thumb = Bitmap.createScaledBitmap(b, max(1, (b.width * scale).toInt()), max(1, (b.height * scale).toInt()), true)
                    val stream = ByteArrayOutputStream()
                    thumb.compress(Bitmap.CompressFormat.PNG, 100, stream)
                    cfg.buttons.getJSONObject(editing).put("image", Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP))
                    cfg.save()
                    render()
                }
                4 -> {
                    requireNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(cfg.export()) }
                    message("Exported settings backup.")
                }
                5 -> {
                    val raw = requireNotNull(contentResolver.openInputStream(uri)).limited(18_000_000).toString(Charsets.UTF_8)
                    confirm("Replace your current studio settings with this file?") {
                        runCatching { cfg.restore(raw); recreate() }
                            .onFailure { message("Invalid Naruto Mini Pet configuration.") }
                    }
                }
            }
        } catch (e: Exception) {
            message(e.message ?: "File could not be used.")
        }
    }
}
