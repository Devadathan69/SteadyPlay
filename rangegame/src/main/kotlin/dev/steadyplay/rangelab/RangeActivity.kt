package dev.steadyplay.rangelab

import android.hardware.display.DisplayManager
import dev.steadyplay.filter.Grip
import dev.steadyplay.filter.Profile
import dev.steadyplay.performance.MovementExport
import dev.steadyplay.performance.MovementSnapshot
import dev.steadyplay.ultra.PlaySession

/** In-app entry point. Local HUD controls directly configure this Activity's RangeEngine. */
class RangeActivity : RangeHostActivity(), DisplayManager.DisplayListener {
    private var roundRotation: Int? = null

    override fun initialProfile(rotation: Int): Profile? {
        roundRotation = rotation
        return PlaySession.matching(Grip.LEFT, rotation)
    }

    override fun onStart() {
        super.onStart()
        getSystemService(DisplayManager::class.java).registerDisplayListener(this, null)
        checkRoundRotation()
    }

    override fun onStop() {
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(this)
        super.onStop()
    }

    override fun onDisplayChanged(displayId: Int) = checkRoundRotation()
    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit

    private fun checkRoundRotation() {
        // A 180-degree flip keeps Configuration.orientation == landscape.
        val rotation = roundRotation ?: return
        if (rotation != displayRotation() && !isFinishing) {
            roundRotation = null
            recreate() // New round; never replace a model on a live stick or recorded drive.
        }
    }

    override fun saveMovement(snapshot: MovementSnapshot?) =
        MovementExport.save(this, snapshot, "steadyplay-range-lab.csv")
}
