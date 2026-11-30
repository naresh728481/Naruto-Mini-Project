package com.naruto.minipet

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Organized Multi-Provider AI Management screen:
 * Add, edit, switch active provider, fetch /models dynamically, test connection,
 * pick default model (`openai/gpt-oss-20b` suggested when available), or remove configurations.
 */
class AiProvidersActivity : Activity() {
    private fun dp(n: Int) = (resources.displayMetrics.density * n + 0.5f).toInt()
    private lateinit var cfg: PetConfig
    private var dark = false
    private val ink get() = if (dark) Color.WHITE else 0xff2b223d.toInt()
    private val subInk get() = if (dark) 0xffcfc3e4.toInt() else 0xff645678.toInt()
    private lateinit var listCol: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        cfg = PetConfig(this)
        dark = cfg.dark()
        setTheme(if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        render()
    }

    override fun onResume() {
        super.onResume()
        PetService.petOverlay?.studio(true)
        render()
    }

    override fun onPause() {
        PetService.petOverlay?.studio(false)
        super.onPause()
    }

    private fun render() {
        cfg = PetConfig(this)
        dark = cfg.dark()
        val tint = cfg.color("color", "#CDBBEC")

        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (dark) 0xff1e1a2a.toInt() else 0xfff6f0fb.toInt())
            setOnApplyWindowInsetsListener { v, ins ->
                @Suppress("DEPRECATION")
                v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
                ins
            }
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        header.addView(
            TextView(this).apply {
                text = "‹ Back"
                textSize = 15f
                setTextColor(ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(4), dp(6), dp(12), dp(6))
                setOnClickListener { finish() }
            }
        )
        header.addView(
            TextView(this).apply {
                text = "AI Providers"
                textSize = 22f
                setTextColor(ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        header.addView(
            TextView(this).apply {
                text = "+ Add Provider"
                textSize = 13f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(0xff7658c7.toInt())
                }
                setOnClickListener { showEditDialog(null) }
            }
        )
        shell.addView(header)

        val scroll = ScrollView(this)
        listCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }
        scroll.addView(listCol)
        shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(shell)

        val configs = AiProviderStore.listConfigs(this)
        val activeId = AiProviderStore.activeId(this)
        configs.forEach { item ->
            val active = item.id == activeId
            val rawKey = AiCredentialStore.loadKey(this, item.id)
            val masked = AiCredentialStore.maskRaw(rawKey)
            val mismatch = AiProtocol.providerMismatchWarning(item.provider, rawKey)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(13), dp(16), dp(13))
                background = glassShape(
                    this@AiProvidersActivity,
                    tint,
                    dark,
                    if (active) 98 else 88,
                    18,
                    if (active) 0xff7658c7.toInt() else null,
                    if (active) 2 else 1
                )
            }

