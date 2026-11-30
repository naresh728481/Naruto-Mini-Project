package com.naruto.minipet

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * ChatGPT-style conversation interface inside the main app:
 * - Collapsible sidebar with New Chat, search, rename, delete, switch conversation
 * - Streaming chat bubbles, typing indicator, copy, retry, auto-scroll
 * - Language switcher (Auto / English / Hindi) & bottom quick model/provider selector
 */
class AiChatActivity : Activity() {
    private fun dp(n: Int) = (resources.displayMetrics.density * n + 0.5f).toInt()

    private lateinit var cfg: PetConfig
    private var dark = false
    private val ink get() = if (dark) Color.WHITE else 0xff2b223d.toInt()
    private val subInk get() = if (dark) 0xffcfc3e4.toInt() else 0xff655779.toInt()

    private var activeConvId: String? = null
    private var currentCharacter = CharacterStyle.NARUTO
    private var sidebarQuery = ""
    private var sidebarOpen = false
    private var activeCancelToken: AiCancelToken? = null
    private var streamingConvId: String? = null
    private var streamingText = ""
    private var waitingFirstToken = false

    private lateinit var rootFrame: FrameLayout
    private lateinit var chatScroll: ScrollView
    private lateinit var chatFeed: LinearLayout
    private lateinit var modelBarLabel: TextView
    private lateinit var langPill: TextView
    private lateinit var headerTitle: TextView
    private lateinit var headerPortrait: ImageView
    private lateinit var composerInput: EditText
    private lateinit var sendButton: TextView
    private lateinit var sidebarScrim: View
    private lateinit var sidebarPanel: LinearLayout
    private lateinit var sidebarList: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        cfg = PetConfig(this)
        dark = cfg.dark()
        setTheme(if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)

