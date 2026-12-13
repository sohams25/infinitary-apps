package com.getinfinitary.kit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the computer says of the person's own Google client for a row whose sign-in runs as it (`IntegrationClientView`).
 * A computer from before it sends none, and its sign-in needs no setup.
 */
data class PhoneGoogleClient(
    val kept: Boolean,
    val refused: String?,
    val runClient: Boolean?,
    /** When Google ends the sign-in, in milliseconds on the computer's clock. */
    val endsAt: Double?,
    /** Google refused the sign-in's calls to its MCP servers, though the sign-in stands. */
    val mcp: Mcp?,
    /** The sign-in left out Drive, Docs and Sheets; Gmail and Calendar still work. */
    val withoutDrive: Boolean?,
) {
    /** `refused` is `agent` (the client is not marked for an AI-powered agent) or `service` (the MCP services of `off` are off); `link` is the Google Cloud page that fixes it. */
    data class Mcp(val refused: String, val services: List<String>?, val off: List<String>?, val link: String)

    companion object {
        fun of(value: JsonElement?): PhoneGoogleClient? {
            if (value == null || value.isNull) return null
            val mcp = value["mcp"]?.takeUnless { it.isNull }?.let { mcp ->
                Mcp(
                    mcp["refused"].text ?: return@let null, mcp["services"]?.list?.mapNotNull { it.text },
                    mcp["off"]?.list?.mapNotNull { it.text }, mcp["link"].text ?: return@let null,
                )
            }
            return PhoneGoogleClient(
                kept = value["kept"].flag, refused = value["refused"].text, runClient = value["runClient"].bool,
                endsAt = value["endsAt"].numeric, mcp = mcp, withoutDrive = value["withoutDrive"].bool,
            )
        }
    }
}

/** Google's connection as `inf:integrations:list` answers it: the row, and the client that its row or its addable entry names. */
data class PhoneGoogleView(val row: Row?, val client: PhoneGoogleClient?) {
    data class Row(val id: String, val account: String?, val health: String)

    companion object {
        fun of(list: JsonElement?): PhoneGoogleView {
            val row = list["integrations"].list.firstOrNull { it["kind"].text == PhoneGoogleWords.kind }
            val client = PhoneGoogleClient.of(row?.get("client"))
                ?: PhoneGoogleClient.of(list["addable"].list.firstOrNull { it["kind"].text == PhoneGoogleWords.kind }?.get("client"))
            val id = row?.get("id").text
            return PhoneGoogleView(id?.let { Row(it, row["account"].text, row["health"].text ?: "") }, client)
        }
    }
}

/**
 * What the Google row says of its client when that outranks its health, and its one next step: the computer's
 * `googleClientState` (src/renderer/src/settings/GoogleClientSetup.tsx), in the same order.
 */
