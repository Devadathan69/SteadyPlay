package dev.steadyplay.range

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import android.view.ViewTreeObserver

/**
 * Narrow, foreground-only Android endpoint for Range Lab. Unity can call these
 * five public methods from its player thread. Binding and Messenger traffic run
 * on the Android main thread. No event data or calibration crosses this link.
 */
class CompanionLink(private val activity: Activity) {
    private val main = Handler(Looper.getMainLooper())
    private val app = activity.application
    private val owner = activity.packageName
    private val target = ComponentName(COMPANION, "$COMPANION.RangeService")
    private var connection: Connection? = null
    private var observer: ViewTreeObserver? = null
    private var foreground = true
    @Volatile private var requested = false
    @Volatile private var disposed = false
    @Volatile private var replyMs = 0L
    private val lock = Any()
    private var sequence = 0
    private var revision = -1
    private var state = intArrayOf(0, 0, 0, 0, 0)

    private val focus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (focused) connectIfReady() else detach()
    }

    private val life = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(a: Activity) {
            if (a !== activity) return
            foreground = true
            connectIfReady()
        }
        override fun onActivityPaused(a: Activity) {
            if (a !== activity) return
            foreground = false
            detach()
        }
        override fun onActivityStopped(a: Activity) {
            if (a !== activity) return
            foreground = false
            detach()
        }
        override fun onActivityDestroyed(a: Activity) { if (a === activity) dispose() }
        override fun onActivityStarted(a: Activity) = Unit
        override fun onActivityCreated(a: Activity, data: Bundle?) = Unit
        override fun onActivitySaveInstanceState(a: Activity, data: Bundle) = Unit
    }

    init {
        main.post {
            if (!disposed && !activity.isDestroyed) {
                app.registerActivityLifecycleCallbacks(life)
                observer = activity.window.decorView.viewTreeObserver
                observer?.addOnWindowFocusChangeListener(focus)
            }
        }
    }

    fun resume() {
        if (disposed) return
        requested = true
        main.post { connectIfReady() }
    }

    fun pause() {
        requested = false
        clear()
        main.post { detach() }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        requested = false
        clear()
        main.post {
            detach()
            app.unregisterActivityLifecycleCallbacks(life)
            observer?.takeIf { it.isAlive }?.removeOnWindowFocusChangeListener(focus)
            observer = null
        }
    }

    /** connected, local sequence, mode, strength, panel open. */
    fun poll(): IntArray = synchronized(lock) {
        if (state[0] != 0 && (!requested || disposed || SystemClock.elapsedRealtime() - replyMs > 3500L)) {
            clear()
            main.post { detach() }
        }
        state.copyOf()
    }

    fun acknowledge(sequence: Int, appliedMode: Int, appliedStrength: Int, calibrated: Boolean) {
        if (appliedMode !in 0..2 || appliedStrength !in 0..100) return
        main.post {
            val link = connection ?: return@post
            val rev = synchronized(lock) {
                if (state[0] == 1 && state[1] == sequence) revision else -1
            }
            if (rev < 0 || !canShow()) return@post
            val value = appliedMode or (appliedStrength shl 2) or (if (calibrated) 512 else 0)
            if (!link.send(ACK, rev, value)) detach()
        }
    }

    private fun clear() = synchronized(lock) {
        if (state[0] != 0) state = intArrayOf(0, ++sequence, 0, 0, 0)
        revision = -1
    }

    private fun canShow() = requested && !disposed && foreground && !activity.isFinishing &&
        !activity.isDestroyed && activity.hasWindowFocus()

    @Suppress("DEPRECATION")
    private fun connectIfReady() {
        if (!canShow() || connection != null || owner != GAME) return
        val pm = app.packageManager
        val uid = try {
            if (pm.checkSignatures(GAME, COMPANION) != PackageManager.SIGNATURE_MATCH) return
            val info = pm.getServiceInfo(target, 0)
            if (!info.exported || info.permission != PERMISSION) return
            info.applicationInfo.uid
        } catch (_: PackageManager.NameNotFoundException) {
            return
        } catch (_: SecurityException) {
            return
        }
        val link = Connection(uid)
        connection = link
        val bound = runCatching {
            app.bindService(Intent().setComponent(target), link, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) detach()
    }

    private fun detach() {
        clear()
        val link = connection ?: return
        connection = null
        main.removeCallbacks(link.beat)
        link.send(HIDE)
        link.server = null
        runCatching { app.unbindService(link) }
    }

    private inner class Connection(private val uid: Int) : ServiceConnection {
        var server: Messenger? = null
        private val callback = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (connection === this && message.sendingUid == uid) receive(message)
            true
        })

        fun send(kind: Int, a: Int = 0, b: Int = 0): Boolean {
            val peer = server ?: return false
            val packet = Message.obtain(null, kind, a, b).apply { replyTo = this@Connection.callback }
            return runCatching { peer.send(packet) }.isSuccess
        }

        val beat = object : Runnable {
            override fun run() {
                if (connection !== this@Connection) return
                if (!canShow() || SystemClock.elapsedRealtime() - replyMs > 3500L || !send(ALIVE)) {
                    detach()
                } else main.postDelayed(this, 800L)
            }
        }

        private fun receive(m: Message) {
            if (!canShow() || m.what == END) { detach(); return }
            replyMs = SystemClock.elapsedRealtime()
            if (m.what == PONG) return
            val mode = m.arg2 and 3
            val strength = m.arg2 shr 2 and 127
            if (m.what != OFFER || mode !in 0..2 || strength > 100 || m.arg1 < 0) {
                detach()
                return
            }
            synchronized(lock) {
                if (revision != m.arg1) sequence++
                revision = m.arg1
                state = intArrayOf(1, sequence, mode, strength, (m.arg2 shr 9) and 1)
            }
        }

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (connection !== this) return
            if (name != target || !canShow()) { detach(); return }
            server = Messenger(service)
            replyMs = SystemClock.elapsedRealtime()
            if (send(HELLO)) main.postDelayed(beat, 800L) else detach()
        }

        override fun onServiceDisconnected(name: ComponentName) { if (connection === this) detach() }
        override fun onBindingDied(name: ComponentName) { if (connection === this) detach() }
        override fun onNullBinding(name: ComponentName) { if (connection === this) detach() }
    }

    private companion object {
        const val COMPANION = "dev.steadyplay.companion"
        const val GAME = "dev.steadyplay.rangelab"
        const val PERMISSION = "$COMPANION.permission.CONTROL_RANGE"
        const val HELLO = 1
        const val ACK = 2
        const val ALIVE = 3
        const val HIDE = 4
        const val OFFER = 11
        const val END = 12
        const val PONG = 13
    }
}
