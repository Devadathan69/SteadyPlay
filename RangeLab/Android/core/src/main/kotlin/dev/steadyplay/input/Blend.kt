package dev.steadyplay.input

/** A constant strength for the whole run. No motion may linger after release. */
class Blend(private val filter: SteeringFilter, private val strength: Float) : SteeringFilter {
    init { require(strength in 0f..1f) }
    override fun reset() = filter.reset()
    override fun heldAt(ms: Long, latest: Stick): Stick =
        if (strength == 0f) latest else filter.heldAt(ms, latest)

    override fun apply(input: Sample): Stick {
        if (input.released) {
            reset()
            return Stick.ZERO
        }
        if (strength == 0f) return input.stick
        val result = filter.apply(input)
        if (strength == 1f) return result
        val raw = input.stick
        return Stick.normalized(raw.x + (result.x - raw.x) * strength, raw.y + (result.y - raw.y) * strength)
    }
}
