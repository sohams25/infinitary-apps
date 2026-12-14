package com.getinfinitary.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the stage keeps for one card while its pane is built again (INF-2565, the captain: "i don't think we should
 * auto flip"): the side shown, how many thread messages the back has shown, the offer the face last drew, and the
 * photos waiting in the card's field. A revision builds the pane's body again and never turns the card.
 */
class CardPaneState {
    var turned by mutableStateOf(false)
    var readCount by mutableStateOf<Int?>(null)
    var faceOffer by mutableStateOf<String?>(null)
    val photos = mutableStateListOf<PhonePhoto>()
}

/** A part of the body, or words selected in it, picked to note; `bottom` is where it starts and ends in the body's own units. */
data class CardNotePick(val note: JsonElement, val top: Float, val bottom: Float, val comment: String)

/**
 * The photos and queued notes a press takes from a card's field: a reply's send, a choice or a note's own button
 * (`choice-attachments`). They go in the press's value and come back to the field when the computer refuses it.
 */
class CardHeld(val photos: List<PhonePhoto> = emptyList(), val notes: List<JsonElement> = emptyList()) {
    val isEmpty: Boolean get() = photos.isEmpty() && notes.isEmpty()

    /** Puts them in the press's value beside its answers, as a reply carries them. */
    fun addTo(fields: MutableMap<String, JsonElement>) {
        if (photos.isNotEmpty()) fields["images"] = JsonArray(photos.map { it.wire })
        if (notes.isNotEmpty()) fields["notes"] = JsonArray(notes)
    }

    /** A press's value: its answers, with them beside. */
    fun value(answers: List<JsonElement>): JsonObject =
        JsonObject(mutableMapOf<String, JsonElement>("answers" to JsonArray(answers)).also(::addTo))

    companion object {
        /** The field's words as a press's anything-else answer. */
        fun written(words: String): JsonElement = JsonObject(mapOf(
            "name" to JsonPrimitive(PhoneCardWords.anythingElse), "values" to JsonArray(emptyList()),
            "changed" to JsonPrimitive(true), "written" to JsonPrimitive(words),
        ))
    }
}
