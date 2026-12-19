package dev.steadyplay.profile

import android.content.Context
import dev.steadyplay.filter.Grip
import dev.steadyplay.filter.Profile
import dev.steadyplay.filter.ProfileCodec
import dev.steadyplay.filter.StoredProfile
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE

/**
 * One private touch profile per grip and display rotation. Call off the UI thread. Enable reads/writes only
 * after explicit opt-in on a personal device; leave disabled on loan devices. Pass
 * display.rotation at calibration and again at play time (including reverse landscape).
 */
class ProfileStore(
    context: Context,
    private val personalDeviceOptIn: Boolean = false,
    private val isolated: Boolean = false
) {
    private val app = context.applicationContext

    fun load(grip: Grip, rotation: Int): Profile? {
        if (!personalDeviceOptIn) return null
        return access(grip, rotation, null) { file, _ ->
            if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) return@access null
            val bytes = ByteArray(ProfileCodec.SIZE)
            DataInputStream(Files.newInputStream(file)).use {
                it.readFully(bytes)
                if (it.read() != -1) return@access null
            }
            ProfileCodec.decode(bytes)?.takeIf { it.grip == grip && it.rotation == rotation }?.profile
        }
    }

    fun save(profile: Profile, grip: Grip, rotation: Int): Boolean {
        if (!personalDeviceOptIn) return false
        val bytes = ProfileCodec.encode(StoredProfile(profile, grip, rotation)) ?: return false
        return access(grip, rotation, false) { file, pending ->
            Files.deleteIfExists(pending) // Interrupted previous write.
            try {
                FileChannel.open(pending, CREATE_NEW, WRITE).use { channel ->
                    val buffer = ByteBuffer.wrap(bytes)
                    while (buffer.hasRemaining()) channel.write(buffer)
                    channel.force(true)
                }
                Files.move(pending, file, ATOMIC_MOVE, REPLACE_EXISTING)
                true
            } catch (e: IOException) {
                Files.deleteIfExists(pending)
                throw e
            }
        }
    }

    /** Idempotent and available even after consent has been withdrawn. */
    fun delete(grip: Grip, rotation: Int): Boolean = access(grip, rotation, false) { file, pending ->
        Files.deleteIfExists(file)
        Files.deleteIfExists(pending)
        true
    }

    fun delete(): Boolean {
        var ok = true
        for (grip in Grip.entries) for (rotation in 0..3) {
            if (!delete(grip, rotation)) ok = false
        }
        return ok
    }

    private inline fun <T> access(grip: Grip, rotation: Int, failure: T, action: (Path, Path) -> T): T = synchronized(lock) {
        if (rotation !in 0..3) return failure
        try {
            val dir = app.noBackupFilesDir?.toPath() ?: return failure
            val prefix = if (isolated) "qa-" else ""
            val slot = "${prefix}touch-${grip.name}-$rotation.profile"
            action(dir.resolve(slot), dir.resolve("$slot.new"))
        } catch (_: IOException) {
            failure
        } catch (_: SecurityException) {
            failure
        }
    }

    private companion object {
        val lock = Any() // Serialize all store instances in the app process.
    }
}
