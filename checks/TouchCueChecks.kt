package dev.steadyplay

import dev.steadyplay.lab.*
import dev.steadyplay.input.*

object TouchCueChecks {
    @JvmStatic fun main(args: Array<String>) {
        val cues = TouchCues()
        fun at(t: Long,x: Float, c: Contact = Contact.MOVE) = cues.accept(Sample(t,Stick(x,0f),c))
        check(at(0,0f,Contact.DOWN) == Pulse.ENGAGE)
        check(at(100,.84f) == Pulse.EDGE && at(120,.78f) == null && at(230,.84f) == null)
        check(at(350,1f) == Pulse.RIM && at(510,1f) == null)
        check(at(690,0f) == Pulse.CENTER && at(880,.05f) == null)
        check(at(900,0f,Contact.UP) == null && at(1100,.3f,Contact.DOWN) == Pulse.REGRIP)
        println("PASS  haptic transitions, suppression and regrip")
    }
}