            val topRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            topRow.addView(
                TextView(this).apply {
                    text = item.name
                    textSize = 16.5f
                    setTextColor(ink)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                },
                LinearLayout.LayoutParams(0, -2, 1f)
            )
            if (active) {
                topRow.addView(TextView(this).apply {
                    text = "ACTIVE"
                    textSize = 10.5f
                    setTextColor(Color.WHITE)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setColor(0xff7658c7.toInt())
                    }
                })
            }
            card.addView(topRow)

            val urlShow = item.baseUrl.ifBlank { item.provider.defaultBaseUrl.ifBlank { "No Base URL" } }
            val modelShow = item.defaultModel.ifEmpty { "None selected (${item.cachedModels.size} cached)" }
            card.addView(TextView(this).apply {
                text = "Type: ${item.provider.displayName}\nBase URL: $urlShow\nKey: $masked · Model: $modelShow"
                textSize = 12.5f
                setTextColor(subInk)
                setLineSpacing(dp(2).toFloat(), 1.05f)
                setPadding(0, dp(6), 0, dp(8))
            })

            if (mismatch != null) {
                card.addView(TextView(this).apply {
                    text = "⚠ $mismatch"
                    textSize = 12f
                    setTextColor(if (dark) 0xffffb4a9.toInt() else 0xff9f2828.toInt())
                    setPadding(0, 0, 0, dp(8))
                })
            }

            val actionsRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            fun chip(title: String, highlight: Boolean = false, click: () -> Unit) {
                actionsRow.addView(
                    TextView(this).apply {
                        text = title
                        textSize = 12f
                        setTextColor(if (highlight) Color.WHITE else ink)
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        gravity = Gravity.CENTER
                        setPadding(dp(9), dp(7), dp(9), dp(7))
                        background = if (highlight) {
                            GradientDrawable().apply {
                                cornerRadius = dp(12).toFloat()
                                setColor(0xff7658c7.toInt())
                            }
                        } else {
                            glassShape(this@AiProvidersActivity, tint, dark, 92, 12)
                        }
                        setOnClickListener { click() }
                    },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
                )
            }

            if (!active) {
                chip("Set Active", true) {
                    AiProviderStore.setActive(this, item.id)
                    render()
                }
            }
            chip("Edit") { showEditDialog(item) }
            chip("Models") { refreshModels(item) }
            chip("Test") { testConfig(item) }
            if (configs.size > 1) {
                chip("Remove") {
                    AlertDialog.Builder(this)
                        .setTitle("Remove ${item.name}?")
                        .setMessage("This removes the configuration and its stored key on this device.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Remove") { _, _ ->
                            AiProviderStore.remove(this, item.id)
                            render()
                        }
                        .show()
                }
            }

            card.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(actionsRow)
            })
            listCol.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun refreshModels(item: AiProviderConfig) {
        val progress = AlertDialog.Builder(this)
            .setTitle("Fetching models...")
            .setMessage("${item.name} /models")
            .setCancelable(false)
            .show()
        thread {
            val res = AiClient.fetchModels(applicationContext, item)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                progress.dismiss()
                if (!res.ok) {
                    AlertDialog.Builder(this)
                        .setTitle("Refresh Models failed")
                        .setMessage(res.message)
                        .setPositiveButton("OK", null)
                        .show()
                } else {
                    val updated = AiProviderStore.getById(this, item.id) ?: item
                    val labels = res.models.map { id ->
                        if (id.equals(AiProtocol.SUGGESTED_MODEL, ignoreCase = true)) "$id (Suggested)" else id
                    }
                    AlertDialog.Builder(this)
                        .setTitle("${item.name} · ${res.models.size} Models")
                        .setItems(labels.toTypedArray()) { _, i ->
                            AiProviderStore.upsert(this, updated.copy(defaultModel = res.models[i]))
                            render()
                        }
                        .setPositiveButton("Done") { _, _ -> render() }
                        .show()
                }
            }
        }
    }

    private fun testConfig(item: AiProviderConfig) {
        val progress = AlertDialog.Builder(this)
            .setTitle("Testing ${item.name}...")
            .setMessage("Validating endpoint, key, and reply...")
            .setCancelable(false)
            .show()
        thread {
            val res = AiClient.askChat(
                c = applicationContext,
                character = cfg.character,
                question = "Reply with OK and one short greeting.",
                configOverride = item,
                compactBubble = true
            )
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                progress.dismiss()
                AlertDialog.Builder(this)
                    .setTitle(if (res.ok) "Connected (${item.name})" else "Connection failed")
                    .setMessage(if (res.ok) "Model: ${res.modelUsed}\n\n${res.text}" else res.text)
                    .setPositiveButton("OK", null)
                    .show()
                render()
            }
        }
    }

    private fun showEditDialog(existing: AiProviderConfig?) {
        val types = AiProvider.entries
        var selectedType = existing?.provider ?: AiProvider.NVIDIA
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }
        val typeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@AiProvidersActivity, android.R.layout.simple_spinner_dropdown_item, types.map { it.displayName })
            setSelection(types.indexOf(selectedType))
        }
        val nameInput = EditText(this).apply {
            hint = "Display name (e.g. Groq Fast)"
            setSingleLine()
            setText(existing?.name ?: selectedType.displayName)
        }
        val urlInput = EditText(this).apply {
            hint = "https://.../v1"
            setSingleLine()
            setText(existing?.baseUrl?.ifBlank { selectedType.defaultBaseUrl } ?: selectedType.defaultBaseUrl)
        }
        val keyInput = EditText(this).apply {
            val hasStored = existing != null && AiCredentialStore.hasKey(this@AiProvidersActivity, existing.id)
            hint = if (hasStored) "Leave blank to keep existing key (${AiCredentialStore.maskedPreview(this@AiProvidersActivity, existing!!.id)})" else selectedType.keyHint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val modelInput = EditText(this).apply {
            hint = "Default model ID (e.g. ${AiProtocol.SUGGESTED_MODEL})"
            setSingleLine()
            setText(existing?.defaultModel.orEmpty())
        }

        typeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val next = types[pos]
                val prevDefault = selectedType.defaultBaseUrl
                val prevName = selectedType.displayName
                selectedType = next
                if (urlInput.text.toString().trim() == prevDefault || urlInput.text.isNullOrBlank()) {
                    urlInput.setText(next.defaultBaseUrl)
                }
                if (nameInput.text.toString().trim() == prevName || nameInput.text.isNullOrBlank()) {
                    nameInput.setText(next.displayName)
                }
                if (existing == null || !AiCredentialStore.hasKey(this@AiProvidersActivity, existing.id)) {
                    keyInput.hint = next.keyHint
                }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        fun lbl(s: String) = TextView(this).apply {
            text = s
            textSize = 12f
            setTextColor(subInk)
            setPadding(0, dp(8), 0, dp(2))
        }
        box.addView(lbl("Provider Type"))
        box.addView(typeSpinner)
        box.addView(lbl("Name"))
        box.addView(nameInput)
        box.addView(lbl("Base URL"))
        box.addView(urlInput)
        box.addView(lbl("API Key (Encrypted in Android Keystore)"))
        box.addView(keyInput)
        box.addView(lbl("Default Model ID (optional — fetched from /models)"))
        box.addView(modelInput)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Add AI Provider" else "Edit ${existing.name}")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val rawUrl = AiProtocol.normalizeBaseUrl(urlInput.text.toString())
                val (_, err) = AiProtocol.resolveBaseUrl(selectedType, rawUrl)
                if (err != null) {
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val newKey = keyInput.text.toString().trim().takeIf { it.isNotEmpty() }
                val targetId = existing?.id ?: UUID.randomUUID().toString()
                val nextConfig = AiProviderConfig(
                    id = targetId,
                    name = nameInput.text.toString().trim().ifEmpty { selectedType.displayName },
                    provider = selectedType,
                    baseUrl = rawUrl,
                    defaultModel = modelInput.text.toString().trim(),
                    cachedModels = existing?.cachedModels.orEmpty()
                )
                AiProviderStore.upsert(this, nextConfig, newRawKey = newKey, makeActive = existing == null)

                val keyToCheck = newKey ?: AiCredentialStore.loadKey(this, targetId)
                val mismatch = AiProtocol.providerMismatchWarning(selectedType, keyToCheck)
                if (mismatch != null) {
                    Toast.makeText(this, mismatch, Toast.LENGTH_LONG).show()
                }
                render()
            }
            .show()
    }
}
