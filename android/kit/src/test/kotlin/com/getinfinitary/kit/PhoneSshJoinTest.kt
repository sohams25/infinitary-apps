package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64

/**
 * Join by its address (`docs/ios.md`, "Joining by its address"; the iPhone's `SSHJoinTests`): a typed address is one account
 * and one computer, the computer's key is asked once by its fingerprint and a different key later is refused before
 * anything is sent, and the phone's own key is written as `authorized_keys` and SSH read it. The fingerprints and the key
 * line are what OpenSSH's `ssh-keygen` printed for throwaway keys, so the words match what a person compares; the
 * signature's bytes are worked out by hand from RFC 5656, never produced by the code under test.
 */
class PhoneSshJoinTest {
    @Before fun words() = EnglishWords.use()

    private val ed25519Blob = Base64.getDecoder().decode("AAAAC3NzaC1lZDI1NTE5AAAAIMYvjo+PAQ26B3i4q33ZmU1ZsGsOj09ebyODKUYVtEKX")
    private val ecdsaBlob = Base64.getDecoder().decode("AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBCG3/59HmHd1EwxjSsp4CT4olIPuQcObs3FNetUPX+ZYH+jAbfvd2M+AHUVkvTZyiGIgLXfPPNZ67H7ggTW2b4E=")
    private val ed25519 = PhoneHostKey.of("ssh-ed25519", ed25519Blob)
    private val ecdsa = PhoneHostKey.of("ecdsa-sha2-nistp256", ecdsaBlob)
    private val address = PhoneSshAddress.parse("kun@100.101.102.103")

    private fun refusal(text: String, port: String = ""): PhoneSshError.Kind {
        try { PhoneSshAddress.parse(text, port) } catch (error: PhoneSshError) { return error.kind }
        fail("Expected the address to be refused: $text $port")
        return PhoneSshError.Kind.Failed
    }

    @Test
    fun readsAnAccountAndAComputerAtPort22() {
        val parsed = PhoneSshAddress.parse("  kun@studio.local \n")
        assertEquals("kun", parsed.user)
        assertEquals("studio.local", parsed.host)
        assertEquals(22, parsed.port)
        assertEquals("studio.local:22", parsed.trustName)
    }

    @Test
    fun bracketsAnIpv6HostOnlyWhereAnAddressNeedsThem() {
        val parsed = PhoneSshAddress.parse("kun@[fd7a:115c:a1e0::1]", "22")
        assertEquals("fd7a:115c:a1e0::1", parsed.host)
        assertEquals("[fd7a:115c:a1e0::1]", parsed.dialHost)
        assertEquals("[fd7a:115c:a1e0::1]:22", parsed.trustName)
    }

    @Test
    fun refusesWhatIsNotOneAccountAndOneComputer() {
        for (typed in listOf("studio", "kun@studio@other", "-oProxyCommand=x@studio", "kun@studio;reboot", "kun@-studio", "kun smith@studio", "@studio"))
            assertEquals(typed, PhoneSshError.Kind.Address, refusal(typed))
    }

    @Test
    fun refusesAPortOutsideOneToSixtyFiveThousand() {
        for (port in listOf("0", "65536", "ssh")) assertEquals(port, PhoneSshError.Kind.Port, refusal("kun@studio", port))
    }

    @Test
    fun aRefusedKeyOfAComputerThatTakesNoPasswordSaysToCopyTheKey() {
        assertEquals("studio did not let this phone’s key in.", PhoneSshError(PhoneSshError.Kind.KeyRefused, "studio", takesPassword = true).message)
        assertEquals(
            "studio did not let this phone’s key in, and it takes no password. Copy this phone’s key to your account there, then try again.",
            PhoneSshError(PhoneSshError.Kind.KeyRefused, "studio", takesPassword = false).message,
        )
    }

    @Test
    fun writesTheFingerprintAsSshKeygenPrintsIt() {
        assertEquals("SHA256:AF0DdZZh7KuYiFGDK6pBfLFXXcD2h3ayPxHi5+aR8Rw", ed25519.fingerprint)
        assertEquals("SHA256:fdQQBlIyvIoKhVPW6jNrr2L/bx+PX+7OzXk6HFPOqVI", ecdsa.fingerprint)
    }

