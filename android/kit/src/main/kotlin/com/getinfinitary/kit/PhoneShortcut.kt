package com.getinfinitary.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the three app shortcuts send and say (docs/android.md, "Shortcuts"), the iPhone's `PhoneShortcut`, apart from the
 * screen that shows them. Message your first mate uses the phone's own pinned connection; Check what's waiting and Open a
 * waiting card read the Home Screen widget's record (`PhoneGlance`).
 */
object PhoneShortcut {
    /** How long Message your first mate tries before it says nothing was sent. */
    const val SEND_LIMIT_MS = 15_000L

    /** How long Check what's waiting tries the computer before it answers from the record. */
    const val CHECK_LIMIT_MS = 8_000L

    /** How often a wait looks at the session again: a shortcut lives seconds, and `readsCurrent` is not observable. */
    private const val LOOK_MS = 100L

    sealed interface Sent {
        /** The computer accepted the message. */
        data object Accepted : Sent

        /** The computer was not reached within the limit; nothing left the phone. */
        data object OutOfReach : Sent

        /** The message left the phone and no answer came back within the limit: it may or may not have arrived. */
        data object Unconfirmed : Sent

        /** The computer, or the phone's own rule, refused it, with the words saying why. */
        data class Refused(val reason: String) : Sent

        data object NoWords : Sent
        data object TooLong : Sent
    }

    /**
     * Sends `words` to the first mate once, as the message box sends words alone, and answers only once the computer
     * accepted, refused, or `limit` passed. It never queues, keeps or sends the words again.
     */
    suspend fun send(words: String, session: PhoneSession, limit: Long = SEND_LIMIT_MS): Sent {
        val trimmed = words.trim()
        if (trimmed.isEmpty()) return Sent.NoWords
        if (words.length > PhoneLimits.text) return Sent.TooLong
        var left = false
        val answered = withTimeoutOrNull(limit) {
            session.canMessage.first { it }
            left = true
            val answer = CompletableDeferred<Sent>()
            // The send runs in the session's own scope: past the limit it keeps its course, so the session still settles
            // what it showed, and the shortcut has only stopped waiting for it.
            session.launch { answer.complete(sendOnce(trimmed, words)) }
            answer.await()
        }
        return answered ?: if (left) Sent.Unconfirmed else Sent.OutOfReach
    }

    private suspend fun PhoneSession.sendOnce(trimmed: String, words: String): Sent {
        // Reading only, words alone go as one plain string, the shape the computer lets through (`messages-while-reading`).
        val args = if (canChange) listOf(PhoneJson.obj("text" to JsonPrimitive(words), "images" to JsonArray(emptyList()))) else listOf(JsonPrimitive(words))
        // The session refuses as unavailable when contact went between the wait and the send, so nothing left the phone.
        return try {
            change(PhoneIntent.Kind.Send(trimmed, TurnMark.of(lastTurn.value)), PhoneRequest.`converse`, args)
            Sent.Accepted
        } catch (error: PhoneError.Refused) {
            Sent.Refused(error.reason)
        } catch (_: PhoneError.Unavailable) {
            Sent.OutOfReach
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            Sent.Unconfirmed
        }
    }

    /** Waits until `ready` holds or `limit` passes; true when it held. */
    suspend fun until(limit: Long, ready: () -> Boolean): Boolean =
        withTimeoutOrNull(limit) { while (!ready()) delay(LOOK_MS); true } == true

    /** What a send says, naming the computer. */
    fun said(sent: Sent, computer: String): String = when (sent) {
        Sent.Accepted -> PhoneMessages.phoneShortcutSent(computer)
        Sent.OutOfReach -> PhoneMessages.phoneShortcutOutOfReach(computer)
        Sent.Unconfirmed -> PhoneMessages.phoneShortcutUnconfirmed(computer)
        is Sent.Refused -> sent.reason
        Sent.NoWords -> PhoneMessages.phoneShortcutNoWords()
        Sent.TooLong -> PhoneMessages.phoneComposerTooLong()
    }

    /**
     * What Check what's waiting says of the record: how many tasks wait and work, the waiting cards' titles, and, when
     * the computer was not reached, that these facts are from the record's time. A record that names no computer says to
     * open Infinitary, as the widget does.
     */
    fun said(glance: PhoneGlance?, live: Boolean, now: Long = System.currentTimeMillis()): String {
        val computer = glance?.computer ?: return PhoneMessages.phoneWidgetJoin()
        val lines = mutableListOf<String>()
        if (!live) lines += PhoneMessages.phoneShortcutFrom(computer.name, PhoneFormats.since(glance.at.toDouble(), now.toDouble()))
        // As the widget lists them: while any task waits or any card is open.
        if (glance.listsCards) {
            lines += PhoneMessages.phoneShortcutWaiting(computer.name, glance.waiting)
            val titles = glance.cards.map { it.title }.toMutableList()
            val more = glance.open - glance.cards.size
            if (more > 0) titles += PhoneMessages.phoneShortcutMoreCards(more)
            if (titles.isNotEmpty()) lines += PhoneMessages.phoneShortcutCards(PhoneFormats.list(titles))
        } else {
            lines += PhoneMessages.phoneShortcutNothingWaiting(computer.name)
        }
        lines += PhoneMessages.phoneShortcutWorking(glance.working)
        return lines.joinToString(" ")
    }
}
