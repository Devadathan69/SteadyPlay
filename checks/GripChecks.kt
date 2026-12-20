package dev.steadyplay

import dev.steadyplay.input.*
import dev.steadyplay.lab.*

object GripChecks {
    @JvmStatic fun main(args: Array<String>) {
        val rest = Motion(2f, 0f,0f,0f,0f,0f,9.8f)
        val taps = (1..9).map { GripTap(500L*it, Stick.ZERO, rest) }
        val trace = taps.map { Sample(it.ms+20, Stick(.02f,0f), Contact.MOVE, rest.copy(gyroY=.1f)) }
        check(GripModel.fit(trace.map { it.copy(motion=null) },taps) == null)
        check(GripModel.fit(trace.dropLast(1)+trace.last().copy(stick=Stick(-.02f,0f)),taps) == null)
        val sync = GripSync(GripModel.fit(trace,taps)!!)
        sync.apply(Sample(0, Stick.ZERO, Contact.DOWN))
        sync.pressed(taps.first())
        val s = trace.first()
        check(sync.apply(s.copy(motion=rest)) == s.stick)
        val output = sync.apply(s)
        check(output.x in .007f.. .009f && sync.heldAt(800,output) == s.stick)
        val turn = s.copy(stick=Stick(.2f,0f))
        check(sync.apply(turn) == turn.stick && sync.apply(s) == s.stick)
        check(sync.apply(s.copy(contact=Contact.CANCEL)) == Stick.ZERO)
        println("PASS  GripSync repeatability, sensor gate, turn and release")
    }
}
