package dev.steadyplay.ultra

import dev.steadyplay.filter.Grip
import dev.steadyplay.filter.Profile
import dev.steadyplay.filter.StoredProfile

/** One explicitly shared touch fit for the running app. Never retains raw samples or writes to disk. */
object PlaySession {
    var touch: StoredProfile? = null
        private set
    fun share(record: StoredProfile) { touch = record }
    fun clear() { touch = null }
    fun matching(hand: Grip, rotation: Int): Profile? = touch?.takeIf { it.grip == hand && it.rotation == rotation }?.profile
}
