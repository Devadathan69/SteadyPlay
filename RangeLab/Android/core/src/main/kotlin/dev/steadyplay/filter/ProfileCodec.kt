package dev.steadyplay.filter

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.abs

enum class Grip(internal val code: Int) { LEFT(1), RIGHT(2), TWO_HANDED(3) }

/** Rotation is the display's quarter turns from natural (Android Surface.ROTATION_*). */
data class StoredProfile(val profile: Profile, val grip: Grip, val rotation: Int)

/** Fixed big-endian touch record. CRC detects damage; all fields are checked even with a valid CRC. */
object ProfileCodec {
    private const val MAGIC = 0x53545031 // STP1: storage schema, independent of the model version
    const val SIZE = 6 * Int.SIZE_BYTES + (3 + 3 * FEATURE_COUNT) * Double.SIZE_BYTES + Int.SIZE_BYTES

    fun encode(record: StoredProfile): ByteArray? {
        if (!supported(record)) return null
        val model = record.profile
        val out = ByteBuffer.allocate(SIZE)
        out.putInt(MAGIC).putInt(model.version).putInt(record.grip.code).putInt(record.rotation)
        with(model.quality) {
            out.putInt(holds).putInt(turns).putDouble(jitter).putDouble(deflection)
        }
        out.putDouble(model.intercept)
        for (vector in listOf(model.means, model.scales, model.weights)) {
            for (value in vector) out.putDouble(value)
        }
        out.putInt(checksum(out.array()))
        return out.array()
    }

    fun decode(bytes: ByteArray): StoredProfile? {
        if (bytes.size != SIZE) return null
        val input = ByteBuffer.wrap(bytes.copyOf())
        if (input.getInt(SIZE - Int.SIZE_BYTES) != checksum(input.array())) return null
        if (input.int != MAGIC || input.int != Profile.VERSION) return null
        val code = input.int
        val grip = Grip.entries.find { it.code == code } ?: return null
        val rotation = input.int
        val quality = FitQuality(input.int, input.int, input.double, input.double)
        val intercept = input.double
        fun vector() = List(FEATURE_COUNT) { input.double }
        val profile = try {
            Profile(quality, vector(), vector(), vector(), intercept)
        } catch (_: IllegalArgumentException) {
            return null // Profile enforces dimensions, finiteness, coverage and quality ranges.
        }
        return StoredProfile(profile, grip, rotation).takeIf(::supported)
    }

    // Generous limits for a 30 s calibration. Exclude extreme finite values and near-zero
    // divisors that could overflow normalization or scoring even with bounded stick input.
    private fun supported(record: StoredProfile): Boolean = with(record.profile) {
        record.rotation in 0..3 && quality.holds <= 1_000_000 && quality.turns <= 1_000_000 &&
            abs(intercept) <= 1e9 && weights.all { abs(it) <= 1e9 } &&
            means.all { abs(it) <= 1e9 } && scales.all { it in 1e-12..1e9 }
    }

    private fun checksum(bytes: ByteArray): Int = CRC32().apply {
        update(bytes, 0, SIZE - Int.SIZE_BYTES)
    }.value.toInt()
}
