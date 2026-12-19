package dev.steadyplay.sdk

import dev.steadyplay.filter.MotionProfile
import dev.steadyplay.filter.Profile
import dev.steadyplay.filter.newLiveFilter
import dev.steadyplay.filter.withMotion
import dev.steadyplay.input.Blend
import dev.steadyplay.input.Contact
import dev.steadyplay.input.Motion
import dev.steadyplay.input.OneEuro
import dev.steadyplay.input.Raw
import dev.steadyplay.input.Sample
import dev.steadyplay.input.SteeringFilter
import dev.steadyplay.input.Stick

/**
 * One controller per virtual stick. Call on one thread, with the same monotonic
 * clock for touch timestamps and render times. Coordinates are right/down.
 * Construct a new controller between runs when changing the grip or settings.
 */
class SteadyController(
    strength: Float = 1f,
    profile: Profile? = null,
    motion: MotionProfile? = null
) {
    private val filter: SteeringFilter
    private var owner: Int? = null
    private var origin = 0L
    private var lastMs = 0L
    private var output = Stick.ZERO
    val active: Boolean get() = owner != null

    init {
        require(strength in 0f..1f) { "Strength must be in [0,1]" }
        require(motion == null || profile != null) { "Motion needs a matching touch profile" }
        filter = if (strength == 0f) Raw() else {
            val touch = if (profile == null) OneEuro() else newLiveFilter(profile)
            Blend(if (motion == null) touch else withMotion(touch, motion), strength)
        }
    }

    /** Consume chronological events including any history. An owner release always wins. */
    fun accept(
        pointer: Int,
        timeMs: Long,
        contact: Contact,
        position: Stick = Stick.ZERO,
        motion: Motion? = null
    ): Stick {
        if (contact == Contact.CANCEL) return cancel()
        if (contact == Contact.DOWN && owner == null && timeMs >= 0) {
            owner = pointer
            origin = timeMs
        } else {
            if (pointer != owner || contact == Contact.DOWN) return output
            if (contact == Contact.UP) return cancel()
            if (timeMs < lastMs) return output
        }
        lastMs = timeMs
        output = filter.apply(Sample(timeMs - origin, position, contact, motion))
        return output
    }

    /** Project a quiet hold without advancing recorded time or creating fake input. */
    fun read(timeMs: Long): Stick = if (!active) Stick.ZERO else
        filter.heldAt(maxOf(lastMs, timeMs) - origin, output)

    /** Reset immediately on focus loss, pause, cancellation or control destruction. */
    fun cancel(): Stick {
        owner = null
        output = Stick.ZERO
        filter.reset()
        return output
    }
}