    @Test
    fun anUnseenKeyIsSaidAndRefusedSoNothingIsSent() {
        val check = PhoneHostCheck(trusted = null)
        assertFalse(check.verifyServerHostKey("100.101.102.103", 22, "ssh-ed25519", ed25519Blob))
        assertEquals(ed25519, check.unknown)
        assertFalse(check.changed)
    }

    @Test
    fun theTrustedKeyGoesOn() {
        val check = PhoneHostCheck(trusted = ed25519)
        assertTrue(check.verifyServerHostKey("100.101.102.103", 22, "ssh-ed25519", ed25519Blob))
        assertNull(check.unknown)
        assertFalse(check.changed)
    }

    @Test
    fun aDifferentKeyIsRefusedAsChanged() {
        val check = PhoneHostCheck(trusted = ed25519)
        assertFalse(check.verifyServerHostKey("100.101.102.103", 22, "ecdsa-sha2-nistp256", ecdsaBlob))
        assertTrue(check.changed)
        assertNull(check.unknown)
    }

    @Test
    fun remembersAYesByAddressAndPortOnly() {
        val homes = PhoneTrustedHomes().trusting(ed25519, address)
        assertEquals(ed25519, homes.key(address))
        assertNull(homes.key(PhoneSshAddress.parse("kun@100.101.102.103", "2222")))
        assertNull(homes.key(PhoneSshAddress.parse("kun@100.101.102.104")))
        // The same computer typed again, with another account, is the same computer.
        assertEquals(ed25519, homes.key(PhoneSshAddress.parse("other@100.101.102.103")))
    }

    @Test
    fun readsTheLastAnswerLineAComputersLoginShellLeftAmongOthers() {
        val said = "Last login: today\ninfinitary-phone-link 1 link infinitary://join?as=view\nbye\n"
        assertEquals(listOf("1", "link", "infinitary://join?as=view"), PhoneSshJoin.answer(said))
        assertEquals(emptyList<String>(), PhoneSshJoin.answer("Welcome\n"))
    }

    private fun publicKeyOf(line: String): ECPublicKey {
        val point = DataInputStream(ByteArrayInputStream(Base64.getDecoder().decode(line.split(' ')[1]))).let { input ->
            repeat(2) { ByteArray(input.readInt()).also(input::readFully) }
            ByteArray(input.readInt()).also(input::readFully)
        }
        val params = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
        val point2 = ECPoint(BigInteger(1, point.copyOfRange(1, 33)), BigInteger(1, point.copyOfRange(33, 65)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point2, params)) as ECPublicKey
    }

    @Test
    fun writesTheLineAnAuthorizedKeysFileHolds() {
        val line = "ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBCG3/59HmHd1EwxjSsp4CT4olIPuQcObs3FNetUPX+ZYH+jAbfvd2M+AHUVkvTZyiGIgLXfPPNZ67H7ggTW2b4E="
        assertEquals("$line infinitary-phone", PhoneSshWire.line(publicKeyOf(line)))
    }

    @Test
    fun writesASignatureAsSshSendsIt() {
        // DER: SEQUENCE { INTEGER r (high bit set, so a zero byte leads), INTEGER s (short) }.
        val r = ByteArray(33).also { it[1] = 0x81.toByte(); it[32] = 0x05 }
        val s = byteArrayOf(0x01, 0x02)
        val der = byteArrayOf(0x30, (2 + r.size + 2 + s.size).toByte(), 0x02, r.size.toByte()) + r + byteArrayOf(0x02, s.size.toByte()) + s
        val inner = int(r.size) + r + int(s.size) + s
        val expected = int(19) + "ecdsa-sha2-nistp256".toByteArray() + int(inner.size) + inner
        assertTrue(expected.contentEquals(PhoneSshWire.signature(der)))
    }

    private fun int(value: Int) = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())
}
