package com.naruto.minipet

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import kotlin.concurrent.thread

/**
 * Floating AI chat overlay triggered by double-tapping the pet:
 * 1) Prompt box: pet halts roaming, faces box, performs attentive reading animation while user types
 * 2) Sending: pet performs genuine head-tilt & blink thinking animation while staying anchored
 * 3) Answer bubble: stays visible until user explicitly clicks the corner ❌ button
 */
internal class AiChatOverlay(
    private val context: Context,
    private val wm: WindowManager,
    private val onChatStateChanged: (PetChatState, Boolean?) -> Unit,
    private val onTypingPulse: () -> Unit,
    private val onAnswerArrived: () -> Unit,
    private val onAccessLost: () -> Unit
) {
    private fun dp(n: Int) = (context.resources.displayMetrics.density * n).toInt()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeView: View? = null
    private var requestSeq = 0
    private var activeCancelToken: AiCancelToken? = null
    private var currentKind = Kind.NONE

    private enum class Kind { NONE, PROMPT, ANSWER }

    val isOpen get() = activeView != null || activeCancelToken != null
    val isPromptOpen get() = currentKind == Kind.PROMPT
    val isAnswerOpen get() = currentKind == Kind.ANSWER
    val isThinking get() = activeCancelToken != null

    fun dismiss() {
        requestSeq++
        activeCancelToken?.cancel()
        activeCancelToken = null
        currentKind = Kind.NONE
        mainHandler.removeCallbacksAndMessages(null)
        onChatStateChanged(PetChatState.NONE, null)
        activeView?.let { v ->
            if (v.isAttachedToWindow) runCatching { wm.removeViewImmediate(v) }
        }
        activeView = null
    }

    /** Dismisses only a pending keyboard prompt (never closes a persistent answer bubble). */
    fun dismissPromptOnly() {
        if (currentKind == Kind.PROMPT) dismiss()
    }

    fun openPrompt(
        areaW: Int,
        areaH: Int,
        petX: Int,
        petY: Int,
        petSize: Int,
        style: CharacterStyle,
        petPosition: () -> Pair<Int, Int> = { petX to petY }
    ) {
        dismiss()
        val cfg = PetConfig(context)
        val dark = cfg.dark()
        val ink = if (dark) Color.WHITE else 0xff2d243c.toInt()
        val sub = if (dark) 0xffd5c8ea.toInt() else 0xff625475.toInt()
        val widthPx = minOf(dp(296), (areaW - dp(24)).coerceAtLeast(dp(200)))

        val (boxX, boxY) = computePlacement(widthPx, dp(155), areaW, areaH, petX, petY, petSize)
        val boxCenterX = boxX + widthPx / 2f
        val petCenterX = petX + petSize / 2f
        val faceRight = boxCenterX >= petCenterX
        onChatStateChanged(PetChatState.READING, faceRight)

        val card = createCard(
            bgColor = cfg.color("color", style.accentHex),
            dark = dark,
            radiusDp = 20,
            hPadDp = 14,
            topPadDp = 10,
            bottomPadDp = 12,
            description = "AI chat prompt",
            handleBack = true,
            dismissOnOutside = true
        )

        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            TextView(context).apply {
                text = "Ask ${style.label}"
                textSize = 15f
                setTextColor(ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        header.addView(
            TextView(context).apply {
                text = "×"
                textSize = 20f
                setTextColor(sub)
                gravity = Gravity.CENTER
                contentDescription = "Close AI input"
                setOnClickListener { dismiss() }
            },
            dp(32),
            dp(32)
        )
        card.addView(header)

        if (!AiCredentialStore.hasKey(context)) {
            card.addView(
                TextView(context).apply {
                    text = "Add an API key in AI Providers to chat with ${style.label}."
                    textSize = 13f
                    setTextColor(sub)
                    setPadding(0, dp(4), 0, dp(8))
                }
            )
            card.addView(
                Button(context).apply {
                    text = "Open AI Providers"
                    isAllCaps = false
                    setOnClickListener {
                        dismiss()
                        context.startActivity(
                            Intent(context, AiProvidersActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        )
                    }
                }
            )
            currentKind = Kind.PROMPT
            attachAt(card, widthPx, boxX, boxY, focusable = false, watchOutside = true)
            return
        }

        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        val input = EditText(context).apply {
            hint = "Ask ${style.label}..."
            textSize = 14f
            setTextColor(ink)
            setHintTextColor(sub)
            maxLines = 2
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = glassShape(context, cfg.color("color", "#CDBBEC"), dark, 80, 14)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    if (!s.isNullOrEmpty()) onTypingPulse()
                }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })
        }
        val sendBtn = TextView(context).apply {
            text = "Send"
            textSize = 13f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0xff7658c7.toInt())
            }
            setPadding(dp(12), dp(8), dp(12), dp(8))
            contentDescription = "Send question"
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        row.addView(sendBtn, LinearLayout.LayoutParams(-2, -2))
        card.addView(row)

        fun submit() {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return
            context.getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(input.windowToken, 0)
            activeView?.let { v -> if (v.isAttachedToWindow) runCatching { wm.removeViewImmediate(v) } }
            activeView = null
            currentKind = Kind.NONE

            val token = ++requestSeq
            val cancel = AiCancelToken()
            activeCancelToken = cancel
            onChatStateChanged(PetChatState.THINKING, faceRight)

            thread {
                val reply = AiClient.ask(
                    c = context.applicationContext,
                    character = style,
                    question = q,
                    saveHistory = true,
                    cancelToken = cancel
                )
                mainHandler.post {
                    if (token != requestSeq) return@post
                    activeCancelToken = null
                    onChatStateChanged(PetChatState.NONE, null)
                    if (reply.cancelled) return@post
                    if (reply.ok) onAnswerArrived()
                    val (curX, curY) = petPosition()
                    showAnswerBubble(areaW, areaH, curX, curY, petSize, style, reply.text, reply.ok, reply.modelUsed, petPosition)
                }
            }
        }

        sendBtn.setOnClickListener { submit() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submit()
                true
            } else false
        }

        currentKind = Kind.PROMPT
        attachAt(card, widthPx, boxX, boxY, focusable = true, watchOutside = true)
        input.post {
            input.requestFocus()
            context.getSystemService(InputMethodManager::class.java)
                ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    /**
     * Displays a persistent compact rectangular answer bubble near the pet.
     * Deliberately ignores outside touches so tapping anywhere else never dismisses the answer;
     * user closes explicitly via the corner ❌ button.
     */
    private fun showAnswerBubble(
        areaW: Int,
        areaH: Int,
        petX: Int,
        petY: Int,
        petSize: Int,
        style: CharacterStyle,
        answerText: String,
        ok: Boolean = true,
        modelUsed: String = "",
        petPosition: () -> Pair<Int, Int> = { petX to petY }
    ) {
        activeView?.let { if (it.isAttachedToWindow) runCatching { wm.removeViewImmediate(it) } }
        activeView = null
        currentKind = Kind.ANSWER

        val cfg = PetConfig(context)
        val dark = cfg.dark()
        val ink = if (dark) Color.WHITE else 0xff2b233a.toInt()
        val sub = if (dark) 0xffd5c8ea.toInt() else 0xff625475.toInt()
        val widthPx = minOf(dp(286), (areaW - dp(20)).coerceAtLeast(dp(180)))

        val bubble = createCard(
            bgColor = cfg.color("color", style.accentHex),
            dark = dark,
            radiusDp = 18,
            hPadDp = 14,
            topPadDp = 10,
            bottomPadDp = 11,
            description = "AI answer bubble",
            handleBack = false,
            dismissOnOutside = false
        )

        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val titleText = if (ok) {
            if (modelUsed.isNotEmpty()) "${style.label} · ${modelUsed.substringAfterLast('/')}" else style.label
        } else {
            "${style.label} · Error"
        }
        header.addView(
            TextView(context).apply {
                text = titleText
                textSize = 12.5f
                setTextColor(sub)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        header.addView(
            TextView(context).apply {
                text = if (ok) "Ask" else "Providers"
                textSize = 11.5f
                setTextColor(ink)
                setPadding(dp(8), dp(4), dp(8), dp(4))
                background = glassShape(context, cfg.color("color", style.accentHex), dark, 88, 10)
                setOnClickListener {
                    if (ok) {
                        val (curX, curY) = petPosition()
                        openPrompt(areaW, areaH, curX, curY, petSize, style, petPosition)
                    } else {
                        dismiss()
                        context.startActivity(
                            Intent(context, AiProvidersActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        )
                    }
                }
            },
            LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
        )
        header.addView(
            TextView(context).apply {
                text = "✕"
                textSize = 15f
                setTextColor(ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                contentDescription = "Close AI answer"
                background = glassShape(context, cfg.color("color", style.accentHex), dark, 92, 16)
                setOnClickListener { dismiss() }
            },
            dp(30),
            dp(30)
        )
        bubble.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
        }
        val body = TextView(context).apply {
            text = answerText
            textSize = 13.5f
            setTextColor(ink)
            setLineSpacing(dp(2).toFloat(), 1.08f)
            setTextIsSelectable(true)
            setPadding(0, dp(2), 0, dp(2))
        }
        scroll.addView(body)
        bubble.addView(scroll, LinearLayout.LayoutParams(-1, LinearLayout.LayoutParams.WRAP_CONTENT))
        bubble.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val maxH = minOf(dp(210), (areaH * .34f).toInt())
            if (scroll.height > maxH) {
                scroll.layoutParams = (scroll.layoutParams as LinearLayout.LayoutParams).apply { height = maxH }
            }
        }

        val (bx, by) = computePlacement(widthPx, dp(220), areaW, areaH, petX, petY, petSize)
        attachAt(bubble, widthPx, bx, by, focusable = false, watchOutside = false)
    }

    private fun computePlacement(
        widthPx: Int,
        approxH: Int,
        areaW: Int,
        areaH: Int,
        petX: Int,
        petY: Int,
        petSize: Int
    ): Pair<Int, Int> {
        val margin = dp(8)
        val x = (petX + petSize / 2 - widthPx / 2).coerceIn(margin, (areaW - widthPx - margin).coerceAtLeast(margin))
        val aboveY = petY - approxH - dp(8)
        val y = if (aboveY >= dp(12)) {
            aboveY
        } else {
            (petY + petSize + dp(8)).coerceIn(margin, (areaH - approxH - margin).coerceAtLeast(margin))
        }
        return x to y
    }

    private fun createCard(
        bgColor: Int,
        dark: Boolean,
        radiusDp: Int,
        hPadDp: Int,
        topPadDp: Int,
        bottomPadDp: Int,
        description: String,
        handleBack: Boolean,
        dismissOnOutside: Boolean
    ): LinearLayout = object : LinearLayout(context) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (handleBack && event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                dismiss()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }.apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(hPadDp), dp(topPadDp), dp(hPadDp), dp(bottomPadDp))
        background = glassShape(context, bgColor, dark, 97, radiusDp)
        elevation = dp(6).toFloat()
        contentDescription = description
        if (dismissOnOutside) {
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE) {
                    dismiss()
                    true
                } else false
            }
        }
    }

    private fun attachAt(
        view: View,
        widthPx: Int,
        x: Int,
        y: Int,
        focusable: Boolean,
        watchOutside: Boolean
    ) {
        var flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (watchOutside) {
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        }
        val lp = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = x
            this.y = y
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            setTitle("Naruto AI chat")
        }
        try {
            wm.addView(view, lp)
            activeView = view
        } catch (_: WindowManager.BadTokenException) {
            onAccessLost()
        } catch (_: SecurityException) {
            onAccessLost()
        }
    }
}
