package dev.steadyplay.rangelab

import dev.steadyplay.performance.MovementExport
import dev.steadyplay.performance.MovementSnapshot
import dev.steadyplay.range.CompanionLink

/** Standalone APK only: its settings can also come from the signed companion. */
class RangeActivity : RangeHostActivity() {
    private var link: CompanionLink? = null

    internal override fun companionControls(): CompanionControls {
        val remote = CompanionLink(this)
        link = remote
        return object : CompanionControls {
            override fun resume() = remote.resume()
            override fun pause() = remote.pause()
            override fun poll() = remote.poll()
            override fun acknowledge(sequence: Int, mode: Int, strength: Int, calibrated: Boolean) =
                remote.acknowledge(sequence, mode, strength, calibrated)
        }
    }

    override fun saveMovement(snapshot: MovementSnapshot?) =
        MovementExport.save(this, snapshot, "steadyplay-range-lab.csv")

    override fun onDestroy() {
        link?.dispose()
        super.onDestroy()
    }
}
