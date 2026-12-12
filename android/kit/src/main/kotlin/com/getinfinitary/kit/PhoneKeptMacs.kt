package com.getinfinitary.kit

import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * The computers this phone keeps and the one it shows (the iPhone's `PhoneKeptMacs`; `docs/ios.md`, "Several computers"). A
 * computer is named by its pin, which a home keeps through a move, so joining one again replaces its record rather than
 * adding a second. The phone shows one at a time and never switches by itself.
 */
data class PhoneKeptMacs(val shown: JoinedMac? = null, val others: List<JoinedMac> = emptyList()) {
    val all: List<JoinedMac> get() = listOfNotNull(shown) + others

    /** A computer the phone joined: it shows, the one shown before stays first among the others, and a rejoined one takes its old record's place. */
    fun joined(mac: JoinedMac): PhoneKeptMacs {
        val rest = others.filter { it.pin != mac.pin }
        return PhoneKeptMacs(mac, if (shown != null && shown.pin != mac.pin) listOf(shown) + rest else rest)
    }

    /** Shows the kept computer with this pin, the one shown before going first among the others; unchanged for an unknown pin. */
    fun show(pin: String): PhoneKeptMacs {
        if (shown?.pin == pin) return this
        val next = others.firstOrNull { it.pin == pin } ?: return this
        return PhoneKeptMacs(next, listOfNotNull(shown) + others.filter { it.pin != pin })
    }

    /** A computer's newer record, such as its new addresses or name, wherever it sits; unchanged for an unknown pin. */
    fun updated(mac: JoinedMac): PhoneKeptMacs =
        PhoneKeptMacs(shown?.let { if (it.pin == mac.pin) mac else it }, others.map { if (it.pin == mac.pin) mac else it })

    /** Forgets the computer with this pin, shown or not; forgetting the shown one shows the one shown most recently next. */
    fun forget(pin: String): PhoneKeptMacs =
        if (shown?.pin == pin) PhoneKeptMacs(others.firstOrNull(), others.drop(1)) else PhoneKeptMacs(shown, others.filter { it.pin != pin })

    companion object {
        /** A saved list read back: a record saved half way through a switch may list the shown computer among the others too, and the shown one wins. */
        fun of(shown: JoinedMac?, others: List<JoinedMac>): PhoneKeptMacs {
            val seen = mutableSetOf<String>().also { set -> shown?.let { set += it.pin } }
            return PhoneKeptMacs(shown, others.filter { seen.add(it.pin) })
        }
    }
}

/**
 * Where the kept computers live: one record, `kept.json`, written whole in one rename, so a switch or a forget cut short
 * leaves the list as it was before or after, never a computer missing. A phone that kept one computer before has only
 * `joined.json`, which reads as that computer, shown, until the first save replaces it. The folder is the app's no-backup
 * one, so neither Android's backup nor a move to a new phone carries a computer along.
 */
class PhoneKeptMacsFiles(private val folder: File) {
    private val record = File(folder, "kept.json")
    private val legacy = File(folder, "joined.json")

    /** The saved list; a record of one computer that cannot be read drops that computer only. */
    fun read(): PhoneKeptMacs {
        if (record.exists()) {
            val saved = runCatching { PhoneJson.parse(record.readText()) as JsonObject }.getOrNull() ?: return PhoneKeptMacs()
            return PhoneKeptMacs.of(mac(saved["shown"]), (saved["others"] as? JsonArray).orEmpty().mapNotNull(::mac))
        }
        return PhoneKeptMacs(mac(runCatching { PhoneJson.parse(legacy.readText()) }.getOrNull()))
    }

    fun save(kept: PhoneKeptMacs) {
        val next = File(folder, "kept.json.new")
        next.writeText(PhoneJson.write(JsonObject(mapOf(
            "shown" to (kept.shown?.let(::json) ?: JsonNull),
            "others" to JsonArray(kept.others.map(::json)),
        ))))
        // A rename replaces the list whole, so a phone that stops mid-write keeps the earlier one.
        if (!next.renameTo(record)) error("The kept computers could not be saved")
        legacy.delete()
    }

    private fun mac(value: JsonElement?): JoinedMac? =
        runCatching { PhoneJson.format.decodeFromJsonElement(JoinedMac.serializer(), value!!) }.getOrNull()

    private fun json(mac: JoinedMac): JsonElement = PhoneJson.format.encodeToJsonElement(JoinedMac.serializer(), mac)
}

/**
 * Looks at each computer at once, and at each of its saved addresses at once, so an address that times out does not hide
 * one that answers; a computer answers as soon as one address does. Each computer's answer is reported when it is known,
 * keyed by its pin; the phone never switches because of it.
 */
suspend fun lookAtComputers(macs: List<JoinedMac>, answers: suspend (JoinedMac, String) -> Boolean, report: (pin: String, answers: Boolean) -> Unit) = coroutineScope {
    macs.forEach { mac -> launch { report(mac.pin, anyAnswers(mac, answers)) } }
}

private suspend fun anyAnswers(mac: JoinedMac, answers: suspend (JoinedMac, String) -> Boolean): Boolean = coroutineScope {
    val results = Channel<Boolean>(mac.addresses.size)
    mac.addresses.forEach { address -> launch { results.send(answers(mac, address)) } }
    for (ignored in mac.addresses) {
        if (results.receive()) {
            coroutineContext[Job]!!.cancelChildren()
            return@coroutineScope true
        }
    }
    false
}
