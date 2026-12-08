package com.getinfinitary.android.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.util.Log
import com.getinfinitary.android.BuildConfig
import com.getinfinitary.android.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

/** Where the phone stands with its computer, as the iPhone's reach words name it. */
enum class Reach { Reaching, Live, OutOfReach }

/**
 * The phone's one connection to its computer (docs/connection.md): a hello as a view, the reads a phone shows, the
 * pushes that keep them current and the changes it sends. It speaks the same contract as the iPhone's ReadOnlySession.
 */
class Session(private val context: Context, val mac: JoinedMac, private val sample: SampleHome? = null, private val onRemoved: () -> Unit) {
    /** Whether this is the made-up computer (docs/android-app.md, "The sample"): answered on this phone, never dialed. */
    val isSample: Boolean get() = sample != null
    private val watch = CardWatch()
    /** Told of each card the computer sent while the app is in the background (docs/android-app.md, "Card notifications"). */
    var onNews: (CardNews) -> Unit = {}
    /** Whether the computer's cards have been read on this connection, so a card a notification names is known to be there or gone. */
    var cardsRead by mutableStateOf(false); private set
    /** Whether the task board has been read on this connection, which the Home Screen widget waits on with the cards. */
    var boardRead by mutableStateOf(false); private set
    /** When the computer last sent anything (milliseconds), so the widget's facts are stamped with when they were true. */
    @Volatile var lastHeard = 0L; private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    // Built when first dialed: the sample never needs the phone's key or the network.
    private val transport by lazy { PinnedTransport(mac.pin, pairing = false) }
    @Volatile private var socket: WebSocket? = null
    /** The computer's addresses, the one that answered last first; a welcome refreshes it, and a dial tries Tailscale ones first. */
    private var routes: List<String> = mac.addresses
    /** Told when a welcome changed where the computer answers, so the kept record follows. */
    var onRoutes: (List<String>) -> Unit = {}
    private val numbering = Numbering()
    /** Every first read has answered since the last reload, so a replaying welcome needs none of them again. */
    private var primed = false
    private var helloSent = 0L
    private var shownSent = false
    /** The contract changes the computer's last welcome named. */
    private var homeChanges: Set<String> = emptySet()
    /** The computer took this phone off its list on this connection; nothing redials it. */
    @Volatile private var removedHere = false
    private var loop: Job? = null
    private var nextId = 0
    private val pending = mutableMapOf<Int, CompletableDeferred<Any?>>()
    private var boardSeq = -1.0

    var reach by mutableStateOf(Reach.Reaching); private set
    private var everLive = false
    /** Woken to end the wait between dials: the app came back to the front or the network changed. */
    private var wake = CompletableDeferred<Unit>()
    private var network: ConnectivityManager.NetworkCallback? = null
    /** The computer is back after a loss and the phone is still reading what it missed (docs/ios.md, "Reading and returning"). */
    var catchingUp by mutableStateOf(false); private set
    var access by mutableStateOf("read"); private set
    /** What the computer's welcome says it takes: notes on a card's body, and a press that carries the field's pictures and notes. */
    var home by mutableStateOf(HomeReads(cardNotes = false, choiceAttachments = false)); private set
    var computerName by mutableStateOf(mac.name); private set
    /** What the computer's welcome says its Settings pages and Devices take from this phone. */
    var features by mutableStateOf(HomeFeatures()); private set
    var onSignInPage: ((JSONObject) -> Unit)? = null
    var onSignInEnded: ((String) -> Unit)? = null
    /** Counts each push or event that changes what the computer's Settings pages say, so an open page reads again. */
    var settingsRevision by mutableIntStateOf(0); private set
    /** The computer's own update (`inf:home-update:*`), or null while this phone has not read it or the computer has none. */
    var homeUpdate by mutableStateOf<HomeUpdate?>(null); private set
    /** The computer's choice of how its crew animation groups the crew, `computer` or `project` (`inf:settings:crew-grouping:get`). */
    var crewGrouping by mutableStateOf("computer"); private set
    val cards = mutableStateListOf<JSONObject>()
    val tasks = mutableStateListOf<JSONObject>()
    val projects = mutableStateListOf<JSONObject>()
    val feed = mutableStateListOf<JSONObject>()
    /** Each card's thread as last read or pushed (`inf:cards:thread`), by card id. */
    val threads = mutableStateMapOf<String, List<JSONObject>>()
    /** Whether the first mate is in a turn (`firstmate_state`), which is what a card of its own is worked on by. */
    var firstmateBusy by mutableStateOf(false); private set
    /** How many times each card's thread was pushed: a read that began before a push is older than it and is dropped. */
    private val threadPushes = ThreadPushes()
    private val sides = mutableMapOf<String, CardSide>()
    /** What each card remembers of its thread (CardSide); kept here so a card swiped away from keeps what it had seen. */
    fun side(cardId: String): CardSide = sides.getOrPut(cardId) { CardSide() }

