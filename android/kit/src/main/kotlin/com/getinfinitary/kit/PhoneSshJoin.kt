// Ported from the community Android app by Leonardo Diego (upstream pull request #421, MIT License).
package com.getinfinitary.kit

import com.trilead.ssh2.Connection
import com.trilead.ssh2.ServerHostKeyVerifier
import com.trilead.ssh2.auth.SignatureProxy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException

/** The phone's own SSH key: its public line for the computer's `authorized_keys`, and what signs a sign-in. Apart from the key the phone shows in TLS. */
interface PhoneSshSigner {
    val line: String
    fun proxy(): SignatureProxy
}

/** What the phone's sign-in uses: its own key, or a password typed once to let that key in. */
sealed interface PhoneSshSignIn {
    class Key(val key: PhoneSshSigner) : PhoneSshSignIn
    class Password(val password: String) : PhoneSshSignIn
}

/**
 * Answers the computer's key as it is presented: the one this phone trusted goes on; any other is said and refused,
 * before the phone signs in or sends anything.
 */
class PhoneHostCheck(private val trusted: PhoneHostKey?) : ServerHostKeyVerifier {
    @Volatile var unknown: PhoneHostKey? = null
        private set
    @Volatile var changed = false
        private set

    override fun verifyServerHostKey(hostname: String, port: Int, serverHostKeyAlgorithm: String, serverHostKey: ByteArray): Boolean {
        val seen = PhoneHostKey.of(serverHostKeyAlgorithm, serverHostKey)
        if (trusted == null) { unknown = seen; return false }
        if (trusted != seen) { changed = true; return false }
        return true
    }
}

/**
 * Joining a computer by its address (the iPhone's `SSHJoin`): the phone signs in over SSH to the computer's Remote Login,
 * runs one fixed command there that asks the open Infinitary for a one-use link, and joins with that link as with a
 * scanned code. SSH carries only the joining; every connection after it is the pinned one. The commands are the home's
 * own text, generated into `PhoneSSHCommand`.
 */
object PhoneSshJoin {
    private const val MAX_OUTPUT = 64 * 1024
    private const val LIMIT_MS = 60_000L

    /** Lets the phone's key in with the password, typed once: the one command it signs in for. */
    suspend fun placeKey(address: PhoneSshAddress, trusted: PhoneHostKey?, key: PhoneSshSigner, password: String) {
        val said = run(address, trusted, PhoneSshSignIn.Password(password), PhoneSSHCommand.placeKey + " '" + key.line + "'")
        if (answer(said) != PhoneSSHCommand.placed.split(' ').drop(1)) throw PhoneSshError(PhoneSshError.Kind.Failed, address.host)
    }

    /** Asks the open Infinitary there for a one-use phone link, signed in with the phone's key; the typed address goes first. */
    suspend fun link(address: PhoneSshAddress, trusted: PhoneHostKey?, key: PhoneSshSigner): JoinLink {
        val words = answer(run(address, trusted, PhoneSshSignIn.Key(key), PhoneSSHCommand.link))
        val host = address.host
        val version = words.firstOrNull() ?: throw PhoneSshError(PhoneSshError.Kind.TooOld, host)
        if (version != PhoneSSHCommand.version) throw PhoneSshError(PhoneSshError.Kind.PhoneTooOld, host)
        return when (words.getOrNull(1)) {
            "link" -> {
                val link = JoinLink.parse(words.getOrNull(2) ?: throw PhoneSshError(PhoneSshError.Kind.Failed, host))
                link.trying(link.typedAddress(address.dialHost))
            }
            "none" -> throw PhoneSshError(
                when (words.getOrNull(2)) {
                    PhoneSSHCommand.notOpen -> PhoneSshError.Kind.NotOpen
                    PhoneSSHCommand.tooOld -> PhoneSshError.Kind.TooOld
                    PhoneSSHCommand.noCurl -> PhoneSshError.Kind.NoCurl
                    else -> PhoneSshError.Kind.NoLink
                }, host,
            )
            else -> throw PhoneSshError(PhoneSshError.Kind.Failed, host)
        }
    }

