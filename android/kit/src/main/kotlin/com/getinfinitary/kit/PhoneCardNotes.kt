package com.getinfinitary.kit

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The Mac's rules for a card's notes (`src/shared/cardNotes.ts`), shared by the phone's queue and its sending line. */
object PhoneCardNotes {
    /** The Mac's `sameNote`: one part, or one range of words, is one note. */
    fun same(a: JsonElement, b: JsonElement): Boolean = a["key"] == b["key"] && a["start"] == b["start"] && a["span"] == b["span"]

    /** The queue with this note in it: a note on the same target takes the earlier one's place. */
    fun queuing(note: JsonElement, queue: List<JsonElement>): List<JsonElement> {
        val at = queue.indexOfFirst { same(it, note) }
        return if (at < 0) queue + note else queue.toMutableList().also { it[at] = note }
    }

    /** The note with the comment as written. */
    fun commented(note: JsonElement, comment: String): JsonElement =
        JsonObject((note as? JsonObject ?: return note) + ("comment" to JsonPrimitive(comment)))

    fun label(note: JsonElement): String = PhoneMessages.`cardNoteLabel`(excerpt = note["excerpt"].text.orEmpty(), kind = note["kind"].text.orEmpty())

    /** What a note's comment reads as in a row: its words, or the Mac's line for an empty one. */
    fun comment(note: JsonElement): String = note["comment"].text?.takeIf { it.isNotEmpty() } ?: PhoneMessages.`cardNoteEmpty`()

    /** What a reply that carries notes reads as in its thread while it is sending, as the computer's plain lines read. */
    fun sendingText(text: String, notes: List<JsonElement>): String =
        (listOf(text) + notes.map { "${label(it)}\n${comment(it)}" }).filter { it.isNotEmpty() }.joinToString("\n")

    /** A queued note's identity for a row's keys and failure lines. */
    fun id(note: JsonElement): String =
        "${note["key"].text.orEmpty()}|${note["start"].numeric ?: 0.0}|${note["span"]["start"].numeric ?: -1.0}|${note["span"]["end"].numeric ?: -1.0}"
}