    val canChange: Boolean get() = reach == Reach.Live && access == "full"

    val stack: List<JSONObject> get() = openStack(cards)

    fun start() {
        loop?.cancel()
        if (sample != null) {
            reach = Reach.Live
            transmit(hello().toString())
            return
        }
        watchNetwork()
        loop = scope.launch {
            var wait = 500L
            while (true) {
                failPending()
                access = "read"; firstmateBusy = false
                reach = if (reach == Reach.Live) Reach.Reaching else reach
                val dialed = dial(PhoneAddresses.preferred(routes))
                val welcomed = dialed != null && serve(dialed)
                if (removedHere) return@launch
                failPending()
                // A connection that was in reach is redialed after a short pause and still reads Reaching; one that never was backs off.
                wait = redialWait(welcomed, wait)
                reach = if (welcomed) Reach.Reaching else Reach.OutOfReach
                wake = CompletableDeferred()
                withTimeoutOrNull(wait) { wake.await() }
            }
        }
    }

    fun stop() {
        loop?.cancel(); loop = null
        network?.let { runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }; network = null
        socket?.close(1000, null); socket = null
        failPending()
    }

    /**
     * The app came back to the front, or the network changed: out of reach, dial now; in reach, the kept connection must
     * answer a small read in [LOOK_MS] or it is cut and redialed, since a dead path may not have said so (`reopenAnswer` on the iPhone).
     */
    fun look() {
        if (sample != null) return
        if (reach != Reach.Live) { wake.complete(Unit); return }
        val kept = socket ?: return
        scope.launch {
            val answered = try {
                withTimeout(LOOK_MS) { ask(PhoneRequest.ConversationState) }; true
            } catch (_: TimeoutCancellationException) { false } catch (_: PhoneError) { true }
            if (!answered && socket === kept) kept.cancel()
        }
    }

    /**
     * Android tells the app when its default network changes - Wi-Fi to mobile data, a VPN such as Tailscale coming up or
     * going - and when it is lost. Either may leave a kept connection on a path that no longer carries it, so the phone
     * looks at once instead of waiting for the pings to find it.
     */
    private fun watchNetwork() {
        if (network != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var current: Network? = null
            override fun onAvailable(network: Network) {
                val changed = current != null && current != network
                current = network
                scope.launch { if (changed || reach != Reach.Live) look() }
            }
            override fun onLost(network: Network) {
                if (current == network) current = null
                scope.launch { look() }
            }
        }
        if (runCatching { context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(callback) }.isSuccess) network = callback
    }

    /** What a request waiting on the connection reads when it ends: the answer may have been made, so a change says so. */
    private fun failPending() {
        pending.values.forEach { it.completeExceptionally(PhoneError(R.string.phoneJoinUnconfirmed)) }
        pending.clear()
    }

