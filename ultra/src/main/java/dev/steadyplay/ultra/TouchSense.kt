package dev.steadyplay.ultra

import android.content.Context
import android.os.*
import android.provider.Settings
import dev.steadyplay.lab.Pulse
import dev.steadyplay.input.Sample
import dev.steadyplay.lab.TouchCues

/** Opt in per session. Respect Android's touch-feedback preference. */
class TouchSense(private val context: Context, private val session: UltraSession) {
    @Suppress("DEPRECATION")
    private val motor = if (Build.VERSION.SDK_INT >= 31)
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else context.getSystemService(Vibrator::class.java)
    private val cues = TouchCues()
    fun accept(sample: Sample) { cues.accept(sample)?.let(::play) }
    fun stop() { runCatching { motor?.cancel() } }

    @Suppress("DEPRECATION")
    fun play(pulse: Pulse) {
        val v = motor ?: return
        if (!v.hasVibrator() || Settings.System.getInt(context.contentResolver,
                Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return
        val scale = when (pulse) {
            Pulse.CENTER -> .18f
            Pulse.EDGE -> .24f
            Pulse.ENGAGE -> .34f
            Pulse.REGRIP -> .42f
            Pulse.COMPLETE -> .5f
            Pulse.RIM -> .62f
        }
        val twice = pulse == Pulse.COMPLETE
        runCatching {
            val effect = if (Build.VERSION.SDK_INT >= 30 &&
                v.arePrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK).firstOrNull() == true) {
                val c = VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK,scale)
                if (twice) c.addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK,scale,65)
                c.compose()
            } else {
                val a = if (v.hasAmplitudeControl()) (scale*255).toInt() else VibrationEffect.DEFAULT_AMPLITUDE
                if (twice) VibrationEffect.createWaveform(longArrayOf(12,65,12), intArrayOf(a,0,a), -1)
                else VibrationEffect.createOneShot((6+scale*12).toLong(),a)
            }
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect,VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            else v.vibrate(effect,android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
            session.maskMotionUntil(SystemClock.uptimeMillis() + if (twice) 220 else 120)
        }
    }
}
