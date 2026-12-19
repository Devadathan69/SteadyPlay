package dev.steadyplay

import dev.steadyplay.filter.FitQuality
import dev.steadyplay.filter.Grip
import dev.steadyplay.filter.Profile
import dev.steadyplay.filter.ProfileCodec
import dev.steadyplay.filter.StoredProfile
import java.nio.ByteBuffer
import java.util.zip.CRC32

object ProfileChecks {
    private val profile = Profile(
        FitQuality(375, 212, .007, .68),
        listOf(.021, .13, .48, 1.7, 2.3),
        listOf(.001, .31, .27, 1.1, .43),
        listOf(-.9, .21, -.0, 1.43, -.11),
        -.03
    )

    fun runAll() {
        for (grip in Grip.entries) for (rotation in 0..3) {
            val record = StoredProfile(profile, grip, rotation)
            val bytes = checkNotNull(ProfileCodec.encode(record))
            val loaded = checkNotNull(ProfileCodec.decode(bytes))
            check(loaded.grip == grip && loaded.rotation == rotation)
            with(loaded.profile) {
                check(version == profile.version && quality == profile.quality)
                check(means == profile.means && scales == profile.scales)
                check(weights == profile.weights && intercept == profile.intercept)
            }
            check(bytes.contentEquals(ProfileCodec.encode(loaded)))
        }

        val record = StoredProfile(profile, Grip.LEFT, 1)
        check(ProfileCodec.encode(record.copy(rotation = 4)) == null)
        val bytes = checkNotNull(ProfileCodec.encode(record))
        check(bytes.size == 172) // STP1, touch model v1
        check(ProfileCodec.decode(bytes + 0.toByte()) == null)
        for (i in bytes.indices) {
            check(ProfileCodec.decode(bytes.copyOf(i)) == null)
            val damaged = bytes.copyOf()
            damaged[i] = (damaged[i].toInt() xor 1).toByte()
            check(ProfileCodec.decode(damaged) == null) { "Damage accepted at byte $i" }
        }

        // A checksum is not a trust boundary. Forge otherwise intact v1 records.
        fun reject(edit: ByteBuffer.() -> Unit) {
            val forged = bytes.copyOf()
            val buffer = ByteBuffer.wrap(forged).apply(edit)
            val end = forged.size - Int.SIZE_BYTES
            val crc = CRC32().apply { update(forged, 0, end) }
            buffer.putInt(end, crc.value.toInt())
            check(ProfileCodec.decode(forged) == null) { "Accepted malformed profile" }
        }
        reject { putInt(0, 0x53545032) } // Future storage format.
        reject { putInt(4, Profile.VERSION + 1) }
        reject { putInt(8, -1) } // Unknown grip.
        reject { putInt(12, 4) }
        reject { putInt(16, 19) }
        reject { putInt(20, Int.MAX_VALUE) }
        reject { putDouble(24, -1.0) }
        reject { putDouble(32, 1.2) }
        reject { putDouble(88, 0.0) } // First scale.
        reject { putDouble(120, Double.MIN_VALUE) }
        for (offset in 24..160 step 8) {
            reject { putDouble(offset, Double.NaN) }
            reject { putDouble(offset, Double.NEGATIVE_INFINITY) }
            reject { putDouble(offset, Double.MAX_VALUE) }
        }
    }
}