    /**
     * One dial to the computer: each of its addresses in the order the phone prefers them, each started [DIAL_STAGGER_MS]
     * after the one before or as soon as that one fails, so an address that never answers does not hide one that does. The
     * first to open wins and the others are cut; null when none opened within [DIAL_LIMIT_MS].
     */
    private suspend fun dial(addresses: List<String>): Dialed? = coroutineScope {
        val winner = CompletableDeferred<Dialed?>()
        val tried = java.util.Collections.synchronizedList(mutableListOf<Dialed>())
        val starting = launch(Dispatchers.IO) {
            for (address in addresses) {
                if (winner.isCompleted) break
                val request = runCatching { Request.Builder().url(transport.url(address, PinnedTransport.CONNECTION_PATH, websocket = true)).build() }
                    .getOrNull() ?: continue
                val attempt = Dialed(address, winner)
                tried += attempt
                attempt.socket = transport.client.newWebSocket(request, attempt)
                withTimeoutOrNull(DIAL_STAGGER_MS) { attempt.ended.await() }
            }
            tried.toList().forEach { it.ended.await() }
            winner.complete(null)
        }
        val won = withTimeoutOrNull(DIAL_LIMIT_MS) { winner.await() }
        starting.cancel()
        winner.complete(null)
        tried.toList().filter { it !== won }.forEach { it.socket?.cancel() }
        won
    }

    /**
     * Greets an opened connection and hears it until it ends; true when the computer welcomed this phone on it. A computer
     * that opens but sends no welcome within [WELCOME_LIMIT_MS] is cut (`HOME_WELCOME_TIMEOUT_MS`).
     */
    private suspend fun serve(dialed: Dialed): Boolean {
        val opened = dialed.socket ?: return false
        socket = opened
        helloSent = System.currentTimeMillis()
        shownSent = false
        if (!opened.send(hello().toString())) { opened.cancel(); return false }
        if (withTimeoutOrNull(WELCOME_LIMIT_MS) { dialed.welcomed.await() } == null) opened.cancel()
        val code = dialed.ended.await()
        if (socket === opened) socket = null
        // The computer took this phone off its list (`unpaired`): this computer alone is forgotten.
        if (code == UNPAIRED_CLOSE && !leaving && !removedHere) { removedHere = true; onRemoved() }
        return dialed.welcomed.isCompleted
    }

