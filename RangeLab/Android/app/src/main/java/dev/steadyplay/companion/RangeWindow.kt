package dev.steadyplay.companion

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import dev.steadyplay.Palette
import dev.steadyplay.R
import kotlin.math.roundToInt

internal fun Context.dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

internal fun Context.plate(color: Int, radius: Int = 12, stroke: Int = 0) =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

internal fun Button.tint(fill: Int, foreground: Int) {
    background = RippleDrawable(ColorStateList.valueOf(0x366DA9AA),
        context.plate(fill, 10), null)
    setTextColor(foreground)
}

@SuppressLint("SetTextI18n")
internal fun Context.control(label: String, primary: Boolean = false, action: () -> Unit) =
    Button(this).apply {
        text = label
        isAllCaps = false
        minimumHeight = 0
        minHeight = 0
        minWidth = 0
        minimumWidth = 0
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setSingleLine()
        setPadding(dp(5), dp(2), dp(5), dp(2))
        setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, 2)
        stateListAnimator = null
        if (primary) tint(Palette.LIME, Palette.DARK) else tint(0xFF223641.toInt(), Palette.TEXT)
        setOnClickListener { action() }
    }

internal fun Context.caption(label: String, sp: Int, hue: Int = Palette.TEXT, bold: Boolean = false) =
    TextView(this).apply {
        text = label
        setTextColor(hue)
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        textSize = sp.toFloat()
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        includeFontPadding = false
    }

