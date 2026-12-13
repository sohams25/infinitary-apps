package com.getinfinitary.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where Join by its address is: signing in, asking for the computer's fingerprint, asking for a password, or stopped with a problem. */
sealed interface PhoneAddressStep {
    data object Working : PhoneAddressStep
    data class Trust(val key: PhoneHostKey) : PhoneAddressStep
    data class KeyRefused(val takesPassword: Boolean) : PhoneAddressStep
    data object Stopped : PhoneAddressStep
}

data class PhoneAddressJoin(val address: PhoneSshAddress, val step: PhoneAddressStep, val problem: Exception? = null)

/**
 * Join by its address, step by step (the iPhone's `AddressJoin`). It signs in with the phone's own key; a computer's key
 * it has not seen is asked first, by its fingerprint, and sends nothing until the person says yes; a key that differs
 * from the one trusted stops the join. A password, typed once, only places the phone's key and is kept nowhere. The link
 * the computer answers is never shown: the phone joins with it at once.
 */
class PhoneAddressJoiner(
    private val scope: CoroutineScope,
    private val homes: PhoneTrustedHomesFile,
    private val key: () -> PhoneSshSigner,
    private val askLink: suspend (PhoneSshAddress, PhoneHostKey?, PhoneSshSigner) -> JoinLink,
    private val placeKey: suspend (PhoneSshAddress, PhoneHostKey?, PhoneSshSigner, String) -> Unit,
    private val joinWith: suspend (JoinLink) -> JoinedMac,
    private val onJoined: suspend (JoinedMac) -> Unit,
    /** Where the trusted-homes file is read and written, off the main thread. */
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _current = MutableStateFlow<PhoneAddressJoin?>(null)
    val current: StateFlow<PhoneAddressJoin?> = _current.asStateFlow()
    private val _typingProblem = MutableStateFlow<PhoneSshError?>(null)
    /** The first problem, before any sign-in: an address or port the person typed that no sign-in could use. */
    val typingProblem: StateFlow<PhoneSshError?> = _typingProblem.asStateFlow()
    private val _keyLine = MutableStateFlow<String?>(null)
    /** The phone's public key line, for a computer that takes no password, once the sheet needs it. */
    val keyLine: StateFlow<String?> = _keyLine.asStateFlow()

    private var running: Job? = null
    private var attempt = 0

    fun join(text: String, port: String) {
        if (running?.isActive == true) return
        _typingProblem.value = null
        val address = try { PhoneSshAddress.parse(text, port) } catch (error: PhoneSshError) {
            _typingProblem.value = error; return
        }
        _current.value = PhoneAddressJoin(address, PhoneAddressStep.Working)
        askForLink()
    }

    /** The person said this is their computer: keep the yes, then sign in. */
    fun trust() {
        val join = _current.value ?: return
        val step = join.step as? PhoneAddressStep.Trust ?: return
        if (running?.isActive == true) return
        val mine = ++attempt
        running = scope.launch {
            try {
                withContext(io) { homes.save(homes.read().trusting(step.key, join.address)) }
            } catch (error: CancellationException) { throw error } catch (_: Exception) {
                if (mine == attempt) _current.value = join.copy(problem = PhoneSshError(PhoneSshError.Kind.KeepFailed, join.address.host))
                return@launch
            } finally {
                if (mine == attempt) running = null
            }
            if (mine == attempt) askForLink()
        }
    }

    /** Lets the phone's key in with the password, typed once, then signs in with the key. */
    fun sendPassword(password: String) {
        val join = _current.value ?: return
        if (join.step != PhoneAddressStep.KeyRefused(true) || running?.isActive == true || password.isEmpty()) return
        _current.value = join.copy(step = PhoneAddressStep.Working, problem = null)
        val mine = ++attempt
        running = scope.launch {
            var placed = false
            try {
                val (trusted, signer) = signIn(join.address)
                placeKey(join.address, trusted, signer, password)
                placed = true
            } catch (error: CancellationException) { throw error } catch (error: Exception) {
                if (mine == attempt) _current.value = join.copy(step = PhoneAddressStep.KeyRefused(true), problem = problemOf(error, join.address))
            } finally {
                if (mine == attempt) running = null
            }
            if (placed && mine == attempt) askForLink()
        }
    }

    fun tryAgain() { if (_current.value != null) askForLink() }

    fun cancel() { running?.cancel(); running = null; _current.value = null; _keyLine.value = null; attempt++ }

    private fun askForLink() {
        val join = _current.value ?: return
        if (running?.isActive == true) return
        _current.value = join.copy(step = PhoneAddressStep.Working, problem = null)
        val mine = ++attempt
        running = scope.launch {
            try {
                val (trusted, signer) = signIn(join.address)
                val link = askLink(join.address, trusted, signer)
                if (mine != attempt) return@launch
                // A failure to join with the link is the join's own, as a scanned code's is: the sheet stays and says it.
                val joined = joinWith(link)
                if (mine != attempt) return@launch
                _current.value = null; _keyLine.value = null
                onJoined(joined)
            } catch (error: CancellationException) { throw error } catch (error: Exception) {
                if (mine != attempt) return@launch
                val failure = error as? PhoneSshError
                when (failure?.kind) {
                    PhoneSshError.Kind.UnknownHost -> _current.value = join.copy(step = PhoneAddressStep.Trust(failure.key!!))
                    PhoneSshError.Kind.KeyRefused -> {
                        _current.value = join.copy(step = PhoneAddressStep.KeyRefused(failure.takesPassword))
                        val line = runCatching { withContext(io) { key().line } }.getOrNull()
                        if (mine == attempt) _keyLine.value = line
                    }
                    else -> _current.value = join.copy(step = PhoneAddressStep.Stopped, problem = problemOf(error, join.address))
                }
            } finally {
                if (mine == attempt) running = null
            }
        }
    }

    /** The key trusted for this address and the phone's own key, read off the main thread: the first use makes the Keystore key. */
    private suspend fun signIn(address: PhoneSshAddress): Pair<PhoneHostKey?, PhoneSshSigner> =
        withContext(io) { homes.read().key(address) to key() }

    private fun problemOf(error: Exception, address: PhoneSshAddress): Exception =
        if (error is PhoneSshError || error is PhoneError) error else PhoneSshError(PhoneSshError.Kind.Failed, address.host)
}
