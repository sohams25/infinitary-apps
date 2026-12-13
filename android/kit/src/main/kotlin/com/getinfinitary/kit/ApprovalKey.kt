package com.getinfinitary.kit

import java.security.MessageDigest
import java.security.Signature
import java.util.Base64

/**
 * This phone's Secrets approval key (docs/secrets.md, "Remote decisions"; the iPhone's `ApprovalKey`): a P-256 key kept
 * for this one purpose, never the pairing identity. The kit holds no key material, only what the computer enrolls.
 */
data class ApprovalKey(
    /** The phone's own name for this capability, kept beside the key; a new key keeps it, so the computer enrolls the same device at its next generation. */
    val device: String,
    /** SPKI DER, base64: what the computer enrolls and checks each decision against. */
    val publicKey: String,
) {
    /** The eight digits the person compares with the computer's card before it enrolls this key. */
    val code: String get() = codeOf(publicKey) ?: ""

    companion object {
        /** SHA-256 of the SPKI, its first four bytes as one big-endian number, modulo 10^8 (the computer's `approvalCode`), as two groups of four digits. */
        fun codeOf(publicKey: String): String? {
            val spki = runCatching { Base64.getDecoder().decode(publicKey) }.getOrNull() ?: return null
            val digest = MessageDigest.getInstance("SHA-256").digest(spki)
            val value = digest.take(4).fold(0L) { total, byte -> (total shl 8) or (byte.toLong() and 0xFF) } % 100_000_000L
            val digits = value.toString().padStart(8, '0')
            return "${digits.take(4)} ${digits.takeLast(4)}"
        }
    }
}

/** A kept record this phone refuses to use as it stands, named by its device so only the record the person was told about is replaced. */
class Damage(val device: String)

/** A record the store gave back whole but the phone cannot use: loading, offering and signing refuse it, and only [ApprovalVault.replace] clears it. */
class DamagedApproval(val damage: Damage) : Exception()

/** A key a phone refuses to keep because it is not in secure hardware; a new key replaces it. */
class UnusableApproval : Exception()

/** Where the approval key and its device name live: the phone's Keystore, or a JVM stand-in with real P-256 keys in tests. */
interface ApprovalVault {
    /** The kept key, or null when none. A record the phone cannot use throws [DamagedApproval] or [UnusableApproval]; a store it cannot read now throws a [PhoneError]. */
    fun load(): ApprovalKey?

    /** A new key under the kept device name, or a new name when none is kept. The earlier key goes only once this one is kept. */
    fun create(): ApprovalKey

    /** Set up approvals again: a new key in place of exactly the damaged record the person was told about, under a new device name. */
    fun replace(damage: Damage): ApprovalKey

    /** A signature ready to sign with [key], which the person's confirmation then authorizes. */
    fun signer(key: ApprovalKey): Signature
}

/** Confirms the person for one signature: the system's prompt on the phone, a stand-in in tests. Returns the signature once it is authorized to sign. */
fun interface Confirm {
    suspend fun confirm(signature: Signature, reason: String): Signature
}