    /** One address's connection attempt; once it wins the dial, its frames are this phone's to hear. */
    private inner class Dialed(val address: String, private val winner: CompletableDeferred<Dialed?>) : WebSocketListener() {
        @Volatile var socket: WebSocket? = null
        /** The close code the computer gave, or null when the connection failed without one. */
        val ended = CompletableDeferred<Int?>()
        val welcomed = CompletableDeferred<Unit>()
        private val parts = FrameParts()

        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket = webSocket
            if (!winner.complete(this)) webSocket.cancel()
        }
        override fun onMessage(webSocket: WebSocket, text: String) {
            // A frame past one message arrives as a `parts` header then its pieces (src/core/connection/frameParts.ts).
            val whole = runCatching { parts.read(text) }.getOrElse { webSocket.close(4400, null); return } ?: return
            val frame = runCatching { JSONObject(whole) }.getOrElse { webSocket.close(4400, null); return }
            scope.launch { if (socket === webSocket && this@Session.socket === webSocket) hear(frame, this@Dialed) }
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
            ended.complete(code)
        }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { ended.complete(null) }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { ended.complete(code) }
    }

    /** One frame to the computer: the socket's, or the sample's answers, heard in order on the next turn of the main loop. */
    private fun transmit(text: String): Boolean {
        if (sample == null) return socket?.send(text) ?: false
        scope.launch { sample.hear(text).forEach { hear(it, null) } }
        return true
    }

    private fun hello() = JSONObject()
        .put("t", "hello").put("protocolVersion", PhoneContract.VERSION).put("as", "view").put("viewFloor", PhoneContract.VIEW_FLOOR)
        // The computer's list of systems has no Android, so this phone says it is the one phone system it knows.
        .put("system", "ios").put("spellings", JSONArray(listOf("inf"))).put("changes", JSONArray(HELLO_CHANGES))
        .put("appVersion", context.packageManager.getPackageInfo(context.packageName, 0).versionName)
        .apply { numbering.cursor()?.let { put("cursor", it) } }

    private suspend fun hear(frame: JSONObject, from: Dialed?) {
        lastHeard = System.currentTimeMillis()
        when (frame.optString("t")) {
            "welcome" -> {
                val catchUp = if (sample != null) Numbering.CatchUp.Reload else numbering.welcome(frame) ?: run { socket?.cancel(); return }
                access = if (frame.optString("access") == "full") "full" else "read"
                home = homeReads(frame)
                // Each connection's first board read leaves the closed rows out again, as the iPhone's welcome does.
                closedRowsWanted = false
                features = HomeFeatures.of(frame)
                homeChanges = frame.changeNames()
                if (!features.groupsCrew) crewGrouping = "computer"
                if (!features.updates) homeUpdate = null
                frame.optString("name").takeIf { it.isNotEmpty() }?.let { computerName = it }
                // The welcome names where the computer answers now; the phone keeps them, the address that answered first.
                if (from != null) frame.optJSONArray("addresses")?.let { offered ->
                    val next = refreshedRoutes(from.address, (0 until offered.length()).map { offered.optString(it) }, routes)
                    if (next != routes) { routes = next; onRoutes(next) }
                }
                from?.welcomed?.complete(Unit)
                // A debug build says how each welcome caught up, which an emulator check reads from the device log.
                if (BuildConfig.DEBUG) Log.i(LOG_TAG, "welcome at ${from?.address ?: "sample"}: ${catchUp.name.lowercase()} to ${numbering.welcomeSeq}")
                // A return after the computer was in reach shows what it held until the catch-up lands.
                catchingUp = everLive
                everLive = true
                reach = Reach.Live
                if (catchUp == Numbering.CatchUp.Replay && primed) {
                    // The pushes it missed follow, in order: the phone reads nothing again (docs/connection.md, "Catching up").
                    if (numbering.caughtUp) caughtUp()
                } else {
                    primed = false
                    scope.launch {
                        val all = readAll()
                        if (all) primed = true
                        caughtUp()
                    }
                }
            }
            "result" -> {
                val waiter = pending.remove(frame.optInt("id", -1)) ?: return
                if (frame.optBoolean("ok")) waiter.complete(frame.opt("value"))
                else waiter.completeExceptionally(PhoneError(R.string.phoneSessionChangeFailed, frame.optString("error")))
            }
            "push" -> {
                // A push that skips a number was lost on the way: the phone reconnects and reads everything again.
                if (sample == null && !numbering.push(frame.optLong("seq", -1))) { socket?.cancel(); return }
                push(frame.optString("channel"), frame.opt("payload"))
                if (catchingUp && primed && numbering.caughtUp) caughtUp()
            }
            "unpaired" -> if (!leaving && !removedHere) { removedHere = true; socket?.close(1000, null); onRemoved() }
        }
    }

    /**
     * A read that events make stale, asked once however many events came: while a catch-up replays, after it lands, and
     * otherwise once the read already out has answered, so a replay of many events costs one read, not one each.
     */
    private inner class Reread(private val read: suspend () -> Unit) {
        private var stale = false
        private var reading = false

        fun mark() { stale = true; ask() }

        fun ask() {
            if (!stale || reading || catchingUp) return
            stale = false; reading = true
            scope.launch {
                try { runCatching { read() } } finally { reading = false; ask() }
            }
        }
    }

    private val lastTurnReread = Reread { readLastTurn() }
    private val feedReread = Reread { setFeed(invoke(PhoneContract.FEED, JSONArray()) as JSONArray) }

    /** The catch-up has landed: the screens stop saying so, and a computer that asks hears how long it took to show. */
    private fun caughtUp() {
        catchingUp = false
        lastTurnReread.ask(); feedReread.ask()
        if (shownSent || sample != null || PhoneContract.CATCH_UP_SHOWN !in homeChanges) return
        shownSent = true
        socket?.send(JSONObject().put("t", "shown").put("ms", (System.currentTimeMillis() - helloSent).coerceAtLeast(0)).toString())
    }

    private fun push(channel: String, payload: Any?) {
        when (channel) {
            "inf:cards" -> (payload as? JSONArray)?.let(::setCards)
            "inf:tasks" -> (payload as? JSONObject)?.let(::setBoard)
            "inf:tasks:delta" -> (payload as? JSONObject)?.let(::applyDelta)
            "inf:cards:thread" -> (payload as? JSONObject)?.let(::setThread)
            in SettingsPages.PUSHES -> settingsRevision++
            // A sign-in the computer began for this phone opens its page here; its end says it stopped waiting.
            "inf:app:sign-in-page" -> (payload as? JSONObject)?.let { onSignInPage?.invoke(it) }
            "inf:app:sign-in-ended" -> (payload as? JSONObject)?.optString("id")?.let { onSignInEnded?.invoke(it) }
            "inf:event" -> {
                val type = (payload as? JSONObject)?.optString("type")
                if (type in SettingsPages.EVENTS) settingsRevision++
                (payload as? JSONObject)?.takeIf { type == "firstmate_state" && it.has("busy") }?.let { firstmateBusy = it.optBoolean("busy") }
                // The last turn changes when the captain's words land, when the first mate replies and when its turn starts or ends.
                if (type in LAST_TURN_EVENTS) lastTurnReread.mark()
                feedReread.mark()
            }
        }
    }

    private fun setThread(thread: JSONObject) {
        val id = thread.optString("cardId").ifEmpty { return }
        threadPushes.pushed(id)
        threads[id] = thread.optJSONArray("messages")?.objects() ?: emptyList()
    }

    /** The conversation's last turn as the computer keeps it (`inf:conversation:last-turn`): the captain's words and the reply. */
    var lastTurn by mutableStateOf<LastTurn?>(null); private set

    suspend fun readLastTurn() {
        lastTurn = LastTurn.of(ask(PhoneRequest.LastTurn) as? JSONObject)
    }

    /**
     * Words, and any photos, to the first mate (`inf:converse`). Plain words go as a string, which a phone that only reads
     * may still send (`READ_ONLY_ASKS`); with photos it is a change. Sent once: a lost answer reads as unconfirmed.
     */
    suspend fun converse(words: String, photos: List<JSONObject>) {
        if (photos.isEmpty()) {
            if (reach != Reach.Live) throw PhoneError(R.string.phoneJoinUnavailable)
            try { invoke(PhoneRequest.Converse.channel, JSONArray().put(words)) } catch (_: TimeoutCancellationException) { throw PhoneError(R.string.phoneJoinUnconfirmed) }
        } else {
            ask(PhoneRequest.Converse, JSONArray().put(JSONObject().put("text", words).put("images", JSONArray(photos))))
        }
        runCatching { readLastTurn() }
    }

    /** Reads a card's thread once; a push that arrives while the read is out is newer than it and stays. */
    suspend fun readThread(id: String) {
        val began = threadPushes.beginRead(id)
        val thread = ask(PhoneCardRequest.Thread, JSONArray().put(id)) as? JSONObject ?: return
        if (threadPushes.readIsCurrent(id, began)) threads[id] = thread.optJSONArray("messages")?.objects() ?: emptyList()
    }

    /** Reads the computer's own update, which the Settings row names. Past the read-only gate, so a phone that only reads still sees it. */
    suspend fun readHomeUpdate() {
        if (!features.updates) return
        (ask(PhoneRequest.HomeUpdate) as? JSONObject)?.let { homeUpdate = HomeUpdate.of(it) }
    }

    /** Starts the offered update (`inf:home-update:install`); the computer answers where it stands. */
    suspend fun installHomeUpdate() {
        (ask(PhoneRequest.HomeUpdateInstall) as? JSONObject)?.let { homeUpdate = HomeUpdate.of(it) }
    }

    /** Lets the update go while it waits on running work (`inf:home-update:later`). */
    suspend fun laterHomeUpdate() {
        (ask(PhoneRequest.HomeUpdateLater) as? JSONObject)?.let { homeUpdate = HomeUpdate.of(it) }
    }

    /** How the computer groups its crew animation, read when it takes the choice. */
    suspend fun readCrewGrouping() {
        if (!features.groupsCrew) return
        (ask(PhoneRequest.CrewGrouping) as? JSONObject)?.optString("grouping")?.takeIf { it.isNotEmpty() }?.let { crewGrouping = it }
    }

    suspend fun setCrewGrouping(grouping: String) {
        val answer = ask(PhoneRequest.CrewGroupingSet, JSONArray().put(JSONObject().put("grouping", grouping))) as? JSONObject
        crewGrouping = answer?.optString("grouping")?.takeIf { it.isNotEmpty() } ?: grouping
    }

    /** The person's own color themes as the computer worked them out; empty when it does not. */
    suspend fun readOwnThemes(): List<com.getinfinitary.android.ui.OwnTheme>? {
        if (!features.ownThemes) return null
        val answer = ask(PhoneRequest.OwnThemes) as? JSONObject ?: return null
        return answer.optJSONArray("themes")?.objects()?.mapNotNull(com.getinfinitary.android.ui.OwnTheme::of)
    }

    /** The reads a reload asks first, the board last (`initialReads` on the iPhone); true when every one answered. */
    private suspend fun readAll(): Boolean = listOf(
        runCatching { setCards(invoke(PhoneContract.CARDS, JSONArray()) as JSONArray) },
        runCatching { firstmateBusy = (ask(PhoneRequest.ConversationState) as? JSONObject)?.optBoolean("busy") ?: false },
        runCatching { readLastTurn() },
        runCatching { setFeed(invoke(PhoneContract.FEED, JSONArray()) as JSONArray) },
        runCatching { setBoard(ask(PhoneRequest.Board, boardArgs()) as JSONObject) },
    ).all { it.isSuccess }

    private fun setCards(list: JSONArray) {
        val all = list.objects()
        cards.clear(); cards.addAll(all)
        cardsRead = true
        val news = watch.observe(all)
        if (news.notices.isEmpty() && news.gone.isEmpty()) return
        // A reply names what its author answered, which is in the card's thread rather than in the cards list.
        scope.launch {
            val told = news.notices.map { notice ->
                if (notice.kind != NoticeKind.Reply) notice
                else runCatching { notice.withAnswer((ask(PhoneCardRequest.Thread, JSONArray().put(notice.cardId)) as JSONObject).getJSONArray("messages").objects()) }.getOrDefault(notice)
            }
            onNews(CardNews(told, news.gone))
        }
    }

    private fun setFeed(list: JSONArray) {
        feed.clear(); feed.addAll(list.objects().withIndex().sortedWith(compareByDescending<IndexedValue<JSONObject>> { it.value.optDouble("at") }.thenByDescending { it.index }).map { it.value })
    }

    /**
     * The Done rows the first board read left out, by project (`closedLeftOut`, docs/task-retention.md, "A view's first
     * board read"); Tasks counts them under Done until the whole board is read. Null once the board holds every row.
     */
    var closedLeftOut by mutableStateOf<JSONObject?>(null); private set
    /** Tasks asked for the closed rows (Done opened, a search): every later board read is whole. */
    private var closedRowsWanted = false

    private fun boardArgs(): JSONArray = if (closedRowsWanted) JSONArray() else JSONArray().put(JSONObject().put("closed", false))

    /** Reads the whole board once, closed rows included, when the first read left some out (`readClosedRows` on the iPhone). */
    fun readClosedRows() {
        if (closedRowsWanted) return
        closedRowsWanted = true
        if (closedLeftOut == null || socket == null) return
        scope.launch { runCatching { setBoard(ask(PhoneRequest.Board, boardArgs()) as JSONObject) } }
    }

    private fun setBoard(board: JSONObject) {
        boardSeq = board.optDouble("seq", -1.0)
        boardRead = true
        closedLeftOut = board.optJSONObject("closedLeftOut")
        tasks.clear(); tasks.addAll(board.optJSONArray("tasks")?.objects() ?: emptyList())
        projects.clear(); projects.addAll(board.optJSONArray("projects")?.objects() ?: emptyList())
    }

    private fun applyDelta(delta: JSONObject) {
        if (delta.optDouble("baseSeq") != boardSeq) {
            scope.launch { runCatching { setBoard(ask(PhoneRequest.Board, boardArgs()) as JSONObject) } }
            return
        }
        boardSeq = delta.optDouble("seq")
        val removed = delta.optJSONArray("removed")?.let { array -> (0 until array.length()).map { array.getString(it) }.toSet() } ?: emptySet()
        val upserts = delta.optJSONArray("upserts")?.objects() ?: emptyList()
        val byId = tasks.associateBy { it.optString("id") }.toMutableMap()
        removed.forEach(byId::remove)
        upserts.forEach { byId[it.optString("id")] = it }
        // The Mac's board order, which the task list's ties fall back on: oldest first, then by id.
        tasks.clear(); tasks.addAll(byId.values.sortedWith(compareBy<JSONObject> { it.optDouble("createdAt", 0.0) }.thenBy { it.optString("id") }))
        // A row the delta brings or takes off is no longer one the first read left out (the Mac's `applyTaskBoardDelta`).
        closedLeftOut = closedLeftOut?.let { left -> leftOutLess(left, removed + upserts.map { it.optString("id") }) }
        delta.optJSONArray("projects")?.let { projects.clear(); projects.addAll(it.objects()) }
    }

    /**
     * One request on the connection; the computer's answer, or a refusal naming why. The waiting requests and their
     * numbers belong to the main thread, where frames are read, so a caller on another thread is moved there.
     */
    suspend fun invoke(channel: String, args: JSONArray, waits: Boolean = true): Any? = withContext(Dispatchers.Main.immediate) {
        if (sample == null && socket == null) throw PhoneError(R.string.phoneJoinUnavailable)
        val id = ++nextId
        val waiter = CompletableDeferred<Any?>()
        pending[id] = waiter
        // A frame the closed socket refused never left, so this fails now, as unsent, instead of waiting out the read.
        if (!transmit(JSONObject().put("t", "invoke").put("id", id).put("channel", channel).put("args", args).toString())) {
            pending.remove(id)
            throw PhoneError(R.string.phoneJoinUnavailable)
        }
        // A browser sign-in waits for the person, so it is answered whenever it ends and never timed out.
        try { if (waits) withTimeout(30_000) { waiter.await() } else waiter.await() } finally { pending.remove(id) }
    }

    /** A request the contract names: a change when the contract says it changes something on the computer, else a read. */
    suspend fun ask(request: PhoneRequest, args: JSONArray = JSONArray(), waits: Boolean = true): Any? =
        if (request.changes) change(request.channel, args, waits) else invoke(request.channel, args, waits)

    /** A request about a card, sent as [ask] sends one. */
    suspend fun ask(request: PhoneCardRequest, args: JSONArray = JSONArray()): Any? =
        if (request.changes) change(request.channel, args) else invoke(request.channel, args)

    /** A change: refused here while the computer is out of reach or lets this phone only read. */
    suspend fun change(channel: String, args: JSONArray, waits: Boolean = true): Any? = withContext(Dispatchers.Main.immediate) {
        changeRefusal(reach, access)?.let { throw PhoneError(it) }
        // Sent once and never again: an answer lost after the frame left reads as unconfirmed, and nothing retries it.
        val answer = try { invoke(channel, args, waits) } catch (_: TimeoutCancellationException) { throw PhoneError(R.string.phoneJoinUnconfirmed) }
        if (answer is JSONObject && answer.has("ok") && !answer.optBoolean("ok")) {
            throw PhoneError(R.string.phoneSessionChangeFailed, answer.optString("text").ifEmpty { null })
        }
        answer
    }

    /** Leave: the computer takes this phone off its list, and the phone forgets it. */
    // The computer answers a leave as it answers a removal, so the person's own leave must not read as one.
    @Volatile private var leaving = false

    fun leave() {
        leaving = true
        // The sample has no computer to tell.
        if (sample == null) socket?.send(JSONObject().put("t", "leave").toString())
    }

    companion object {
        /** How long a kept connection has to answer a small read when the app returns or the network changes. */
        const val LOOK_MS = 5_000L
        const val LOG_TAG = "Infinitary"
        /** The close the computer gives a phone it took off its list (`unpaired`, docs/connection.md "Closing"). */
        const val UNPAIRED_CLOSE = 4401
        /** The first mate's events after which its last turn reads differently (src/shared/events.ts). */
        val LAST_TURN_EVENTS = setOf("user_turn", "firstmate_reply", "firstmate_state", "turn_end")
        /** How long one address has before the next is tried beside it. */
        const val DIAL_STAGGER_MS = 1_500L
        /** A dial's whole round: the pinned TLS dial and the upgrade (`HOME_DIAL_TIMEOUT_MS`, twice over for a later address). */
        const val DIAL_LIMIT_MS = 20_000L
        /** `HOME_WELCOME_TIMEOUT_MS`: how long an opened connection has to say welcome. */
        const val WELCOME_LIMIT_MS = 10_000L
        val deviceName: String get() = (Build.MODEL ?: "Android").trim().take(64).ifEmpty { "Android" }
    }
}

