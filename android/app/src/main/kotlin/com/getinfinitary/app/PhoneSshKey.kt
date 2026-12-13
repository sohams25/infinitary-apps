// Ported from the community Android app by Leonardo Diego (upstream pull request #421, MIT License).
package com.getinfinitary.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.getinfinitary.kit.PhoneSshError
import com.getinfinitary.kit.PhoneSshSigner
import com.getinfinitary.kit.PhoneSshWire
import com.trilead.ssh2.auth.SignatureProxy
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec

/**
 * The key this phone signs in to its computer with over SSH (the iPhone's `PhoneSSHKey`): a P-256 key made on this phone, kept
 * in Android Keystore and never exported, so only its public line is ever shown or sent. It is a key of its own, never the
 * one the phone presents in TLS (`PhoneKeys`).
 */
class PhoneSshKey private constructor(private val privateKey: PrivateKey, private val publicKey: ECPublicKey) : PhoneSshSigner {
    override val line: String get() = PhoneSshWire.line(publicKey)

    /** What sshlib asks to sign the sign-in with: Keystore signs, and the answer is written as SSH writes it. */
    override fun proxy() = object : SignatureProxy(publicKey) {
        override fun sign(message: ByteArray, hashAlgorithm: String): ByteArray {
            if (hashAlgorithm != "SHA-256") throw IOException("This key signs with SHA-256 only")
            return try {
                val signer = Signature.getInstance("SHA256withECDSA")
                signer.initSign(privateKey)
                signer.update(message)
                PhoneSshWire.signature(signer.sign())
            } catch (error: GeneralSecurityException) {
                throw IOException(error)
            }
        }
    }

    companion object {
        internal const val ALIAS = "infinitary-phone-ssh"

        fun loadOrCreate(): PhoneSshKey = try {
            val store = KeyStore.getInstance(PhoneKeys.STORE).apply { load(null) }
            if (!store.containsAlias(ALIAS)) {
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PhoneKeys.STORE).apply {
                    initialize(
                        KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                            .setDigests(KeyProperties.DIGEST_SHA256)
                            .build(),
                    )
                }.generateKeyPair()
            }
            val entry = store.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
            PhoneSshKey(entry.privateKey, entry.certificate.publicKey as ECPublicKey)
        } catch (error: GeneralSecurityException) {
            throw PhoneSshError(PhoneSshError.Kind.KeyStorage)
        }
    }
}
