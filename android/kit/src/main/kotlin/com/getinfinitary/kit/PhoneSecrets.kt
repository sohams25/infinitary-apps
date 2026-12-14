package com.getinfinitary.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Base64

/**
 * What the computer says of this phone's Secrets approvals (`inf:secrets:approvals`), as the iPhone's `PhoneApprovals`
 * reads it. A bring that hands kept keys to its program is not read here: its card stays the computer's to answer.
 */
data class PhoneApprovals(
    val availability: String,
    val home: String?,
    val device: Enrollment?,
    val offered: Boolean,
    /** The person turned this phone's Approves secret uses switch on at the computer, so this phone offers its key now. An older computer never says it. */
    val asked: Boolean?,
    val waiting: List<Use>,
) {
    data class Enrollment(val label: String, val generation: Int, val key: String)

    /** One requested secret as the use prepared it: never its value. */
    data class Secret(val ref: String, val label: String, val environment: String, val name: String?)

    /** One waiting use, described as the computer's approval card describes it. */
    data class Use(
        val request: String, val card: String?, val digest: String, val expires: Long, val nonce: String?,
        val recipient: String, val task: String?, val secrets: List<Secret>,
    ) {
        /** What tells one requested secret apart, after its name: its environment, and its reference only when another secret shares name and environment. */
        fun detail(secret: Secret): List<String> {
            val twin = secrets.any { it.ref != secret.ref && it.label == secret.label && it.environment == secret.environment }
            return listOfNotNull(secret.environment.ifEmpty { null }) + (if (twin) listOf(secret.ref) else emptyList())
        }

        /** How the phone names a requested secret wherever it asks: as the computer's card names it, so the title, the foot and the confirmation agree. */
        fun named(secret: Secret): String {
            secret.name?.let { return it }
            val detail = detail(secret)
            return if (detail.isEmpty()) secret.label else "${secret.label} (${detail.joinToString(", ")})"
        }

        /**
         * The secrets the card's foot names one line each, as the computer's own card names them. A title that already
         * names one or two ("the X secret", "the X and Y secrets") keeps the names, rather than the foot saying them twice.
         */
        fun namesBeyond(title: String): List<Secret> {
            val names = secrets.map(::named)
            val phrases = when (names.size) {
                1 -> listOf("the ${names[0]} secret to ")
                2 -> listOf("the ${names[0]} and ${names[1]} secrets to ", "the ${names[1]} and ${names[0]} secrets to ")
                else -> emptyList()
            }
            return if (phrases.any { title.contains(it) }) emptyList() else secrets
        }

        /** The sentence the system's confirmation shows, naming exactly what this Allow gives and to whom. */
        val giving: String get() = PhoneMessages.`phoneSecretsGiveOnce`(`recipient` = task ?: recipient, `secrets` = secrets.joinToString(", ") { named(it) })
    }

    companion object {
        fun of(answer: JsonElement): PhoneApprovals = PhoneApprovals(
            availability = answer["availability"].text.orEmpty(),
            home = answer["home"].text,
            device = answer["device"]?.takeIf { !it.isNull }?.let { Enrollment(it["label"].text.orEmpty(), it["generation"].whole ?: 0, it["key"].text.orEmpty()) },
            offered = answer["offered"].flag,
            asked = answer["asked"].bool,
            waiting = answer["waiting"].list.map(::use),
        )

        private fun use(value: JsonElement) = Use(
            request = value["request"].text.orEmpty(), card = value["card"].text, digest = value["digest"].text.orEmpty(),
            expires = (value["expires"] as? JsonPrimitive)?.longOrNull ?: 0, nonce = value["nonce"].text,
            recipient = value["recipient"].text.orEmpty(), task = value["task"].text,
            secrets = value["secrets"].list.map {
                Secret(it["ref"].text.orEmpty(), it["label"].text.orEmpty(), it["environment"].text.orEmpty(), it["name"].text)
            },
        )
    }
}

/** The result of one decision, in the words the phone shows. */
sealed interface Outcome {
    data object Accepted : Outcome
    data object StillWaiting : Outcome
    data class Refused(val words: String) : Outcome

