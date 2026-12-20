package dev.steadyplay.performance

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/** Non-exported bridge to Android's document picker, including from the Unity activity. */
class MovementExport : Activity() {
    private class Export(val snapshot: MovementSnapshot, val filename: String)
    private var export: Export? = null

    @Suppress("DEPRECATION")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val current = pending
        if (current == null) {
            message("The recording is no longer available.")
            finish()
            return
        }
        export = current
        if (state != null) return
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/csv"
                putExtra(Intent.EXTRA_TITLE, current.filename)
            }, PICK_DOCUMENT)
        } catch (_: ActivityNotFoundException) {
            message("No document picker is available.")
            finish()
        }
    }

    @Deprecated("The platform document picker works without an AndroidX dependency")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_DOCUMENT) return
        val destination = data?.data
        val snapshot = export?.snapshot
        if (resultCode == RESULT_OK && destination != null && snapshot != null) {
            val app = applicationContext
            Thread({
                val saved = runCatching {
                    checkNotNull(app.contentResolver.openOutputStream(destination, "wt"))
                        .bufferedWriter(Charsets.UTF_8).use(snapshot::writeCsv)
                }.isSuccess
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(app, if (saved) "Movement CSV saved" else "Could not save movement CSV",
                        Toast.LENGTH_SHORT).show()
                }
            }, "movement-export").start()
        }
        finish()
    }

    override fun onDestroy() {
        if (isFinishing && pending === export) pending = null
        super.onDestroy()
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    companion object {
        private const val PICK_DOCUMENT = 1
        // Main thread only. The CSV itself must never go through Binder or a saved-state Bundle.
        private var pending: Export? = null

        @JvmStatic fun save(host: Activity, snapshot: MovementSnapshot?, filename: String) {
            if (snapshot == null) return
            host.runOnUiThread {
                if (host.isDestroyed || host.isFinishing || pending != null) return@runOnUiThread
                pending = Export(snapshot, filename)
                host.startActivity(Intent(host, MovementExport::class.java))
            }
        }
    }
}
