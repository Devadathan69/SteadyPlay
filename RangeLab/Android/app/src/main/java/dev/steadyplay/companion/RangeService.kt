package dev.steadyplay.companion

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import android.provider.Settings

/** Deliberately process-local. A binding or process restart never grants consent. */
internal object RangeSession {
    const val GAME = "dev.steadyplay.rangelab"
    var armed = false
        private set
    var failure: String? = null
        private set
    var stopCurrent: (() -> Unit)? = null

    fun start() {
        failure = null
        armed = true
    }

    fun stop(reason: String? = null) {
        armed = false
        failure = reason
        stopCurrent?.invoke()
    }

    @Suppress("DEPRECATION")
    fun trustedGame(context: Context): Int? {
        val pm = context.packageManager
        return try {
            if (pm.checkSignatures(context.packageName, GAME) != PackageManager.SIGNATURE_MATCH) null
            else pm.getApplicationInfo(GAME, 0).uid
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }
}

internal data class Setting(val mode: Int, val strength: Int) {
    fun label() = when (mode) {
        0 -> "Raw"
        1 -> "Standard · $strength%"
        else -> "Personalized · $strength%"
    }
}

internal data class PanelState(
    val requested: Setting = Setting(0, 0),
    val applied: Setting? = null,
    val pending: Boolean = true,
    val calibrated: Boolean? = null,
    val slider: Int = 75
)

/**
 * Bound only. No startService, persistent notification, app-usage monitor or
 * background activity launch. The resumed game owns the connection.
 */
class RangeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val inbox = Messenger(Handler(Looper.getMainLooper()) { m -> receive(m); true })
    private var current: Messenger? = null
    private var ownerUid = -1
    private var death: IBinder.DeathRecipient? = null
    private var lastSeen = 0L
    private var serial = 0
    private var state = PanelState()
    private var expanded = false
    private var window: RangeWindow? = null

    private val watchdog = object : Runnable {
        override fun run() {
            if (current == null) return
            when {
                !Settings.canDrawOverlays(this@RangeService) -> denyWindow()
                SystemClock.elapsedRealtime() - lastSeen > 3000L -> forget()
                else -> main.postDelayed(this, 600L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        RangeSession.stopCurrent = { forget() }
    }

    override fun onBind(intent: Intent): IBinder = inbox.binder

    override fun onUnbind(intent: Intent): Boolean {
        forget()
        return false
    }

    override fun onDestroy() {
        forget()
        RangeSession.stopCurrent = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (current != null) display(false)
    }

    private fun receive(m: Message) {
        val sender = m.replyTo ?: return
        if (m.what == HELLO) {
            if (m.sendingUid != RangeSession.trustedGame(this)) return
            if (!RangeSession.armed || !Settings.canDrawOverlays(this)) {
                send(sender, END)
                if (RangeSession.armed) denyWindow()
                return
            }
            forget()
            val token = sender.binder
            val recipient = IBinder.DeathRecipient {
                main.post { if (current?.binder == token) forget() }
            }
            if (runCatching { token.linkToDeath(recipient, 0) }.isFailure) return
            ownerUid = m.sendingUid
            current = sender
            death = recipient
            lastSeen = SystemClock.elapsedRealtime()
            serial++
            main.postDelayed(watchdog, 600L)
            // Wait for the first actual game acknowledgment before placing the handle.
            offer()
            return
        }
        if (ownerUid != m.sendingUid || current?.binder != sender.binder) return
        if (m.what == HIDE) { forget(); return }
        if (!RangeSession.armed || !Settings.canDrawOverlays(this)) { denyWindow(); return }
        lastSeen = SystemClock.elapsedRealtime()
        when (m.what) {
            ALIVE -> if (!send(sender, PONG)) forget()
            ACK -> {
                if (serial != m.arg1) return // ignore out-of-order slider responses
                val mode = m.arg2 and 3
                val level = m.arg2 shr 2 and 127
                if (mode > 2 || level > 100) { forget(); return }
                val ready = m.arg2 and 512 != 0
                if (mode == 2 && !ready) { forget(); return }
                state = state.copy(applied = Setting(mode, level), calibrated = ready, pending = false)
                if (window == null) display(false) else window?.update(state)
            }
        }
    }

    private fun send(to: Messenger, kind: Int, revision: Int = 0, value: Int = 0) =
        runCatching { to.send(Message.obtain(null, kind, revision, value)) }.isSuccess

    private fun offer() {
        val target = current ?: return
        val packed = state.requested.mode or (state.requested.strength shl 2) or (if (expanded) 512 else 0)
        if (!send(target, OFFER, serial, packed)) forget()
    }

    private fun change(mode: Int, slider: Int) {
        if (current == null || !RangeSession.armed) return
        val level = slider.coerceIn(0, 100)
        val setting = Setting(mode, if (mode == 0) 0 else level)
        val changed = setting != state.requested
        state = state.copy(requested = setting, pending = changed || state.pending, slider = level)
        window?.update(state)
        if (changed) {
            serial++
            offer()
        }
    }

    private fun display(panel: Boolean) {
        if (current == null || !RangeSession.armed) return
        if (!Settings.canDrawOverlays(this)) { denyWindow(); return }
        try {
            val w = window ?: RangeWindow(
                this, ::change, ::display, { RangeSession.stop() }, ::denyWindow
            ).also { window = it }
            expanded = panel
            w.show(panel, state)
            offer()
        } catch (_: RuntimeException) {
            denyWindow()
        }
    }

    private fun denyWindow() {
        RangeSession.stop("The floating control is unavailable. Use the local settings in Range Lab.")
    }

    private fun forget() {
        val old = current
        current = null
        ownerUid = -1
        main.removeCallbacks(watchdog)
        if (old != null) {
            death?.let { recipient -> runCatching { old.binder.unlinkToDeath(recipient, 0) } }
            send(old, END)
        }
        death = null
        window?.remove()
        window = null
        state = PanelState()
        expanded = false
    }

    private companion object {
        const val HELLO = 1
        const val ACK = 2
        const val ALIVE = 3
        const val HIDE = 4
        const val OFFER = 11
        const val END = 12
        const val PONG = 13
    }
}
