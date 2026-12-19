package dev.steadyplay

import dev.steadyplay.filter.*
import dev.steadyplay.input.*
import dev.steadyplay.sdk.SteadyController
import dev.steadyplay.sdk.UnityBridge
import java.util.Base64

object AdapterChecks {
    fun runAll() {
        val up = Stick(0f, -1f)
        val right = Stick(1f, 0f)
        val raw = SteadyController(0f)
        check(raw.accept(1, 0, Contact.MOVE, up) == Stick.ZERO)
        check(raw.accept(1, 100, Contact.DOWN, up) == up)
        check(raw.accept(2, 101, Contact.DOWN, right) == up)
        check(raw.accept(2, 102, Contact.UP) == up && raw.active)
        check(raw.accept(1, 103, Contact.MOVE, right) == right)
        check(raw.accept(1, 102, Contact.MOVE, up) == right)
        check(raw.accept(1, 102, Contact.UP) == Stick.ZERO && !raw.active)
        check(raw.accept(1, 200, Contact.MOVE, up) == Stick.ZERO)
        check(raw.accept(9, 500, Contact.DOWN, right) == right)
        check(raw.accept(9, 501, Contact.CANCEL) == Stick.ZERO && !raw.active)
        check(runCatching { SteadyController(Float.NaN) }.isFailure)

        val generic = SteadyController()
        generic.accept(7, 1000, Contact.DOWN, up)
        check(generic.accept(7, 1000, Contact.MOVE, right) == up)
        check(generic.read(2000) == right)
        // A render-time preview must not consume an older but valid touch event.
        val next = generic.accept(7, 1016, Contact.MOVE, right)
        check(next.x > 0f && next.x < 1f)
        check(generic.cancel() == Stick.ZERO && generic.read(2050) == Stick.ZERO)

        val profile = Profile(FitQuality(100, 100, .008, .7),
            List(5) { 0.0 }, List(5) { 1.0 }, listOf(1.0, .1, .5, -.1, .02), -1.0)
        val record = StoredProfile(profile, Grip.LEFT, 1)
        val encoded = Base64.getEncoder().encodeToString(checkNotNull(ProfileCodec.encode(record)))
        val bridge = UnityBridge()
        check(!bridge.useProfile("invalid", "LEFT", 1))
        check(!bridge.useProfile(encoded, "RIGHT", 1))
        check(!bridge.useProfile(encoded, "LEFT", 3))
        check(bridge.useProfile(encoded, "LEFT", 1))
        val expected = newLiveFilter(profile)
        for (i in 0..20) {
            val t = i * 10L
            val p = Stick(i * .007f, -.6f)
            val action = if (i == 0) Contact.DOWN else Contact.MOVE
            if (i == 0) bridge.begin(3, 700L, p.x, -p.y, 1f)
            else bridge.move(3, t + 700L, p.x, -p.y)
            val s = expected.apply(Sample(t, p, action))
            val actual = bridge.read(t + 700L)
            check(actual[0] == s.x && actual[1] == -s.y)
        }
        check(!bridge.useProfile(encoded, "LEFT", 1))
        bridge.end(3, 910L)
        check(bridge.read(920L).all { it == 0f })
        bridge.clearProfile()
        bridge.begin(4, 1000L, 0f, 1f, 0f)
        bridge.move(4, 1010L, 3f, 4f)
        check(bridge.read(1010L).contentEquals(floatArrayOf(.6f, .8f)))
        bridge.cancel()
        check(bridge.read(1020L).all { it == 0f })
        println("PASS  stick adapter ownership, timing, zero assist, touch profiles and Unity JVM bridge")
    }
}