        activeConvId = savedInstanceState?.getString("convId") ?: intent.getStringExtra("conversationId")
        val existing = activeConvId?.let { AiConversationStore.get(this, it) }
        currentCharacter = if (existing != null) {
            CharacterStyle.from(existing.character)
        } else {
            cfg.character
        }
        buildShell()
        renderAll()
    }

    override fun onResume() {
        super.onResume()
        cfg = PetConfig(this)
        val wasDark = dark
        dark = cfg.dark()
        if (wasDark != dark) {
            recreate()
            return
        }
        PetService.petOverlay?.studio(true)
        updateModelSelectorBar()
        updateLanguagePill()
    }

    override fun onPause() {
        PetService.petOverlay?.studio(false)
        super.onPause()
    }

    override fun onDestroy() {
        activeCancelToken?.cancel()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        activeConvId?.let { outState.putString("convId", it) }
    }

    @Deprecated("Android callback")
    override fun onBackPressed() {
        if (sidebarOpen) {
            toggleSidebar(false)
        } else {
            super.onBackPressed()
        }
    }

    private fun tintColor() = cfg.color("color", currentCharacter.accentHex)

    private fun buildShell() {
        rootFrame = FrameLayout(this).apply {
            background = glaze(
                if (dark) intArrayOf(0xff1e1a2a.toInt(), 0xff2b2439.toInt(), 0xff1b1b29.toInt())
                else intArrayOf(0xfffcf2f4.toInt(), 0xfff3edf9.toInt(), 0xffe6e9fa.toInt()),
                0, 0
            )
            setOnApplyWindowInsetsListener { v, ins ->
                @Suppress("DEPRECATION")
                v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
                ins
            }
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val mainCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Top Bar
        val topBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = glassShape(this@AiChatActivity, tintColor(), dark, 92, 0, null, 0)
        }
        val menuBtn = TextView(this).apply {
            text = "☰"
            textSize = 20f
            setTextColor(ink)
            gravity = Gravity.CENTER
            contentDescription = "Open chat sidebar"
            setPadding(dp(8), dp(6), dp(10), dp(6))
            setOnClickListener { toggleSidebar(true) }
        }
        topBar.addView(menuBtn)

        val charCluster = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(8), dp(2))
            setOnClickListener { chooseCharacterForChat() }
            isFocusable = true
        }
        headerPortrait = ImageView(this)
        charCluster.addView(headerPortrait, dp(34), dp(34))
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, 0, 0)
        }
        headerTitle = TextView(this).apply {
            textSize = 15.5f
            setTextColor(ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        titleCol.addView(headerTitle)
        titleCol.addView(TextView(this).apply {
            text = "Tap character to switch"
            textSize = 11f
            setTextColor(subInk)
        })
        charCluster.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
        topBar.addView(charCluster, LinearLayout.LayoutParams(0, -2, 1f))

        langPill = TextView(this).apply {
            textSize = 12f
            setTextColor(ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = glassShape(this@AiChatActivity, tintColor(), dark, 88, 12)
            contentDescription = "Reply language"
            setOnClickListener { chooseLanguage() }
        }
        topBar.addView(langPill, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })

        val newBtn = TextView(this).apply {
            text = "+ New"
            textSize = 12.5f
            setTextColor(ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = glassShape(this@AiChatActivity, tintColor(), dark, 95, 12)
            contentDescription = "Start new conversation"
            setOnClickListener { startNewChat() }
        }
        topBar.addView(newBtn, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })

        val backBtn = TextView(this).apply {
            text = "✕"
            textSize = 16f
            setTextColor(subInk)
            gravity = Gravity.CENTER
            contentDescription = "Close chat"
            setOnClickListener { finish() }
        }
        topBar.addView(backBtn, dp(32), dp(32))
        mainCol.addView(topBar, -1, -2)

        // Chat Scroll Feed
        chatScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            isFillViewport = true
        }
        chatFeed = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(16))
        }
        chatScroll.addView(chatFeed, -1, -2)
        mainCol.addView(chatScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Bottom Model Selector + Composer Dock
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(10))
            background = glassShape(this@AiChatActivity, tintColor(), dark, 95, 22)
        }

        val barRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(6))
        }
        modelBarLabel = TextView(this).apply {
            textSize = 12f
            setTextColor(subInk)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
            setOnClickListener { showQuickModelPicker() }
            isFocusable = true
        }
        barRow.addView(modelBarLabel, LinearLayout.LayoutParams(0, -2, 1f))

        val providersChip = TextView(this).apply {
            text = "AI Providers ⚙"
            textSize = 11.5f
            setTextColor(ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            background = glassShape(this@AiChatActivity, tintColor(), dark, 88, 10)
            setOnClickListener {
                startActivity(Intent(this@AiChatActivity, AiProvidersActivity::class.java))
            }
        }
        barRow.addView(providersChip)
        dock.addView(barRow)

        val inputRow = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        composerInput = EditText(this).apply {
            hint = "Ask ${currentCharacter.label}..."
            textSize = 15f
            setTextColor(ink)
            setHintTextColor(subInk)
            maxLines = 4
            background = glassShape(this@AiChatActivity, tintColor(), dark, 78, 16)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        sendButton = TextView(this).apply {
            text = "Send"
            textSize = 14f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(0xff7658c7.toInt())
            }
            setPadding(dp(16), dp(11), dp(16), dp(11))
            setOnClickListener {
                if (activeCancelToken != null) {
                    activeCancelToken?.cancel()
                } else {
                    sendMessage(composerInput.text.toString())
                }
            }
        }
        inputRow.addView(composerInput, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        inputRow.addView(sendButton, LinearLayout.LayoutParams(-2, -2))
        dock.addView(inputRow)
        mainCol.addView(dock, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(10), dp(4), dp(10), dp(8)) })

        rootFrame.addView(mainCol, -1, -1)

        // Collapsible Sidebar Overlay
        sidebarScrim = View(this).apply {
            setBackgroundColor(0x88000000.toInt())
            visibility = View.GONE
            setOnClickListener { toggleSidebar(false) }
        }
        rootFrame.addView(sidebarScrim, -1, -1)

        val drawerW = minOf(dp(304), (resources.displayMetrics.widthPixels * 0.82f).roundToInt())
        sidebarPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(if (dark) 0xff221d32.toInt() else 0xfff8f3fc.toInt())
            elevation = dp(12).toFloat()
            visibility = View.GONE
            translationX = -drawerW.toFloat()
        }
        val drawerHeader = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        drawerHeader.addView(
            TextView(this).apply {
                text = "Conversations"
                textSize = 18f
                setTextColor(ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        drawerHeader.addView(
            TextView(this).apply {
                text = "+ New Chat"
                textSize = 12.5f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(11), dp(7), dp(11), dp(7))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(0xff7658c7.toInt())
                }
                setOnClickListener {
                    startNewChat()
                    toggleSidebar(false)
                }
            }
        )
        sidebarPanel.addView(drawerHeader)

        val searchBox = EditText(this).apply {
            hint = "Search chats..."
            textSize = 14f
            setTextColor(ink)
            setHintTextColor(subInk)
            setSingleLine()
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = glassShape(this@AiChatActivity, tintColor(), dark, 80, 12)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    sidebarQuery = s?.toString().orEmpty()
                    renderSidebarList()
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        sidebarPanel.addView(searchBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        val drawerScroll = ScrollView(this)
        sidebarList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        drawerScroll.addView(sidebarList)
        sidebarPanel.addView(drawerScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val drawerFooter = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        drawerFooter.addView(
            TextView(this).apply {
                text = "Manage AI Providers"
                textSize = 13f
                setTextColor(ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = glassShape(this@AiChatActivity, tintColor(), dark, 92, 14)
                setOnClickListener {
                    toggleSidebar(false)
                    startActivity(Intent(this@AiChatActivity, AiProvidersActivity::class.java))
                }
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        sidebarPanel.addView(drawerFooter)

        rootFrame.addView(sidebarPanel, FrameLayout.LayoutParams(drawerW, -1, Gravity.START))
        setContentView(rootFrame)
    }

    private fun toggleSidebar(open: Boolean) {
        sidebarOpen = open
        val w = sidebarPanel.layoutParams.width.toFloat().coerceAtLeast(dp(280).toFloat())
        if (open) {
            hideKeyboard()
            renderSidebarList()
            sidebarScrim.visibility = View.VISIBLE
            sidebarScrim.alpha = 0f
            sidebarScrim.animate().alpha(1f).setDuration(180).start()
            sidebarPanel.visibility = View.VISIBLE
            sidebarPanel.animate().translationX(0f).setDuration(200).start()
        } else {
            sidebarScrim.animate().alpha(0f).setDuration(150).withEndAction {
                sidebarScrim.visibility = View.GONE
            }.start()
            sidebarPanel.animate().translationX(-w).setDuration(180).withEndAction {
                sidebarPanel.visibility = View.GONE
            }.start()
        }
    }

    private fun startNewChat() {
        if (activeCancelToken != null) return
        activeConvId = null
        composerInput.setText("")
        renderChatHeader()
        renderMessages()
        renderSidebarList()
    }

    private fun openConversation(conv: AiConversation) {
        if (activeCancelToken != null) return
        activeConvId = conv.id
        currentCharacter = CharacterStyle.from(conv.character)
        renderAll()
        toggleSidebar(false)
    }

    private fun renderAll() {
        renderChatHeader()
        updateLanguagePill()
        updateModelSelectorBar()
        renderMessages()
        renderSidebarList()
    }

    private fun renderChatHeader() {
        val conv = activeConvId?.let { AiConversationStore.get(this, it) }
        if (conv != null) currentCharacter = CharacterStyle.from(conv.character)
        ThumbnailCache.load(this, currentCharacter, headerPortrait)
        headerTitle.text = conv?.title ?: "Chat with ${currentCharacter.label}"
        composerInput.hint = "Ask ${currentCharacter.label}..."
    }

    private fun updateLanguagePill() {
        val lang = AiClient.selectedLanguage(cfg)
        langPill.text = "🌐 ${lang.shortLabel}"
    }

    private fun updateModelSelectorBar() {
        val provider = AiProviderStore.activeConfig(this)
        val hasKey = AiCredentialStore.hasKey(this, provider.id)
        val model = provider.defaultModel.ifEmpty {
            AiProtocol.pickSuggestedModel(provider.cachedModels) ?: "Tap to select model"
        }
        val suffix = if (model.equals(AiProtocol.SUGGESTED_MODEL, ignoreCase = true)) " (Suggested)" else ""
        modelBarLabel.text = if (hasKey) {
            "${provider.name} · $model$suffix ▾"
        } else {
            "${provider.name} · Add API key ▾"
        }
        val activeSending = activeCancelToken != null
        sendButton.text = if (activeSending) "Stop" else "Send"
        sendButton.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(if (activeSending) 0xffc6536a.toInt() else 0xff7658c7.toInt())
        }
    }

    private fun renderMessages(scrollToBottom: Boolean = true) {
        chatFeed.removeAllViews()
        val conv = activeConvId?.let { AiConversationStore.get(this, it) }
        val msgs = conv?.messages.orEmpty()

        if (msgs.isEmpty() && streamingConvId == null) {
            val welcome = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(16), dp(24), dp(16), dp(12))
            }
            val heroImg = ImageView(this)
            ThumbnailCache.load(this, currentCharacter, heroImg)
            welcome.addView(heroImg, dp(90), dp(90))
            welcome.addView(TextView(this).apply {
                text = currentCharacter.label
                textSize = 22f
                setTextColor(ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(4))
            })
            welcome.addView(TextView(this).apply {
                text = currentCharacter.persona.replaceFirstChar { it.uppercase() }
                textSize = 13f
                setTextColor(subInk)
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), dp(16))
            })
            val prompts = listOf(
                "Hey ${currentCharacter.label}, tell me something fun!",
                "Explain quantum physics simply",
                "हिंदी में एक छोटी प्रेरक बात सुनाओ"
            )
            prompts.forEach { sample ->
                welcome.addView(
                    TextView(this).apply {
                        text = sample
                        textSize = 13f
                        setTextColor(ink)
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                        background = glassShape(this@AiChatActivity, tintColor(), dark, 88, 14)
                        setOnClickListener { sendMessage(sample) }
                    },
                    LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                )
            }
            chatFeed.addView(welcome)
            return
        }

        msgs.forEachIndexed { idx, msg ->
            addBubbleView(msg, idx, msgs)
        }

        if (streamingConvId != null && streamingConvId == activeConvId) {
            addStreamingBubble()
        }

        if (scrollToBottom) {
            chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun addBubbleView(msg: AiChatMessage, index: Int, all: List<AiChatMessage>) {
        val isUser = msg.role == "user"
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(0, dp(3), 0, dp(3))
        }
        val maxBubbleW = (resources.displayMetrics.widthPixels * 0.78f).roundToInt()
        if (!isUser) {
            val av = ImageView(this)
            ThumbnailCache.load(this, CharacterStyle.from(msg.character.ifEmpty { currentCharacter.label }), av)
            row.addView(av, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(8); topMargin = dp(2) })
        }

        val bubbleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = when {
                msg.isError -> GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(0xffc94c5c.toInt())
                }
                isUser -> GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(0xff7658c7.toInt())
                }
                else -> glassShape(this@AiChatActivity, tintColor(), dark, 95, 16)
            }
            setPadding(dp(13), dp(9), dp(13), dp(9))
        }
        bubbleCol.addView(TextView(this).apply {
            text = msg.text
            textSize = 14.5f
            setTextColor(if (isUser) Color.WHITE else ink)
            setLineSpacing(dp(2).toFloat(), 1.08f)
            setTextIsSelectable(true)
            maxWidth = maxBubbleW
        })

        if (!isUser) {
            val meta = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, 0)
            }
            if (msg.model.isNotEmpty()) {
                meta.addView(
                    TextView(this).apply {
                        text = msg.model
                        textSize = 10.5f
                        setTextColor(subInk)
                        setSingleLine()
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) }
                )
            } else {
                meta.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            }
            meta.addView(TextView(this).apply {
                text = "Copy"
                textSize = 11f
                setTextColor(subInk)
                setPadding(dp(6), dp(2), dp(6), dp(2))
                setOnClickListener {
                    getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("AI Reply", msg.text))
                    Toast.makeText(this@AiChatActivity, "Copied reply.", Toast.LENGTH_SHORT).show()
                }
            })
            val precedingUser = all.take(index).lastOrNull { it.role == "user" }
            if (precedingUser != null) {
                meta.addView(TextView(this).apply {
                    text = "Retry"
                    textSize = 11f
                    setTextColor(subInk)
                    setPadding(dp(6), dp(2), dp(2), dp(2))
                    setOnClickListener { retryMessage(index, precedingUser.text) }
                })
            }
            bubbleCol.addView(meta)
        }

        row.addView(bubbleCol, LinearLayout.LayoutParams(-2, -2))
        chatFeed.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    }

    private fun addStreamingBubble() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
            setPadding(0, dp(3), 0, dp(3))
        }
        val av = ImageView(this)
        ThumbnailCache.load(this, currentCharacter, av)
        row.addView(av, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(8); topMargin = dp(2) })

        val bubble = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassShape(this@AiChatActivity, tintColor(), dark, 95, 16)
            setPadding(dp(13), dp(10), dp(13), dp(10))
        }
        val maxBubbleW = (resources.displayMetrics.widthPixels * 0.78f).roundToInt()
        bubble.addView(TextView(this).apply {
            text = if (waitingFirstToken && streamingText.isEmpty()) {
                "${currentCharacter.label} is typing…"
            } else {
                streamingText
            }
            textSize = 14.5f
            setTextColor(if (waitingFirstToken && streamingText.isEmpty()) subInk else ink)
            setLineSpacing(dp(2).toFloat(), 1.08f)
            maxWidth = maxBubbleW
        })
        row.addView(bubble)
        chatFeed.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    }

    private fun renderSidebarList() {
        sidebarList.removeAllViews()
        val convs = AiConversationStore.search(this, sidebarQuery)
        if (convs.isEmpty()) {
            sidebarList.addView(TextView(this).apply {
                text = if (sidebarQuery.isBlank()) "No conversations yet.\nSend a message to start chatting!" else "No matches for \"$sidebarQuery\"."
                textSize = 13f
                setTextColor(subInk)
                setPadding(dp(6), dp(16), dp(6), dp(16))
            })
            return
        }
        convs.forEach { conv ->
            val selected = conv.id == activeConvId
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(8), dp(8), dp(8))
                background = glassShape(
                    this@AiChatActivity,
                    if (selected) tintColor() else 0x80000000.toInt(),
                    dark,
                    if (selected) 98 else 45,
                    12
                )
                setOnClickListener { openConversation(conv) }
                setOnLongClickListener {
                    showConversationMenu(conv)
                    true
                }
            }
            val av = ImageView(this)
            ThumbnailCache.load(this, CharacterStyle.from(conv.character), av)
            card.addView(av, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(8) })
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(this).apply {
                text = conv.title
                textSize = 13.5f
                setTextColor(ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val lastSnippet = conv.messages.lastOrNull()?.text?.replace("\n", " ") ?: conv.character
            col.addView(TextView(this).apply {
                text = "${conv.character} · ${AiChatHistory.formatTime(conv.updatedAt)}\n$lastSnippet"
                textSize = 11f
                setTextColor(subInk)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            card.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(TextView(this).apply {
                text = "⋮"
                textSize = 18f
                setTextColor(subInk)
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(4), dp(6), dp(4))
                setOnClickListener { showConversationMenu(conv) }
            })
            sidebarList.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
    }

    private fun showConversationMenu(conv: AiConversation) {
        AlertDialog.Builder(this)
            .setTitle(conv.title)
            .setItems(arrayOf("Rename conversation", "Delete conversation")) { _, idx ->
                when (idx) {
                    0 -> {
                        val input = EditText(this).apply {
                            setSingleLine()
                            setText(conv.title)
                            selectAll()
                        }
                        AlertDialog.Builder(this)
                            .setTitle("Rename chat")
                            .setView(input)
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Save") { _, _ ->
                                if (AiConversationStore.rename(this, conv.id, input.text.toString())) {
                                    renderChatHeader()
                                    renderSidebarList()
                                }
                            }
                            .show()
                    }
                    1 -> {
                        AiConversationStore.delete(this, conv.id)
                        if (activeConvId == conv.id) activeConvId = null
                        renderAll()
                    }
                }
            }
            .show()
    }

    private fun sendMessage(rawQuestion: String) {
        if (activeCancelToken != null) return
        val q = rawQuestion.trim()
        if (q.isEmpty()) return
        composerInput.setText("")
        hideKeyboard()

        val now = System.currentTimeMillis()
        var conv = activeConvId?.let { AiConversationStore.get(this, it) }
        if (conv == null) {
            conv = AiConversationStore.create(
                this,
                currentCharacter,
                AiConversationStore.buildTitleFromQuestion(q, currentCharacter.label)
            )
            activeConvId = conv.id
        }
        val historyBefore = conv.messages
        val userMsg = AiChatMessage(now, "user", q, now, currentCharacter.label)
        val nextTitle = if (historyBefore.isEmpty()) {
            AiConversationStore.buildTitleFromQuestion(q, currentCharacter.label)
        } else conv.title
        conv = AiConversationStore.upsert(
            this,
            conv.copy(title = nextTitle, character = currentCharacter.label, updatedAt = now, messages = historyBefore + userMsg)
        )

        dispatchAssistantRequest(conv.id, currentCharacter, historyBefore, q)
    }

    private fun retryMessage(assistantIndex: Int, question: String) {
        if (activeCancelToken != null) return
        val convId = activeConvId ?: return
        val conv = AiConversationStore.get(this, convId) ?: return
        val trimmedHistory = conv.messages.take(assistantIndex)
        val updated = AiConversationStore.upsert(this, conv.copy(messages = trimmedHistory, updatedAt = System.currentTimeMillis()))
        dispatchAssistantRequest(updated.id, CharacterStyle.from(updated.character), trimmedHistory.dropLast(1), question)
    }

    private fun dispatchAssistantRequest(
        convId: String,
        charStyle: CharacterStyle,
        historyBeforeQuestion: List<AiChatMessage>,
        question: String
    ) {
        val token = AiCancelToken()
        activeCancelToken = token
        streamingConvId = convId
        streamingText = ""
        waitingFirstToken = true
        renderChatHeader()
        updateModelSelectorBar()
        renderMessages()
        renderSidebarList()

        val lang = AiClient.selectedLanguage(cfg)
        thread {
            val reply = AiClient.askChat(
                c = applicationContext,
                character = charStyle,
                question = question,
                history = historyBeforeQuestion,
                languageOverride = lang,
                compactBubble = false,
                cancelToken = token,
                onStreamText = { partial ->
                    runOnUiThread {
                        if (isDestroyed || activeCancelToken !== token) return@runOnUiThread
                        waitingFirstToken = false
                        streamingText = partial
                        renderMessages(scrollToBottom = true)
                    }
                }
            )
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                activeCancelToken = null
                streamingConvId = null
                streamingText = ""
                waitingFirstToken = false

                val latestConv = AiConversationStore.get(this, convId)
                if (latestConv != null && !reply.cancelled) {
                    val ts = System.currentTimeMillis()
                    val assistantMsg = AiChatMessage(
                        id = ts,
                        role = "assistant",
                        text = reply.text,
                        timestamp = ts,
                        character = charStyle.label,
                        model = reply.modelUsed,
                        isError = !reply.ok
                    )
                    AiConversationStore.upsert(
                        this,
                        latestConv.copy(updatedAt = ts, messages = latestConv.messages + assistantMsg)
                    )
                }
                renderAll()
            }
        }
    }

    private fun chooseCharacterForChat() {
        val list = CharacterStyle.entries
        AlertDialog.Builder(this)
            .setTitle("Chat Character")
            .setItems(list.map { it.label }.toTypedArray()) { _, i ->
                currentCharacter = list[i]
                activeConvId?.let { id ->
                    AiConversationStore.get(this, id)?.let { conv ->
                        AiConversationStore.upsert(this, conv.copy(character = currentCharacter.label))
                    }
                }
                renderAll()
            }
            .show()
    }

    private fun chooseLanguage() {
        val langs = AiLanguage.entries
        AlertDialog.Builder(this)
            .setTitle("Reply Language")
            .setItems(langs.map { it.label }.toTypedArray()) { _, i ->
                cfg.put("aiLanguage", langs[i].id)
                updateLanguagePill()
            }
            .show()
    }

    private fun showQuickModelPicker() {
        val active = AiProviderStore.activeConfig(this)
        val cached = active.cachedModels
        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        cached.forEach { m ->
            val tag = buildList {
                if (m.equals(AiProtocol.SUGGESTED_MODEL, ignoreCase = true)) add("Suggested")
                if (m == active.defaultModel) add("Active")
            }
            items += if (tag.isEmpty()) m else "$m (${tag.joinToString(" · ")})"
            actions += {
                AiProviderStore.upsert(this, active.copy(defaultModel = m), makeActive = true)
                updateModelSelectorBar()
            }
        }
        items += "↻ Refresh models from ${active.name}"
        actions += {
            Toast.makeText(this, "Fetching /models from ${active.name}...", Toast.LENGTH_SHORT).show()
            thread {
                val res = AiClient.fetchModels(applicationContext, active)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    Toast.makeText(this, res.message, Toast.LENGTH_LONG).show()
                    updateModelSelectorBar()
                    if (res.ok) showQuickModelPicker()
                }
            }
        }
        items += "⇄ Switch provider / Manage AI Providers"
        actions += {
            val allConfigs = AiProviderStore.listConfigs(this)
            if (allConfigs.size > 1) {
                val names = allConfigs.map {
                    val mark = if (it.id == active.id) " ✓" else ""
                    "${it.name}$mark (${it.defaultModel.ifEmpty { it.provider.displayName }})"
                } + "Open AI Providers Screen..."
                AlertDialog.Builder(this)
                    .setTitle("Switch AI Provider")
                    .setItems(names.toTypedArray()) { _, idx ->
                        if (idx == names.lastIndex) {
                            startActivity(Intent(this, AiProvidersActivity::class.java))
                        } else {
                            AiProviderStore.setActive(this, allConfigs[idx].id)
                            updateModelSelectorBar()
                        }
                    }
                    .show()
            } else {
                startActivity(Intent(this, AiProvidersActivity::class.java))
            }
        }
        items += "✎ Enter custom model ID..."
        actions += {
            val input = EditText(this).apply {
                setSingleLine()
                setText(active.defaultModel.ifEmpty { AiProtocol.SUGGESTED_MODEL })
                selectAll()
            }
            AlertDialog.Builder(this)
                .setTitle("Model ID (${active.name})")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Use") { _, _ ->
                    val m = input.text.toString().trim()
                    if (m.isNotEmpty()) {
                        AiProviderStore.upsert(this, active.copy(defaultModel = m), makeActive = true)
                        updateModelSelectorBar()
                    }
                }
                .show()
        }

        AlertDialog.Builder(this)
            .setTitle("${active.name} · Model")
            .setItems(items.toTypedArray()) { _, idx -> actions[idx]() }
            .show()
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(composerInput.windowToken, 0)
    }
}
