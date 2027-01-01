package com.rose.os.platform.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.rose.os.MainActivity
import com.rose.os.platform.voice.WakeState
import kotlin.math.abs

/**
 * Lightweight, native-view floating assistant overlay (draggable 48dp glowing orb + expandable compact sheet).
 * Lets the user talk to ROSE, read the current screen, request on-demand screenshot analysis, or stop tasks
 * while inside Chrome, WhatsApp, YouTube, or any other Android app.
 */
class OverlayAssistantController(
    private val context: Context,
    private val onSpeakClick: () -> Unit,
    private val onReadScreenClick: () -> Unit,
    private val onVisualAnalyzeClick: () -> Unit,
    private val onTextSubmit: (String) -> Unit,
    private val onStopClick: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var orbView: View? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var orbDrawable: GradientDrawable? = null
    private var orbLabel: TextView? = null

    private var sheetView: View? = null
    private var sheetParams: WindowManager.LayoutParams? = null
    private var sheetBorder: GradientDrawable? = null
    private var sheetStateText: TextView? = null
    private var sheetBodyText: TextView? = null
    private var sheetInput: EditText? = null
    private var autoCollapseRunnable: Runnable? = null

    private var currentWakeState: WakeState = WakeState.LISTENING
    private var currentMessage: String = "Tap Speak or Screen to interact over this app."
    private var isExpanded = false

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).toInt()

    private fun accentColorFor(state: WakeState): Int = when (state) {
        WakeState.IDLE -> AndroidColor.parseColor("#64748B")
        WakeState.LISTENING -> AndroidColor.parseColor("#00D9FF")
        WakeState.WAKE_DETECTED -> AndroidColor.parseColor("#38BDF8")
        WakeState.PROCESSING -> AndroidColor.parseColor("#A78BFA")
        WakeState.SPEAKING -> AndroidColor.parseColor("#22D3EE")
        WakeState.TEMPORARILY_PAUSED -> AndroidColor.parseColor("#94A3B8")
        WakeState.ERROR -> AndroidColor.parseColor("#F59E0B")
    }

    fun canShow(): Boolean = Settings.canDrawOverlays(context)

    fun isOrbVisible(): Boolean = orbView != null

    fun showOrb() {
        if (!canShow()) return
        mainHandler.post {
            if (orbView != null) {
                refreshColors()
                return@post
            }
            runCatching {
                val windowManager = wm ?: (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).also { wm = it }
                val size = dp(48)
                val accent = accentColorFor(currentWakeState)
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(AndroidColor.argb(238, 9, 14, 28))
                    setStroke(dp(2), accent)
                }
                orbDrawable = bg

                val label = TextView(context).apply {
                    text = "R"
                    setTextColor(accent)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    background = bg
                    contentDescription = "ROSE Floating Assistant"
                }
                orbLabel = label

                val lp = WindowManager.LayoutParams(
                    size,
                    size,
                    overlayWindowType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.END
                    x = dp(12)
                    y = dp(200)
                }
                attachDragAndTap(label, lp, windowManager)
                orbParams = lp
                orbView = label
                windowManager.addView(label, lp)
            }
        }
    }

    fun hideOrb() {
        mainHandler.post {
            collapseSheetInternal()
            orbView?.let { v -> runCatching { wm?.removeView(v) } }
            orbView = null
            orbParams = null
            orbDrawable = null
            orbLabel = null
        }
    }

    fun updateState(state: WakeState, message: String? = null, showSheetBriefly: Boolean = false, autoCollapseMs: Long = 9_000L) {
        currentWakeState = state
        if (!message.isNullOrBlank()) {
            currentMessage = message
        }
        mainHandler.post {
            refreshColors()
            sheetStateText?.text = "ROSE · ${state.label.uppercase()}"
            sheetBodyText?.text = currentMessage
            if (showSheetBriefly && canShow()) {
                if (orbView == null) showOrb()
                expandSheetInternal(requestKeyboardFocus = false)
                scheduleAutoCollapse(autoCollapseMs)
            }
        }
    }

    fun toggleSheet() {
        mainHandler.post {
            if (isExpanded) collapseSheetInternal() else expandSheetInternal(requestKeyboardFocus = false)
        }
    }

    fun release() {
        mainHandler.post {
            cancelAutoCollapse()
            collapseSheetInternal()
            orbView?.let { v -> runCatching { wm?.removeView(v) } }
            orbView = null
            orbParams = null
            orbDrawable = null
            orbLabel = null
        }
    }

    private fun refreshColors() {
        val accent = accentColorFor(currentWakeState)
        orbDrawable?.setStroke(dp(2), accent)
        orbLabel?.setTextColor(accent)
        sheetBorder?.setStroke(dp(1), ColorAlpha(accent, 140))
        sheetStateText?.setTextColor(accent)
    }

    private fun ColorAlpha(color: Int, alpha: Int): Int =
        AndroidColor.argb(alpha, AndroidColor.red(color), AndroidColor.green(color), AndroidColor.blue(color))

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragAndTap(view: View, lp: WindowManager.LayoutParams, windowManager: WindowManager) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        val slop = dp(8)
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (touchX - event.rawX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    lp.x = (startX + dx).coerceAtLeast(dp(4))
                    lp.y = (startY + dy).coerceAtLeast(dp(48))
                    runCatching { windowManager.updateViewLayout(view, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        toggleSheet()
                    } else {
                        // Snap cleanly near right/left margin based on screen width
                        val screenW = context.resources.displayMetrics.widthPixels
                        val mid = screenW / 2
                        lp.x = if (lp.x + dp(24) < mid) dp(10) else (screenW - dp(58)).coerceAtLeast(dp(10))
                        runCatching { windowManager.updateViewLayout(view, lp) }
                    }
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private fun expandSheetInternal(requestKeyboardFocus: Boolean) {
        if (!canShow()) return
        cancelAutoCollapse()
        val windowManager = wm ?: (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).also { wm = it }
        if (sheetView != null) {
            sheetBodyText?.text = currentMessage
            sheetStateText?.text = "ROSE · ${currentWakeState.label.uppercase()}"
            updateSheetFocusability(requestKeyboardFocus)
            isExpanded = true
            return
        }

        val accent = accentColorFor(currentWakeState)
        val border = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(AndroidColor.argb(242, 9, 13, 25))
            setStroke(dp(1), ColorAlpha(accent, 140))
        }
        sheetBorder = border

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = border
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        // Header row
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val stateTitle = TextView(context).apply {
            text = "ROSE · ${currentWakeState.label.uppercase()}"
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            letterSpacing = 0.12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        sheetStateText = stateTitle

        val openBtn = TextView(context).apply {
            text = "Open"
            setTextColor(AndroidColor.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener {
                collapseSheetInternal()
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            }
        }
        val closeBtn = TextView(context).apply {
            text = "×"
            setTextColor(AndroidColor.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setPadding(dp(8), 0, dp(2), 0)
            setOnClickListener { collapseSheetInternal() }
        }
        header.addView(stateTitle)
        header.addView(openBtn)
        header.addView(closeBtn)
        root.addView(header)

        // Body message
        val body = TextView(context).apply {
            text = currentMessage
            setTextColor(AndroidColor.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 6
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8), 0, dp(10))
        }
        sheetBodyText = body
        root.addView(body)

        // Quick action chips row
        val chipRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chipRow.addView(makeChip("Speak", "#00D9FF") {
            cancelAutoCollapse()
            onSpeakClick()
        })
        chipRow.addView(spacer(dp(6)))
        chipRow.addView(makeChip("Screen", "#38BDF8") {
            cancelAutoCollapse()
            onReadScreenClick()
        })
        chipRow.addView(spacer(dp(6)))
        chipRow.addView(makeChip("Vision", "#A78BFA") {
            cancelAutoCollapse()
            onVisualAnalyzeClick()
        })
        chipRow.addView(spacer(dp(6)))
        chipRow.addView(makeChip("Stop", "#F87171") {
            onStopClick()
        })
        root.addView(chipRow)

        // Inline input row
        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val inputBg = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(AndroidColor.argb(220, 20, 27, 46))
            setStroke(dp(1), AndroidColor.parseColor("#334155"))
        }
        val edit = EditText(context).apply {
            hint = "Ask ROSE..."
            setHintTextColor(AndroidColor.parseColor("#64748B"))
            setTextColor(AndroidColor.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            background = inputBg
            setPadding(dp(10), dp(7), dp(10), dp(7))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                cancelAutoCollapse()
                updateSheetFocusability(true)
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) cancelAutoCollapse()
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    submitInput()
                    true
                } else false
            }
        }
        sheetInput = edit

        val sendBtn = makeChip("Send", "#22D3EE") { submitInput() }.apply {
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginStart = dp(6)
            layoutParams = lp
        }
        inputRow.addView(edit)
        inputRow.addView(sendBtn)
        root.addView(inputRow)

        val maxW = minOf(context.resources.displayMetrics.widthPixels - dp(24), dp(340))
        val lp = WindowManager.LayoutParams(
            maxW,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            (if (requestKeyboardFocus) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(76)
        }
        runCatching {
            windowManager.addView(root, lp)
            sheetView = root
            sheetParams = lp
            isExpanded = true
        }
    }

    private fun submitInput() {
        val text = sheetInput?.text?.toString()?.trim().orEmpty()
        if (text.isBlank()) return
        sheetInput?.setText("")
        updateSheetFocusability(false)
        currentMessage = "Working on: $text"
        sheetBodyText?.text = currentMessage
        onTextSubmit(text)
    }

    private fun updateSheetFocusability(focusable: Boolean) {
        val view = sheetView ?: return
        val lp = sheetParams ?: return
        lp.flags = if (focusable) {
            (lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv())
        } else {
            (lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        }
        runCatching { wm?.updateViewLayout(view, lp) }
        if (focusable) {
            sheetInput?.requestFocus()
        }
    }

    private fun collapseSheetInternal() {
        cancelAutoCollapse()
        sheetView?.let { v -> runCatching { wm?.removeView(v) } }
        sheetView = null
        sheetParams = null
        sheetBorder = null
        sheetStateText = null
        sheetBodyText = null
        sheetInput = null
        isExpanded = false
    }

    private fun scheduleAutoCollapse(delayMs: Long) {
        cancelAutoCollapse()
        autoCollapseRunnable = Runnable {
            if (sheetInput?.hasFocus() != true) {
                collapseSheetInternal()
            }
        }.also { mainHandler.postDelayed(it, delayMs) }
    }

    private fun cancelAutoCollapse() {
        autoCollapseRunnable?.let { mainHandler.removeCallbacks(it) }
        autoCollapseRunnable = null
    }

    private fun makeChip(label: String, colorHex: String, onClick: () -> Unit): TextView {
        val color = AndroidColor.parseColor(colorHex)
        val bg = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(ColorAlpha(color, 36))
            setStroke(dp(1), ColorAlpha(color, 130))
        }
        return TextView(context).apply {
            text = label
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = bg
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { onClick() }
        }
    }

    private fun spacer(widthPx: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(widthPx, 1)
    }

    private fun overlayWindowType(): Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
}
