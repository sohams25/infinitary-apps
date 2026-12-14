package com.getinfinitary.kit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What a card's back reads from its thread: the messages as the Mac's thread orders them, how many are new, and a captain's settings line. */
object PhoneCardThread {
    /**
     * The thread's messages, a card its author ended carrying the computer's app line among them by when it ended
     * (INF-3071), so a line written after it, naming the work a reply started, reads under it. A past card keeps its own.
     */
    fun messages(card: PhoneCard, thread: JsonElement?): List<JsonElement> {
        if (card.isPast) return card.value["messages"].list
        val held = thread["messages"].list
        val line = card.value["ended"]["line"].text ?: return held
        val at = card.value["ended"]["at"]
        val split = held.indexOfFirst { (it["at"].numeric ?: 0.0) > (at.numeric ?: Double.POSITIVE_INFINITY) }.takeIf { it >= 0 } ?: held.size
        val ended = PhoneJson.obj("who" to JsonPrimitive("host"), "text" to JsonPrimitive(line), "at" to (at ?: JsonPrimitive(0)))
        return held.take(split) + ended + held.drop(split)
    }

    /** The author's messages that came while the card showed its face, after the `readCount` the back last showed. */
    fun unread(messages: List<JsonElement>, readCount: Int?): Int =
        if (readCount == null) 0 else messages.drop(readCount).count { it["who"].text != "captain" }

    /**
     * The Mac's `settingsRows`: a question reads as what was picked and the words written in; a staged snapshot opens
     * into one row per leaf, keyed by its dotted path.
     */
    fun settingsRows(answers: List<JsonElement>): List<Pair<String, String>> {
        val rows = mutableListOf<Pair<String, String>>()
        for (answer in answers) {
            val name = answer["name"].text.orEmpty()
            val values = answer["values"].list.mapNotNull { it.text }
            if (!answer["json"].flag) {
                val labels = answer["labels"].list.map { it.text }
                val picked = values.mapIndexed { index, value -> labels.getOrNull(index)?.takeIf { it.isNotEmpty() } ?: value }.toMutableList()
                answer["written"].text?.let { picked += "“$it”" }
                rows += name to if (picked.isEmpty()) PhoneMessages.`phoneCardNoAnswer`() else picked.joinToString(", ")
                continue
            }
            val raw = values.firstOrNull().orEmpty()
            val before = rows.size
            runCatching { PhoneJson.parse(raw) }.getOrNull()?.let { leaves(it, if (answers.size > 1) name else "", rows) }
            if (rows.size == before) rows += name to raw
        }
        return rows
    }

    private fun leaves(value: JsonElement, path: String, rows: MutableList<Pair<String, String>>) {
        if (value is JsonObject) {
            for ((key, inner) in value.entries.sortedBy { it.key }) leaves(inner, if (path.isEmpty()) key else "$path.$key", rows)
            return
        }
        if (path.isEmpty()) return
        rows += path to when {
            value is JsonPrimitive && value.isString -> value.content
            value is JsonArray -> value.toString()
            else -> value.numeric?.let { if (it == Math.rint(it)) it.toLong().toString() else it.toString() } ?: value.toString()
        }
    }
}
