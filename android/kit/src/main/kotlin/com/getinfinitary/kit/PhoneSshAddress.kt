package com.getinfinitary.kit

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64

/** The address its person typed, such as `kun@studio`, and the port, 22 unless said (the iPhone's `SSHAddress`). */
class PhoneSshAddress private constructor(val user: String, val host: String, val port: Int) {
    /** Where the phone keeps its yes to this computer's key: the same computer typed with another account is the same computer. */
    val trustName: String get() = "$dialHost:$port"

    /** The host as a pinned address names it, with an IPv6 literal in brackets. */
    val dialHost: String get() = if (host.contains(':')) "[$host]" else host

    companion object {
        // One account name and one host: nothing an option or a shell could read as more.
        private val userPattern = Regex("^[A-Za-z0-9_][A-Za-z0-9._-]{0,63}$")
        private val hostPattern = Regex("^(?:[0-9a-fA-F:.]{2,45}|[a-zA-Z0-9][a-zA-Z0-9.-]{0,252})$")

        fun parse(text: String, port: String = ""): PhoneSshAddress {
            val parts = text.trim().split('@')
            if (parts.size != 2) throw PhoneSshError(PhoneSshError.Kind.Address)
            var host = parts[1]
            if (host.startsWith('[') && host.endsWith(']')) host = host.substring(1, host.length - 1)
            if (!userPattern.matches(parts[0]) || !hostPattern.matches(host)) throw PhoneSshError(PhoneSshError.Kind.Address)
            val typed = port.trim()
            val number = if (typed.isEmpty()) 22 else typed.toIntOrNull()
            if (number == null || number !in 1..65535) throw PhoneSshError(PhoneSshError.Kind.Port)
            return PhoneSshAddress(parts[0], host, number)
        }
    }
}

/** A computer's SSH key, as OpenSSH writes it (`type base64`), and the fingerprint people compare. */
data class PhoneHostKey(val line: String) {
    /** `SHA256:` and the unpadded base64 of the key's own bytes, as `ssh-keygen -l` prints it. */
    val fingerprint: String
        get() {
            val blob = line.split(' ').getOrNull(1)?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() } ?: ByteArray(0)
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(blob))
        }

    companion object {
        fun of(algorithm: String, blob: ByteArray) = PhoneHostKey("$algorithm ${Base64.getEncoder().encodeToString(blob)}")
    }
}

/** The computers' keys this phone said yes to, by address and port: a saved yes, never a secret. */
data class PhoneTrustedHomes(val keys: Map<String, PhoneHostKey> = emptyMap()) {
    fun key(address: PhoneSshAddress): PhoneHostKey? = keys[address.trustName]
    fun trusting(key: PhoneHostKey, address: PhoneSshAddress) = PhoneTrustedHomes(keys + (address.trustName to key))
}

/** Why a sign-in did not go through, in the catalog's words, which name `host` where they have one. */
class PhoneSshError(val kind: Kind, val host: String = "", val key: PhoneHostKey? = null, val takesPassword: Boolean = false) : Exception(kind.name) {
    enum class Kind { Address, Port, NotReached, LoginOff, UnknownHost, HostChanged, KeyRefused, WrongPassword, NotOpen, TooOld, NoCurl, NoLink, PhoneTooOld, Failed, KeyStorage, KeepFailed }

    override val message: String
        get() = when (kind) {
            Kind.Address -> PhoneMessages.`phoneSshJoinAddressInvalid`()
            Kind.Port -> PhoneMessages.`phoneSshJoinPortInvalid`()
            Kind.NotReached -> PhoneMessages.`phoneSshJoinNotReached`(host)
            Kind.LoginOff -> PhoneMessages.`phoneSshJoinLoginOff`(host)
            Kind.UnknownHost -> PhoneMessages.`phoneSshJoinUnknownHost`()
            Kind.HostChanged -> PhoneMessages.`phoneSshJoinHostChanged`(host)
            Kind.KeyRefused ->
                if (takesPassword) PhoneMessages.`phoneSshJoinKeyRefused`(host) else PhoneMessages.`phoneSshJoinKeyRefusedNoPassword`(host)
            Kind.WrongPassword -> PhoneMessages.`phoneSshJoinWrongPassword`(host)
            Kind.NotOpen -> PhoneMessages.`phoneSshJoinNotOpen`(host)
            Kind.TooOld -> PhoneMessages.`phoneSshJoinComputerTooOld`(host)
            Kind.NoCurl -> PhoneMessages.`phoneSshJoinNoCurl`(host)
            Kind.NoLink -> PhoneMessages.`phoneSshJoinNoLink`(host)
            Kind.PhoneTooOld -> PhoneMessages.`phoneSshJoinPhoneTooOld`(host)
            Kind.Failed -> PhoneMessages.`phoneSshJoinFailed`(host)
            Kind.KeyStorage -> PhoneMessages.`phoneSSHKeyStorageFailed`()
            Kind.KeepFailed -> PhoneMessages.`phoneModelKeepFingerprintFailed`()
        }
}

/**
 * Where the phone keeps its yes to each computer's key, one record in the app's no-backup folder. A write that fails to
 * reach storage throws, so the sheet says it and asks again.
 */
class PhoneTrustedHomesFile(private val folder: File) {
    private val record = File(folder, "trusted-homes.json")

    fun read(): PhoneTrustedHomes {
        val saved = runCatching { PhoneJson.parse(record.readText()) as JsonObject }.getOrNull() ?: return PhoneTrustedHomes()
        return PhoneTrustedHomes(saved.mapNotNull { (name, line) -> line.text?.takeIf { it.isNotEmpty() }?.let { name to PhoneHostKey(it) } }.toMap())
    }

    fun save(homes: PhoneTrustedHomes) {
        val next = File(folder, "trusted-homes.json.new")
        next.writeText(PhoneJson.write(JsonObject(homes.keys.mapValues { (_, key) -> JsonPrimitive(key.line) })))
        if (!next.renameTo(record)) throw IOException("The computer's key could not be kept")
    }
}
