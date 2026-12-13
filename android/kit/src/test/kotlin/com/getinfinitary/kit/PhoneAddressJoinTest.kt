package com.getinfinitary.kit

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Join by its address, step by step (the iPhone's `AddressJoin`; `docs/ios.md`, "Joining by its address"): the computer's key
 * is asked once and the phone sends nothing until the person says yes, a refused key is let in with a password typed once,
 * and a computer that answers a link is joined at once with the typed address first.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PhoneAddressJoinTest {
    @get:Rule val folder = TemporaryFolder()
    @Before fun words() = EnglishWords.use()

    private val hostKey = PhoneHostKey("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIMYvjo+PAQ26B3i4q33ZmU1ZsGsOj09ebyODKUYVtEKX")
    private val mac = JoinedMac(listOf("192.168.1.20:47623"), "a".repeat(43), "phone-1", "Studio")
    private val link = JoinLink.parse("infinitary://join?as=view&at=192.168.1.20%3A47623&key=${"a".repeat(43)}&code=${"b".repeat(43)}")
    private val signer = object : PhoneSshSigner {
        override val line = "ecdsa-sha2-nistp256 AAAA infinitary-phone"
        override fun proxy() = throw UnsupportedOperationException("The joiner never signs; the stand-in sign-in does")
    }

    private inner class Computer(val test: TestScope) {
        /** The key the computer presents, until the person trusts it; then what it answers by the sign-in it is given. */
        var knowsKey = false
        var takesPassword = true
        val asked = mutableListOf<PhoneHostKey?>()
        val placed = mutableListOf<String>()
        val joined = mutableListOf<JoinedMac>()

        val joiner = PhoneAddressJoiner(
            scope = test.backgroundScope,
            homes = PhoneTrustedHomesFile(folder.root),
            key = { signer },
            askLink = { address, trusted, _ ->
                asked += trusted
                when {
                    trusted == null -> throw PhoneSshError(PhoneSshError.Kind.UnknownHost, address.host, hostKey)
                    !knowsKey -> throw PhoneSshError(PhoneSshError.Kind.KeyRefused, address.host, takesPassword = takesPassword)
                    else -> link.trying(link.typedAddress(address.dialHost))
                }
            },
            placeKey = { _, _, _, password ->
                if (password != "right") throw PhoneSshError(PhoneSshError.Kind.WrongPassword, "studio")
                placed += password; knowsKey = true
            },
            joinWith = { mac },
            onJoined = { joined += it },
            io = StandardTestDispatcher(test.testScheduler),
        )
    }

    @Test
    fun anUnseenComputerAsksForItsFingerprintAndSendsNothingUntilTheYes() = runTest {
        val computer = Computer(this)
        computer.joiner.join("kun@192.168.1.20", "")
        runCurrent()
        assertEquals(PhoneAddressStep.Trust(hostKey), computer.joiner.current.value?.step)
        assertEquals("The first sign-in is the one that asks", listOf(null), computer.asked)
        assertEquals(PhoneTrustedHomes(), PhoneTrustedHomesFile(folder.root).read())
    }

    @Test
    fun notThisOneKeepsNoYesAndAsksAgainNextTime() = runTest {
        val computer = Computer(this)
        computer.joiner.join("kun@192.168.1.20", "")
        runCurrent()
        computer.joiner.cancel()
        assertNull(computer.joiner.current.value)
        assertEquals(PhoneTrustedHomes(), PhoneTrustedHomesFile(folder.root).read())
        computer.joiner.join("kun@192.168.1.20", "")
        runCurrent()
        assertEquals(PhoneAddressStep.Trust(hostKey), computer.joiner.current.value?.step)
    }

    @Test
    fun theYesIsKeptByAddressAndPortThenAKeyTheComputerRefusesAsksForThePasswordOnce() = runTest {
        val computer = Computer(this)
        computer.joiner.join("kun@192.168.1.20", "2222")
        runCurrent()
        computer.joiner.trust()
        runCurrent()
        assertEquals(hostKey, PhoneTrustedHomesFile(folder.root).read().key(PhoneSshAddress.parse("other@192.168.1.20", "2222")))
        assertEquals(PhoneAddressStep.KeyRefused(takesPassword = true), computer.joiner.current.value?.step)
        assertEquals(signer.line, computer.joiner.keyLine.value)
    }

    @Test
    fun aWrongPasswordIsSaidAndAsksAgainThenTheRightOneLetsTheKeyInAndJoins() = runTest {
        val computer = Computer(this)
        computer.joiner.join("kun@192.168.1.20", "")
        runCurrent()
        computer.joiner.trust()
        runCurrent()
        computer.joiner.sendPassword("wrong")
        runCurrent()
        assertEquals(PhoneAddressStep.KeyRefused(takesPassword = true), computer.joiner.current.value?.step)
        assertEquals(PhoneSshError.Kind.WrongPassword, (computer.joiner.current.value?.problem as PhoneSshError).kind)
        assertTrue(computer.joined.isEmpty())
        computer.joiner.sendPassword("right")
        runCurrent()
        assertEquals(listOf(mac), computer.joined)
        assertNull("The sheet is done once the phone joined", computer.joiner.current.value)
    }

    @Test
    fun aComputerThatTakesNoPasswordOffersTheKeyToCopyAndJoinsOnTryAgain() = runTest {
        val computer = Computer(this).also { it.takesPassword = false }
        computer.joiner.join("kun@192.168.1.20", "")
        runCurrent()
        computer.joiner.trust()
        runCurrent()
        assertEquals(PhoneAddressStep.KeyRefused(takesPassword = false), computer.joiner.current.value?.step)
        computer.joiner.sendPassword("right")
        runCurrent()
        assertTrue("No password goes where none is taken", computer.placed.isEmpty())
        computer.knowsKey = true
        computer.joiner.tryAgain()
        runCurrent()
        assertEquals(listOf(mac), computer.joined)
    }

    @Test
    fun anAddressOrPortNoSignInCouldUseIsSaidBeforeAnythingIsAsked() = runTest {
        val computer = Computer(this)
        computer.joiner.join("not an address", "")
        assertEquals(PhoneSshError.Kind.Address, computer.joiner.typingProblem.value?.kind)
        computer.joiner.join("kun@studio", "99999")
        assertEquals(PhoneSshError.Kind.Port, computer.joiner.typingProblem.value?.kind)
        runCurrent()
        assertTrue(computer.asked.isEmpty())
        assertNull(computer.joiner.current.value)
    }

    @Test
    fun aKeyThatDiffersFromTheTrustedOneStopsTheJoinAndCannotBeTrustedOver() = runTest {
        val trusted = PhoneTrustedHomesFile(folder.root)
        val address = PhoneSshAddress.parse("kun@192.168.1.20", "")
        trusted.save(PhoneTrustedHomes().trusting(hostKey, address))
        val joiner = PhoneAddressJoiner(
            scope = backgroundScope,
            homes = trusted,
            key = { signer },
            askLink = { address, _, _ -> throw PhoneSshError(PhoneSshError.Kind.HostChanged, address.host) },
            placeKey = { _, _, _, _ -> },
            joinWith = { mac },
            onJoined = {},
            io = StandardTestDispatcher(testScheduler),
        )
        joiner.join("kun@192.168.1.20", "")
        runCurrent()
        assertEquals(PhoneAddressStep.Stopped, joiner.current.value?.step)
        assertEquals(PhoneSshError.Kind.HostChanged, (joiner.current.value?.problem as PhoneSshError).kind)
        joiner.trust()
        runCurrent()
        assertEquals(PhoneAddressStep.Stopped, joiner.current.value?.step)
        assertEquals(hostKey, trusted.read().key(address))
    }

    @Test
    fun aYesThatCannotBeKeptSendsNothingAndSaysSo() = runTest {
        val computer = Computer(this)
        computer.joiner.join("kun@192.168.1.20", "")
        runCurrent()
        File(folder.root, "trusted-homes.json").mkdir()
        computer.joiner.trust()
        runCurrent()
        assertEquals(PhoneAddressStep.Trust(hostKey), computer.joiner.current.value?.step)
        assertEquals(PhoneSshError.Kind.KeepFailed, (computer.joiner.current.value?.problem as PhoneSshError).kind)
        assertEquals("No sign-in follows a yes that was not kept", listOf(null), computer.asked)
    }

    @Test
    fun theLinkTheComputerAnswersIsTriedAtTheTypedAddressFirst() {
        val typed = link.trying(link.typedAddress("studio.local"))
        assertEquals(listOf("studio.local:47623", "192.168.1.20:47623"), typed.routes)
        assertEquals("[fd7a::1]:47623", link.typedAddress("[fd7a::1]"))
    }
}
