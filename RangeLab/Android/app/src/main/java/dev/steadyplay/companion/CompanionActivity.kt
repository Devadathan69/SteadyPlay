package dev.steadyplay.companion

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.steadyplay.MainActivity
import dev.steadyplay.Palette

/** The launcher is the sole place an overlay session can be armed. */
@SuppressLint("SetTextI18n")
class CompanionActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var summary: TextView
    private lateinit var action: Button
    private lateinit var open: Button
    private lateinit var stop: Button
    private var denied = false
    private var waiting = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        denied = state?.getBoolean("denied") ?: false
        waiting = state?.getBoolean("waiting") ?: false
        val landscape = resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
        val page = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Palette.DARK)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(b.left, b.top, b.right, b.bottom)
                }
                insets
            }
        }
        val body = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val gap = dp(if (landscape) 15 else 20)
            setPadding(gap, gap, gap, gap)
        }
        page.addView(body, FrameLayout.LayoutParams(-1, -2))
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val mark = caption("SteadyPlay", 37, Palette.TEXT, true).apply {
            letterSpacing = -.045f
            typeface = Typeface.create("sans-serif-black", Typeface.ITALIC)
        }
        hero.addView(mark)
        hero.addView(caption("C O M P A N I O N", 12, Palette.LIME, true))
        val artHeight = if (landscape) 137 else (resources.configuration.screenHeightDp / 5).coerceIn(96, 206)
        hero.addView(StickArt(this), LinearLayout.LayoutParams(-1, dp(artHeight)))
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (landscape) {
            body.addView(hero, LinearLayout.LayoutParams(0, -2, .87f))
            body.addView(panel, LinearLayout.LayoutParams(0, -2, 1.13f))
        } else {
            body.addView(hero, LinearLayout.LayoutParams(-1, -2))
            body.addView(panel, LinearLayout.LayoutParams(-1, -2))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = plate(Palette.PANEL, 20, 0xFF29434D.toInt())
            val pad = dp(if (landscape) 13 else 18)
            setPadding(pad, pad, pad, pad)
        }
        fun spacing(gap: Int, height: Int = -2) =
            LinearLayout.LayoutParams(-1, if (height < 0) height else dp(height)).apply { topMargin = dp(gap) }
        status = caption("", 13, Palette.LIME, true)
        card.addView(status)
        card.addView(caption("Range Lab", 28, Palette.TEXT, true), spacing(5))
        summary = caption("", 15, 0xFFD3E1E6.toInt()).apply { setLineSpacing(0f, 1.1f) }
        card.addView(summary, spacing(6))
        action = control("Start session", true) { startSession() }
        open = control("Open Range Lab", true) { launchGame() }
        stop = control("End Session") {
            RangeSession.stop()
            refresh()
        }
        card.addView(action, spacing(14, 50))
        card.addView(open, spacing(14, 50))
        card.addView(stop, spacing(7, 48))
        panel.addView(card)
        panel.addView(control("Play rover demo") { startActivity(Intent(this, MainActivity::class.java)) },
            spacing(12, 50))
        panel.addView(caption("Only settings cross between apps. Calibration and touch input stay in Range Lab.",
            13, Palette.MUTED).apply { gravity = Gravity.CENTER }, spacing(12))
        setContentView(page)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("waiting", waiting)
        outState.putBoolean("denied", denied)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (RangeSession.armed && !Settings.canDrawOverlays(this)) {
            RangeSession.stop()
            denied = true
        }
        refresh()
    }

    private fun refresh() {
        val ready = RangeSession.armed
        val installed = RangeSession.trustedGame(this) != null
        val failure = RangeSession.failure
        status.text = when {
            !installed -> "●  Waiting for the paired APK"
            ready -> "●  Session ready  /  Waiting for game"
            denied || failure != null -> "●  Floating control unavailable"
            else -> "○  Session off"
        }
        status.setTextColor(if (ready && installed) Palette.LIME else Palette.GOLD)
        summary.text = when {
            !installed -> "Install Range Lab from the same demo build. The rover works without it."
            ready -> "Open the game and tap the left edge handle. Close the panel to play. Switching apps hides the handle."
            failure != null -> failure
            denied -> "Display access is off. Use Range Lab’s local settings, or tap Retry when you want to enable the handle."
            else -> "Start a session to show the edge handle over Range Lab. If prompted, select SteadyPlay Companion and allow display over other apps."
        }
        action.text = if (denied || failure != null) "Retry session" else "Start session"
        action.visibility = if (!ready && installed) View.VISIBLE else View.GONE
        action.isEnabled = !waiting
        open.visibility = if (installed && (ready || denied || failure != null)) View.VISIBLE else View.GONE
        open.text = if (ready) "Open Range Lab" else "Open Range Lab without overlay"
        stop.visibility = if (ready) View.VISIBLE else View.GONE
    }

    @Suppress("DEPRECATION")
    private fun startSession() {
        if (waiting) return
        if (Settings.canDrawOverlays(this)) {
            denied = false
            RangeSession.start()
            refresh()
            return
        }
        waiting = true
        action.isEnabled = false
        val page = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        try {
            startActivityForResult(page, REQUEST)
        } catch (_: RuntimeException) {
            waiting = false
            denied = true
            refresh()
        }
    }

    @Deprecated("Settings has no result code. Read the actual overlay grant.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST || !waiting) return
        waiting = false
        denied = !Settings.canDrawOverlays(this)
        if (!denied) RangeSession.start()
        refresh()
    }

    private fun launchGame() {
        val intent = packageManager.getLaunchIntentForPackage(RangeSession.GAME)
        if (intent == null || RangeSession.trustedGame(this) == null) {
            refresh()
            return
        }
        try {
            startActivity(intent)
        } catch (_: RuntimeException) {
            Toast.makeText(this, "Open Range Lab from its launcher icon.", Toast.LENGTH_LONG).show()
        }
    }

    private companion object { const val REQUEST = 701 }
}

