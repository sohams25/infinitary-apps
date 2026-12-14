package com.getinfinitary.kit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.UUID

/** One of the computer's cards, read whole; the fields Home reads are named here, the rest stays in `value`. */
class PhoneCard private constructor(val value: JsonObject) {
    val id: String get() = value["id"].text!!
    val title: String
        get() {
            val saved = value["title"].text!!
            return if (saved == PhoneContract.welcomeTitle && body.contains(PhoneContract.welcomeBodyMark)) {
                PhoneMessages.`welcomeTitle`()
            } else saved
        }
    val author: String get() = value["author"].text!!
    val meta: String? get() = value["meta"].text
    /** INF-2714: the first mate's own answer, whose head says first mate and names no task, as the Mac's `firstmateOwnCard`. */
    val isFirstmateOwn: Boolean get() = author == "firstmate" && meta == "firstmate"
    val body: String get() = value["body"].text!!
    val taskId: String? get() = value["taskId"].text
    val reviewTaskId: String? get() = value["reviewTaskId"].text
    val awaiting: String? get() = value["awaiting"].text
    val sentBackAt: Double? get() = value["sentBackAt"].numeric
    val offerId: String? get() = value["offerId"].text
    val lifecycleId: String? get() = value["lifecycleId"].text
    val currentUpdateId: String? get() = value["currentUpdateId"].text
    val currentUpdateSeen: Boolean get() = value["currentUpdateSeen"].flag
    val actions: List<JsonElement> get() = value["actions"].list
    val isPast: Boolean get() = !value["ending"].isNull
    /** Its author closed it while the captain had seen it (`ended`, `src/shared/cards.ts`). */
    val ended: Boolean get() = !value["ended"].isNull
    val minimized: Boolean get() = value["minimized"].flag
    /** Its author ended it after the captain had seen it: it stays on Home as a note whose one button reads Close. */
    val isEnded: Boolean get() = !isPast && !value["ended"].isNull
    /** Where the card's task runs, as the Mac's head names it. */
    val place: String? get() = value["place"].text
    val model: String? get() = value["model"].text
    /** The crewmate's risk, seven dimensions each with a level and a why; null on a card that declares none. */
    val riskDeclared: JsonElement? get() = value["risk"]["declared"]?.takeUnless { it is JsonNull }
    val isQuick: Boolean get() = value["quick"].flag
    /** The files its latest version offers the captain. */
    val files: List<PhoneCardFile> get() = PhoneCardFile.list(value["files"])
    /** The minus's label from the core's optional `corner`, which an older core lacks. */
    val cornerLabel: String? get() = value["corner"]["label"].text
    val cornerRest: String? get() = value["corner"]["restWords"].text

    enum class Kind { Past, Ended, Attention, Note, Decision }

    val kind: Kind
        get() = when {
            isPast -> Kind.Past
            isEnded -> Kind.Ended
            author == "host" -> Kind.Attention
            actions.isEmpty() -> Kind.Note
            else -> Kind.Decision
        }

    /**
     * Whether the card's merge is what its steps wait for, as the Mac's `stepsWaitForMerge`: a merge button, or the risk
     * only a merge card carries, which it keeps once its buttons go (the app merging on its own, a past card).
     */
    val merges: Boolean
        get() = !value["risk"].isNull || actions.any { action ->
            val effect = action["effect"]
            when (effect["kind"].text) {
                "merge", "request_merge" -> true
                "settle" -> effect["mode"].text == "merge"
                else -> false
            }
        }

    /**
     * The captain's own steps the lead above the body draws, as the Mac's after-merge strip: none on a card that merges
     * nothing whose body the host drew them in (`planStepsInBody`); a card shown before the host drew them there keeps them.
     */
    fun captainSteps(): List<JsonElement> =
        if (!merges && PLAN_STEPS_IN_BODY.containsMatchIn(body)) emptyList() else value["requiredActions"].list

    /** The crew's steps after a merge. */
    val afterMerge: List<JsonElement> get() = value["afterMerge"].list

    /**
     * A past card's ending in words, with when it ended. An evidence actor of `frame` is the card's typed author, and the
     * chosen button reads as the card's buttons do; the stored ending stays as it was.
     */
    val endingWords: String
        get() {
            val ending = value["ending"]
            val by = ending["by"].text?.let { if (it == "frame") (if (author == "crewmate") "crewmate" else "firstmate") else it }
            val words = PhonePastEnding.words(ending["how"].text, by, ending["label"].text)
            return ending["at"].numeric?.let { "$words · ${PhoneFormats.dateTime(it)}" } ?: words
        }

    /** Whether its field takes a reply: the first mate's own cards and a crewmate's with a task to answer, as the Mac's `cardAnswerer` reads. */
    val takesReplies: Boolean
        get() = value["replies"] != JsonPrimitive(false) && (author == "firstmate" || value["answeredBy"].text == "firstmate" ||
            ((author == "crewmate" || value["answeredBy"].text == "crewmate") && taskId != null))

