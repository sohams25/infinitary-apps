// Ported from the community Android app by Leonardo Diego (upstream pull request #421, MIT License).
package com.getinfinitary.kit

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.math.BigInteger
import java.security.interfaces.ECPublicKey
import java.util.Base64

/** SSH's wire forms (RFC 4251, 4253 and 5656) for a P-256 key and its signature, the phone's SSH key's own (`PhoneSSHKey`). */
object PhoneSshWire {
    const val FORMAT = "ecdsa-sha2-nistp256"
    const val CURVE = "nistp256"
    const val COMMENT = "infinitary-phone"

    /** The key's public line, as the computer's `authorized_keys` holds it. */
    fun line(key: ECPublicKey): String =
        "$FORMAT ${Base64.getEncoder().encodeToString(join(FORMAT.toByteArray(), CURVE.toByteArray(), point(key)))} $COMMENT"

    /** A string: its length as four bytes, then its bytes. */
    private fun string(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out ->
        DataOutputStream(out).apply { writeInt(bytes.size); write(bytes) }
    }.toByteArray()

    private fun join(vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> parts.forEach { out.write(string(it)) } }.toByteArray()

    /** The key's point as SEC 1 writes it, uncompressed: 0x04, then X and Y at 32 bytes each. */
    fun point(key: ECPublicKey): ByteArray {
        fun fixed(value: BigInteger): ByteArray {
            val raw = value.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
            return ByteArray(32 - raw.size) + raw
        }
        return byteArrayOf(4) + fixed(key.w.affineX) + fixed(key.w.affineY)
    }

    /**
     * A Java ECDSA signature (DER: a sequence of r and s) as SSH sends it: the key format, then one string that holds r
     * and s as two multiple-precision integers (an integer is a string of its two's-complement bytes).
     */
    fun signature(der: ByteArray): ByteArray {
        var at = 0
        fun length(): Int {
            val first = der[at++].toInt() and 0xFF
            if (first < 0x80) return first
            var size = 0
            repeat(first and 0x7F) { size = size shl 8 or (der[at++].toInt() and 0xFF) }
            return size
        }
        fun integer(): ByteArray {
            if (der[at++].toInt() != 0x02) throw IOException("Not a signature")
            val size = length()
            return der.copyOfRange(at, at + size).also { at += size }
        }
        if (der.isEmpty() || der[at++].toInt() != 0x30) throw IOException("Not a signature")
        length()
        val r = integer()
        val s = integer()
        return join(FORMAT.toByteArray(), join(r, s))
    }
}