private class StickArt(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = RadialGradient(0f, 0f, 104f, 0x372C9395, 0x002C9395, Shader.TileMode.CLAMP)
    private val cap = LinearGradient(-50f, -50f, 35f, 45f, 0xFFE3FFAB.toInt(),
        0xFFA2D74A.toInt(), Shader.TileMode.CLAMP)

    override fun onDraw(c: Canvas) {
        c.save()
        c.translate(width / 2f, height / 2f)
        val scale = minOf(width, height) / 213f
        c.scale(scale, scale)
        p.style = Paint.Style.FILL
        p.shader = glow
        c.drawCircle(0f, 0f, 104f, p)
        p.shader = null
        p.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 48) {
            val major = i % 12 == 0
            p.strokeWidth = if (major) 3f else 1.5f
            p.color = if (major) Palette.CYAN else 0xFF466A77.toInt()
            c.drawLine(0f, -75f, 0f, if (major) -91f else -81f, p)
            c.rotate(7.5f)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.1f
        p.color = 0xFF37616A.toInt()
        c.drawCircle(0f, 0f, 64f, p)
        p.color = Palette.LIME
        c.drawArc(-64f, -64f, 64f, 64f, -93f, 84f, false, p)
        c.translate(13f, -13f)
        c.drawCircle(0f, 0f, 46f, p)
        p.style = Paint.Style.FILL
        p.shader = cap
        c.drawCircle(0f, 0f, 40f, p)
        p.shader = null
        p.color = Palette.DARK
        p.style = Paint.Style.STROKE
        p.strokeWidth = 7f
        c.rotate(29f)
        c.drawLine(-14f, 13f, 0f, -17f, p)
        c.drawLine(0f, -17f, 14f, 13f, p)
        c.drawLine(-14f, 13f, 0f, 6f, p)
        c.drawLine(0f, 6f, 14f, 13f, p)
        c.restore()
    }
}