data class PhoneGoogleClientState(
    val words: String,
    val detail: String,
    val tone: Tone,
    val next: Next,
    /** The services Google refused, by name, for the words while it still does and once it stops. */
    val off: Off? = null,
) {
    /** `Quiet`: the sign-in works, and the line only offers more. */
    enum class Tone { Danger, Warning, Quiet }

    /** `Open` opens the Google Cloud page that marks the client for agents, `TurnOn` the one that turns refused services on; `SignInAgain` signs in to grant what the sign-in left out. */
    sealed interface Next {
        data object SetUpAgain : Next
        data class Open(val link: String) : Next
        data class TurnOn(val link: String) : Next
        data object SignInAgain : Next
    }

    data class Off(val count: Int, val services: String)

    /** Google Cloud's page for an `Open` or `TurnOn` step, which reads nothing on the computer. */
    val link: String? get() = (next as? Next.Open)?.link ?: (next as? Next.TurnOn)?.link

    val nextWords: String
        get() = when (next) {
            Next.SetUpAgain -> PhoneMessages.`integrationsGoogleSetUpAgain`()
            is Next.Open -> PhoneMessages.`integrationsGoogleOpenCloud`()
            is Next.TurnOn -> PhoneMessages.`integrationsGoogleTurnOnCloud`()
            Next.SignInAgain -> PhoneMessages.`phoneGoogleSignInAgain`()
        }

    companion object {
        /** Sentences as one line: one ending in a full-width stop, as Chinese and Japanese write it, takes no space after (the computer's `sentences`). */
        internal fun sentences(parts: List<String>): String =
            parts.filter { it.isNotEmpty() }.fold("") { line, part ->
                if (line.isEmpty()) part else if (line.last().toString() in listOf("。", "！", "？")) line + part else "$line $part"
            }

        private fun name(service: String): String = when (service) {
            "gmail" -> PhoneMessages.`integrationsGoogleServiceGmail`()
            "calendar" -> PhoneMessages.`integrationsGoogleServiceCalendar`()
            "drive" -> PhoneMessages.`integrationsGoogleServiceDrive`()
            "docs" -> PhoneMessages.`integrationsGoogleServiceDocs`()
            else -> PhoneMessages.`integrationsGoogleServiceSheets`()
        }

        /** `computer` is the computer's name, where the sign-in lives. */
        fun of(client: PhoneGoogleClient?, health: String?, computer: String): PhoneGoogleClientState? {
            if (client == null) return null
            if (client.refused != null) {
                return PhoneGoogleClientState(
                    PhoneMessages.`integrationsGoogleStopped`(), PhoneMessages.`integrationsGoogleStoppedDetail`(), Tone.Danger, Next.SetUpAgain,
                )
            }
            if (health == null || health == "needs_reauth") return null
            val mcp = client.mcp
            if (mcp != null && mcp.link.startsWith("https://")) {
                if (mcp.refused == "agent") {
                    return PhoneGoogleClientState(
                        PhoneMessages.`integrationsGoogleAgentRefused`(), PhoneMessages.`integrationsGoogleAgentRefusedDetail`(),
                        Tone.Warning, Next.Open(mcp.link),
                    )
                }
                if (mcp.refused == "service") {
                    val off = mcp.off ?: mcp.services ?: emptyList()
                    val names = PhoneFormats.list(off.map(::name))
                    val count = maxOf(off.size, 1)
                    // What still works: the rest, less Drive, Docs and Sheets while the sign-in leaves them out.
                    val works = listOf("gmail", "calendar", "drive", "docs", "sheets").filter { service ->
                        service !in off && !(client.withoutDrive == true && service in listOf("drive", "docs", "sheets"))
                    }
                    return PhoneGoogleClientState(
                        if (off.size in 1..3) PhoneMessages.`integrationsGoogleTurnOn`(`services` = names) else PhoneMessages.`integrationsGoogleTurnOnAll`(),
                        sentences(listOf(
                            if (works.isEmpty()) "" else PhoneMessages.`integrationsGoogleServiceWorks`(`count` = works.size, `services` = PhoneFormats.list(works.map(::name))),
                            PhoneMessages.`integrationsGoogleServiceOffDetail`(`count` = count, `services` = names),
                            PhoneMessages.`integrationsGoogleTurnOnSteps`(),
                        )),
                        Tone.Warning, Next.TurnOn(mcp.link), Off(count, names),
                    )
                }
            }
            client.endsAt?.let { endsAt ->
                val date = PhoneFormats.date(endsAt)
                return PhoneGoogleClientState(
                    PhoneMessages.`integrationsGoogleStops`(`date` = date), PhoneMessages.`integrationsGoogleStopsDetail`(`date` = date),
                    Tone.Warning, Next.SetUpAgain,
                )
            }
            if (client.withoutDrive == true) {
                return PhoneGoogleClientState(
                    PhoneMessages.`integrationsGoogleWithoutDrive`(), PhoneMessages.`phoneGoogleWithoutDriveDetail`(`computer` = computer),
                    Tone.Quiet, Next.SignInAgain,
                )
            }
            return null
        }
    }
}

/**
 * Google's row in the phone's Settings (docs/android.md, "Google in Settings"). The sign-in runs on the computer, which
 * keeps Google's keys; this phone shows its page, catches the browser's return on its own loopback address and passes it
 * to the computer, or passes the address the person pastes when it cannot listen (the iPhone's `PhoneGoogle`).
 */