    companion object {
        /** A receipt is not acceptance of a different choice, nor permission to repeat an uncertain use. */
        fun of(state: String, allowing: Boolean): Outcome = when {
            (allowing && state in setOf("executing", "completed")) || (!allowing && state == "denied") -> Accepted
            state == "waiting" -> StillWaiting
            else -> Refused(when (state) {
                "unavailable" -> PhoneMessages.`phoneSecretsRefusedUnavailable`()
                "expired" -> PhoneMessages.`phoneSecretsRefusedExpired`()
                "denied" -> PhoneMessages.`phoneSecretsRefusedDenied`()
                "cancelled", "invalidated" -> PhoneMessages.`phoneSecretsRefusedGone`()
                "executing", "completed" -> PhoneMessages.`phoneSecretsRefusedStarted`()
                else -> PhoneMessages.`phoneSecretsRefusedUnknown`()
            })
        }
    }
}

/** What this phone knows of its approvals: the computer's last answer, the key it keeps and why it cannot offer one. */
data class PhoneSecretsState(
    val approvals: PhoneApprovals? = null,
    val key: ApprovalKey? = null,
    /** The damaged record this phone last read in place of a key, which only [PhoneSecrets.setUpAgain] replaces. */
    val damage: Damage? = null,
    /** Why the last offer failed, in the person's words. */
    val problem: String? = null,
    val busy: Boolean = false,
) {
    enum class Standing { Unavailable, None, Damaged, Offered, Enrolled, Replaced }

    /** Where this phone stands: enrolled only while the computer holds this phone's own key, and nothing to set up until Secrets on the computer is set up and open. */
    val standing: Standing get() {
        val now = approvals
        if (now == null || now.availability != "available") return Standing.Unavailable
        if (key == null && damage != null) return Standing.Damaged
        if (now.offered) return Standing.Offered
        val enrolled = now.device ?: return Standing.None
        return if (enrolled.key == key?.publicKey) Standing.Enrolled else Standing.Replaced
    }
}

/**
 * This phone's side of Secrets approvals (the iPhone's `PhoneSecrets`): its key, its enrollment on the computer and its
 * decisions. The computer decides; the phone only offers its key, signs an Only this time the person confirmed, or
 * refuses. Used on [scope]'s one thread; the Keystore's calls leave it, as they wait on secure hardware.
 */
