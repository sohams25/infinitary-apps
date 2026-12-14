package com.getinfinitary.app

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import com.getinfinitary.kit.ApprovalKey
import com.getinfinitary.kit.ApprovalVault
import com.getinfinitary.kit.Damage
import com.getinfinitary.kit.DamagedApproval
import com.getinfinitary.kit.PhoneError
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.UnusableApproval
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID

/**
 * The phone's Android Keystore as the approval key's home: an EC P-256 key in StrongBox where the phone has one and
 * otherwise its trusted environment, usable only after the person confirms each signature (a strong biometric or the
 * screen lock on Android 11 and later, a strong biometric on Android 10). A key in software is refused on a phone; only
 * a debuggable build on an emulator, which has no secure hardware, may keep one, as the iPhone simulator does.
 */
class KeystoreVault(private val context: Context) : ApprovalVault {
    private val softwareAllowed = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && onEmulator()
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val store: KeyStore get() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    override fun load(): ApprovalKey? {
        val device = prefs.getString(DEVICE, null) ?: return null
        val (certificate, private) = held(device)
        if (!inHardware(private) && !softwareAllowed) throw UnusableApproval()
        return ApprovalKey(device, Base64.getEncoder().encodeToString(certificate.publicKey.encoded))
    }

    /** A new key under the kept device name; a damaged record is never written over here, only by [replace]. */
    override fun create(): ApprovalKey {
        val device = prefs.getString(DEVICE, null)
        if (device != null) held(device)
        return make(device ?: newDevice())
    }

    override fun replace(damage: Damage): ApprovalKey {
        // The record is read again and must still be the damaged one the person was told about.
        val now = prefs.getString(DEVICE, null)
        if (now != damage.device) throw PhoneError.Refused(PhoneMessages.`phoneApprovalChanged`())
        return make(newDevice())
    }

    /** The kept record's certificate and key, or [DamagedApproval] when it names a key the Keystore dropped or invalidated. */
    private fun held(device: String): Pair<Certificate, PrivateKey> {
        val kept = try { store } catch (_: Exception) { throw PhoneError.Refused(PhoneMessages.`phoneApprovalNotKept`()) }
        val alias = prefs.getString(ALIAS, null)?.takeIf(kept::containsAlias) ?: throw DamagedApproval(Damage(device))
        val certificate = kept.getCertificate(alias) ?: throw DamagedApproval(Damage(device))
        val private = kept.getKey(alias, null) as? PrivateKey ?: throw DamagedApproval(Damage(device))
        // Removing the screen lock can leave the key in place yet invalidated: found here, as the iPhone finds it at load.
        try { Signature.getInstance(SIGNATURE).initSign(private) } catch (_: KeyPermanentlyInvalidatedException) { throw DamagedApproval(Damage(device)) }
        return certificate to private
    }

    override fun signer(key: ApprovalKey): Signature {
        val alias = prefs.getString(ALIAS, null) ?: throw DamagedApproval(Damage(key.device))
        val private = store.getKey(alias, null) as? PrivateKey ?: throw DamagedApproval(Damage(key.device))
        return Signature.getInstance(SIGNATURE).apply {
            try { initSign(private) } catch (_: KeyPermanentlyInvalidatedException) { throw DamagedApproval(Damage(key.device)) }
        }
    }

    /**
     * Makes the key under a fresh alias before anything is written, and records device and alias in one step, so a refused
     * key or a failed write leaves the earlier key where it was; the earlier alias goes only once its replacement is kept.
     */
    private fun make(device: String): ApprovalKey {
        val earlier = prefs.getString(ALIAS, null)
        val alias = "$ALIAS_PREFIX${UUID.randomUUID()}"
        val pair = generate(alias)
        if (!inHardware(pair.private) && !softwareAllowed) {
            runCatching { store.deleteEntry(alias) }
            throw PhoneError.Refused(PhoneMessages.`phoneApprovalUnsupportedAndroid`())
        }
        if (!prefs.edit().putString(DEVICE, device).putString(ALIAS, alias).commit()) {
            runCatching { store.deleteEntry(alias) }
            throw PhoneError.Refused(PhoneMessages.`phoneApprovalNotKept`())
        }
        if (earlier != null) runCatching { store.deleteEntry(earlier) }
        return ApprovalKey(device, Base64.getEncoder().encodeToString(pair.public.encoded))
    }

    private fun generate(alias: String): KeyPair {
        val strongBox = context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        // A phone with no screen lock cannot keep a key that asks the person each time; only a busy StrongBox falls back.
        if (strongBox) try { return generator(alias, strongBox = true).generateKeyPair() } catch (_: StrongBoxUnavailableException) {
        } catch (_: Exception) { throw unsupported() }
        return try { generator(alias, strongBox = false).generateKeyPair() } catch (_: Exception) { throw unsupported() }
    }

    /** Android 10 asks a strong biometric for each signature, so a key there also needs an enrolled fingerprint. */
    private fun unsupported() = PhoneError.Refused(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) PhoneMessages.`phoneApprovalUnsupportedAndroid`()
        else PhoneMessages.`phoneApprovalUnsupportedAndroid10`()
    )

    private fun generator(alias: String, strongBox: Boolean): KeyPairGenerator {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            // Each signature needs the person now: no confirmation is reused for the next one.
            .setUserAuthenticationRequired(true)
            .setUnlockedDeviceRequired(true)
            .setIsStrongBoxBacked(strongBox)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
            // The screen lock confirms too here, so adding a fingerprint does not strand an approval.
            spec.setInvalidatedByBiometricEnrollment(false)
        }
        return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PROVIDER).apply { initialize(spec.build()) }
    }

    /** Whether the key sits in secure hardware: StrongBox or the trusted environment. */
    private fun inHardware(key: PrivateKey): Boolean = runCatching {
        val info = KeyFactory.getInstance(key.algorithm, PROVIDER).getKeySpec(key, KeyInfo::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.securityLevel != KeyProperties.SECURITY_LEVEL_SOFTWARE
        else @Suppress("DEPRECATION") info.isInsideSecureHardware
    }.getOrDefault(false)

    private fun newDevice(): String = UUID.randomUUID().toString().uppercase()

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val PREFS = "infinitary-approval"
        const val DEVICE = "device"
        const val ALIAS = "alias"
        const val ALIAS_PREFIX = "infinitary-approval-"
        /** ECDSA P-256 over SHA-256, DER: what the computer's `verifyDecision` reads. */
        const val SIGNATURE = "SHA256withECDSA"

        fun onEmulator(): Boolean = Build.FINGERPRINT.startsWith("generic") || Build.FINGERPRINT.contains("emulator") ||
            Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish" || Build.MODEL.contains("Emulator") || Build.MODEL.startsWith("sdk_")
    }
}
