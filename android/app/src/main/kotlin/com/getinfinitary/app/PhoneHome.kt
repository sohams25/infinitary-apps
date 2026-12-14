package com.getinfinitary.app

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.getinfinitary.app.scene.CharacterReactions
import com.getinfinitary.kit.JoinLink
import com.getinfinitary.kit.JoinedMac
import com.getinfinitary.kit.PhoneGlanceLink
import com.getinfinitary.kit.PhoneError
import com.getinfinitary.kit.PhoneGoogle
import com.getinfinitary.kit.PhoneKeptMacs
import com.getinfinitary.kit.PhoneKeptMacsFiles
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneOnScreen
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSettings
import com.getinfinitary.kit.PhoneTrustedHomesFile
import com.getinfinitary.kit.PinnedDialer
import com.getinfinitary.kit.PinnedTransport
import com.getinfinitary.kit.lookAtComputers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * What the app shows and holds: the joining screen until a computer is joined, the session of the computer shown once
 * one is, the sample's while it shows, and the removed screen once the last computer forgets this phone. The phone keeps
 * every computer it joined and shows one at a time (`docs/android.md`, "Several computers"). While the notification
 * service runs, each kept computer has a session of its own, so its cards reach the phone with the app in the background;
 * otherwise only the computer shown does. Used on the main thread.
 */
