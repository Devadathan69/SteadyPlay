package dev.steadyplay.rangelab

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import dev.steadyplay.performance.MovementExport
import dev.steadyplay.range.CompanionLink

/** Optional native demo host. All gesture ownership, simulation and acknowledgements stay on main. */
class RangeActivity : Activity() {
    private lateinit var bay: BayView
    private lateinit var hud: RangeHud
    private lateinit var link: CompanionLink
    private var resumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { preferredRefreshRate = 60f }
        link = CompanionLink(this)
        bay = BayView(this)
        hud = RangeHud(this, bay, link) { MovementExport.save(this, it, "steadyplay-range-lab.csv") }
        setContentView(FrameLayout(this).apply {
            addView(bay)
            addView(hud)
        })
        if (Build.VERSION.SDK_INT >= 28) {
            hud.setOnApplyWindowInsetsListener { view, insets ->
                val cut = insets.displayCutout
                val side = maxOf(cut?.safeInsetLeft ?: 0, cut?.safeInsetRight ?: 0)
                val top = maxOf(cut?.safeInsetTop ?: 0, cut?.safeInsetBottom ?: 0)
                // Symmetric padding keeps the aiming reticle on the optical axis.
                view.setPadding(side, top, side, top)
                insets
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun syncFocus() {
        val active = resumed && hasWindowFocus()
        if (active) {
            if (Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.apply {
                    systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsets.Type.systemBars())
                }
            } else {
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
        }
        hud.setPlaying(active)
    }

    override fun onResume() {
        super.onResume()
        bay.onResume()
        resumed = true
        syncFocus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::hud.isInitialized) syncFocus()
    }

    override fun onPause() {
        resumed = false
        syncFocus()
        bay.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        link.dispose()
        super.onDestroy()
    }
}