class PhoneGoogle(
    private val session: PhoneSession,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    /** Where the return listener opens its port, which blocks. */
    private val listening: CoroutineDispatcher = Dispatchers.IO,
) {
    sealed interface Stage {
        data object Idle : Stage
        /** Google's notice is up; nothing is asked of the computer until it is accepted. */
        data object Notice : Stage
        /** The setup of the person's own client is up: Google's page, then its client file for the computer to keep. */
        data object Setup : Stage
        /** The computer's sign-in waits. `page` is its page once heard; `caught` says this phone listens for the return, and false asks for the address instead. */
        data class Waiting(val page: PhoneSignInPage?, val caught: Boolean) : Stage
    }

    data class State(
        /** Google's connection on the computer, or null when it has none. */
        val row: PhoneGoogleView.Row? = null,
        /** The computer's facts on the person's own Google client, from its row or, with none, its addable entry. */
        val client: PhoneGoogleClient? = null,
        /** The computer answered its connections: the row shows only then. */
        val read: Boolean = false,
        val stage: Stage = Stage.Idle,
        val problem: String? = null,
        /** Why the computer refused the client file, under the setup's field. */
        val setupProblem: String? = null,
        /** The pasted address's refusal, under its field. */
        val refused: String? = null,
        val busy: Boolean = false,
        /** The page to show now; the app shows it in the browser and clears it. */
        val showing: String? = null,
        /** The row's Google Cloud step was pressed: the app's return asks the computer to check Google again. */
        val returning: Boolean = false,
        /** The return check runs on the computer. */
        val checking: Boolean = false,
        /** When the return check began, in milliseconds: the computer keeps checking for [followUpWindowMs] after it. */
        val checkedAt: Long? = null,
        /** Said once when Google stops refusing after a return check. */
        val cleared: String? = null,
    ) {
        /** Google signs in only as the person's own client: with none kept, or one Google refused, a sign-in is its setup. */
        val needsSetup: Boolean get() = client?.let { (!it.kept && it.runClient != true) || it.refused != null } ?: false
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var listener: PhoneSignInReturnListener? = null
    private var asking = 0
    private var cancelling = false
    /** The refusal as it stood at the press: the computer's follow-ups clear services one at a time, and the words name every one that came back on. */
    private var pressedOn: PhoneGoogleClientState? = null
    private var following: Job? = null

    init {
        session.onSignInPage = ::heard
        session.onSignInEnded = ::ended
    }

    /** The row's client state, when it outranks the row's health. */
    val clientState: PhoneGoogleClientState?
        get() = _state.value.let { PhoneGoogleClientState.of(it.client, it.row?.health, session.mac.value.name) }

    /** Reads the computer's connections again. One that refuses the read hides the row. */
    suspend fun refresh() {
        try {
            take(session.read(PhoneRequest.`integrations`.raw))
            if (_state.value.checkedAt != null) noteCleared()
        } catch (error: CancellationException) {
            throw error
        } catch (error: PhoneError) {
            if (error !is PhoneError.Unavailable) _state.update { it.copy(read = false) }
        }
    }

    /** The row's Google Cloud step was pressed: the next return to the app checks again. A phone that only reads arms nothing. */
    fun pressedGoogleCloud() {
        if (!session.canChange) return
        pressedOn = clientState
        _state.update { it.copy(returning = true, cleared = null) }
    }

    /** Back from Google Cloud: the computer asks Google again, and keeps asking for a few minutes after (docs/integrations.md, "Google"). */
    suspend fun returned() {
        val row = _state.value.row ?: return
        if (!_state.value.returning) return
        val start = now()
        _state.update { it.copy(returning = false, checking = true, checkedAt = start) }
        try {
            take(session.change(PhoneRequest.`integrationCheck`, listOf(JsonPrimitive(row.id))))
        } catch (error: CancellationException) {
            throw error
        } catch (error: PhoneError) {
            _state.update { it.copy(problem = error.message) }
        } finally {
            _state.update { it.copy(checking = false) }
        }
        noteCleared()
        if (pressedOn != null) follow(start)
    }

    /**
     * Nothing tells the phone when the computer's follow-ups clear a refusal, so it reads the connections again on the
     * same schedule, a moment after each follow-up (which waits for Google's answer first), and its waiting line goes
     * when the schedule ends.
     */
    private fun follow(start: Long) {
        following?.cancel()
        following = scope.launch {
            for (wait in PhoneGoogleWords.followUpWaits) {
                delay(((wait + 2) * 1000).toLong())
                if (_state.value.checkedAt != start) return@launch
                refresh()
            }
            if (_state.value.checkedAt == start) _state.update { it.copy(checkedAt = null) }
        }
    }

    /** The line under the row while Google still refuses services inside the computer's follow-up window. */
    fun waitingDetail(at: Long = now()): String? {
        val checkedAt = _state.value.checkedAt ?: return null
        if (at - checkedAt >= followUpWindowMs) return null
        val off = clientState?.off ?: return null
        return PhoneMessages.`integrationsGoogleNotOnYet`(`count` = off.count)
    }

    private fun noteCleared() {
        val pressed = pressedOn ?: return
        if (pressed.link == null || clientState?.link != null) return
        val said = pressed.off?.let { PhoneMessages.`integrationsGoogleServicesOn`(`count` = it.count, `services` = it.services) }
            ?: PhoneMessages.`integrationsGoogleAgentOn`()
        pressedOn = null
        _state.update { it.copy(cleared = said, checkedAt = null) }
    }

    /** Sign in: Google's notice first, which must be accepted before anything is asked of the computer; with no client of the person's kept, the setup comes first. */
    fun begin() = _state.update { it.copy(problem = null, refused = null, setupProblem = null, stage = if (it.needsSetup) Stage.Setup else Stage.Notice) }

    /** Set up (again): the setup, whatever is kept now. */
    fun beginSetup() = _state.update { it.copy(problem = null, refused = null, setupProblem = null, stage = Stage.Setup) }

    fun declineNotice() = _state.update { if (it.stage == Stage.Notice) it.copy(stage = Stage.Idle) else it }

    fun declineSetup() = _state.update { if (it.stage == Stage.Setup) it.copy(stage = Stage.Idle) else it }

    /** Hands the client file to the computer, which keeps its secret in Secrets and answers its connections; kept, the sign-in goes on to Google's notice, as on the computer. */
    suspend fun keepClient(file: String) {
        if (_state.value.stage != Stage.Setup || file.isBlank()) return
        _state.update { it.copy(busy = true, setupProblem = null) }
        try {
            take(session.change(PhoneRequest.`keepClient`, listOf(JsonPrimitive(PhoneGoogleWords.kind), JsonPrimitive(file))))
            _state.update { if (it.stage == Stage.Setup) it.copy(stage = Stage.Notice) else it }
        } catch (error: CancellationException) {
            throw error
        } catch (error: PhoneError) {
            _state.update { it.copy(setupProblem = error.message) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    /** The notice was accepted: the computer starts its sign-in and answers once the browser came back. */
    fun accept() {
        if (_state.value.stage != Stage.Notice) return
        cancelling = false
        _state.update { it.copy(problem = null, refused = null, stage = Stage.Waiting(null, false)) }
        val current = ++asking
        scope.launch {
            try {
                val accepted = PhoneJson.obj("noticeAccepted" to JsonPrimitive(true))
                val answer = session.changeAwaitingPerson(PhoneRequest.`signIn`, listOf(JsonPrimitive(PhoneGoogleWords.kind), accepted))
                answer["view"]?.let(::take)
                if (current == asking) finish()
            } catch (error: CancellationException) {
                throw error
            } catch (error: PhoneError) {
                if (current != asking) return@launch
                // Out of reach or unconfirmed: the sign-in still waits there, and its end says when it stopped.
                if (error is PhoneError.Unavailable || error is PhoneError.Unconfirmed) return@launch
                if (!cancelling) _state.update { it.copy(problem = error.message) }
                finish()
            }
        }
    }

    fun openAgain() = _state.update { (it.stage as? Stage.Waiting)?.page?.let { page -> it.copy(showing = page.url) } ?: it }

    /** The page the app showed was dealt with. */
    fun shown() = _state.update { it.copy(showing = null) }

    suspend fun cancel() {
        cancelling = true
        _state.update { it.copy(busy = true) }
        try {
            take(session.change(PhoneRequest.`signInCancel`, emptyList()))
        } catch (error: CancellationException) {
            throw error
        } catch (error: PhoneError) {
            _state.update { it.copy(problem = error.message) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
        finish()
    }

    /** Hands the address the browser ended on to the computer, which passes it to its waiting sign-in once. */
    suspend fun paste(address: String) {
        val page = (_state.value.stage as? Stage.Waiting)?.page ?: return
        val said = address.trim().ifEmpty { return }
        _state.update { it.copy(busy = true, refused = null) }
        try {
            val answer = session.change(PhoneRequest.`signInReturn`, listOf(returnArgument(page.id, said)))
            if (answer["status"].whole != 200) _state.update { it.copy(refused = PhoneGoogleWords.pasteRefused) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: PhoneError) {
            _state.update { it.copy(refused = error.message) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    /** Signs out: the computer forgets Google's sign-in and removes the connection. */
    suspend fun signOut() {
        val row = _state.value.row ?: return
        _state.update { it.copy(busy = true, problem = null) }
        try {
            take(session.change(PhoneRequest.`integrationRemove`, listOf(JsonPrimitive(row.id))))
        } catch (error: CancellationException) {
            throw error
        } catch (error: PhoneError) {
            _state.update { it.copy(problem = error.message) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    /** The computer's sign-in opened its page for its views. Only a sign-in this phone asked for shows it here. */
    private fun heard(page: PhoneSignInPage) {
        val asked = _state.value.stage as? Stage.Waiting
        if (asked == null || asked.page != null) return
        _state.update { it.copy(stage = Stage.Waiting(page, false)) }
        scope.launch {
            val started = withContext(listening) {
                PhoneSignInReturnListener.start(page.port) { path ->
                    handBack(page.id, path).also { if (it.status == 502) lost(page.id) }
                }
            }
            val waiting = _state.value.stage as? Stage.Waiting
            if (waiting?.page?.id != page.id) { started?.stop(); return@launch }
            listener = started
            _state.update { it.copy(stage = Stage.Waiting(page, started != null), showing = page.url) }
        }
    }

    /** Passes the browser's return to the computer and answers the page it said; one it cannot pass says why. */
    private suspend fun handBack(id: String, address: String): PhoneSignInAnswer = try {
        // The listener answers on its own thread, and the session is used from its scope's alone.
        val answer = scope.async { session.change(PhoneRequest.`signInReturn`, listOf(returnArgument(id, address))) }.await()
        PhoneSignInAnswer(answer["status"].whole ?: 502, answer["page"].text ?: "")
    } catch (error: CancellationException) {
        throw error
    } catch (error: PhoneError) {
        PhoneSignInAnswer(502, "<!doctype html><meta charset=utf-8>" + htmlParagraph(error.message))
    }

    private fun returnArgument(id: String, address: String) = PhoneJson.obj("id" to JsonPrimitive(id), "address" to JsonPrimitive(address))

    /** The return could not reach the computer: the address is asked for instead, as on the computers. */
    private fun lost(id: String) = _state.update {
        val waiting = it.stage as? Stage.Waiting
        if (waiting?.page?.id == id && waiting.caught) it.copy(stage = Stage.Waiting(waiting.page, false)) else it
    }

    /** The computer's sign-in stopped waiting, whatever ended it. */
    private fun ended(id: String) {
        if ((_state.value.stage as? Stage.Waiting)?.page?.id != id) return
        finish()
        scope.launch { refresh() }
    }

    /** The session ended: the return listener lets go of its port, which a later sign-in's listener opens again. */
    fun stop() = finish()

    private fun finish() {
        listener?.stop(); listener = null
        _state.update { it.copy(stage = Stage.Idle, showing = null) }
    }

    private fun take(view: JsonElement?) {
        val seen = PhoneGoogleView.of(view)
        _state.update { it.copy(row = seen.row, client = seen.client, read = true) }
    }

    companion object {
        /** How long the computer keeps checking after a check that finds a refusal. */
        val followUpWindowMs: Long = (PhoneGoogleWords.followUpWaits.sum() * 1000).toLong()
    }
}
