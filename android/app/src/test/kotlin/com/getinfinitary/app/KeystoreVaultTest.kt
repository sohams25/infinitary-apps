package com.getinfinitary.app

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.kit.DamagedApproval
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Provider
import java.security.PublicKey
import java.security.Security
import java.security.SignatureSpi
import java.security.KeyStoreSpi
import java.security.cert.Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration

/**
 * A key the Keystore still holds but invalidated, as removing the screen lock leaves one, is a damaged record when it is
 * read, as the iPhone finds such damage at load: Settings then offers Set up approvals again instead of showing the
 * phone enrolled until its first Allow fails, and a new key never goes over it. Robolectric has no Android Keystore, so
 * a provider stands in for it here with the one behavior that matters: signing with that key refuses to start.
 */
@RunWith(RobolectricTestRunner::class)
class KeystoreVaultTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val public = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public

    @Before fun keep() {
        Security.insertProviderAt(InvalidatedKeystore(public), 1)
        context.getSharedPreferences("infinitary-approval", Context.MODE_PRIVATE).edit()
            .putString("device", "PHONE-1").putString("alias", KEPT_ALIAS).commit()
    }

    @After fun drop() { Security.removeProvider(InvalidatedKeystore.NAME) }

    @Test fun anInvalidatedKeyIsADamagedRecordWhenReadAndWhenANewKeyIsMade() {
        val vault = KeystoreVault(context)
        for (call in listOf(vault::load, vault::create)) {
            try {
                call()
                fail("an invalidated key must read as damaged")
            } catch (damaged: DamagedApproval) {
                assertEquals("PHONE-1", damaged.damage.device)
            }
        }
    }
}

private const val KEPT_ALIAS = "infinitary-approval-kept"

/** The Keystore's place in the JCA providers, holding one key that the screen lock's removal invalidated. */
internal class InvalidatedKeystore(public: PublicKey) : Provider(NAME, 1.0, "Android Keystore with one invalidated key") {
    init {
        put("KeyStore.AndroidKeyStore", Store::class.java.name)
        // As the Keystore's own keys are, the kept key is one only this provider signs with: Java's delayed provider
        // selection would otherwise pass a refusal over and sign with the next provider that takes an EC key.
        put("Signature.SHA256withECDSA", Refusing::class.java.name)
        put("Signature.SHA256withECDSA SupportedKeyClasses", KeptKey::class.java.name)
        certificate = Held(public)
    }

    /** A handle to a key that never leaves the Keystore, as Android's own keys are. */
    class KeptKey : PrivateKey {
        override fun getAlgorithm() = "EC"
        override fun getFormat(): String? = null
        override fun getEncoded(): ByteArray? = null
    }

    class Store : KeyStoreSpi() {
        override fun engineGetKey(alias: String, password: CharArray?): Key? = held.takeIf { alias == KEPT_ALIAS }
        override fun engineGetCertificate(alias: String): Certificate? = certificate.takeIf { alias == KEPT_ALIAS }
        override fun engineContainsAlias(alias: String) = alias == KEPT_ALIAS
        override fun engineAliases(): Enumeration<String> = Collections.enumeration(listOf(KEPT_ALIAS))
        override fun engineSize() = 1
        override fun engineIsKeyEntry(alias: String) = alias == KEPT_ALIAS
        override fun engineIsCertificateEntry(alias: String) = false
        override fun engineGetCertificateChain(alias: String): Array<Certificate>? = engineGetCertificate(alias)?.let { arrayOf(it) }
        override fun engineGetCertificateAlias(cert: Certificate): String? = null
        override fun engineGetCreationDate(alias: String): Date? = null
        override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<out Certificate>?) = error("read only")
        override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<out Certificate>?) = error("read only")
        override fun engineSetCertificateEntry(alias: String, cert: Certificate) = error("read only")
        override fun engineDeleteEntry(alias: String) = error("read only")
        override fun engineStore(stream: OutputStream?, password: CharArray?) {}
        override fun engineLoad(stream: InputStream?, password: CharArray?) {}
    }

    class Refusing : SignatureSpi() {
        override fun engineInitSign(privateKey: PrivateKey) {
            if (privateKey === held) throw KeyPermanentlyInvalidatedException()
        }
        override fun engineInitVerify(publicKey: PublicKey) = error("not used")
        override fun engineUpdate(b: Byte) = error("not used")
        override fun engineUpdate(b: ByteArray, off: Int, len: Int) = error("not used")
        override fun engineSign(): ByteArray = error("not used")
        override fun engineVerify(sigBytes: ByteArray): Boolean = error("not used")
        @Deprecated("JCA") override fun engineSetParameter(param: String, value: Any) = error("not used")
        @Deprecated("JCA") override fun engineGetParameter(param: String): Any = error("not used")
    }

    private class Held(private val key: PublicKey) : Certificate("X.509") {
        override fun getEncoded(): ByteArray = key.encoded
        override fun verify(key: PublicKey) {}
        override fun verify(key: PublicKey, sigProvider: String) {}
        override fun toString() = "kept approval key"
        override fun getPublicKey(): PublicKey = key
    }

    companion object {
        const val NAME = "TestAndroidKeyStore"
        val held: PrivateKey = KeptKey()
        lateinit var certificate: Certificate
    }
}