/** The one real window always matches the solid surface on screen. */
@SuppressLint("SetTextI18n", "RtlHardcoded")
internal class RangeWindow(
    service: Context,
    private val change: (Int, Int) -> Unit,
    private val expand: (Boolean) -> Unit,
    private val end: () -> Unit,
    private val unavailable: () -> Unit
) {
    private val context = run {
        val visual = if (Build.VERSION.SDK_INT >= 30) {
            val displays = service.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val screen = checkNotNull(displays.getDisplay(Display.DEFAULT_DISPLAY))
            service.createDisplayContext(screen)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else service
        ContextThemeWrapper(visual, R.style.Theme_SteadyPlay)
    }
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var surface: View? = null
    private var requested: TextView? = null
    private var applied: TextView? = null
    private var note: TextView? = null
    private var strength: TextView? = null
    private var handle: Button? = null
    private val modes = mutableListOf<Button>()
    private var data = PanelState()

    private fun px(n: Int) = context.dp(n)
    private fun row(h: Int) = LinearLayout.LayoutParams(-1, px(h))
    private fun cell(weight: Float = 1f, gap: Int = 0) =
        LinearLayout.LayoutParams(0, -1, weight).apply { marginStart = px(gap) }

    fun remove() {
        val view = surface
        surface = null
        if (view != null) runCatching { wm.removeViewImmediate(view) }
        modes.clear()
        requested = null
        applied = null
        note = null
        strength = null
        handle = null
    }

    fun show(panelOpen: Boolean, initial: PanelState) {
        remove()
        data = initial
        val area = context.resources.displayMetrics
        val width = if (panelOpen) minOf(px(366), area.widthPixels - px(12)) else px(48)
        val height = if (panelOpen) minOf(px(269), area.heightPixels - px(24)) else px(64)
        require(width > 0 && height > 0)
        val content = if (panelOpen) panel() else handleButton()
        val root = object : FrameLayout(context) {
            override fun onWindowVisibilityChanged(visibility: Int) {
                super.onWindowVisibilityChanged(visibility)
                if (visibility != VISIBLE && surface === this) {
                    postDelayed({
                        if (surface === this && isAttachedToWindow && windowVisibility != VISIBLE) unavailable()
                    }, 350L)
                }
            }
        }.apply {
            // An opaque rectangle means no transparent corner intercepts a touch.
            setBackgroundColor(Palette.PANEL)
            addView(content, FrameLayout.LayoutParams(-1, -1))
        }
        val params = WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH,
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
            x = if (panelOpen) px(6) else 0
            y = if (panelOpen) 0 else -minOf(px(48), area.heightPixels / 7)
            title = if (panelOpen) "SteadyPlay Range controls" else "SteadyPlay Range handle"
        }
        surface = root
        update(initial)
        wm.addView(root, params)
        root.postDelayed({
            if (surface === root && (!root.isAttachedToWindow || !root.isShown || root.windowVisibility != View.VISIBLE)) {
                unavailable()
            }
        }, 900L)
    }

    private fun handleButton(): View {
        val button = context.control("›") { expand(true) }
        button.background = context.plate(0xFF122632.toInt(), 0, 0xFF527078.toInt())
        button.typeface = Typeface.DEFAULT_BOLD
        button.setAutoSizeTextTypeUniformWithConfiguration(29, 39, 1, 2)
        handle = button
        return FrameLayout(context).apply {
            addView(button, FrameLayout.LayoutParams(-1, -1))
            addView(View(context).apply { setBackgroundColor(Palette.LIME) },
                FrameLayout.LayoutParams(px(4), -1, Gravity.END))
        }
    }

    private fun panel(): View {
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(11), px(6), px(11), px(6))
        }
        val bar = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        bar.addView(context.caption("SteadyPlay", 19, Palette.TEXT, true), cell())
        bar.addView(context.caption("●  Range connected", 12, Palette.LIME, true))
        body.addView(bar, row(32))
        val options = LinearLayout(context)
        listOf("Assist Off", "Standard", "Personalized").forEachIndexed { index, text ->
            val button = context.control(text) { change(index, data.slider) }
            modes.add(button)
            options.addView(button, cell(if (index == 2) 1.26f else 1f, if (index == 0) 0 else 5))
        }
        body.addView(options, row(48))
        val tune = LinearLayout(context)
        val level = context.caption("", 13, Palette.TEXT, true)
        strength = level
        tune.addView(level, LinearLayout.LayoutParams(px(108), -1))
        tune.addView(SeekBar(context).apply {
            contentDescription = "Requested assist strength"
            max = 100
            progress = data.slider
            progressTintList = ColorStateList.valueOf(Palette.LIME)
            thumbTintList = ColorStateList.valueOf(Palette.LIME)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) change(data.requested.mode, value)
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }, cell())
        body.addView(tune, row(48))
        fun line(color: Int, bold: Boolean = false) = context.caption("", 14, color, bold).also {
            it.setSingleLine()
            it.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, 2)
            body.addView(it, row(25))
        }
        requested = line(Palette.MUTED)
        applied = line(Palette.CYAN, true)
        note = line(Palette.GOLD)
        val actions = LinearLayout(context)
        actions.addView(context.control("Close Panel", true) { expand(false) }, cell())
        val stop = context.control("End Session") { end() }
        stop.tint(0xFF33242D.toInt(), 0xFFFFABA7.toInt())
        actions.addView(stop, cell(1f, 6))
        body.addView(actions, row(48).apply { topMargin = px(6) })
        return ScrollView(context).apply {
            setBackgroundColor(Palette.PANEL)
            isFillViewport = true
            addView(body)
        }
    }

    fun update(state: PanelState) {
        data = state
        val appliedText = state.applied?.label() ?: "Waiting for game"
        handle?.contentDescription = "Open SteadyPlay panel. Applied $appliedText"
        handle?.setTextColor(if (state.pending) Palette.GOLD else Palette.LIME)
        strength?.text = "Strength  ${state.slider}%"
        requested?.text = "Requested     ${state.requested.label()}"
        applied?.text = "Applied           $appliedText"
        val warning = when {
            state.pending -> "Waiting for Range Lab to apply this change"
            state.requested.mode == 2 && state.calibrated != true -> "Fallback active. Calibrate in Range Lab first."
            state.requested.mode != 0 && state.slider == 0 -> "Zero strength uses raw movement."
            state.requested != state.applied -> "Range Lab has applied a fallback."
            state.calibrated != true -> "Personalized needs calibration in Range Lab."
            else -> "Local calibration ready. Close to resume."
        }
        note?.text = warning
        note?.setTextColor(if (state.pending || state.requested != state.applied) Palette.GOLD else Palette.MUTED)
        modes.forEachIndexed { i, view ->
            val selected = state.requested.mode == i
            if (!view.isActivated || view.isSelected != selected) {
                view.isActivated = true
                view.isSelected = selected
                if (selected) view.tint(Palette.LIME, Palette.DARK)
                else view.tint(0xFF223641.toInt(), Palette.TEXT)
            }
        }
    }
}
