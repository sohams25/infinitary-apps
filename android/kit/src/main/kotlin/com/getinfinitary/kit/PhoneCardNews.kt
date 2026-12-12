package com.getinfinitary.kit

import kotlinx.serialization.json.JsonElement

/** What a card's notice says it asks, in the words the computer's own notification shows (`askWord`, `src/core/notifications.ts`). */
enum class PhoneAsk { ReadyToMerge, MergesOnItsOwn, Reply, Decision, Attention, Note }

/**
 * One card-worthy moment: a card that arrived, or its author's answer to the captain's reply. Its words are the
 * computer's own notification's (`docs/phone-push.md`, "What is sealed"): the title says what the card asks, the body
 * is the card's name and, on a reply, the author's answer under it. A view of another computer reads no task record, so
 * the title names no project.
 */
data class PhoneCardNotice(val cardId: String, val reply: Boolean, val ask: PhoneAsk, val name: String, val answer: String? = null) {
    val title: String
        get() = when (ask) {
            PhoneAsk.ReadyToMerge -> PhoneMessages.`noticeReadyToMerge`()
            PhoneAsk.MergesOnItsOwn -> PhoneMessages.`mergesOnItsOwn`()
            PhoneAsk.Reply -> PhoneMessages.`noticeReply`()
            PhoneAsk.Decision -> PhoneMessages.`uiCardKindDecision`()
            PhoneAsk.Attention -> PhoneMessages.`uiCardKindAttention`()
            PhoneAsk.Note -> PhoneMessages.`uiCardKindNote`()
        }

    val body: String get() = cutAtWord(if (answer.isNullOrEmpty()) name else "$name\n$answer", BODY_LIMIT)

    /** This notice once the card's thread is read: a reply names the author's answer under the captain's newest reply. */
    fun answered(thread: JsonElement?): PhoneCardNotice = copy(answer = authorAnswer(thread)?.let(::oneLine))

    companion object {
        /** The longest body, as the computer cuts its own (`NOTICE_BODY_LIMIT`, `src/core/notifications.ts`). */
        const val BODY_LIMIT = 600

        /**
         * The author's newest thread message since the captain's newest reply; none when the author answered only by
         * revising the card. Host lines and revision lines are not an answer (`authorAnswer`).
         */
        fun authorAnswer(thread: JsonElement?): String? {
            val messages = thread["messages"].list
            val lastCaptain = messages.indexOfLast { it["who"].text == "captain" }
            if (lastCaptain < 0) return null
            return messages.drop(lastCaptain + 1)
                .lastOrNull { it["who"].text != "host" && it["revision"].isNull && !it["text"].text.isNullOrBlank() }
                ?.get("text").text
        }

        internal fun oneLine(text: String) = text.replace(Regex("\\s+"), " ").trim()

        /** Cuts at a whole word with an ellipsis; text within the limit is kept whole. */
        internal fun cutAtWord(text: String, limit: Int): String {
            if (text.length <= limit) return text
            val head = text.take(limit - 1)
            val space = head.indexOfLast { it.isWhitespace() }
            return (if (space > 0) head.take(space) else head).trimEnd() + "…"
        }
    }
}

/** What one read of the cards brought: the moments worth a notice, and the cards whose notice has nothing left to say. */
data class PhoneCardNews(val notices: List<PhoneCardNotice>, val gone: List<String>)

/**
 * Decides which snapshots of the cards are news, by the rules of the computer's `CardNotifier`: the first snapshot only
 * learns, a card is news when it first reaches the stage or when its author answers a reply the captain left under it, and
 * a body update alone is not. A card put aside, or one its author ended, is not news. A card the captain already read, or
 * that left the stage, has nothing left for a notification to say.
 */
class PhoneCardWatch {
    /** Each card the phone has heard of, by id, and whether it waited on its author then. */
    private var notified: Map<String, Boolean> = emptyMap()
    /** Cards that waited on the author's answer, so one that comes back is that answer, not a new card. */
    private var awaited: Set<String> = emptySet()
    /** The first cards read since the phone joined or the computer reloaded were learned, not announced. */
    private var primed = false

    fun observe(snapshot: List<PhoneCard>): PhoneCardNews {
        val live = snapshot.filter { (it.awaiting == null || it.sentBackAt != null) && !it.ended }
        val news = live.filter { !it.minimized && !it.currentUpdateSeen && primed && (notified[it.id] == null || (notified[it.id] == true && it.awaiting == null)) }
        val notices = news.map { card -> notice(card, reply = notified[card.id] == true || card.id in awaited) }
        val gone = notified.keys.filter { id -> live.none { it.id == id } } + live.filter { it.currentUpdateSeen }.map { it.id }
        notified = live.associate { it.id to (it.awaiting != null) }
        awaited = snapshot.filter { it.awaiting == "answer" || (it.awaiting != null && it.id in awaited) }.mapTo(HashSet()) { it.id }
        primed = true
        return PhoneCardNews(notices, gone)
    }

    /** Starts over as at the join: the next snapshot only learns. */
    fun forget() { notified = emptyMap(); awaited = emptySet(); primed = false }

    private fun notice(card: PhoneCard, reply: Boolean) =
        PhoneCardNotice(card.id, reply, ask(card, reply), PhoneCardNotice.oneLine(card.title))

    /** What the card asks, from typed facts alone: a merge button, the story note of a task that merges on its own, an author's answer, or else the card's kind. */
    private fun ask(card: PhoneCard, reply: Boolean): PhoneAsk = when {
        card.actions.any(::mergeEffect) -> PhoneAsk.ReadyToMerge
        card.author == "crewmate" && card.reviewTaskId == null && !card.value["risk"].isNull && card.actions.isEmpty() -> PhoneAsk.MergesOnItsOwn
        reply -> PhoneAsk.Reply
        card.actions.isEmpty() -> PhoneAsk.Note
        card.author == "host" -> PhoneAsk.Attention
        else -> PhoneAsk.Decision
    }

    /** A merge button, or the older settle and request-a-merge effects that read as one (`mergeEffectOf`, `src/shared/cardEffects.ts`). */
    private fun mergeEffect(action: JsonElement): Boolean {
        val effect = action["effect"]
        return when (effect["kind"].text) {
            "merge" -> true
            "settle" -> effect["mode"].text == "merge"
            "request_merge" -> effect["review"].text != null
            else -> false
        }
    }
}
