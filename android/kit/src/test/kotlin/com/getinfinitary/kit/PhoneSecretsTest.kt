package com.getinfinitary.kit

import com.getinfinitary.kit.PhoneSecretsState.Standing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale

/**
 * Secrets approvals on the phone (docs/secrets.md, "Remote decisions"): what an approval signs and what the computer
 * accepts. The challenge is the one the iPhone kit's tests replay, `secrets.json`, a real `SecretsSettings.approvals`
 * challenge whose `message` the computer's own `approvals.test.ts` checks with its verifier, so its expected bytes are
 * typed there and not built here.
 */
class PhoneSecretsTest {
    @Before fun words() = EnglishWords.use()

    private val fixture = StandInComputer.recorded("secrets.json")
    private val fields = fixture["fields"]!!

    private fun verifies(publicKey: String, message: String, signature: String): Boolean =
        Signature.getInstance(SIGNATURE).run {
            initVerify(KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey))))
            update(message.toByteArray(Charsets.UTF_8))
            verify(Base64.getDecoder().decode(signature))
        }

    @Test
    fun theKitSignsTheBytesTheComputerVerifies() {
        val built = PhoneDecision.message(fields["home"].text!!, fields["device"].text!!, fields["generation"].whole!!,
            fields["request"].text!!, fields["digest"].text!!, fields["nonce"].text!!, (fields["expires"] as JsonPrimitive).longOrNull!!)
        assertEquals(fixture["message"].text, built)
    }

    @Test
    fun theCodeTheFixtureKeyShowsIsTheOneTheComputerShowsInEveryLanguage() {
        val earlier = Locale.getDefault()
        try {
            // Arabic with its own digits, as an Arabic-language phone writes numbers: the code keeps the computer's 0-9.
            for (language in listOf("en", "ar-u-nu-arab")) {
                Locale.setDefault(Locale.forLanguageTag(language))
                assertEquals(language, fixture["code"].text, ApprovalKey.codeOf(fixture["key"].text!!))
            }
        } finally {
            Locale.setDefault(earlier)
        }
    }

    /** A real P-256 key on the JVM in the Keystore's place; the phone's own vault needs Android's Keystore. */
    private class JvmVault(private var device: String = FIXTURE_DEVICE, private val unusable: Boolean = false) : ApprovalVault {
        private var pair: KeyPair? = null
        var damaged = false
        private fun fresh() = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        private fun key(p: KeyPair) = ApprovalKey(device, Base64.getEncoder().encodeToString(p.public.encoded))
        override fun load(): ApprovalKey? {
            if (damaged) throw DamagedApproval(Damage(device))
            if (unusable && pair != null) throw UnusableApproval()
            return pair?.let(::key)
        }
        override fun create(): ApprovalKey {
            if (damaged) throw DamagedApproval(Damage(device))
            return fresh().also { pair = it }.let(::key)
        }
        override fun replace(damage: Damage): ApprovalKey {
            if (!damaged || damage.device != device) throw PhoneError.Refused(PhoneMessages.`phoneApprovalChanged`())
            damaged = false; device = "NEW-DEVICE"; return fresh().also { pair = it }.let(::key)
        }
        override fun signer(key: ApprovalKey): Signature {
            if (damaged) throw DamagedApproval(Damage(device))
            return Signature.getInstance(SIGNATURE).apply { initSign(pair!!.private) }
        }
    }

    /** The computer's side as `SecretsSettings.approvals`, `enroll` and `decide` answer it, over the fixture's challenge. */
    private inner class Home {
        var available = true
        var enrolled: JsonObject? = null
        var offered = false
        var asked: Boolean? = null
        var decided = "executing"
        /** Other cards' uses listed beside the first, as a card sharing several uses lists them. */
        var sharing = false
        val sent = mutableListOf<Pair<PhoneRequest, JsonObject>>()

        fun answer(): JsonObject = PhoneJson.obj(
            "availability" to JsonPrimitive(if (available) "available" else "no-secrets"), "home" to fields["home"],
            "device" to (enrolled ?: JsonNull), "offered" to JsonPrimitive(offered), "asked" to asked?.let(::JsonPrimitive),
            "waiting" to JsonArray(listOf(use("card-use", fields["request"].text!!)) + if (sharing) listOf(use("card-use", "second-request")) else emptyList()),
        )

        fun use(card: String, request: String): JsonElement = PhoneJson.obj(
            "request" to JsonPrimitive(request), "card" to JsonPrimitive(card), "digest" to fields["digest"],
            "expires" to fields["expires"], "nonce" to (if (enrolled != null) fields["nonce"] else JsonNull),
            "recipient" to JsonPrimitive("deploy.sh"), "task" to JsonNull,
            "secrets" to JsonArray(listOf(PhoneJson.obj("ref" to JsonPrimitive("ref-1"), "label" to JsonPrimitive("API token"),
                "environment" to JsonPrimitive("Staging"), "name" to JsonPrimitive("API token (Staging)")))),
        )

        /** The person compares the codes and confirms on the computer. */
        fun confirm(key: String, device: String) {
            enrolled = PhoneJson.obj("label" to JsonPrimitive("Android"), "generation" to fields["generation"], "key" to JsonPrimitive(key), "device" to JsonPrimitive(device))
            offered = false; asked = null
        }

        val ask: suspend (PhoneRequest, List<JsonElement>) -> JsonElement = { request, args ->
            sent += request to (args.single() as JsonObject)
            when (request) {
                PhoneRequest.`secretApprovals` -> answer()
                PhoneRequest.`secretEnroll` -> { offered = true; answer() }
                PhoneRequest.`secretDecide` -> PhoneJson.obj("state" to JsonPrimitive(decided))
                else -> error("unexpected $request")
            }
        }
    }

    private fun secrets(home: Home, vault: ApprovalVault = JvmVault()) = PhoneSecrets(home.ask, "Android", vault, CoroutineScope(Dispatchers.Unconfined))

    private suspend fun enrolled(home: Home, vault: ApprovalVault = JvmVault()): PhoneSecrets {
        val phone = secrets(home, vault)
        phone.setUp()
        val key = phone.state.value.key!!
        home.confirm(key.publicKey, key.device)
        phone.read()
        return phone
    }

    @Test
    fun aPhoneBeforeSecretsAreSetUpHasNothingToOffer() = runBlocking {
        val phone = secrets(Home().apply { available = false })
        phone.read()
        assertEquals(Standing.Unavailable, phone.state.value.standing)
    }

    @Test
    fun theSwitchOnAtTheComputerMakesThePhoneOfferItsKeyByItself() = runBlocking {
        val home = Home().apply { asked = true }
        val phone = secrets(home)
        phone.read()
        phone.asking?.join()
        val enroll = home.sent.single { it.first == PhoneRequest.`secretEnroll` }.second
        assertEquals("Android", enroll["label"].text)
        assertEquals(phone.state.value.key!!.publicKey, enroll["key"].text)
        assertEquals(Standing.Offered, phone.state.value.standing)
        // Nothing is enrolled until the person confirms on the computer: the phone cannot allow yet.
        assertFalse(phone.allows(phone.use("card-use")!!))
    }

    @Test
    fun aPhoneWhoseSwitchIsNotOnOffersNothingByItself() = runBlocking {
        val home = Home()
        secrets(home).read()
        assertTrue(home.sent.none { it.first == PhoneRequest.`secretEnroll` })
    }

    @Test
    fun aKeyTheComputerHoldsMakesThePhoneEnrolledAndOnlyThatKey() = runBlocking {
        val home = Home()
        val phone = enrolled(home)
        assertEquals(Standing.Enrolled, phone.state.value.standing)
        home.enrolled = JsonObject(home.enrolled!! + ("key" to JsonPrimitive("AAAA")))
        phone.read()
        assertEquals(Standing.Replaced, phone.state.value.standing)
    }

    @Test
    fun onlyThisTimeSignsTheBytesTheComputerVerifiesAfterTheConfirmation() = runBlocking {
        val home = Home()
        val phone = enrolled(home)
        val use = phone.use("card-use")!!
        assertEquals(PhoneSecrets.Choice.Allow, phone.choice("allow-once:${use.request}", use))
        var reason: String? = null
        val outcome = phone.allow(use) { signature, why -> reason = why; signature }
        assertEquals(Outcome.Accepted, outcome)
        assertEquals("Give API token (Staging) to deploy.sh once", reason)
        val decision = home.sent.last { it.first == PhoneRequest.`secretDecide` }.second
        assertEquals("allow", decision["kind"].text)
        assertEquals(fields["request"].text, decision["request"].text)
        assertEquals(fields["nonce"].text, decision["nonce"].text)
        assertEquals(fields["generation"].whole, decision["generation"].whole)
        // Signed over exactly the fixture's bytes, with the key the phone offered, so the computer's verifier accepts it.
        val key = phone.state.value.key!!
        assertEquals(key.device, decision["device"].text)
        assertTrue(verifies(key.publicKey, fixture["message"].text!!, decision["signature"].text!!))
    }

    @Test
    fun aConfirmationThatFailsSendsNothing() = runBlocking {
        val home = Home()
        val phone = enrolled(home)
        val before = home.sent.size
        try {
            phone.allow(phone.use("card-use")!!) { _, _ -> throw PhoneError.Refused(PhoneMessages.`phoneApprovalNotConfirmed`()) }
            fail("an unconfirmed Allow must not go")
        } catch (error: PhoneError) {
            assertEquals(PhoneMessages.`phoneApprovalNotConfirmed`(), error.message)
        }
        assertEquals(before, home.sent.size)
    }

    @Test
    fun aKeyTheKeystoreDroppedBeforeAnAllowSendsNothingAndSaysToSetUpAgain() = runBlocking {
        val home = Home()
        val vault = JvmVault()
        val phone = enrolled(home, vault)
        vault.damaged = true
        val before = home.sent.size
        try {
            phone.allow(phone.use("card-use")!!) { signature, _ -> signature }
            fail("an Allow with a dropped key must not go")
        } catch (error: PhoneError) {
            // The words name the one control Settings then shows.
            assertEquals(PhoneMessages.`phoneApprovalDamaged`(), error.message)
        }
        assertEquals(Standing.Damaged, phone.state.value.standing)
        assertEquals(before, home.sent.size)
    }

    @Test
    fun aPhoneThatIsNotEnrolledCannotAllowButCanRefuse() = runBlocking {
        val home = Home()
        val phone = secrets(home)
        phone.read()
        val use = phone.use("card-use")!!
        assertEquals(PhoneSecrets.Choice.SetUpFirst, phone.choice("allow-once:${use.request}", use))
        assertEquals(PhoneSecrets.Choice.Deny, phone.choice("deny:${use.request}", use))
        home.decided = "denied"
        // A refusal is the phone's own choice and signs nothing.
        assertEquals(Outcome.Accepted, phone.deny(use))
        val refusal = home.sent.last { it.first == PhoneRequest.`secretDecide` }.second
        assertEquals("deny", refusal["kind"].text)
        assertNull(refusal["signature"])
        assertNull(phone.state.value.key)
    }

    @Test
    fun aLastingChoiceIsMadeOnTheComputer() = runBlocking {
        val phone = secrets(Home())
        phone.read()
        val use = phone.use("card-use")!!
        for (pass in listOf("always:r1", "allow-task:r1", "allow-short:r1", null)) assertEquals(PhoneSecrets.Choice.OnComputer, phone.choice(pass, use))
    }

    @Test
    fun aCardOfSeveralUsesRefusesThemAllByItsOwnChoiceAndAllowsOnTheComputer() = runBlocking {
        val phone = enrolled(Home().apply { sharing = true })
        val use = phone.use("card-use")!!
        assertEquals(PhoneSecrets.Choice.Card, phone.choice("deny:${use.request}", use))
        assertEquals(PhoneSecrets.Choice.OnComputer, phone.choice("allow-once:${use.request}", use))
    }

    @Test
    fun aDecisionTheComputerAnswersWithAnotherStateIsRefusedInItsWords() {
        assertEquals(Outcome.Accepted, Outcome.of("completed", allowing = true))
        assertEquals(Outcome.Accepted, Outcome.of("denied", allowing = false))
        assertEquals(Outcome.StillWaiting, Outcome.of("waiting", allowing = true))
        assertEquals(Outcome.Refused(PhoneMessages.`phoneSecretsRefusedExpired`()), Outcome.of("expired", allowing = true))
        assertEquals(Outcome.Refused(PhoneMessages.`phoneSecretsRefusedStarted`()), Outcome.of("executing", allowing = false))
        assertEquals(Outcome.Refused(PhoneMessages.`phoneSecretsRefusedDenied`()), Outcome.of("denied", allowing = true))
        assertEquals(Outcome.Refused(PhoneMessages.`phoneSecretsRefusedUnknown`()), Outcome.of("", allowing = true))
    }

    @Test
    fun aDamagedRecordIsReplacedOnlyByTheChoiceAndOnlyWhileItIsTheSameRecord() = runBlocking {
        val home = Home()
        val vault = JvmVault().apply { create(); damaged = true }
        val phone = secrets(home, vault)
        phone.read()
        assertEquals(Standing.Damaged, phone.state.value.standing)
        phone.setUp()
        // Offering a key writes nothing over a damaged record.
        assertEquals(Standing.Damaged, phone.state.value.standing)
        assertTrue(home.sent.none { it.first == PhoneRequest.`secretEnroll` })
        phone.setUpAgain()
        assertEquals("NEW-DEVICE", phone.state.value.key!!.device)
        assertNotNull(home.sent.single { it.first == PhoneRequest.`secretEnroll` }.second["key"].text)
        assertEquals(Standing.Offered, phone.state.value.standing)
    }

    @Test
    fun aKeyAPhoneRefusesIsReplacedByANewOneWhenOffering() = runBlocking {
        val phone = secrets(Home(), JvmVault(unusable = true).also { it.create() })
        phone.setUp()
        assertNotNull(phone.state.value.key)
        assertEquals(Standing.Offered, phone.state.value.standing)
    }

    @Test
    fun aSecondComputersSessionThatReadNoKeyUsesTheKeyTheFirstOneMadeInsteadOfReplacingIt() = runBlocking {
        val vault = JvmVault()
        val second = secrets(Home(), vault)
        second.read()
        val first = enrolled(Home(), vault)
        second.setUp()
        assertEquals(first.state.value.key, second.state.value.key)
        assertEquals(first.state.value.key, vault.load())
    }

    private companion object {
        const val SIGNATURE = "SHA256withECDSA"
        const val FIXTURE_DEVICE = "8F3C2A1E-5B7D-4C9A-9E21-0D4B6F8A7C35"
    }
}