    /** Its answerer is at work on it, as the Mac's `entryWorking`: the first mate's turn on a card it answers, otherwise its task's crewmate running. */
    fun working(firstmateBusy: Boolean, taskActivity: String?): Boolean {
        if (isPast) return false
        val firstmateAnswers = value["replies"] != JsonPrimitive(false) && value["answeredBy"].text == "firstmate"
        return if (author == "firstmate" || firstmateAnswers) firstmateBusy else taskActivity == "running" || taskActivity == "starting"
    }

    /** A card a panel shows, which carries its own presses and takes no throw (the iPhone's `panelEntryID`). */
    val isPanel: Boolean get() = !value["panelCard"].isNull

    /** A footer button's words as the card shows them, the iPhone's `label(of:)`. */
    fun label(action: JsonElement): String? = action["label"].text?.let { PhoneWords.cardText(it, value["body"].text) }

    /** A copy with one field the intent layer folded in, never one the computer sent. */
    fun with(key: String, field: JsonElement): PhoneCard = PhoneCard(JsonObject(value + (key to field)))

    /** The answer a press sends with a card's button, as the iPhone's `submission`: which reading of the body it carries. */
    fun submission(reading: JsonElement? = null, fresh: Boolean = true): JsonObject {
        val fields = mutableMapOf<String, JsonElement>(
            "id" to JsonPrimitive(UUID.randomUUID().toString().uppercase()),
            "reading" to JsonPrimitive(if (reading == null) "none" else if (fresh) "fresh" else "fallback"),
        )
        for (key in listOf("offerId", "lifecycleId")) value[key]?.takeUnless { it is JsonNull }?.let { fields[key] = it }
        if (reading != null) {
            if (fresh) {
                for (key in listOf("questions", "questionsGap")) reading[key]?.takeUnless { it is JsonNull }?.let { fields[key] = it }
            } else fields["questionsGap"] = JsonPrimitive("no-fresh-reading")
        }
        return JsonObject(fields)
    }

    /**
     * Whether the default choice waits for answers: the body's reading counts a required question with no answer, as
     * the iPhone's `unanswered` and the Mac's footer read it. The runtime counts an optional question as answered, so
     * `answered` below `of` is a required one left open; before the body's first reading nothing waits.
     */
    fun waitsOnAnswers(reading: JsonElement?): Boolean {
        val of = reading["of"].numeric ?: return false
        return !isPast && (reading["answered"].numeric ?: 0.0) < of
    }

    override fun equals(other: Any?): Boolean = other is PhoneCard && other.value == value
    override fun hashCode(): Int = value.hashCode()

    companion object {
        private val PLAN_STEPS_IN_BODY = Regex("""<section\b[^>]*\sdata-inf-plan-steps[\s=>]""")

        /** A card as the computer sent it; refuses one missing the fields every card has. */
        fun read(value: JsonElement): PhoneCard {
            val card = value as? JsonObject ?: throw PhoneError.InvalidReply
            if (card["id"].text == null || card["title"].text == null || card["author"].text == null ||
                card["body"].text == null || card["actions"] !is JsonArray
            ) throw PhoneError.InvalidReply
            return PhoneCard(card)
        }

        fun list(value: JsonElement): List<PhoneCard> = (value as? JsonArray ?: throw PhoneError.InvalidReply).map(::read)

        /**
         * A plan card's Critique (#426): its press starts a critique and leaves the card up for its choice, so it is
         * never the card's answer and the card stays on the stage (`PhoneSession.pressInPlace`), as the Mac keeps it.
         */
        fun isCritique(action: JsonElement): Boolean = action["critique"].flag
    }
}

/**
 * Where one of a card's parts that opens live, such as the architecture map, stands (`docs/ios.md`, "Cards", INF-3881):
 * its index among the body's parts and the part's own state, which its cover opens at and hands back to the card.
 */
data class PhoneCardPlace(val index: Int, val state: String) {
    val json: JsonObject get() = PhoneJson.obj("index" to JsonPrimitive(index), "state" to JsonPrimitive(state))

    companion object {
        /** The most a part's state may hold, in bytes of UTF-8, as the iPhone's host takes it. */
        const val STATE_BYTES = 4_096

        /** The place a body's `expand` names: a whole index from zero and a state of at most [STATE_BYTES]; null otherwise. */
        fun of(message: JsonElement?): PhoneCardPlace? {
            val index = message["index"].whole?.takeIf { it >= 0 } ?: return null
            val state = message["state"].text?.takeIf { it.toByteArray(Charsets.UTF_8).size <= STATE_BYTES } ?: return null
            return PhoneCardPlace(index, state)
        }
    }
}
