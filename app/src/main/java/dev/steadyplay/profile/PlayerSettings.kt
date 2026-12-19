package dev.steadyplay.profile

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.steadyplay.filter.Grip
import dev.steadyplay.filter.Profile
import java.util.concurrent.Executors

data class ProfileSlot(val grip: Grip, val rotation: Int)

/**
 * Serial I/O survives activity recreation. Only touch parameters use disk, and
 * only after consent. Disable persists before erase so even a failed erase
 * cannot silently turn a profile back on. Raw contacts and IMU stay in RAM.
 */
class PlayerSettings(context: Context, isolated: Boolean = false) {
    private val prefs = context.applicationContext.getSharedPreferences(
        if (isolated) "qa-player" else "player", Context.MODE_PRIVATE)
    private val store = ProfileStore(context, personalDeviceOptIn = true, isolated = isolated)
    private val main = Handler(Looper.getMainLooper())
    var right: Boolean
        get() = prefs.getBoolean("right", false)
        set(value) { prefs.edit().putBoolean("right", value).apply() }
    var precision: Boolean
        get() = prefs.getBoolean("precision", false)
        set(value) { prefs.edit().putBoolean("precision", value).apply() }
    var fast: Boolean
        get() = prefs.getBoolean("fast", false)
        set(value) { prefs.edit().putBoolean("fast", value).apply() }
    val remember: Boolean get() = prefs.getBoolean("remember", false)

    val erasePending: Boolean get() = prefs.getBoolean("erasePending", false)

    fun setRemember(enabled: Boolean, done: (Boolean) -> Unit) {
        if (enabled && erasePending) {
            done(false)
            return
        }
        val edit = prefs.edit().putBoolean("remember", enabled)
        if (!enabled) edit.putBoolean("erasePending", true)
        edit.apply()
        disk.execute {
            val ok = enabled || store.delete()
            if (!enabled && ok) prefs.edit().remove("erasePending").apply()
            main.post { done(ok) }
        }
    }

    fun load(slot: ProfileSlot, done: (Profile?) -> Unit) {
        if (!remember) return
        disk.execute {
            val fit = if (remember && !erasePending) store.load(slot.grip, slot.rotation) else null
            main.post { done(if (remember) fit else null) }
        }
    }

    fun save(slot: ProfileSlot, profile: Profile, done: (Boolean) -> Unit) {
        if (!remember) return
        disk.execute {
            val ok = remember && !erasePending && store.save(profile, slot.grip, slot.rotation)
            main.post { done(ok) }
        }
    }

    fun forget(slot: ProfileSlot, done: (Boolean) -> Unit) {
        disk.execute {
            val ok = store.delete(slot.grip, slot.rotation)
            main.post { done(ok) }
        }
    }

    companion object {
        private val disk = Executors.newSingleThreadExecutor()
    }
}
