package dev.steadyplay.rangelab

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import dev.steadyplay.filter.Profile
import dev.steadyplay.performance.MovementSnapshot
import dev.steadyplay.range.RangeEngine

/** Shared native game window. Only the separately installed renderer supplies a companion link. */
abstract class RangeHostActivity : Activity() {
    private lateinit var bay: BayView
    private lateinit var hud: RangeHud
    private var resumed = false

    internal open fun companionControls(): CompanionControls? = null
    protected open fun initialProfile(rotation: Int): Profile? = null
    @Suppress("DEPRECATION")
    protected fun displayRotation(): Int = windowManager.defaultDisplay.rotation
    protected abstract fun saveMovement(snapshot: MovementSnapshot?)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (getSystemService(ActivityManager::class.java).deviceConfigurationInfo.reqGlEsVersion < 0x30000) {
            AlertDialog.Builder(this).setTitle("Range Lab")
                .setMessage("Range Lab needs OpenGL ES 3.0 on this device.")
                .setPositiveButton("Go back") { _, _ -> finish() }
                .setOnCancelListener { finish() }.show()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { preferredRefreshRate = 60f }
        bay = BayView(this)
        val rotation = displayRotation()
        val engine = RangeEngine(initialProfile(rotation), rotation)
        hud = RangeHud(this, bay, engine, companionControls(), ::saveMovement, ::finish)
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
        if (!::bay.isInitialized) return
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
        if (::bay.isInitialized) {
            syncFocus()
            bay.onPause()
        }
        super.onPause()
    }
}
