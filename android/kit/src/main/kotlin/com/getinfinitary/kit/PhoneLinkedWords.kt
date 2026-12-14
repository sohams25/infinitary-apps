package com.getinfinitary.kit

import java.net.URI

/**
 * A card thread reply split at the addresses it writes as words, as the computer splits it (`splitCardBodyUrls` in
 * `src/shared/linkify.ts`) and the iPhone's `PhoneLinkedWords` does. The pattern, punctuation and hosts are the
 * computer's own, generated into [PhoneAddressRule]; the trimming and the opener's rule here are twins of
 * `trimTrailingUrlPunctuation` and `isSafeCardHref`.
 */
object PhoneLinkedWords {
    sealed interface Part {
        data class Text(val words: String) : Part
        data class Address(val address: String) : Part
    }

    private val expression = Regex(PhoneAddressRule.pattern, RegexOption.IGNORE_CASE)

    /** The reply's words in order, each address the opener takes a part of its own. */
    fun parts(text: String): List<Part> {
        val parts = mutableListOf<Part>()
        var cursor = 0
        for (match in expression.findAll(text)) {
            val address = trimmed(match.value)
            if (address.isEmpty() || !opens(address)) continue
            if (match.range.first > cursor) parts += Part.Text(text.substring(cursor, match.range.first))
            parts += Part.Address(address)
            cursor = match.range.first + address.length
        }
        if (cursor < text.length) parts += Part.Text(text.substring(cursor))
        return parts
    }

    /** The address without the sentence's punctuation after it, and without a closing bracket it never opened. */
    internal fun trimmed(raw: String): String {
        var address = raw
        while (address.isNotEmpty()) {
            val last = address.last()
            val opener = PhoneAddressRule.closers[last]
            if (last !in PhoneAddressRule.trailing && (opener == null || !unmatched(address, opener, last))) break
            address = address.dropLast(1)
        }
        return address
    }

    private fun unmatched(value: String, open: Char, close: Char): Boolean =
        value.count { it == open } < value.count { it == close }

    /**
     * The safe opener's rule and the thread's length cap: any https address, and http only to this device's own loopback
     * names. The length counts UTF-16 units, as the computer's string length does.
     */
    fun opens(address: String): Boolean {
        if (address.length > PhoneAddressRule.openMax) return false
        val url = runCatching { URI(address) }.getOrNull() ?: return false
        val host = url.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
        return when (url.scheme?.lowercase()) {
            "https" -> true
            "http" -> host in PhoneAddressRule.loopbackHosts || host.endsWith(PhoneAddressRule.localhostSuffix)
            else -> false
        }
    }
}
