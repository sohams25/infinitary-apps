package com.getinfinitary.kit

import kotlinx.serialization.json.JsonElement

/**
 * Infinitary's own ask to keep a secret, read as the typed facts a throw needs (the iPhone's `PhoneSecretAsk`): a host card
 * whose Save secret button's host effect carries the secrets it asks for. The fields themselves are the Secrets piece's.
 */
object PhoneSecretAsk {
    /** The Save secret button's id, its one-time pass, of the ask a card carries; null on any other card. */
    fun pass(card: PhoneCard): String? {
        if (card.author != "host") return null
        val action = card.actions.firstOrNull(::isKeep) ?: return null
        val offer = action["effect"]["arg"].text?.let { runCatching { PhoneJson.parse(it) }.getOrNull() } ?: return null
        val fields = offer["fields"].list.filter { it["id"].text != null && it["name"].text != null }
        return if (fields.isEmpty()) null else action["id"].text
    }

    /** Whether this button is an ask's Save secret, whose click sends the typed values, never a card choice. */
    fun isKeep(action: JsonElement): Boolean = action["effect"]["kind"].text == "host" && action["effect"]["op"].text == "secrets-keep"
}

/** Infinitary's own bring card, read as typed facts (the iPhone's `PhoneSecretBring`). */
object PhoneSecretBring {
    /** The Bring into Secrets button's id, its one-time pass, of the bring a card offers; null on any other card. */
    fun pass(card: PhoneCard): String? {
        if (card.author != "host") return null
        val action = card.actions.firstOrNull(::isBring) ?: return null
        val offer = action["effect"]["arg"].text?.let { runCatching { PhoneJson.parse(it) }.getOrNull() } ?: return null
        val rows = offer["rows"].list
        val whole = rows.all { it["id"].text != null && it["name"].text != null && it["ticked"].bool != null }
        return if (rows.isEmpty() || !whole) null else action["id"].text
    }

    /** Whether this button is a bring's Bring into Secrets, whose click sends the ticked rows, never a card choice. */
    fun isBring(action: JsonElement): Boolean = action["effect"]["kind"].text == "host" && action["effect"]["op"].text == "secrets-bring"

    /** Whether this button is a bring card's Don't bring or Read it: one-time choices that hand nothing out, sent as any other choice. */
    fun isDecision(action: JsonElement, card: PhoneCard): Boolean =
        card.author == "host" && card.id.startsWith(PhoneContract.secretBringCardPrefix) &&
            action["effect"]["kind"].text == "host" && action["effect"]["op"].text == "secrets-decision"
}
