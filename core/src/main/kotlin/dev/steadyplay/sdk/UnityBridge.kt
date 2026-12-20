package dev.steadyplay.sdk

import dev.steadyplay.filter.Profile
import dev.steadyplay.filter.ProfileCodec
import dev.steadyplay.input.Contact
import dev.steadyplay.input.Stick
import java.util.Base64

/** Primitive JNI surface for a Unity-owned stick. Unity uses positive Y up. */
class UnityBridge {
    private var profile: Profile? = null
    private var stick = SteadyController()

    /** Load only a compatible touch profile produced inside the host game. */
    fun useProfile(base64: String, grip: String, rotation: Int): Boolean {
        if (stick.active) return false
        clearProfile()
        if (base64.length > 4 * ((ProfileCodec.SIZE + 2) / 3)) return false
        val bytes = try {
            Base64.getDecoder().decode(base64)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val record = ProfileCodec.decode(bytes) ?: return false
        if (record.grip.name != grip || record.rotation != rotation) return false
        profile = record.profile
        return true
    }

    fun clearProfile() {
        cancel()
        profile = null
        stick = SteadyController()
    }

    fun begin(id: Int, ms: Long, x: Float, y: Float, strength: Float) {
        if (stick.active || ms < 0 || !x.isFinite() || !y.isFinite()) return
        stick = SteadyController(if (strength.isFinite()) strength.coerceIn(0f, 1f) else 0f, profile)
        stick.accept(id, ms, Contact.DOWN, Stick.normalized(x, -y))
    }

    fun move(id: Int, ms: Long, x: Float, y: Float) {
        if (x.isFinite() && y.isFinite()) stick.accept(id, ms, Contact.MOVE, Stick.normalized(x, -y))
    }

    fun end(id: Int, ms: Long) {
        stick.accept(id, ms, Contact.UP)
    }

    fun cancel() {
        stick.cancel()
    }

    fun read(ms: Long): FloatArray {
        val value = readStick(ms)
        return floatArrayOf(value.x, -value.y)
    }

    /** Kotlin host view in screen coordinates (positive Y down); [read] returns Unity axes. */
    fun readStick(ms: Long): Stick = stick.read(ms)
}
