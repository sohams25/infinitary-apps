package com.getinfinitary.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.ui.geometry.Rect
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.getinfinitary.kit.PhoneCard
import com.getinfinitary.kit.PhoneCardAssets
import com.getinfinitary.kit.PhoneCardClaims
import com.getinfinitary.kit.PhoneCardPlace
import com.getinfinitary.kit.PhoneCardWatchdog
import com.getinfinitary.kit.PhoneDraftSync
import com.getinfinitary.kit.PhoneError
import com.getinfinitary.kit.PhoneJson
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.bool
import com.getinfinitary.kit.get
import com.getinfinitary.kit.isNull
import com.getinfinitary.kit.list
import com.getinfinitary.kit.numeric
import com.getinfinitary.kit.text
import com.getinfinitary.kit.whole
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.Collections
import java.util.WeakHashMap

/**
 * One card's body: the generated card runtime (`CardHost.generated.js`) in a sandboxed Android System WebView, the
 * iPhone's `CardWebView` on Android. The trusted page is the app's own; the card's HTML runs only inside its opaque
 * frame, which can reach neither this host nor the network. The page reaches native code through one message listener
 * that answers only the app's own origin and only its main frame. The card's pictures, fonts, recordings and data files
 * come from `assets`, the card's closed namespace read through the pinned connection, never from an arbitrary URL or path.
 *
 * With `covering`, the view is the cover of one of the body's parts, such as the architecture map (the iPhone's Card
 * diagram cover, INF-3881): the same body again, with no choices or draft, its part opened at `covering` and its frame
 * filling the view. With `strip`, it is a merge card's fact strip (INF-1524): a card of its own that draws only the facts
 * the body's page split off, read-only and answering nothing.
 *
 * A native watchdog looks every two seconds while a card's own body is on screen and in front, and tells `Events.stalled`
 * once the body stops answering, so its card can drop the view and offer Retry with its native choices kept.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class CardBody(
    context: Context,
    private val card: PhoneCard,
    private val dark: Boolean,
    /** A built-in theme's id, an own theme's tokens, or null for the plain look (`colorTheme` on the card page). */
    private val colorTheme: JsonElement,
    private var fill: JsonElement,
    private val events: Events,
    private val scope: CoroutineScope,
    private val assets: PhoneCardAssets,
    private val covering: PhoneCardPlace? = null,
    private val strip: Boolean = false,
    private val live: Live? = null,
) : WebView(context) {
    /** What the body tells the card around it. A fact strip draws only, so what answers, drafts and presses mean is left to its card. */
    interface Events {
        fun drawn(height: Int)
        fun answers(reading: JsonElement) {}
        fun draft(text: String) {}
        fun link(uri: Uri)
        fun notice(words: String) {}
        /** A picture, diagram, recording or proof log the captain pressed, as the page described it. */
        fun present(presentation: JsonElement) {}
        /** A sound clip the captain pressed Listen on, a minted clip's name this card's body names. */
        fun sound(clip: JsonElement) {}
        /** In a card, a part pressed to open live in its cover, where it stands; in a cover, where its part stands now. */
        fun expand(place: PhoneCardPlace) {}
        /** A choice the body's own button made; answers the computer's result, or throws its refusal. */
        suspend fun action(id: String, value: JsonElement): JsonElement = throw PhoneError.Refused(PhoneMessages.`phoneCardWebFooterOnly`())
        /** The body stopped answering and was closed. */
        fun stalled() {}
        /** The page split a merge card's fact strip off the body: its markup, or null when the card takes none. */
        fun facts(markup: String?) {}
        /** The body's own Enter on a question moved to another one. */
        fun questioned(step: Step) {}
        /** The captain picked a part of the body, or selected words, to note; `box` is where it sits in the body's own units. */
        fun annotate(note: JsonElement, box: NoteBox) {}
        /** A pick the body made while it was not asked to, so the card tells it how the notes stand again. */
        fun annotationIdle() {}
        /** The body left Point at on its own, as the Mac's does. */
        fun pointExit() {}
        /** The body's text box that holds the focus, in dp inside this view, or null once none does (INF-3468). */
        fun typing(box: Rect?) {}
    }

    /** The reads a crewmate card's body may subscribe to (`docs/ui-plugins.md`, "A card's reads"), and what it hears of the computer. */
    interface Live {
        suspend fun ask(channel: String, args: List<JsonElement>): JsonElement
        /** Hears each push and reload until the returned function runs. */
        fun hear(push: (String, JsonElement) -> Unit, resync: () -> Unit): () -> Unit
    }

    /** Where a step through the body's questions went, in the body's CSS pixels: the question it marked, past the last, or nowhere. */
    sealed interface Step {
        data class Moved(val top: Double, val height: Double) : Step
        data object End : Step
        data object None : Step
    }

    /** Where a picked part or the selected words sit in the body, in CSS pixels, which are dp in the body's view. */
    data class NoteBox(val top: Float, val bottom: Float, val left: Float, val right: Float)

    /** Where a note's part sits in the body, or why it cannot show. */
    sealed interface NoteReveal {
        data class Revealed(val top: Float, val height: Float) : NoteReveal
        data object Missing : NoteReveal
        data object Unavailable : NoteReveal
    }

    private val main = Handler(Looper.getMainLooper())
    /** The asks that wait on the page's own answer, by the token the page sends back. */
    private val waiting = mutableMapOf<Int, CompletableDeferred<JsonElement>>()
    private var nextToken = 0
    private val pages = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context)).build()
    private var closed = false
    /** The asset and data reads in flight, which closing the body stops. */
    private val loading = SupervisorJob()
    private val reads = CoroutineScope(loading + Dispatchers.Main)
    private var mounted = false
    private var ready = false
    private val watch = PhoneCardWatchdog()
    /** Whether the card is the one in front, which the host sets: a card beside it is not stuck for being paused. */
    var front = true
    private var granted: JsonObject = liveReads()
    private var stopHearing: (() -> Unit)? = null
    private val looking = object : Runnable {
        override fun run() {
            if (closed) return
            look()
            main.postDelayed(this, PhoneCardWatchdog.LOOK_MS)
        }
    }

    /** The card takes notes, so the selection's menu offers Annotate beside Copy. */
    var annotates = false
    /** The selection's menu whose Annotate the page is reading. */
    private var annotating: ActionMode? = null

    /** Where the body's own sideways controls sit, which a swipe starting there leaves to the body (`claimedAt`). */
    @Volatile private var claims = PhoneCardClaims.none

    init {
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.domStorageEnabled = false
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.setGeolocationEnabled(false)
        settings.mediaPlaybackRequiresUserGesture = true
        // The page sizes its text from textScale alone; WebView would otherwise multiply it by the font scale again.
        settings.textZoom = 100
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        // The card's own scroller is the only one: the view is always as tall as its body, or a cover's frame fills it.
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        webViewClient = Client()
        check(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) { "This System WebView cannot host a card" }
        WebViewCompat.addWebMessageListener(this, BRIDGE, setOf(ORIGIN)) { _, message, _, isMainFrame, reply ->
            // The opaque frame never reaches native code, even if a WebView gave it the listener.
            if (isMainFrame) receive(message, reply)
        }
        if (covering == null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            // The card's frame has an opaque origin, so the script and its listener go to every origin; the page's own
            // main frame also holds the listener and is ignored. A report is only rectangles, which `read` checks.
            WebViewCompat.addWebMessageListener(this, CLAIMS, setOf("*")) { _, message, _, isMainFrame, _ ->
                if (!isMainFrame) message.data?.let(PhoneCardClaims::read)?.let { claims = it }
            }
            WebViewCompat.addDocumentStartJavaScript(this, CLAIMS_SCRIPT, setOf("*"))
            seen += this
            // The focused text box's rectangle comes the same way; it only moves the card's scroller (`typing`).
            WebViewCompat.addWebMessageListener(this, FOCUS_BRIDGE, setOf("*")) { _, message, _, isMainFrame, _ ->
                if (!isMainFrame) events.typing(box(message.data))
            }
            WebViewCompat.addDocumentStartJavaScript(this, FOCUS_SCRIPT, setOf("*"))
        }
        loadDataWithBaseURL("$ORIGIN/card/", page(dark), "text/html", "utf-8", null)
        // Only a card's own body is watched: a fact strip or a cover has no Retry of its own to fall back on.
        if (!strip && covering == null) main.postDelayed(looking, PhoneCardWatchdog.LOOK_MS)
    }

    /** The focused box's left, top, width and height in dp, or none. */
    private fun box(reported: String?): Rect? {
        val parts = reported?.let { runCatching { PhoneJson.parse(it).list.mapNotNull { part -> part.numeric } }.getOrNull() }
        if (parts == null || parts.size != 4 || parts.any { !it.isFinite() }) return null
        return Rect(parts[0].toFloat(), parts[1].toFloat(), (parts[0] + parts[2]).toFloat(), (parts[1] + parts[3]).toFloat())
    }

    fun close() {
        if (closed) return
        closed = true
        seen -= this
        loading.cancel()
        stopHearing?.invoke(); stopHearing = null
        // An ask still waiting hears no answer, as its doc says, rather than its caller being cancelled.
        waiting.values.forEach { it.complete(JsonNull) }
        main.removeCallbacksAndMessages(null)
        stopLoading()
        destroy()
    }

    /** Only a body on screen, loaded and in front can stall: a page behind another or in the background is paused, not stuck. */
    private fun look() {
        val shown = front && isShown && windowVisibility == View.VISIBLE && progress == 100
        when (val look = watch.look(shown)) {
            PhoneCardWatchdog.Look.Wait -> {}
            PhoneCardWatchdog.Look.Stalled -> { close(); events.stalled() }
            is PhoneCardWatchdog.Look.Ping -> evaluateJavascript("window.phoneCard?.ping(${look.seq})") { if (!closed) watch.pageAnswered(look.seq) }
        }
    }

    /**
     * Runs a call the page answers with a promise, such as `window.phoneCard.collect()`, and waits up to `wait` for what it
     * resolved; null when it rejects or never answers. The wait is native, since the page's own timer stops with its process.
     */
    internal suspend fun asked(call: String, wait: Long = ASK_MS): JsonElement? {
        val token = ++nextToken
        val answer = CompletableDeferred<JsonElement>()
        waiting[token] = answer
        evaluateJavascript(
            "$call.then(function(v){return window.webkit.messageHandlers.cardHost.postMessage({type:'answered',token:$token,value:v})}," +
                "function(){return window.webkit.messageHandlers.cardHost.postMessage({type:'answered',token:$token})})", null,
        )
        return try { withTimeoutOrNull(wait) { answer.await() }?.takeUnless { it is JsonNull } } finally { waiting.remove(token) }
    }

    /** Lets the card's draft go of this body; set by whoever attached it. */
    var detach: (() -> Unit)? = null

    /**
     * Puts another screen's answers in the body: true once the body is ready and took them. Before then the body starts
     * with them, merged by name into the fill it mounts with, and false asks the draft to keep them for the next body too.
     */
    fun fill(answers: JsonElement): Boolean {
        if (closed || card.isPast) return false
        if (!ready) fill = JsonArray(PhoneDraftSync.withDraftAnswers(fill.list, answers.list))
        if (!mounted) return false
        // Before it is ready the page takes the whole fill, the mount's answers with every one that arrived since.
        evaluateJavascript("window.phoneCard?.fill(${PhoneJson.write(if (ready) answers else fill)})", null)
        return ready
    }

    /** Tells the body how the notes stand, which it lights: Point at, every queued note and the one being written. It never hears a comment. */
    fun annotate(mode: Boolean, queued: List<JsonElement>, current: JsonElement?, clearsSelection: Boolean = false) {
        if (closed || !ready) return
        val state = mutableMapOf<String, JsonElement>("mode" to JsonPrimitive(mode), "queued" to JsonArray(queued))
        if (clearsSelection) state["clear"] = JsonPrimitive(true)
        current?.let { state["current"] = it }
        evaluateJavascript("window.phoneCard.annotate(${PhoneJson.write(JsonObject(state))})", null)
    }

    /** The selection menu's Annotate: the frame reads the words selected now. */
    private fun annotateSelection() {
        if (closed || !ready || !annotates) return
        evaluateJavascript("window.phoneCard?.annotateSelection()", null)
    }

    private fun endAnnotating() { annotating?.finish(); annotating = null }

    /** Lights a note's part or words in the body and says where they sit, in the body's own units. */
    suspend fun reveal(note: JsonElement): NoteReveal {
        if (closed || !ready) return NoteReveal.Unavailable
        val result = asked("window.phoneCard.reveal(${PhoneJson.write(note)})")
        val top = result["top"].numeric
        val height = result["height"].numeric
        return when {
            result.text == "missing" -> NoteReveal.Missing
            top != null && height != null -> NoteReveal.Revealed(top.toFloat(), height.toFloat())
            else -> NoteReveal.Unavailable
        }
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        if (!annotates || callback == null) return super.startActionMode(callback, type)
        return super.startActionMode(object : ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                val made = callback.onCreateActionMode(mode, menu)
                menu.add(Menu.NONE, ANNOTATE_ID, Menu.CATEGORY_SECONDARY, PhoneCardWords.annotate)
                return made
            }
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = callback.onPrepareActionMode(mode, menu)
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId != ANNOTATE_ID) return callback.onActionItemClicked(mode, item)
                // The page reads the selection after this returns, and ending the menu clears it, so the menu ends
                // once the page has answered with the note or with nothing.
                annotating = mode; annotateSelection(); return true
            }
            override fun onDestroyActionMode(mode: ActionMode) {
                if (annotating === mode) annotating = null
                callback.onDestroyActionMode(mode)
            }
            override fun onGetContentRect(mode: ActionMode, view: android.view.View, outRect: android.graphics.Rect) {
                (callback as? ActionMode.Callback2)?.onGetContentRect(mode, view, outRect) ?: super.onGetContentRect(mode, view, outRect)
            }
        }, type)
    }

    private fun mount() {
        val effects = card.actions.filter { it["effect"] != null && it["effect"] !is JsonNull }.mapNotNull { it["id"].text }.toSet()
        val actions = card.actions.mapNotNull { it["id"].text }.filter { it !in effects }
        val fields = mutableMapOf<String, JsonElement>(
            "body" to JsonPrimitive(card.body),
            "theme" to JsonPrimitive(if (dark) "dark" else "light"),
            "colorTheme" to colorTheme,
            "textScale" to JsonPrimitive(PhoneTextSize.scale(resources.configuration.fontScale)),
            "language" to JsonPrimitive(resources.configuration.locales[0].toLanguageTag()),
            // A cover answers nothing, but its part's own buttons, Fit among them, stay pressable: read-only locks them all.
            "readOnly" to JsonPrimitive(strip || (covering == null && card.isPast)),
            "fill" to fill,
            "actions" to JsonArray((if (card.isPast || covering != null || strip) emptyList() else actions).map(::JsonPrimitive)),
            "width" to (card.value["width"]?.takeUnless { it is JsonNull } ?: JsonPrimitive("wide")),
            "keys" to JsonArray(emptyList()),
        )
        if (covering == null && !strip) {
            val facts = mutableMapOf<String, JsonElement>("actions" to JsonArray(card.actions))
            for (key in listOf("reviewTaskId", "risk")) card.value[key]?.takeUnless { it is JsonNull }?.let { facts[key] = it }
            fields["card"] = JsonObject(facts)
            fields["marks"] = card.value["changes"]["marks"]?.takeUnless { it is JsonNull } ?: JsonArray(emptyList())
        } else if (covering != null) fields["expanded"] = covering.json
        fields += granted
        hearReads()
        evaluateJavascript("window.phoneCard.mount(${PhoneJson.write(JsonObject(fields))})", null)
        mounted = true
    }

    /**
     * The live reads and views the body's own script may subscribe to now, as the Mac grants them: the ones the card's
     * crewmate declared, only while the card is open, and none to a past or ended card, a fact strip or a cover.
     */
    private fun liveReads(card: PhoneCard = this.card): JsonObject {
        if (live == null || covering != null || strip || card.isPast || !card.value["ended"].isNull) return JsonObject(emptyMap())
        return JsonObject(listOf("reads", "sql").mapNotNull { key ->
            card.value[key].list.filter { it.text != null }.takeIf { it.isNotEmpty() }?.let { key to JsonArray(it) }
        }.toMap())
    }

    /** The card changed under the body, as when its author ended it: a read it no longer grants ends at once and the body keeps what it drew. */
    fun declare(next: PhoneCard) {
        val reads = liveReads(next)
        if (reads == granted) return
        granted = reads
        hearReads()
        if (mounted) evaluateJavascript("window.phoneCard?.reads(${PhoneJson.write(reads)})", null)
    }

    /** While the body may read live, the session hands the page each push and reload its reads read again on. */
    private fun hearReads() {
        if (granted.isNotEmpty() && stopHearing == null && live != null) {
            stopHearing = live.hear(
                push = { channel, payload ->
                    if (mounted && !closed) evaluateJavascript("window.phoneCard?.push(${PhoneJson.write(JsonPrimitive(channel))}, ${PhoneJson.write(payload)})", null)
                },
                resync = { if (mounted && !closed) evaluateJavascript("window.phoneCard?.resync()", null) },
            )
        } else if (granted.isEmpty()) { stopHearing?.invoke(); stopHearing = null }
    }

    /**
     * The body's answers now, read from the page itself, not the last the page volunteered: a press sends what is in the
     * body at the press. Throws when the body is not drawn, or does not answer in time (the page's own timer cannot run if
     * its process is stuck, so the wait is native).
     */
    suspend fun collect(): JsonElement {
        if (closed || !ready) throw PhoneError.Refused(PhoneMessages.`phoneCardWebNotReady`())
        return asked("window.phoneCard.collect()") ?: throw PhoneError.Refused(PhoneMessages.`phoneCardWebNoAnswer`())
    }

    /**
     * A step through the body's questions (docs/keyboard.md, "Moving between a card's questions"): `unpicked` goes to the
     * next question with no answer, `keyboard` gives the body focus so its own keys answer the question.
     */
    suspend fun question(step: Int, unpicked: Boolean, keyboard: Boolean): Step {
        if (closed || !ready) return Step.None
        if (keyboard) requestFocus()
        val ask = PhoneJson.obj("step" to JsonPrimitive(if (step < 0) -1 else 1), "unpicked" to JsonPrimitive(unpicked), "keyboard" to JsonPrimitive(keyboard))
        return stepOf(asked("window.phoneCard.question(${PhoneJson.write(ask)})"))
    }

    private fun stepOf(value: JsonElement?): Step = when {
        value.text == "end" -> Step.End
        else -> {
            val top = value["top"].numeric
            val height = value["height"].numeric
            if (top != null && height != null) Step.Moved(top, height) else Step.None
        }
    }

    /** A number key or Enter the view heard but the body did not: the page presses it on the question that holds focus. */
    fun questionKey(key: String, shift: Boolean) {
        if (closed || !ready) return
        evaluateJavascript("window.phoneCard?.questionKey(${PhoneJson.write(JsonPrimitive(key))}, $shift)", null)
    }

    /** Where the part stood when its cover closed, so the card's own part goes there too. */
    fun handBack(place: PhoneCardPlace) {
        if (closed || covering != null || !mounted) return
        evaluateJavascript("window.phoneCard.expanded(${place.index}, ${PhoneJson.write(JsonPrimitive(place.state))})", null)
    }

    private fun receive(message: WebMessageCompat, reply: JavaScriptReplyProxy) {
        if (closed) return
        val asked = runCatching { PhoneJson.parse(message.data ?: return) }.getOrNull() ?: return
        val id = asked["id"].numeric ?: return
        val payload = asked["message"]
        fun answer(value: JsonElement?, error: String? = null) {
            if (closed) return
            val fields = mutableMapOf<String, JsonElement>("id" to JsonPrimitive(id), "ok" to JsonPrimitive(error == null))
            if (error == null) fields["value"] = value ?: JsonPrimitive(true) else fields["error"] = JsonPrimitive(error)
            reply.postMessage(PhoneJson.write(JsonObject(fields)))
        }
        when (payload["type"].text) {
            "hash" -> {
                val scripts = payload["scripts"].list.mapNotNull { it.text }
                if (scripts.sumOf { it.toByteArray(Charsets.UTF_8).size } > 262_144) return answer(null, PhoneMessages.`phoneCardWebTooLarge`())
                val digest = { text: String -> "sha256-" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))) }
                answer(JsonArray(scripts.map { JsonPrimitive(digest(it)) }))
            }
            "answers" -> { payload["reading"]?.let(events::answers); answer(null) }
            "drawn" -> {
                val height = (payload["height"].numeric ?: 48.0).coerceIn(48.0, 100_000.0)
                events.drawn(height.toInt())
                answer(null)
            }
            "link" -> {
                // The page checked the address against the Mac's own rule; this checks the scheme once more before it leaves.
                val uri = payload["href"].text?.let(Uri::parse)
                if (uri == null || uri.scheme?.lowercase() !in setOf("https", "http")) return answer(null, PhoneMessages.`phoneCardWebLinkRefused`())
                events.link(uri); answer(null)
            }
            "draft" -> {
                val text = payload["text"].text
                if (text.isNullOrEmpty()) return answer(null, PhoneMessages.`phoneCardWebCannotDo`())
                events.draft(text); answer(null)
            }
            "action" -> {
                val action = payload["id"].text
                val known = card.actions.any { it["id"].text == action && (it["effect"] == null || it["effect"] is JsonNull) }
                if (card.isPast || covering != null || action == null || !known) return answer(null, PhoneMessages.`phoneCardWebFooterOnly`())
                scope.launch {
                    try { answer(events.action(action, payload["value"] ?: JsonNull)) } catch (error: Exception) {
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        answer(null, error.message ?: PhoneMessages.`phoneCardWebCannotDo`())
                    }
                }
            }
            "mac-only" -> { events.notice(PhoneMessages.`phoneCardsDoThisOn`(`computer` = PhoneMessages.`phoneJoinYourComputer`())); answer(null) }
            "image", "demo", "log" -> { payload?.let(events::present); answer(null) }
            "sound" -> {
                // The page checked the clip is one this card's body names; this checks it is a minted clip's name once more.
                val src = payload["src"].text
                if (card.isPast || covering != null || src == null || !SOUND.matches(src)) return answer(null, PhoneMessages.`phoneCardWebCannotDo`())
                payload?.let(events::sound); answer(null)
            }
            "expand" -> {
                // The part's place is its own small JSON: a card opens its cover there, a cover keeps it for its close.
                val place = PhoneCardPlace.of(payload) ?: return answer(null, PhoneMessages.`phoneCardWebCannotDo`())
                events.expand(place); answer(null)
            }
            "data" -> {
                // The page checked the body names the file; `assets` checks it is a minted data file's name once more.
                val name = payload["name"].text ?: return answer(null, PhoneMessages.`phoneCardWebNoDataFile`())
                reads.launch {
                    try { answer(JsonPrimitive(assets.data(name))) } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        answer(null, error.message ?: PhoneMessages.`phoneCardWebDataUnreadable`())
                    }
                }
            }
            "ready" -> { ready = true; watch.bodyReady(); answer(null) }
            "answered" -> { payload["token"].whole?.let { waiting[it]?.complete(payload["value"] ?: JsonNull) }; answer(null) }
            "pong" -> { watch.bodyAnswered(payload["seq"].whole ?: 0); answer(null) }
            "mounted" -> {
                watch.pageMounted()
                if (!strip) events.facts(payload["facts"].text)
                answer(null)
            }
            // One of the live reads the open card declared, on a read's channel alone; the session refuses any other.
            "ask" -> {
                val channel = payload["channel"].text
                if (granted.isEmpty() || live == null || channel == null) return answer(null, PhoneMessages.`phoneCardWebCannotDo`())
                reads.launch {
                    try { answer(live.ask(channel, payload["args"].list)) } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        answer(null, error.message ?: PhoneMessages.`phoneCardWebCannotDo`())
                    }
                }
            }
            "questioned" -> { events.questioned(stepOf(payload["where"])); answer(null) }
            "annotate" -> {
                endAnnotating()
                val box = payload["box"]
                val note = payload["note"]
                val top = box["top"].numeric; val bottom = box["bottom"].numeric; val left = box["left"].numeric; val right = box["right"].numeric
                if (!annotates || covering != null || note["key"].text == null || top == null || bottom == null || left == null || right == null) {
                    return answer(null, PhoneMessages.`phoneCardWebCannotDo`())
                }
                events.annotate(note!!, NoteBox(top.toFloat(), bottom.toFloat(), left.toFloat(), right.toFloat())); answer(null)
            }
            "annotation-idle" -> { endAnnotating(); events.annotationIdle(); answer(null) }
            "point-exit" -> { events.pointExit(); answer(null) }
            else -> answer(null, PhoneMessages.`phoneCardWebCannotDo`())
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            // The trusted page itself reaches here as the data URL loadDataWithBaseURL makes of it; answering it with
            // the 404 below would leave every body on WebView's error page. Navigations away are refused below.
            if (request.isForMainFrame && url.scheme == "data") return null
            // The design system's fonts from the app's own copy, and the card's pictures, typefaces and recordings from
            // the computer, by their minted names alone (the frame's CSP allows images and fonts from this scheme).
            if (url.scheme == "app-frame" && request.method == "GET") served(url.toString(), assets, loading)?.let { return it }
            if (url.scheme == "https" && url.host == Uri.parse(ORIGIN).host) pages.shouldInterceptRequest(url)?.let { return it }
            // Nothing else loads: no network, no path and no address outside the card's namespace.
            return notFound()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

        override fun onPageFinished(view: WebView, url: String) { if (!closed) mount() }
    }

    companion object {
        const val ORIGIN = "https://appassets.androidplatform.net"
        /** How long an ask waits on the page by default. */
        const val ASK_MS = 4_000L
        private const val ANNOTATE_ID = 0x1ADD
        private val SOUND = Regex("^app-frame://media/[A-Za-z0-9_-]{1,64}-[0-9a-f]{32}\\.(m4a|mp3|wav)$")

        /**
         * An address in `assets`' namespace, on one of `hosts` where they are named, read on the main thread where the
         * session lives while the WebView thread that asked waits for it; cancelling `job` stops the wait. A read waits
         * while the computer is out of reach, as the iPhone's does, so a card drawn before its pictures could be read
         * still shows them once the computer answers. Null for any other address.
         */
        fun served(address: String, assets: PhoneCardAssets, job: Job, hosts: Set<String>? = null): WebResourceResponse? {
            val (host, _) = PhoneCardAssets.served(address) ?: return null
            if ((hosts != null && host !in hosts) || Looper.myLooper() == Looper.getMainLooper()) return null
            val asset = runCatching { runBlocking { withContext(job + Dispatchers.Main) { assets.load(address) } } }.getOrNull() ?: return null
            // WebView writes the type and length from the response itself; naming them here too sends each twice.
            val headers = mapOf("Access-Control-Allow-Origin" to "*", "X-Content-Type-Options" to "nosniff")
            return WebResourceResponse(asset.contentType, null, 200, "OK", headers, ByteArrayInputStream(asset.bytes))
        }

        fun notFound() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

        /** A card's assets as the app reads them: its fonts from the app's own copy, the rest from the computer. */
        fun assets(context: Context, session: PhoneSession) = PhoneCardAssets(
            read = session::readCardFile,
            font = { name -> runCatching { context.assets.open("cards/$name").use { it.readBytes() } }.getOrNull() },
        )

        /** Whether this phone's System WebView can carry the page's messages; one from before 2020 cannot. */
        val supported: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        private const val BRIDGE = "cardHostAndroid"
        private const val CLAIMS = "cardClaims"

        /** The bodies that report claims, on the main thread alone. */
        private val seen = Collections.newSetFromMap(WeakHashMap<CardBody, Boolean>())

        /**
         * Whether a touch at `x`, `y` in the window lands on a sideways control of `card`'s body (the iPhone's `CardClaims`,
         * INF-3110). A body's own scripts can reach the report, so a box counts only inside that body's own view.
         */
        fun claimedAt(card: String, x: Float, y: Float): Boolean = seen.any { body ->
            val at = IntArray(2).also(body::getLocationInWindow)
            val inside = x >= at[0] && x < at[0] + body.width && y >= at[1] && y < at[1] + body.height
            val unit = body.resources.displayMetrics.density
            body.card.id == card && body.isShown && inside && body.claims.holds(((x - at[0]) / unit).toDouble(), ((y - at[1]) / unit).toDouble())
        }

        /**
         * Reports the rectangles of the body's own sideways controls: a slider, a canvas, anything a script drags, and
         * anything that scrolls sideways. It runs in every frame of the page and is silent in the page's own main frame.
         */
        private val CLAIMS_SCRIPT = """
            (function () {
              if (window === window.top || !window.$CLAIMS) return;
              var report = window.$CLAIMS, queued = false, last = "";
              var grabs = ["grab", "grabbing", "move", "ew-resize", "col-resize", "e-resize", "w-resize"];
              function measure() {
                queued = false;
                var claims = [], all = document.querySelectorAll("body *");
                for (var i = 0; i < all.length && claims.length < ${PhoneCardClaims.MAX_BOXES}; i++) {
                  var element = all[i], style = getComputedStyle(element);
                  var scrolls = (style.overflowX === "auto" || style.overflowX === "scroll") && element.scrollWidth > element.clientWidth + 1;
                  var pans = style.touchAction !== "auto" && style.touchAction !== "manipulation" && style.touchAction.indexOf("pan-x") < 0;
                  if (!(element.localName === "canvas" || (element.localName === "input" && element.type === "range")
                    || element.getAttribute("draggable") === "true" || pans || grabs.indexOf(style.cursor) >= 0 || scrolls)) continue;
                  var box = element.getBoundingClientRect();
                  if (box.width > 0 && box.height > 0) claims.push([box.left, box.top, box.width, box.height].map(Math.round));
                }
                var said = JSON.stringify(claims);
                if (said === last) return;
                last = said;
                report.postMessage(said);
              }
              function queue() { if (!queued) { queued = true; requestAnimationFrame(measure); } }
              function start() {
                new MutationObserver(queue).observe(document, { subtree: true, childList: true, attributes: true, characterData: true });
                new ResizeObserver(queue).observe(document.documentElement);
                queue();
              }
              if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", start); else start();
              addEventListener("load", queue);
            })();
        """.trimIndent()

        private const val FOCUS_BRIDGE = "cardFocusAndroid"

        /**
         * Reports the rectangle of the text box that holds the focus, from every frame but the top one: an input that
         * takes typed words, a text area or an editable element. The rectangle is rounded outward, so its foot is never
         * above the edge the screen draws, which the margin under it counts from.
         */
        private val FOCUS_SCRIPT = """
            (function(){
              if (window === window.top || !window.$FOCUS_BRIDGE) return;
              var untyped = {button:1,checkbox:1,color:1,file:1,hidden:1,image:1,radio:1,range:1,reset:1,submit:1};
              var queued = false, last = "";
              function typed(element) {
                return !!element && (element.localName === "textarea" || element.isContentEditable ||
                  (element.localName === "input" && !untyped[element.type]));
              }
              function measure() {
                queued = false;
                var element = document.activeElement, box = [];
                if (typed(element)) {
                  var rect = element.getBoundingClientRect();
                  if (rect.width > 0 && rect.height > 0) {
                    var left = Math.floor(rect.left), top = Math.floor(rect.top);
                    box = [left, top, Math.ceil(rect.right) - left, Math.ceil(rect.bottom) - top];
                  }
                }
                var said = JSON.stringify(box);
                if (said === last) return;
                last = said;
                window.$FOCUS_BRIDGE.postMessage(said);
              }
              function queue() { if (!queued) { queued = true; requestAnimationFrame(measure); } }
              // WebView.clearFocus() blurs the window but leaves document.activeElement on the box, so the box would never leave.
              addEventListener("blur", function(event) { if (event.target === window && typed(document.activeElement)) document.activeElement.blur(); });
              addEventListener("focusin", queue, true);
              addEventListener("focusout", queue, true);
              addEventListener("input", queue, true);
              addEventListener("DOMContentLoaded", function() { new ResizeObserver(queue).observe(document.documentElement); });
            })();
        """.trimIndent()

        /**
         * The trusted page: the same parent the iPhone loads, with the bridge's shim before the runtime. The runtime asks
         * `window.webkit.messageHandlers.cardHost` as on the iPhone, and the shim carries each ask to this host and back.
         * The page takes the card's color scheme: Chromium backs a frame whose scheme differs from its page's with an
         * opaque canvas, which in the dark theme drew every body on a black box.
         */
        private fun page(dark: Boolean) = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline' $ORIGIN/assets/cards/; style-src 'unsafe-inline'; frame-src about:; img-src data: app-frame:; font-src app-frame:; base-uri 'none'; form-action 'none'">
            <style>:root{color-scheme:${if (dark) "dark" else "light"}}html,body{margin:0;padding:0;background:transparent}iframe{width:100%;border:0}</style>
            <script>(function(){var port=window.$BRIDGE;var asks=new Map();var next=0;
            port.onmessage=function(event){var answer=JSON.parse(event.data);var ask=asks.get(answer.id);if(!ask)return;asks.delete(answer.id);
            if(answer.ok)ask.resolve(answer.value);else ask.reject(new Error(answer.error));};
            window.webkit={messageHandlers:{cardHost:{postMessage:function(message){return new Promise(function(resolve,reject){
            var id=++next;asks.set(id,{resolve:resolve,reject:reject});port.postMessage(JSON.stringify({id:id,message:message}));});}}}};})();</script>
            <script src="$ORIGIN/assets/cards/CardHost.generated.js"></script></head><body></body></html>
        """.trimIndent()
    }
}