class PhoneSecrets(
    private val ask: suspend (PhoneRequest, List<JsonElement>) -> JsonElement,
    /** The name this phone offers with its key. */
    private val label: String,
    private val vault: ApprovalVault,
    private val scope: CoroutineScope,
    /** Where the Keystore's calls run, as they wait on secure hardware; a test's own scheduler in tests, so its reads keep their order. */
    private val vaulting: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(PhoneSecretsState())
    val state: StateFlow<PhoneSecretsState> = _state.asStateFlow()
    private var loaded = false
    private var reading = 0
    /** The offer this phone makes by itself when the computer asks; it runs on its own, as the switch's does. */
    internal var asking: Job? = null; private set

    /** What a press on one of a use card's own choices does here (docs/secrets.md, "Remote decisions"). */
    enum class Choice {
        /** The phone confirms the person and signs an Only this time with its own key. */
        Allow,
        /** The phone refuses; a refusal needs no key. */
        Deny,
        /** An Only this time on a phone not enrolled: the press says where to set up. */
        SetUpFirst,
        /** A lasting or short allowance, or an allowance on a card that lists several uses, which only the computer's own confirmation answers. */
        OnComputer,
        /** Not now on a card that lists several uses: the card's own choice, sent as any card's choice is, which refuses every row. */
        Card,
    }

    /** The use a card waits on: the first the computer lists for it. */
    fun use(card: String): PhoneApprovals.Use? = _state.value.approvals?.waiting?.firstOrNull { it.card == card }

    /** Whether the card lists several uses: one decision, which the phone's signature and refusal, each naming one use, cannot make. */
    fun shares(use: PhoneApprovals.Use): Boolean = use.card != null && (_state.value.approvals?.waiting?.count { it.card == use.card } ?: 0) > 1

    /** Whether this phone can allow this use itself: it is enrolled and the computer gave it this use's challenge. */
    fun allows(use: PhoneApprovals.Use): Boolean = _state.value.standing == PhoneSecretsState.Standing.Enrolled && use.nonce != null

    /** The card reads which answer a choice gives from the start of its pass (`allow-once:<id>`, the computer's `SECRET_USE_ANSWERS`). */
    fun choice(pass: String?, use: PhoneApprovals.Use): Choice {
        val shared = shares(use)
        return when (pass?.substringBefore(':')) {
            "deny" -> if (shared) Choice.Card else Choice.Deny
            "allow-once" -> if (shared) Choice.OnComputer else if (allows(use)) Choice.Allow else Choice.SetUpFirst
            else -> Choice.OnComputer
        }
    }

    /** The computer's Secrets changed, or contact came back: every notice starts a read of its own, and only the newest read's answer stands. */
    fun changed() {
        scope.launch { read() }
    }

    /**
     * Reads the computer's answer again. A computer without phone approvals refuses the read, and the phone shows none.
     * When the person turned this phone's switch on at the computer, the phone offers its key at once, as its own switch
     * does: the computer then shows the code to compare, and nothing is enrolled until the person confirms there.
     */
    suspend fun read() {
        if (!loaded) loadKept()
        reading += 1
        val current = reading
        try {
            val answer = ask(PhoneRequest.`secretApprovals`, listOf(PhoneJson.obj("device" to JsonPrimitive(_state.value.key?.device ?: UNENROLLED))))
            if (current != reading) return
            _state.update { it.copy(approvals = PhoneApprovals.of(answer)) }
            val now = _state.value
            if (now.approvals?.asked == true && !now.busy &&
                now.standing in setOf(PhoneSecretsState.Standing.None, PhoneSecretsState.Standing.Replaced, PhoneSecretsState.Standing.Enrolled)) {
                asking = scope.launch { setUp() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (current == reading) _state.update { it.copy(approvals = null) }
        }
    }

    /**
     * Offers this phone's key to the computer, which asks the person to compare the code and confirm there. A phone whose
     * enrollment the computer no longer holds offers a new key. A kept key the phone could not read before is read again
     * first, so the computer keeps the enrollment it holds.
     */
    suspend fun setUp() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, problem = null) }
        try {
            // One phone, one key, but a session for each computer: the Keystore is read again under a lock they share, so a
            // session that read it before another made the key keeps that key instead of replacing it and breaking the other's.
            keyLock.withLock {
                if (_state.value.key == null && !loaded) {
                    val kept = try { vaulted { vault.load() } } catch (_: UnusableApproval) { null }
                    _state.update { it.copy(key = kept, damage = null) }
                    loaded = true
                }
                val replaced = _state.value.standing == PhoneSecretsState.Standing.Replaced
                if (_state.value.key == null || replaced) {
                    val kept = if (replaced) null else try { vaulted { vault.load() } } catch (_: UnusableApproval) { null }
                    val made = kept ?: vaulted { vault.create() }
                    _state.update { it.copy(key = made) }
                    loaded = true
                }
            }
            offer()
        } catch (found: DamagedApproval) {
            _state.update { it.copy(damage = found.damage, key = null) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _state.update { it.copy(problem = words(error)) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    /**
     * Set up approvals again, the person's choice for a damaged record: only the damaged record this phone read is
     * replaced, by a new key under a new device name, which the computer enrolls like a first key. When the replacement is
     * refused, the phone reads its record again and shows what it keeps now.
     */
    suspend fun setUpAgain() {
        val found = _state.value.damage
        if (_state.value.busy || found == null) return
        _state.update { it.copy(busy = true, problem = null) }
        try {
            val made = try { vaulted { vault.replace(found) } } catch (error: Exception) {
                if (error is CancellationException) throw error
                loaded = false
                _state.update { it.copy(busy = false) }
                read()
                _state.update { it.copy(problem = words(error)) }
                return
            }
            _state.update { it.copy(key = made, damage = null) }
            loaded = true
            try { offer() } catch (error: Exception) {
                if (error is CancellationException) throw error
                _state.update { it.copy(problem = words(error)) }
            }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    private suspend fun offer() {
        val own = _state.value.key ?: return
        val answer = ask(PhoneRequest.`secretEnroll`, listOf(PhoneJson.obj(
            "device" to JsonPrimitive(own.device), "label" to JsonPrimitive(label), "key" to JsonPrimitive(own.publicKey),
        )))
        _state.update { it.copy(approvals = PhoneApprovals.of(answer)) }
    }

    /** Reads the kept key. A damaged record is its own state and is kept as it is; any other failure is a problem to show, never an absence. */
    private suspend fun loadKept() {
        try {
            val kept = vaulted { vault.load() }
            _state.update { it.copy(key = kept, damage = null, problem = null) }
            loaded = true
        } catch (found: DamagedApproval) {
            _state.update { it.copy(key = null, damage = found.damage, problem = null) }
            loaded = true
        } catch (_: UnusableApproval) {
            _state.update { it.copy(key = null) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            _state.update { it.copy(problem = words(error)) }
        }
    }

    /**
     * Allows one use: the person confirms now, and the signature covers this computer, request, digest, challenge, expiry
     * and decision. Nothing is sent when the confirmation fails.
     */
    suspend fun allow(use: PhoneApprovals.Use, confirm: Confirm): Outcome {
        val now = _state.value
        val own = now.key
        val enrolled = now.approvals?.device
        val home = now.approvals?.home
        val nonce = use.nonce
        if (own == null || now.standing != PhoneSecretsState.Standing.Enrolled || enrolled == null || home == null || nonce == null) {
            throw PhoneError.Refused(PhoneMessages.`phoneSecretsTurnOnFirst`())
        }
        val message = PhoneDecision.message(home, own.device, enrolled.generation, use.request, use.digest, nonce, use.expires)
        val signature = sign(own, message, use.giving, confirm)
        return decide(PhoneJson.obj(
            "kind" to JsonPrimitive("allow"), "request" to JsonPrimitive(use.request), "device" to JsonPrimitive(own.device),
            "generation" to JsonPrimitive(enrolled.generation), "nonce" to JsonPrimitive(nonce), "signature" to JsonPrimitive(signature),
        ))
    }

    private suspend fun sign(own: ApprovalKey, message: String, reason: String, confirm: Confirm): String {
        val ready = try { vaulted { vault.signer(own) } } catch (found: DamagedApproval) {
            // The Keystore dropped the key: the person sets approvals up again, which is the one choice that replaces it.
            _state.update { it.copy(key = null, damage = found.damage) }
            throw PhoneError.Refused(PhoneMessages.`phoneApprovalDamaged`())
        }
        val authorized = confirm.confirm(ready, reason)
        // The signature itself waits on secure hardware, so it leaves the main thread the prompt returned on.
        return vaulted {
            authorized.update(message.toByteArray(Charsets.UTF_8))
            Base64.getEncoder().encodeToString(authorized.sign())
        }
    }

    /** Refuses one use. A refusal needs no key. */
    suspend fun deny(use: PhoneApprovals.Use): Outcome = decide(PhoneJson.obj("kind" to JsonPrimitive("deny"), "request" to JsonPrimitive(use.request)))

    private suspend fun decide(decision: JsonElement): Outcome {
        val decided = ask(PhoneRequest.`secretDecide`, listOf(decision))
        read()
        return Outcome.of(decided["state"].text.orEmpty(), allowing = decision["kind"].text == "allow")
    }

    /** The Keystore's calls wait on secure hardware, so they never run on the main thread. */
    private suspend fun <T> vaulted(call: () -> T): T = withContext(vaulting) { call() }

    private fun words(error: Exception): String = (error as? PhoneError)?.message ?: PhoneMessages.`phoneApprovalNotKept`()

    companion object {
        private val keyLock = Mutex()

        /** A device name no phone keeps, for reading before this phone has a key. */
        const val UNENROLLED = "unenrolled"

        /** The contract change a phone lists in its hello when its app can approve a secret's use itself. */
        const val CHANGE = "phone-secret-approvals"

        /** The push that says the computer's Secrets changed, so the phone reads its approvals again. */
        const val CHANGED = "inf:secrets:changed"
    }
}
