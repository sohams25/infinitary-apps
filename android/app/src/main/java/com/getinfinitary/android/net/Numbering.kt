package com.getinfinitary.android.net

import org.json.JSONObject

/**
 * The phone's place in its computer's numbered pushes (docs/connection.md, "The handshake and the numbering" and
 * "Catching up"), as the iPhone's `ReadOnlySession` keeps it. The hello names the place it holds; the welcome answers
 * `replay`, when the pushes it missed follow, or `reload`, when it reads everything again. Each push must be the very
 * next number: one that skips a number was lost on the way, so the place is dropped and the next welcome is a reload.
 */
class Numbering {
    private var epoch: String? = null
    private var seq = 0L
    /** The journal's newest push when the last welcome came: the pushes up to it are the replayed catch-up. */
    var welcomeSeq = 0L; private set

    /** What a welcome asks of the phone. */
    enum class CatchUp { Reload, Replay }

    /** The place this hello names, or null when the phone holds none and must reload. */
    fun cursor(): JSONObject? = epoch?.let { JSONObject().put("epoch", it).put("seq", seq) }

    /** Reads a welcome's numbering; null when it names none, which the phone refuses as an answer it cannot read. */
    fun welcome(frame: JSONObject): CatchUp? {
        val epoch = frame.optString("epoch").takeIf { it.isNotEmpty() } ?: return null
        val seq = frame.optLong("seq", -1).takeIf { it >= 0 } ?: return null
        val catchUp = when (frame.optString("catchUp")) { "replay" -> CatchUp.Replay; "reload" -> CatchUp.Reload; else -> return null }
        // A replay continues from the place held; a reload starts at the welcome's newest push.
        if (catchUp == CatchUp.Reload || this.epoch != epoch) this.seq = seq
        this.epoch = epoch
        welcomeSeq = seq
        return catchUp
    }

    /** Takes a push's number: true when it is the next one, false when a number was skipped and the place is dropped. */
    fun push(seq: Long): Boolean {
        if (epoch == null || seq != this.seq + 1) {
            epoch = null
            return false
        }
        this.seq = seq
        return true
    }

    /** Whether the replay the last welcome promised has all arrived. */
    val caughtUp: Boolean get() = seq >= welcomeSeq

    /** Forgets the place, so the next welcome is a reload. */
    fun drop() { epoch = null }
}

/**
 * The addresses a phone dials its computer at after a welcome: the one that answered first, then the computer's own
 * addresses as the welcome offers them, then the ones the phone already kept, so a refresh never erases a local
 * fallback (docs/ios.md, "Reading and returning"). At most nine, as a pairing link holds (`PAIRING_LINK_ALSO_MAX`).
 */
fun refreshedRoutes(answered: String, offered: List<String>, kept: List<String>): List<String> =
    (listOf(answered) + offered + kept).filter(JoinLink::validAddress).distinct().take(1 + PAIRING_LINK_ALSO_MAX)

/** `PAIRING_LINK_ALSO_MAX` in src/shared/devices.ts: a link's addresses besides its first. */
const val PAIRING_LINK_ALSO_MAX = 8