    /** The words after the header on the last line naming it; a login shell may print more. */
    fun answer(said: String): List<String> {
        val line = said.lines().lastOrNull { it.startsWith(PhoneSSHCommand.header + " ") } ?: return emptyList()
        return line.trim().split(' ').drop(1)
    }

    /** One SSH sign-in that runs one command and answers what it printed. */
    private suspend fun run(address: PhoneSshAddress, trusted: PhoneHostKey?, signIn: PhoneSshSignIn, command: String): String = withContext(Dispatchers.IO) {
        val host = address.host
        val check = PhoneHostCheck(trusted)
        val connection = Connection(host, address.port)
        try {
            // The fixed commands answer in seconds; a computer that holds the sign-in open is let go.
            withTimeout(LIMIT_MS) {
                coroutineScope {
                    // Cancelling the join, or the limit above, closes the connection, which ends whatever it is blocked on.
                    val watch = launch { try { awaitCancellation() } finally { connection.close() } }
                    try {
                        try {
                            connection.connect(check, 10_000, 10_000)
                        } catch (error: IOException) {
                            check.unknown?.let { throw PhoneSshError(PhoneSshError.Kind.UnknownHost, host, it) }
                            if (check.changed) throw PhoneSshError(PhoneSshError.Kind.HostChanged, host)
                            throw PhoneSshError(if (refusedConnecting(error)) PhoneSshError.Kind.LoginOff else PhoneSshError.Kind.NotReached, host)
                        }
                        signInWith(connection, address, signIn)
                        try {
                            val session = connection.openSession()
                            session.execCommand(command)
                            val said = ByteArrayOutputStream()
                            val buffer = ByteArray(4096)
                            while (true) {
                                val count = session.stdout.read(buffer)
                                if (count < 0) break
                                said.write(buffer, 0, count)
                                if (said.size() > MAX_OUTPUT) throw PhoneSshError(PhoneSshError.Kind.Failed, host)
                            }
                            said.toString(Charsets.UTF_8)
                        } catch (error: IOException) {
                            throw PhoneSshError(PhoneSshError.Kind.Failed, host)
                        }
                    } finally {
                        watch.cancel()
                    }
                }
            }
        } catch (error: TimeoutCancellationException) {
            throw PhoneSshError(PhoneSshError.Kind.Failed, host)
        } catch (error: CancellationException) {
            throw error
        } catch (error: PhoneSshError) {
            throw error
        } catch (error: Exception) {
            throw PhoneSshError(PhoneSshError.Kind.Failed, host)
        } finally {
            connection.close()
        }
    }

    /** Offers one way in, once: the phone's key, or the password. A refusal keeps the ways the computer says it still takes. */
    private fun signInWith(connection: Connection, address: PhoneSshAddress, signIn: PhoneSshSignIn) {
        val host = address.host
        val methods = try { connection.getRemainingAuthMethods(address.user).toList() } catch (_: IOException) { throw PhoneSshError(PhoneSshError.Kind.Failed, host) }
        when (signIn) {
            is PhoneSshSignIn.Key -> {
                val takesPassword = "password" in methods
                if ("publickey" !in methods) throw PhoneSshError(PhoneSshError.Kind.KeyRefused, host, takesPassword = takesPassword)
                val accepted = try { connection.authenticateWithPublicKey(address.user, signIn.key.proxy()) } catch (_: IOException) { false }
                if (!accepted) throw PhoneSshError(PhoneSshError.Kind.KeyRefused, host, takesPassword = takesPassword)
            }
            is PhoneSshSignIn.Password -> {
                if ("password" !in methods) throw PhoneSshError(PhoneSshError.Kind.WrongPassword, host)
                val accepted = try { connection.authenticateWithPassword(address.user, signIn.password) } catch (_: IOException) { false }
                if (!accepted) throw PhoneSshError(PhoneSshError.Kind.WrongPassword, host)
            }
        }
    }

    private fun refusedConnecting(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(6).any { it is ConnectException && it.message?.contains("refused", ignoreCase = true) == true }
}
