package dev.steadyplay

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.steadyplay.iqoolab.LabActivity
import dev.steadyplay.ultra.PlaySession
import kotlin.math.roundToInt

/** The single public entry point. All destinations run inside this task and application. */
class HomeActivity : Activity() {
    private lateinit var session: Button
    private lateinit var note: TextView
    private var expanded = false
    private val labRequest = 3401
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private fun row(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun shape(fill: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(radius).toFloat()
    }
    private fun label(id: Int, size: Float, color: Int, font: String = "sans-serif") = TextView(this).apply {
        setText(id); textSize = size; setTextColor(color); typeface = Typeface.create(font, Typeface.NORMAL)
        includeFontPadding = false
    }
    private fun heading(view: View) { if (Build.VERSION.SDK_INT >= 28) view.isAccessibilityHeading = true }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val viewport = FrameLayout(this).apply {
            setBackgroundColor(Palette.DARK)
            if (Build.VERSION.SDK_INT >= 30) setOnApplyWindowInsetsListener { view, insets ->
                val s = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(s.left, s.top, s.right, s.bottom); insets
            } else fitsSystemWindows = true
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val wide = resources.configuration.screenWidthDp >= 680
        viewport.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        val center = FrameLayout(this)
        scroll.addView(center)
        val body = column().apply { setPadding(dp(if (wide) 30 else 20), dp(20), dp(if (wide) 30 else 20), dp(24)) }
        center.addView(body, FrameLayout.LayoutParams(if (resources.configuration.screenWidthDp > 1000) dp(1000) else -1, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        val brand = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        brand.addView(ImageView(this).apply { setImageResource(R.drawable.steering_mark); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, LinearLayout.LayoutParams(dp(29), dp(29)))
        brand.addView(label(R.string.home_name, 20f, Palette.TEXT, "sans-serif-medium"), LinearLayout.LayoutParams(-2,-2).apply { marginStart = dp(9) })
        body.addView(brand, row())

        val sections = LinearLayout(this).apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        body.addView(sections, row(14))
        val game = column().apply { background = shape(Palette.PANEL, 20); clipToOutline = true }
        sections.addView(game, if (wide) LinearLayout.LayoutParams(0, -2, 1.15f) else row())
        game.addView(BayArtwork(this), LinearLayout.LayoutParams(-1, dp(if (wide) 100 else 125)))
        val gameText = column().apply { setPadding(dp(18), dp(14), dp(18), dp(16)) }
        game.addView(gameText, row())
        gameText.addView(label(R.string.home_range, 26f, Palette.TEXT, "sans-serif-medium").apply { heading(this) }, row())
        gameText.addView(label(R.string.home_range_copy, 15f, Palette.MUTED), row(5))
        gameText.addView(Button(this).apply {
            setText(R.string.home_play); textSize = 16f; isAllCaps = false; setTextColor(Palette.DARK)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); minHeight = dp(50)
            background = RippleDrawable(ColorStateList.valueOf(0x44121e19), shape(Palette.LIME, 12), null)
            setOnClickListener { startActivity(Intent(this@HomeActivity, dev.steadyplay.rangelab.RangeActivity::class.java)) }
        }, row(14))

        val tools = column()
        sections.addView(tools, if (wide) LinearLayout.LayoutParams(0,-2,1f).apply { marginStart = dp(26) } else row(24))
        fun LinearLayout.destination(name: Int, description: Int, open: () -> Unit) {
            val action = Button(this@HomeActivity).apply {
                val title = getString(name); val copy = getString(description)
                text = android.text.SpannableString("$title\n$copy").apply {
                    setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, title.length, 0)
                    setSpan(android.text.style.RelativeSizeSpan(.88f), title.length + 1, length, 0)
                    setSpan(android.text.style.ForegroundColorSpan(Palette.MUTED), title.length + 1, length, 0)
                }
                isAllCaps = false; textSize = 17f; setTextColor(Palette.TEXT); gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(dp(12),dp(14),dp(12),dp(14)); setLineSpacing(dp(2).toFloat(),1f)
                minHeight = dp(68); stateListAnimator = null
                background = RippleDrawable(ColorStateList.valueOf(0x443d685d), shape(Palette.DARK, 8), null)
                setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.home_chevron,0); compoundDrawablePadding = dp(12)
                setOnClickListener { open() }
            }
            addView(action, row()); addView(View(this@HomeActivity).apply { setBackgroundColor(0xff26343b.toInt()) },LinearLayout.LayoutParams(-1,dp(1)))
        }
        tools.destination(R.string.home_setup, R.string.home_setup_copy) { openLab(LabActivity.Entry.CALIBRATE) }
        note = label(R.string.home_ready,14f,Palette.CYAN)
        tools.addView(note,row(8))
        val extras = column()
        expanded = state?.getBoolean("expanded") ?: false
        val more = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            isAllCaps = false; minHeight = dp(48); setTextColor(Palette.MUTED)
            setText(if (expanded) R.string.home_less else R.string.home_more)
            setOnClickListener {
                expanded = !expanded; extras.visibility = if (expanded) View.VISIBLE else View.GONE
                setText(if (expanded) R.string.home_less else R.string.home_more)
            }
        }
        tools.addView(more,row()); tools.addView(extras,row()); extras.visibility = if (expanded) View.VISIBLE else View.GONE
        extras.destination(R.string.home_lab, R.string.home_lab_copy) { openLab() }
        extras.destination(R.string.home_rover, R.string.home_rover_copy) { startActivity(Intent(this, MainActivity::class.java)) }
        session = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            setText(R.string.home_clear_session); isAllCaps = false; minHeight = dp(48)
            setTextColor(Palette.CYAN); setOnClickListener { PlaySession.clear(); refreshSession() }
        }
        extras.addView(session, row(6)); refreshSession()
        setContentView(viewport)
    }

    @Suppress("DEPRECATION")
    private fun openLab(entry: LabActivity.Entry = LabActivity.Entry.HOME) = startActivityForResult(LabActivity.sharedIntent(this, entry, PlaySession.touch), labRequest)

    @Deprecated("Native activity results avoid an AndroidX dependency")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == labRequest && resultCode == RESULT_OK) {
            LabActivity.returnedTouch(data)?.let { PlaySession.share(it); refreshSession() }
        }
    }

    private fun refreshSession() {
        session.visibility = if (PlaySession.touch == null) View.GONE else View.VISIBLE
        note.visibility = session.visibility
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putBoolean("expanded", expanded) }

    override fun onResume() { super.onResume(); refreshSession() }
    override fun onDestroy() { if (isFinishing) PlaySession.clear(); super.onDestroy() }
}