class PhoneHome(
    private val context: Context,
    private val scope: CoroutineScope,
    private val appVersion: String?,
    private val askedNotifications: () -> Boolean,
) {
    sealed interface Screen {
        data object Join : Screen
        class Joined(val session: PhoneSession) : Screen
        data object Removed : Screen
    }

    val keys = PhoneKeys(context)
    private val files = PhoneKeptMacsFiles(context.noBackupFilesDir)
    /** The computers' SSH keys this phone said yes to, for Join by its address. */
    val trusted = PhoneTrustedHomesFile(context.noBackupFilesDir)
    val nearby = NearbyComputers(context)
    val notices = CardNotices(context)

    /** The computers with Remote Login on that Join by its address lists. */
    fun nearbySsh(scope: CoroutineScope) = NearbySshComputers(context, scope)

    private val _kept = MutableStateFlow(PhoneKeptMacs())
    /** The computers kept, the one shown first; changed here alone, so no screen writes an older copy over a change. */
    val kept: StateFlow<PhoneKeptMacs> = _kept.asStateFlow()
    private val _screen = MutableStateFlow<Screen>(Screen.Join)
    val screen: StateFlow<Screen> = _screen.asStateFlow()
    private val _adding = MutableStateFlow(false)
    /** Add another computer: the joining screen shows over the computer shown, which stays kept and connected. */
    val adding: StateFlow<Boolean> = _adding.asStateFlow()
    private val _offer = MutableStateFlow<JoinLink?>(null)
    /** A link waiting for the person's Join, which names the address before anything is sent. */
    val offer: StateFlow<JoinLink?> = _offer.asStateFlow()
    private val _joining = MutableStateFlow(false)
    val joining: StateFlow<Boolean> = _joining.asStateFlow()
    private val _problem = MutableStateFlow<String?>(null)
    /** Why the last join or link failed, in the words the joining screen shows. */
    val problem: StateFlow<String?> = _problem.asStateFlow()
    private val _opening = MutableStateFlow<PhoneGlanceLink?>(null)
    /** The place a widget's tap opens, until the workspace takes it (`taken`). */
    val opening: StateFlow<PhoneGlanceLink?> = _opening.asStateFlow()

    /** Whether the person was asked about notifications: Settings then says Off, not Turn on, once they said no. */
    val notificationsAsked: Boolean get() = askedNotifications()

    private val sessions = mutableMapOf<String, PhoneSession>()
    private val sessionSettings = mutableMapOf<PhoneSession, SessionSettings>()
    private val hearing = mutableMapOf<String, Job>()
    private var sample: PhoneSession? = null
    private var listening = false
    private var removedLast = false
    /** The pin of the computer a Leave is asking to forget this phone, until the Leave ends. */
    private var leaving: String? = null
    private val onScreen = PhoneOnScreen { shownSession()?.takeUnless { listening } }
    /** One change of the kept list at a time, each saved before the next reads the list. */
    private val changing = Mutex()

    init {
        // A record that cannot be read is no computer: the joining screen says so, and a join saved over it replaces it.
        try { _kept.value = files.read() } catch (_: Exception) { _problem.value = PhoneMessages.`phoneModelReadSavedRetry`() }
        reconcile()
    }

    private fun shownSession(): PhoneSession? = sample ?: _kept.value.shown?.let { sessions[it.pin] }

    /** Makes the sessions and the screen match the kept computers and whether the app is listening for their cards. */
    private fun reconcile() {
        val shown = _kept.value.shown
        val wanted = (if (listening) _kept.value.all else listOfNotNull(shown)).map { it.pin }.toSet()
        for (pin in sessions.keys - wanted) { sessions.remove(pin)?.let(::stop); hearing.remove(pin)?.cancel() }
        val opened = _kept.value.all.filter { it.pin in wanted && it.pin !in sessions }.map { mac -> mac.pin.also { sessions[it] = open(mac) } }
        // A session already connected keeps its connection: only a new one, and the one shown, start.
        for ((pin, session) in sessions) {
            val isShown = pin == shown?.pin
            if ((listening && pin in opened) || (isShown && (listening || onScreen.shown))) session.start()
        }
        if (shown == null) _adding.value = false
        if (sample != null) return
        _screen.value = when {
            shown != null -> Screen.Joined(sessions.getValue(shown.pin))
            removedLast -> Screen.Removed
            else -> Screen.Join
        }
    }

    private fun open(mac: JoinedMac): PhoneSession {
        val session = PhoneSession(mac, PinnedDialer({ mac.pin }, keys), scope, appVersion)
        session.onMacChanged = { changed ->
            scope.launch { if (!change { it.updated(changed) }) session.say(PhoneMessages.`phoneModelKeepAddressFailed`()) }
        }
        session.onRemoved = { removed(mac) }
        hearing[mac.pin] = scope.launch {
            session.news.collect { news ->
                // The computer shown says nothing while the app is on screen, where Home and the in-app notice show its cards.
                val quiet = onScreen.shown && _kept.value.shown?.pin == mac.pin
                notices.deliver(mac.pin, session.mac.value.name, news, quiet, _kept.value.all.size > 1)
            }
        }
        session.approveSecrets(KeystoreVault(context), deviceName())
        return session
    }

    /**
     * What Settings keeps for [session], made when Settings first asks and kept beside the session until it stops, as the
     * iPhone's model keeps them: a window made again, by a rotation or a theme change, finds a sign-in still waiting on the
     * browser with its listener open.
     */
    fun settings(session: PhoneSession): SessionSettings = sessionSettings.getOrPut(session) { SessionSettings(context, session, scope) }

    private fun stop(session: PhoneSession) {
        session.stop()
        sessionSettings.remove(session)?.stop()
    }

    /**
     * Applies [step] to the list as kept now and saves the result whole; a screen never writes back a list it read earlier.
     * A list that cannot be saved is not changed, as on the iPhone, and this says so. The file is written off the main thread.
     */
    private suspend fun change(step: (PhoneKeptMacs) -> PhoneKeptMacs): Boolean = changing.withLock {
        val next = step(_kept.value)
        if (next == _kept.value) return@withLock true
        try { withContext(Dispatchers.IO) { files.save(next) } } catch (_: IOException) { return@withLock false }
        _kept.value = next
        true
    }

    /** A window of the app started: the session reaches its computer, or checks the connection it kept; the shade is read. */
    fun front() {
        onScreen.started()
        if (listening) sessions.values.forEach(PhoneSession::start)
        _kept.value.shown?.let { notices.clear(it.pin) }
    }

    /** A window of the app stopped: once none shows, the connection stays a short while for a quick return, then closes. */
    fun back() = onScreen.stopped()

    private val _network = MutableStateFlow(0)
    /** Counts each change of the phone's network, so the look at the other computers is made again. */
    val network: StateFlow<Int> = _network.asStateFlow()

    /** The network changed: while the app is on screen, or listening for cards, each session looks again at once. */
    fun networkChanged() {
        _network.value += 1
        onScreen.networkChanged()
        if (listening) sessions.values.forEach(PhoneSession::start)
    }

    /**
     * The notification service started or stopped: while it runs, each kept computer's session stays connected with the app in
     * the background, as the computer's cards are what the phone raises notifications from.
     */
    fun listen(on: Boolean) {
        if (listening == on) return
        listening = on
        reconcile()
        if (!on && !onScreen.shown) shownSession()?.away()
    }

    /**
     * The first screen's Look around a sample (docs/android.md, "The sample"): made-up work the app's own views draw. It
     * keeps nothing, so a relaunch shows the first screen again, and opening it again starts over.
     */
    fun openSample() {
        if (_screen.value != Screen.Join || _joining.value) return
        _offer.value = null; _problem.value = null
        val session = PhoneSession.sample(scope)
        sample = session
        _screen.value = Screen.Joined(session)
        if (onScreen.shown) session.start()
    }

    /** Leaving returns to the first screen; the sample's answers and messages go with it. */
    fun leaveSample() {
        val session = sample ?: return
        stop(session)
        sample = null
        reconcile()
    }

    /**
     * A code scanned, a link pasted or an `infinitary://join` link opened: read it, and wait for the person's Join. A link
     * opened while the sample shows leaves it, so the first screen asks the Join.
     */
    fun offer(text: String) {
        leaveSample()
        _problem.value = null
        try {
            _offer.value = JoinLink.parse(text)
        } catch (error: PhoneError) {
            _problem.value = error.message
        }
    }

    fun decline() { _offer.value = null }

    /** Joins through the offered link: the pinned preflight, then the one pairing request; nothing is sent twice. */
    fun join() {
        val link = _offer.value ?: return
        _offer.value = null
        if (_joining.value) return
        _joining.value = true
        _problem.value = null
        scope.launch {
            try {
                joined(pair(link))
            } catch (error: CancellationException) {
                throw error
            } catch (error: PhoneError) {
                _problem.value = error.message
            } catch (error: Exception) {
                _problem.value = PhoneMessages.`phoneJoinUnavailable`()
            } finally {
                _joining.value = false
            }
        }
    }

    /** The pinned preflight, then the one pairing request, with the link's addresses in a join's order; the Join by its address sheet joins through it too. */
    suspend fun pair(link: JoinLink): JoinedMac =
        withContext(Dispatchers.IO) { PinnedTransport(link.pin, keys, PinnedTransport.Purpose.Pairing).pair(link, deviceName()) }

    /** A computer joined: it shows, the one shown before stays kept, and a computer joined again takes the place of its old record. */
    suspend fun joined(mac: JoinedMac) {
        if (!change { it.joined(mac) }) { _problem.value = PhoneMessages.`phoneModelShowFailed`(); return }
        sessions.remove(mac.pin)?.let(::stop)
        hearing.remove(mac.pin)?.cancel()
        _adding.value = false
        removedLast = false
        nearby.stop()
        // The first character a person sees after joining greets them, as on the iPhone.
        CharacterReactions.greetOnNextSight()
        reconcile()
    }

    /** Shows the kept computer with this pin; the phone never switches by itself, whatever a computer's reach. */
    fun show(pin: String) { scope.launch { showing(pin) } }

    /** Whether the computer with this pin shows once this returns. */
    private suspend fun showing(pin: String): Boolean {
        if (_kept.value.shown?.pin == pin) return true
        if (_kept.value.others.none { it.pin == pin }) return false
        if (!change { it.show(pin) }) { shownSession()?.say(PhoneMessages.`phoneModelShowFailed`()); return false }
        _adding.value = false
        reconcile()
        return true
    }

    /** Add another computer: the first screen's ways in show over the computer shown, which stays connected. */
    fun addAnother() { _offer.value = null; _problem.value = null; _adding.value = true }

    fun cancelAdding() { _offer.value = null; _problem.value = null; _adding.value = false; nearby.stop() }

    /** Whether each other kept computer answers from here, looked at once, and each time this is asked again; it switches nothing. */
    suspend fun look(report: (pin: String, answers: Boolean) -> Unit) {
        withContext(Dispatchers.IO) {
            lookAtComputers(_kept.value.others, { mac, address ->
                val transport = PinnedTransport(mac.pin, keys, PinnedTransport.Purpose.Pairing)
                try { transport.answers(address) } finally { transport.close() }
            }, report)
        }
    }

    /**
     * Leave tells the computer shown to forget this phone first, then forgets that computer here; Forget, while it is out of
     * reach, forgets it here alone. Both act on the computer the confirmation named, never the one shown after it.
     */
    fun leave(onRefused: (String) -> Unit) {
        val mac = _kept.value.shown ?: return
        val session = sessions[mac.pin] ?: return
        leaving = mac.pin
        scope.launch {
            try {
                session.leave()
                // The computer usually answers a Leave by removing this phone, which removed() already took as this Leave.
                if (_kept.value.all.any { it.pin == mac.pin } && !drop(mac)) onRefused(PhoneMessages.`phoneModelForgetTryLeave`())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                onRefused(error.message ?: PhoneMessages.`phoneJoinUnavailable`())
            } finally {
                if (leaving == mac.pin) leaving = null
            }
        }
    }

    /** Forgets the computer shown; the one shown most recently shows next, or the first screen when none is left. */
    fun forget(onRefused: (String) -> Unit): Job? {
        val shown = _kept.value.shown ?: return null
        return scope.launch { if (!drop(shown)) onRefused(PhoneMessages.`phoneModelForgetRetry`()) }
    }

    private suspend fun drop(mac: JoinedMac): Boolean {
        if (!change { it.forget(mac.pin) }) return false
        sessions.remove(mac.pin)?.let(::stop)
        hearing.remove(mac.pin)?.cancel()
        notices.clear(mac.pin)
        reconcile()
        return true
    }

    /** A computer took this phone off its list: that computer alone is forgotten, and the one shown next says so. */
    private fun removed(mac: JoinedMac) {
        // The removal a Leave asked for is that Leave: no removed screen, and nothing for the next computer to say.
        val asked = leaving == mac.pin
        scope.launch {
            if (_kept.value.all.none { it.pin == mac.pin }) return@launch
            if (asked) { drop(mac); return@launch }
            val wasShown = _kept.value.shown?.pin == mac.pin
            removedLast = _kept.value.all.size == 1
            if (!drop(mac)) { removedLast = false; shownSession()?.say(PhoneMessages.`phoneModelForgetRetry`()); return@launch }
            if (wasShown) _kept.value.shown?.let { sessions[it.pin]?.say(PhoneMessages.`phoneModelRemovedShowingNext`(`computer` = mac.name)) }
        }
    }

    /** The removed screen's Join again. */
    fun joinAgain() { removedLast = false; reconcile() }

    /** A tap on a notification: that card on its computer, showing the computer first when another is shown; a computer no longer kept shows Home alone. */
    fun openCard(pin: String, cardId: String) {
        scope.launch { if (showing(pin)) sessions[pin]?.show(cardId) }
    }

    /**
     * A tap on the widget (docs/android.md, "The Home Screen widget"). A card or a working task shows its computer first,
     * as a notification's tap does, and opens in the workspace; one of a computer no longer kept, the message box and
     * anywhere else open Home. With no kept computer shown there is no workspace to open anything in.
     */
    fun tapped(link: PhoneGlanceLink): Job? {
        if (sample != null || _kept.value.shown == null) return null
        return scope.launch {
            val place = when (link) {
                is PhoneGlanceLink.Card -> link.takeIf { showing(it.computer) }
                is PhoneGlanceLink.Task -> link.takeIf { showing(it.computer) }
                else -> link
            }
            _opening.value = place ?: PhoneGlanceLink.Home
        }
    }

    /** The workspace took the place `tapped` set. */
    fun taken() { _opening.value = null }

    /** The name the computer lists this phone by: the phone's own name, or its model. */
    private fun deviceName(): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }?.take(64)
            ?: Build.MODEL.take(64)

    companion object {
        const val ASKED_NOTIFICATIONS = "askedNotifications"
    }
}

/** Google's row and the computer's own Settings pages for one session (`PhoneHome.settings`). */
class SessionSettings(context: Context, session: PhoneSession, home: CoroutineScope) {
    private val scope = CoroutineScope(home.coroutineContext + SupervisorJob(home.coroutineContext[Job]))
    private val script = PhoneSettingsScript(context)
    val google = PhoneGoogle(session, scope)
    val pages = PhoneSettings(session, script)

    /** The session stopped: the sign-in's listener lets go of its port, its follow-ups stop, and the script's WebView goes. */
    fun stop() {
        google.stop()
        scope.cancel()
        script.close()
    }
}