/** The pause before dialing again: a connection that was in reach tries again soon, one that never was waits 1, 2, 4 s and so on up to 15. */
fun redialWait(afterWelcome: Boolean, last: Long): Long = if (afterWelcome) 1_000L else (last * 2).coerceAtMost(15_000L)

/** Home's cards: open, not waiting on the crew, not minimized on the computer (the iPhone's `openStack`). */
fun openStack(cards: List<JSONObject>): List<JSONObject> =
    cards.filter { (it.isNull("awaiting") || !it.isNull("sentBackAt")) && !it.optBoolean("minimized") && it.isNull("ending") }

/** The catalog word a change is refused with while the computer is out of reach or lets this phone only read; null when it may go. */
fun changeRefusal(reach: Reach, access: String): Int? = when {
    reach != Reach.Live -> R.string.phoneJoinUnavailable
    access != "full" -> R.string.phoneSessionUpdatePhone
    else -> null
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** The contract changes a welcome names, in `changes` and `laterChanges` read as one list. */
fun JSONObject.changeNames(): Set<String> = listOf("changes", "laterChanges").flatMap { field ->
    optJSONArray(field)?.let { list -> (0 until list.length()).map { list.optString(it) } } ?: emptyList()
}.toSet()

/** The left-out record less the rows named, with a project whose rows are all gone dropped. */
internal fun leftOutLess(left: JSONObject, gone: Collection<String>): JSONObject {
    val done = left.optJSONObject("done") ?: return left
    val kept = JSONObject()
    for (project in done.keys()) {
        val ids = done.optJSONArray(project)?.let { array -> (0 until array.length()).map { array.optString(it) } } ?: continue
        val still = ids.filter { it !in gone }
        if (still.isNotEmpty()) kept.put(project, JSONArray(still))
    }
    return JSONObject().put("done", kept)
}
