package com.getinfinitary.android.ui

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.getinfinitary.android.R
import com.getinfinitary.android.net.PhoneError
import com.getinfinitary.android.net.Reach
import com.getinfinitary.android.net.Session
import com.getinfinitary.android.net.changeRefusal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * A card's body, drawn by the same runtime the iPhone draws it with (`CardHost.generated.js`): the agent's HTML in a
 * sandboxed frame with a hash-pinned script policy, and no network. The runtime posts to `webkit.messageHandlers`;
 * a small shim answers it here, so the runtime itself is unchanged. The shim's channel is a web message listener held
 * to this page's own origin, so the agent's frame, whose origin is opaque, never reaches native code.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class CardWebView(context: Context, private val session: Session, private val card: JSONObject) : WebView(context) {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var collections = mutableMapOf<Int, CompletableDeferred<JSONObject>>()
    private var nextCollection = 0
    var onHeight: (Int) -> Unit = {}
    var reading: JSONObject = JSONObject()
        private set
    /** Observable, so the card tells its body how the notes stand once the body has drawn. */
    var drawn by mutableStateOf(false)
        private set
    /** The page's renderer stopped, so this view draws nothing more and answers nothing (the iPhone's `failure`). */
    var failed by mutableStateOf(false)
        private set
    /** The card takes notes on its body: the selection's menu offers Annotate, and a pick in the body is heard (`annotates`, CardWebView.swift). */
    var annotates = false
    /** A part or selected words to note, with where they sit in the body's CSS pixels (which are dp here); the card's editor opens on them. */
    var onAnnotate: (note: JSONObject, top: Double, bottom: Double) -> Unit = { _, _, _ -> }
    var onAnnotationIdle: () -> Unit = {}
    var onPointExit: () -> Unit = {}
    /**
     * Holds the card's one change at a time, shared with its footer: false while another press is still out, so a double
     * tap or a body press during a footer send never answers twice (the iPhone's `beginChange`).
     */
    var beginChange: () -> Boolean
        get() = bridge.beginChange
        set(value) { bridge.beginChange = value }
    var endChange: () -> Unit
        get() = bridge.endChange
        set(value) { bridge.endChange = value }
    /** The body asked for something only the computer itself does. */
    var onMacOnly: () -> Unit = {}
    private val bridge = CardBridge(context, session, card, scope) { id, value, error -> reply(id, value, error) }
    /** A `data-inf-draft` press: its words start the person's message. Unset, the body hears a refusal. */
    var onDraft: ((String) -> Unit)?
        get() = bridge.onDraft
        set(value) { bridge.onDraft = value }
    /** A task key the body links, pressed: its record opens. Unset when the body mounts, the body links no keys. */
    var onTask: ((String) -> Unit)?
        get() = bridge.onTask
        set(value) { bridge.onTask = value }
    private var mountedTheme: String? = null
    private var mountedColors: Any? = null
    private fun sameColors(a: Any?, b: Any?) = a?.toString() == b?.toString()
    private var replies: JavaScriptReplyProxy? = null
    private var mounted = false
    private var closed = false
    private var hearing: Job? = null
    private var resyncing: Job? = null
    private var viewer: Dialog? = null

    init {
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.domStorageEnabled = false
        settings.blockNetworkLoads = true
        settings.setSupportZoom(false)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        setBackgroundColor(0)
        check(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
        WebViewCompat.addWebMessageListener(this, "infinitaryAndroid", setOf(PAGE_ORIGIN.trimEnd('/'))) { _, message, origin, isMainFrame, proxy ->
            if (!isMainFrame || origin.toString().trimEnd('/') != PAGE_ORIGIN.trimEnd('/')) return@addWebMessageListener
            val frame = runCatching { JSONObject(message.data ?: "") }.getOrNull() ?: return@addWebMessageListener
            replies = proxy
            if (frame.has("collected")) collected(frame.optInt("collected"), frame.optString("reading"))
            else handle(frame.optInt("id"), frame.optJSONObject("message") ?: JSONObject())
        }
        bridge.onPresent = ::present
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = asset(request.url)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun onPageFinished(view: WebView, url: String?) { mount() }
            // Unanswered, a renderer that crashed or was reclaimed takes the whole app down with it.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                failed = true
                drawn = false
                // The view may not be used again: it leaves the screen and is destroyed once this callback returns.
                main.post { (this@CardWebView.parent as? ViewGroup)?.removeView(this@CardWebView); close() }
                return true
            }
        }
    }

    fun load(theme: String, colorTheme: Any? = null) {
        if (closed) return
        mountedTheme = theme; mountedColors = colorTheme
        // The page is served from shouldInterceptRequest at its own https origin, so the message listener's origin rule and the page's CSP both hold.
        loadUrl(PAGE_ORIGIN)
    }

    /** The base and the color theme on it, which `phoneThemeRule` turns into the body's colors: a built-in theme's id or an own theme's tokens. */
    fun theme(theme: String, colorTheme: Any? = null) {
        if (theme == mountedTheme && sameColors(colorTheme, mountedColors)) return
        mountedTheme = theme; mountedColors = colorTheme
        script("document.documentElement.style.colorScheme=${JSONObject.quote(theme)};window.phoneCard && window.phoneCard.theme(${JSONObject.quote(theme)}, ${JSONObject.wrap(colorTheme) ?: "null"})")
    }

    /** Runs the page's own script, never once the view is closed or its renderer is gone. */
    private fun script(source: String) {
        if (!closed && !failed) evaluateJavascript(source, null)
    }

    private fun mount() {
        if (closed || failed) return
        // Keys are linked only when a press on one has somewhere to go, so a body never offers a link that does nothing.
        bridge.keys = if (bridge.onTask == null) emptyList() else session.tasks.mapNotNull { it.optString("key").ifEmpty { null } }
        val input = cardMountInput(card, mountedTheme ?: "dark", mountedColors, resources.configuration.fontScale.toDouble(),
            resources.configuration.locales[0].toLanguageTag(), bridge.keys, bridge.granted)
        mounted = true
        // A frame whose color-scheme differs from its page gets an opaque backing in Chromium, as in WebKit (panelHost.ts).
        script("document.documentElement.style.colorScheme=${JSONObject.quote(mountedTheme ?: "dark")};window.phoneCard.mount($input)")
        hearReads()
    }

    /**
     * While the body may read live, it hears what the phone hears: the computer's cards as they are pushed, and a read again
     * of every read when the board, the feed, the computer's Settings or the connection change. The session keeps those
     * pushes' results rather than the pushes, so the board, feed and Settings reach the body as a read again
     * (`window.phoneCard.resync`), which the read executor runs once for a burst.
     */
    private fun hearReads() {
        hearing?.cancel(); hearing = null
        if (!bridge.grantsReads || !mounted) return
        hearing = scope.launch {
            launch {
                snapshotFlow { session.cards.toList() }.drop(1).collect { cards ->
                    script("window.phoneCard && window.phoneCard.push('inf:cards', ${JSONArray(cards)})")
                    // An ended card keeps what its body drew, and its reads end at once (`declare`, CardWebView.swift).
                    val now = cards.firstOrNull { it.optString("id") == card.optString("id") }
                    if (now == null || cardLiveReads(now).length() == 0) declare(JSONObject())
                }
            }
            merge(
                snapshotFlow { session.tasks.toList() }.drop(1).map { },
                snapshotFlow { session.feed.toList() }.drop(1).map { },
                snapshotFlow { session.settingsRevision }.drop(1).map { },
                snapshotFlow { session.reach }.drop(1).filter { it == Reach.Live }.map { },
            ).collect { resyncSoon() }
        }
    }

    private fun resyncSoon() {
        resyncing?.cancel()
        resyncing = scope.launch { delay(RESYNC_MS); script("window.phoneCard && window.phoneCard.resync()") }
    }

    /** The card's reads changed under the body: a read it no longer grants ends in the page, which keeps what it drew. */
    private fun declare(reads: JSONObject) {
        if (reads.toString() == bridge.granted.toString()) return
        bridge.granted = reads
        if (mounted) script("window.phoneCard && window.phoneCard.reads($reads)")
        if (!bridge.grantsReads) { hearing?.cancel(); hearing = null; resyncing?.cancel() }
    }

    /** The body's current answers, read fresh from the frame (the iPhone's `collect`). */
    suspend fun collect(): JSONObject {
        if (failed || closed) throw PhoneError(R.string.phoneCardWebNotReady)
        val seq = ++nextCollection
        val waiter = CompletableDeferred<JSONObject>()
        collections[seq] = waiter
        script(
            "window.phoneCard.collect().then(r => infinitaryAndroid.postMessage(JSON.stringify({collected: $seq, reading: JSON.stringify(r)})), () => infinitaryAndroid.postMessage(JSON.stringify({collected: $seq, reading: ''})))",
        )
        return withTimeout(4_000) { waiter.await() }
    }

    /** How the card's notes stand, for the body to light: Point at, the queued notes and the one being written (`annotate(mode:queued:current:)`). */
    fun annotate(mode: Boolean, queued: List<JSONObject>, current: JSONObject?, clearsSelection: Boolean = false) {
        if (!drawn) return
        val state = JSONObject().put("mode", mode).put("queued", JSONArray(queued))
        if (clearsSelection) state.put("clear", true)
        if (current != null) state.put("current", current)
        script("window.phoneCard.annotate($state)")
    }

    /** The selection menu's Annotate: the body reads the words selected now. */
    private fun annotateSelection() {
        if (annotates && drawn) script("window.phoneCard && window.phoneCard.annotateSelection()")
    }

    /** Where a queued note's part sits, once the body has lit it; the body's own answer says when the part is gone. */
    sealed interface Reveal {
        data class Shown(val top: Double, val height: Double) : Reveal
        data object Missing : Reveal
        data object Unavailable : Reveal
    }

    suspend fun reveal(note: JSONObject): Reveal {
        if (!drawn) return Reveal.Unavailable
        val seq = ++nextCollection
        val waiter = CompletableDeferred<JSONObject>()
        collections[seq] = waiter
        // The body answers with a promise, which the page's own script turns into one message, as `collect` does.
        script(
            "window.phoneCard.reveal(${note}).then(r => infinitaryAndroid.postMessage(JSON.stringify({collected: $seq, reading: JSON.stringify({value: r})})), () => infinitaryAndroid.postMessage(JSON.stringify({collected: $seq, reading: JSON.stringify({value: 'unavailable'})})))",
        )
        val value = runCatching { withTimeout(4_000) { waiter.await() }.opt("value") }.getOrNull()
        collections.remove(seq)
        if (value == "missing") return Reveal.Missing
        val shown = value as? JSONObject ?: return Reveal.Unavailable
        return Reveal.Shown(shown.optDouble("top", 0.0), shown.optDouble("height", 1.0))
    }

    /** Selected words in a card that takes notes offer Annotate beside Copy in the selection's menu. */
    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        if (!annotates || callback == null) return super.startActionMode(callback, type)
        val label = context.getString(R.string.cardNoteAnnotate)
        val wrapped = object : ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                val created = callback.onCreateActionMode(mode, menu)
                menu.add(Menu.NONE, ANNOTATE_ITEM, Menu.NONE, label).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                return created
            }
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = callback.onPrepareActionMode(mode, menu)
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId != ANNOTATE_ITEM) return callback.onActionItemClicked(mode, item)
                annotateSelection(); mode.finish(); return true
            }
            override fun onDestroyActionMode(mode: ActionMode) = callback.onDestroyActionMode(mode)
            override fun onGetContentRect(mode: ActionMode, view: View, outRect: android.graphics.Rect) {
                if (callback is ActionMode.Callback2) callback.onGetContentRect(mode, view, outRect) else super.onGetContentRect(mode, view, outRect)
            }
        }
        return super.startActionMode(wrapped, type)
    }

    fun close() {
        if (closed) return
        closed = true
        replies = null
        viewer?.dismiss(); viewer = null
        scope.cancel()
        destroy()
    }

    private fun asset(url: Uri): WebResourceResponse? {
        val path = url.path ?: return deny()
        return when {
            url.toString().startsWith(PAGE_ORIGIN) && path == "/" ->
                WebResourceResponse("text/html", "utf-8", PAGE.byteInputStream())
            url.toString().startsWith(PAGE_ORIGIN) && path == "/card/CardHost.generated.js" ->
                WebResourceResponse("text/javascript", "utf-8", context.assets.open("card/CardHost.generated.js"))
            url.scheme == "app-frame" && url.host == "fonts" && FONT_PATH.matches(path) ->
                runCatching { WebResourceResponse("font/woff2", null, context.assets.open("card$path")) }.getOrElse { deny() }
            url.scheme == "app-frame" -> cardFile(url)?.let { (bytes, type) -> fileResponse(bytes, type, null) } ?: deny()
            else -> deny()
        // The body runs in a frame of its own origin, and Chromium loads a web font across origins only when the answer allows it.
        }.also { it?.responseHeaders = (it?.responseHeaders ?: emptyMap()) + mapOf("Access-Control-Allow-Origin" to "*", "X-Content-Type-Options" to "nosniff") }
    }

    /**
     * A file the card's body names - a picture, a typeface, a demo or sound, a proof log - read from the computer over the
     * connection, as the iPhone's `CardFileLoader` does: only by a name the computer gives such files, never a path, and
     * kept for the card's life within [FILE_CACHE_BYTES]. WebView asks from a thread of its own, so waiting here holds no screen.
     */
    private fun cardFile(url: Uri): Pair<ByteArray, String>? {
        val name = url.lastPathSegment ?: return null
        if (url.scheme != "app-frame" || url.userInfo != null || url.port != -1 || url.query != null || url.fragment != null || url.pathSegments.size != 1) return null
        val channel = cardFileChannel(url.host ?: return null, name) ?: return null
        synchronized(files) { files[url.toString()]?.let { return it } }
        val read = runCatching {
            // The session is read and answered on the main thread; this thread only waits for it.
            runBlocking(Dispatchers.Main) {
                withTimeout(FILE_WAIT_MS) {
                    if (url.host == "media") readMedia(name)
                    else (session.invoke(channel, JSONArray().put(name)) as JSONObject).let { file ->
                        val bytes = Base64.decode(file.getString("data"), Base64.DEFAULT)
                        if (bytes.size > 8 * 1024 * 1024) throw IllegalStateException("too large")
                        bytes to file.getString("contentType")
                    }
                }
            }
        }.getOrNull() ?: return null
        synchronized(files) { if (files.values.sumOf { it.first.size } + read.first.size <= FILE_CACHE_BYTES) files[url.toString()] = read }
        return read
    }

    /** A demo or sound clip, read in pieces of a megabyte up to the 16 MB the computer sends of one. */
    private suspend fun readMedia(name: String): Pair<ByteArray, String> {
        val out = java.io.ByteArrayOutputStream()
        var size = 1
        var type = ""
        while (out.size() < size) {
            val part = session.invoke("inf:cards:media", JSONArray().put(name).put(out.size()).put(1_048_576)) as JSONObject
            val total = part.getInt("size")
            if (total <= 0 || total > 16 * 1024 * 1024 || (out.size() > 0 && total != size)) throw IllegalStateException("size")
            val bytes = Base64.decode(part.getString("data"), Base64.DEFAULT)
            if (bytes.isEmpty()) throw IllegalStateException("empty")
            size = total; type = part.getString("contentType"); out.write(bytes)
            if (out.size() > size) throw IllegalStateException("past size")
        }
        return out.toByteArray() to type
    }

    private val files = mutableMapOf<String, Pair<ByteArray, String>>()

    private fun reply(id: Int, value: Any?, error: String? = null) {
        val answer = JSONObject().put("id", id).put("ok", error == null)
        if (error != null) answer.put("value", error) else answer.put("value", JSONObject.wrap(value) ?: JSONObject.NULL)
        main.post { replies?.postMessage(answer.toString()) }
    }

    private fun collected(seq: Int, text: String) {
        val waiter = collections.remove(seq) ?: return
        if (text.isEmpty()) waiter.completeExceptionally(IllegalStateException()) else waiter.complete(JSONObject(text))
    }

    private fun handle(id: Int, message: JSONObject) {
        if (closed || failed) return
        when (message.optString("type")) {
            "hash" -> {
                val scripts = message.optJSONArray("scripts") ?: JSONArray()
                // The iPhone's bound: a body's scripts are hashed only up to 256 KB together.
                if ((0 until scripts.length()).sumOf { scripts.optString(it).length } > 256 * 1024) return reply(id, null, "too large")
                val hashes = (0 until scripts.length()).map { index ->
                    "sha256-" + Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(scripts.getString(index).toByteArray()), Base64.NO_WRAP)
                }
                reply(id, JSONArray(hashes))
            }
            "answers" -> { reading = message.optJSONObject("reading") ?: JSONObject(); reply(id, true) }
            "drawn" -> {
                drawn = true
                onHeight(message.optDouble("height", 48.0).coerceIn(48.0, 100_000.0).toInt())
                reply(id, true)
            }
            "link" -> {
                val href = Uri.parse(message.optString("href"))
                if (href.scheme?.lowercase() in setOf("https", "http")) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, href).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    reply(id, true)
                } else reply(id, null, "refused")
            }
            "annotate" -> {
                val note = message.optJSONObject("note")
                val box = message.optJSONObject("box")
                if (!annotates || note == null || note.optString("key").isEmpty() || box == null || !box.has("top") || !box.has("bottom")) return reply(id, null, "unavailable")
                onAnnotate(note, box.optDouble("top"), box.optDouble("bottom"))
                reply(id, true)
            }
            "annotation-idle" -> { onAnnotationIdle(); reply(id, true) }
            "point-exit" -> { onPointExit(); reply(id, true) }
            // What the phone draws itself or leaves to the computer: heard, with nothing more to do here.
            "ready", "pong", "mounted", "expand", "questioned" -> reply(id, true)
            "mac-only" -> { onMacOnly(); reply(id, true) }
            else -> if (!bridge.handle(id, message)) reply(id, null, "unknown")
        }
    }

    /** What a press says about the answers it carries, as the iPhone's `submission(reading:fresh:)`. */
    fun submission(fresh: JSONObject?): JSONObject = cardSubmission(card, fresh)

    /** A picture, demo, sound clip or proof log the body's press opened, shown over the card (the iPhone's `CardMediaView`). */
    private fun present(presentation: JSONObject) {
        if (closed) return
        val shown = viewerPresentation(presentation) ?: return
        viewer?.dismiss()
        viewer = CardViewer(context, shown, mountedTheme != "light", ::cardFile).also { it.setOnDismissListener { _ -> if (viewer === it) viewer = null }; it.show() }
    }

    companion object {
        private const val ANNOTATE_ITEM = 0x1a77
        internal const val PAGE_ORIGIN = "https://card.infinitary.invalid/"
        private const val FILE_WAIT_MS = 30_000L
        private const val FILE_CACHE_BYTES = 32 * 1024 * 1024
        /** A burst of changes - a turn's events, a board and its feed - reaches the body as one read again. */
        private const val RESYNC_MS = 400L
        internal val FONT_PATH = Regex("^/[a-z0-9-]+\\.woff2$")
        private val PAGE = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline' $PAGE_ORIGIN; style-src 'unsafe-inline'; frame-src about:; img-src data: app-frame:; font-src app-frame:; media-src app-frame:; connect-src app-frame:; base-uri 'none'; form-action 'none'">
            <style>html,body{margin:0;padding:0;background:transparent}iframe{width:100%;border:0}</style>
            <script>
            (() => {
              const waiting = new Map(); let next = 0;
              const bridge = window.infinitaryAndroid;
              bridge.onmessage = (event) => {
                const answer = JSON.parse(event.data); const w = waiting.get(answer.id); if (!w) return;
                waiting.delete(answer.id); answer.ok ? w.resolve(answer.value) : w.reject(new Error(answer.value));
              };
              window.webkit = { messageHandlers: { cardHost: { postMessage: (message) => new Promise((resolve, reject) => {
                const id = ++next; waiting.set(id, { resolve, reject }); bridge.postMessage(JSON.stringify({ id, message }));
              }) } } };
            })();
            </script>
            <script src="${PAGE_ORIGIN}card/CardHost.generated.js"></script></head><body></body></html>
        """.trimIndent()
    }
}

/**
 * What the card's body asks of native code beyond drawing itself (the iPhone's `CardWebHost`): a body choice, a live read,
 * a draft, a task key, a data file, and the pictures, demos, sound clips and proof logs it opens. Each is checked here
 * again, after the runtime's own check, since the page is the agent's to write; [reply] answers the body's promise.
 */
internal class CardBridge(
    private val context: Context,
    private val session: Session,
    private val card: JSONObject,
    private val scope: CoroutineScope,
    private val reply: (id: Int, value: Any?, error: String?) -> Unit,
) {
    /** What the body may read live now: the reads and views the card's crewmate declared, while the card is open. */
    var granted: JSONObject = cardLiveReads(card)
    val grantsReads: Boolean get() = granted.length() > 0
    /** The task keys the body was given to link at its mount. */
    var keys: List<String> = emptyList()
    var onDraft: ((String) -> Unit)? = null
    var onTask: ((String) -> Unit)? = null
    var onPresent: (JSONObject) -> Unit = {}
    /** The card's one change at a time, shared with its footer buttons ([CardWebView.beginChange]). */
    var beginChange: () -> Boolean = { true }
    var endChange: () -> Unit = {}
    /** One body choice goes at a time, and none after one was taken (`busy` and `chosen`, CardWebView.swift). */
    private var changing = false
    private var chosen = false

    /** Answers [message] and says true, or false when it is not one this bridge takes. */
    fun handle(id: Int, message: JSONObject): Boolean {
        when (message.optString("type")) {
            "action" -> act(id, message)
            "ask" -> ask(id, message.optString("channel"), message.optJSONArray("args") ?: JSONArray())
            "data" -> {
                val name = message.optString("name")
                if (!DATA_FILE.matches(name)) return true.also { reply(id, null, "no such file") }
                scope.launch {
                    runCatching { (session.invoke("inf:cards:data", JSONArray().put(name)) as JSONObject).getString("data") }
                        .onSuccess { reply(id, it, null) }.onFailure { reply(id, null, words(it)) }
                }
            }
            "draft" -> {
                val text = message.optString("text")
                val hear = onDraft
                if (text.isEmpty() || hear == null) reply(id, null, CANNOT_DO) else { hear(text); reply(id, true, null) }
            }
            "task" -> {
                val key = message.optString("key")
                val open = onTask
                if (key !in keys || open == null) reply(id, null, CANNOT_DO) else { open(key); reply(id, true, null) }
            }
            "image", "demo", "log" -> if (viewerPresentation(message) == null) reply(id, null, CANNOT_DO) else { onPresent(message); reply(id, true, null) }
            // A clip plays only from a card that may still be answered, as the iPhone's sound strip does.
            "sound" -> if (!card.isNull("ending") || !SOUND_SOURCE.matches(message.optString("src"))) reply(id, null, CANNOT_DO)
                else { onPresent(message); reply(id, true, null) }
            else -> return false
        }
        return true
    }

    private fun act(id: Int, message: JSONObject) {
        val actionId = message.optString("id")
        if (!card.isNull("ending") || actionId !in bodyChoices(card)) return reply(id, null, FOOTER_ONLY)
        changeRefusal(session.reach, session.access)?.let { return reply(id, null, context.getString(it)) }
        if (changing || chosen || !beginChange()) return reply(id, null, CHOICE_IN_PROGRESS)
        changing = true
        scope.launch {
            try {
                val result = session.change("inf:cards:act", JSONArray().put(card.optString("id")).put(actionId).put("frame")
                    .put(message.opt("value") ?: JSONObject.NULL).put(cardSubmission(card, null)))
                chosen = true
                reply(id, result, null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                reply(id, null, words(error))
            } finally {
                changing = false
                endChange()
            }
        }
    }

    /**
     * One of the live reads the open card declared, asked on a read's channel alone: never a change, a panel's store, files
     * or work (`PhonePanelRequest.cardReads`). A read waits for the computer to be in reach and asks again after a
     * reconnect, so a body out of reach keeps what it last drew.
     */
    private fun ask(id: Int, channel: String, args: JSONArray) {
        if (!grantsReads || channel !in CARD_READ_CHANNELS) return reply(id, null, CANNOT_DO)
        scope.launch {
            try { reply(id, readInReach(channel, args), null) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Throwable) { reply(id, null, words(error)) }
        }
    }

    private suspend fun readInReach(channel: String, args: JSONArray): Any? {
        repeat(READ_TRIES - 1) {
            snapshotFlow { session.reach }.first { it == Reach.Live }
            try { return session.invoke(channel, args) } catch (lost: PhoneError) { if (lost.words !in LOST) throw lost }
        }
        snapshotFlow { session.reach }.first { it == Reach.Live }
        return session.invoke(channel, args)
    }

    private fun words(error: Throwable): String =
        (error as? PhoneError)?.let { it.detail ?: context.getString(it.words) } ?: error.message ?: CANNOT_DO

    companion object {
        /** The body's refusals reach only its own script, as the runtime's English ones do. */
        const val CANNOT_DO = "This card cannot do that."
        const val FOOTER_ONLY = "This choice is made from the card's own buttons."
        const val CHOICE_IN_PROGRESS = "A choice on this card is already being sent."
        private const val READ_TRIES = 3
        /** A read that went unanswered because the connection dropped is asked again; any other refusal is the computer's. */
        private val LOST = setOf(R.string.phoneJoinUnavailable, R.string.phoneJoinUnconfirmed)
        private val DATA_FILE = Regex("^[A-Za-z0-9_-]{1,64}-[0-9a-f]{32}\\.json$")
    }
}

/**
 * The asks a crewmate card's page may make for its live reads: only reads, never a panel's store, files or work. The
 * iPhone's `PhonePanelRequest.cardReads`, which scripts/generate-phone-contract.ts writes from the read catalog.
 */
internal val CARD_READ_CHANNELS = setOf(
    "inf:automation:kept", "inf:automation:list", "inf:batches:list", "inf:cards:list", "inf:computers:resources",
    "inf:feed:recent", "inf:forges:changes", "inf:knowledge:collections", "inf:knowledge:concepts", "inf:knowledge:direction",
    "inf:knowledge:directions", "inf:knowledge:entry", "inf:knowledge:findings", "inf:knowledge:graph", "inf:quota:snapshot",
    "inf:settings:current", "inf:sql:query", "inf:tasks:board", "inf:tasks:detail", "inf:tasks:search",
)

/**
 * The live reads and views the body's own script may subscribe to (docs/ui-plugins.md, "A card's reads"; the iPhone's
 * `liveReads`): the ones the card's crewmate declared, and none once the card has ended. An empty object grants nothing.
 */
internal fun cardLiveReads(card: JSONObject): JSONObject {
    val reads = JSONObject()
    if (!card.isNull("ending") || !card.isNull("ended")) return reads
    for (key in listOf("reads", "sql")) {
        val list = card.optJSONArray(key) ?: continue
        val names = (0 until list.length()).mapNotNull { list.opt(it) as? String }
        if (names.isNotEmpty()) reads.put(key, JSONArray(names))
    }
    return reads
}

/** The ids of the card's choices its body may press: the ones with no effect, which only the computer would carry out. */
internal fun bodyChoices(card: JSONObject): List<String> {
    val actions = card.optJSONArray("actions") ?: return emptyList()
    val all = (0 until actions.length()).mapNotNull { actions.optJSONObject(it) }
    val withEffect = all.filter { !it.isNull("effect") }.map { it.optString("id") }.toSet()
    return all.map { it.optString("id") }.filter { it.isNotEmpty() && it !in withEffect }.distinct()
}

/**
 * What the page mounts the body with (`window.phoneCard.mount`). It names no `card` facts, so a settle or merge card's
 * fact strip stays at the end of its body: the iPhone draws that strip in a second view above the choices, which this
 * card does not have, and the runtime drops it from a body it splits.
 */
internal fun cardMountInput(card: JSONObject, theme: String, colorTheme: Any?, textScale: Double, language: String,
                            keys: List<String>, reads: JSONObject): JSONObject {
    val input = JSONObject()
        .put("body", card.optString("body")).put("theme", theme).put("colorTheme", colorTheme ?: JSONObject.NULL)
        .put("textScale", textScale)
        .put("language", language)
        .put("readOnly", !card.isNull("ending"))
        .put("fill", card.optJSONArray("answers") ?: JSONArray())
        .put("actions", JSONArray(bodyChoices(card)))
        .put("width", card.optString("width").ifEmpty { "wide" })
        // The new parts since the captain last looked get a change bar (the body's `marks`).
        .put("marks", card.optJSONObject("changes")?.optJSONArray("marks") ?: JSONArray())
    if (keys.isNotEmpty()) input.put("keys", JSONArray(keys))
    for (key in listOf("reads", "sql")) reads.optJSONArray(key)?.let { input.put(key, it) }
    return input
}

/** What a press says about the answers it carries, as the iPhone's `submission(reading:fresh:)`. */
internal fun cardSubmission(card: JSONObject, fresh: JSONObject?): JSONObject {
    val fields = JSONObject().put("id", java.util.UUID.randomUUID().toString()).put("reading", if (fresh == null) "none" else "fresh")
    for (key in listOf("offerId", "lifecycleId")) if (!card.isNull(key)) fields.put(key, card.get(key))
    if (fresh != null) for (key in listOf("questions", "questionsGap")) if (!fresh.isNull(key)) fields.put(key, fresh.get(key))
    return fields
}

/** A sound clip the computer minted, by its served name (`playableSoundKind`, src/shared/cardPictures.ts). */
internal val SOUND_SOURCE = Regex("^app-frame://media/[A-Za-z0-9_-]{1,64}-[0-9a-f]{32}\\.(m4a|mp3|wav)$")

/**
 * The connection channel an `app-frame` file is read on, by the host and the name the computer gives such files: never a
 * path. A proof log is named by its own SHA-256; every other file by a short name and 32 hex digits.
 */
internal fun cardFileChannel(host: String, name: String): String? {
    val (channel, extensions) = when (host) {
        "images" -> "inf:cards:picture" to "png|jpg|webp"
        "typefaces" -> "inf:cards:typeface" to "woff2|woff|ttf|otf"
        "media" -> "inf:cards:media" to "mp4|gif|m4a|mp3|wav"
        "logs" -> "inf:cards:log" to "txt|log|json"
        else -> return null
    }
    val digits = if (host == "logs") 64 else 32
    return if (Regex("^[A-Za-z0-9_-]{1,64}-[0-9a-f]{$digits}\\.($extensions)$").matches(name)) channel else null
}

/**
 * Where the viewer loads a picture, recording or log the body named: a computer's file at the viewer's own origin, which
 * reads it as the body's `app-frame` address does, or a picture the frame drew itself as a `data:` image. Anything else
 * is null and is not shown.
 */
internal fun viewerSource(src: String): String? {
    if (src.startsWith("data:image/")) return src
    val url = Uri.parse(src)
    if (url.scheme != "app-frame" || url.userInfo != null || url.port != -1 || url.query != null || url.fragment != null) return null
    val host = url.host ?: return null
    val name = url.pathSegments.singleOrNull() ?: return null
    cardFileChannel(host, name) ?: return null
    return "${CardWebView.PAGE_ORIGIN}files/$host/$name"
}

/**
 * The viewer's own description of what to show, every source already mapped by [viewerSource] and checked for its kind;
 * null when the press names nothing the viewer may show. Words come from the body as plain text.
 */
internal fun viewerPresentation(message: JSONObject): JSONObject? {
    val kind = message.optString("type")
    fun picture(item: JSONObject?): JSONObject? {
        val src = item?.optString("src")?.let(::viewerSource) ?: return null
        if (!src.startsWith("data:image/") && !src.contains("/files/images/")) return null
        return JSONObject().put("src", src).put("alt", item.optString("alt"))
    }
    return when (kind) {
        "image" -> {
            val given = message.optJSONArray("pictures") ?: return null
            val index = message.optInt("index", -1)
            if (index !in 0 until given.length()) return null
            val pictures = (0 until given.length()).map { picture(given.optJSONObject(it)) }
            if (pictures[index] == null) return null
            val kept = pictures.filterNotNull()
            JSONObject().put("kind", kind).put("pictures", JSONArray(kept)).put("index", kept.indexOf(pictures[index]))
        }
        "demo" -> {
            val src = message.optString("src")
            if (!Regex("^app-frame://media/[^/]+\\.(mp4|gif)$").matches(src)) return null
            val shown = viewerSource(src) ?: return null
            JSONObject().put("kind", kind).put("src", shown).put("gif", src.endsWith(".gif")).put("play", message.optBoolean("play"))
                .put("caption", message.optString("caption")).put("poster", picture(message.optJSONObject("poster"))?.optString("src") ?: "")
        }
        "sound" -> {
            val src = message.optString("src")
            if (!SOUND_SOURCE.matches(src)) return null
            JSONObject().put("kind", kind).put("src", viewerSource(src)).put("caption", message.optString("caption"))
        }
        "log" -> {
            val src = message.optString("src")
            if (!src.startsWith("app-frame://logs/")) return null
            val shown = viewerSource(src) ?: return null
            JSONObject().put("kind", kind).put("src", shown).put("caption", message.optString("name"))
        }
        else -> null
    }
}

/**
 * The part of a recording a player asked for (`Range: bytes=a-b`), within [size] bytes; null for the whole file, or for a
 * range the file does not hold, which is answered whole.
 */
internal fun byteRange(header: String?, size: Int): IntRange? {
    val match = Regex("^bytes=(\\d*)-(\\d*)$").find(header?.trim() ?: return null) ?: return null
    val (from, to) = match.destructured
    if (size <= 0 || (from.isEmpty() && to.isEmpty())) return null
    if (from.isEmpty()) {
        val last = to.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return (size - minOf(last, size.toLong()).toInt()) until size
    }
    val start = from.toLongOrNull()?.takeIf { it < size } ?: return null
    val end = if (to.isEmpty()) size - 1L else (to.toLongOrNull() ?: return null).coerceAtMost(size - 1L)
    return if (start > end) null else start.toInt()..end.toInt()
}

/** A file's answer, whole or the asked [range] of it, which a player seeking in a recording needs. */
internal fun fileResponse(bytes: ByteArray, type: String, range: String?): WebResourceResponse {
    val mime = type.substringBefore(';').trim()
    val charset = if (type.contains("charset")) "utf-8" else null
    val part = byteRange(range, bytes.size)
    val headers = mapOf("Accept-Ranges" to "bytes")
    if (part == null) return WebResourceResponse(mime, charset, 200, "OK", headers, bytes.inputStream())
    return WebResourceResponse(mime, charset, 206, "Partial Content",
        headers + ("Content-Range" to "bytes ${part.first}-${part.last}/${bytes.size}"),
        bytes.inputStream(part.first, part.last - part.first + 1))
}

private fun deny() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), null)

/**
 * A picture, demo, sound clip or proof log the body opened, over the card (the iPhone's `CardMediaView` and sound strip):
 * a page of its own at the card page's origin, reading the computer's files by the names the body gave. A picture can
 * be zoomed, a recording or clip plays with its own controls, and Close or Back returns to the card. A clip sits at the
 * foot of the screen so the card stays readable while it plays.
 */
@SuppressLint("SetJavaScriptEnabled")
private class CardViewer(context: Context, private val shown: JSONObject, dark: Boolean, private val files: (Uri) -> Pair<ByteArray, String>?) :
    Dialog(context, if (shown.optString("kind") == "sound") android.R.style.Theme_DeviceDefault_Dialog_NoActionBar else android.R.style.Theme_DeviceDefault_NoActionBar) {
    private val palette = if (dark) DesignTokens.dark else DesignTokens.light
    private val web = WebView(context)
    private val sound = shown.optString("kind") == "sound"

    init {
        val dp = { value: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics).toInt() }
        val grotesk = ResourcesCompat.getFont(context, R.font.space_grotesk)
        val title = TextView(context).apply {
            text = shown.optString("caption").ifEmpty { shown.optJSONArray("pictures")?.optJSONObject(shown.optInt("index"))?.optString("alt") ?: "" }
            setTextColor(palette.text.toArgb()); typeface = grotesk; textSize = 15f
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }
        val close = TextView(context).apply {
            text = context.getString(R.string.phoneCommonClose)
            setTextColor(palette.accent.toArgb()); typeface = grotesk; textSize = 15f
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f)); isFocusable = true
            setOnClickListener { dismiss() }
        }
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(4f), dp(4f), dp(4f))
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(close)
        }
        web.settings.javaScriptEnabled = true
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.settings.blockNetworkLoads = true
        // The viewer opens on a press, so what it shows plays at once, as the iPhone's player does.
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.builtInZoomControls = !sound
        web.settings.displayZoomControls = false
        web.setBackgroundColor(palette.background.toArgb())
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = viewerAsset(request)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun onPageFinished(view: WebView, url: String?) {
                val colors = JSONObject().put("bg", css(palette.background.toArgb())).put("fg", css(palette.text.toArgb()))
                    .put("muted", css(palette.secondary.toArgb())).put("line", css(palette.line.toArgb()))
                val words = JSONObject().put("failed", context.getString(R.string.phoneJoinUnavailable))
                view.evaluateJavascript("window.show($shown, $colors, $words)", null)
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { dismiss(); return true }
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.panel.toArgb())
            addView(bar)
            addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (sound) dp(64f) else 0, if (sound) 0f else 1f))
        }
        // The screen reaches under the system's bars, so the bar and Close keep clear of them.
        if (!sound) ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom); insets
        }
        setContentView(root)
        window?.let { window ->
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(palette.panel.toArgb()))
            if (sound) {
                window.setGravity(Gravity.BOTTOM)
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        web.loadUrl(VIEWER_PAGE)
    }

    /** A dismissed viewer is never shown again, so its page and what it plays end with it. */
    override fun onStop() {
        super.onStop()
        web.stopLoading()
        web.destroy()
    }

    private fun viewerAsset(request: WebResourceRequest): WebResourceResponse {
        val url = request.url
        val path = url.path ?: return deny()
        if (!url.toString().startsWith(CardWebView.PAGE_ORIGIN)) return deny()
        if (path == "/viewer") return WebResourceResponse("text/html", "utf-8", VIEWER.byteInputStream())
        if (path.startsWith("/fonts/") && CardWebView.FONT_PATH.matches(path.removePrefix("/fonts"))) {
            return runCatching { WebResourceResponse("font/woff2", null, context.assets.open("card${path.removePrefix("/fonts")}")) }.getOrElse { deny() }
        }
        val parts = url.pathSegments
        if (parts.size != 3 || parts[0] != "files") return deny()
        val (bytes, type) = files(Uri.parse("app-frame://${parts[1]}/${parts[2]}")) ?: return deny()
        return fileResponse(bytes, type, request.requestHeaders.entries.firstOrNull { it.key.equals("Range", ignoreCase = true) }?.value)
    }

    private fun css(argb: Int) = String.format("#%06X", argb and 0xFFFFFF)

    companion object {
        private val VIEWER_PAGE = "${CardWebView.PAGE_ORIGIN}viewer"
        private val VIEWER = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: ${CardWebView.PAGE_ORIGIN}; media-src ${CardWebView.PAGE_ORIGIN}; connect-src ${CardWebView.PAGE_ORIGIN}; font-src ${CardWebView.PAGE_ORIGIN}; base-uri 'none'; form-action 'none'">
            <style>
            @font-face{font-family:"JetBrains Mono";src:url(/fonts/jetbrainsmono-normal-latin.woff2) format("woff2")}
            html,body{margin:0;background:var(--bg);color:var(--fg);font:14px/1.5 sans-serif}
            figure{margin:0 0 16px}img,video{display:block;max-width:100%;height:auto;margin:0 auto}
            figcaption{color:var(--muted);padding:8px 16px}
            audio{display:block;width:calc(100% - 32px);margin:4px 16px}
            pre{margin:0;padding:16px;white-space:pre-wrap;overflow-wrap:anywhere;font:12px/1.5 "JetBrains Mono",monospace}
            </style>
            <script>
            window.show = (p, colors, words) => {
              const root = document.documentElement.style;
              root.setProperty('--bg', colors.bg); root.setProperty('--fg', colors.fg); root.setProperty('--muted', colors.muted);
              const make = (tag) => document.createElement(tag);
              const body = document.body; body.replaceChildren();
              if (p.kind === 'image') {
                let shown;
                p.pictures.forEach((picture, index) => {
                  const figure = make('figure'); const img = make('img'); img.src = picture.src; img.alt = picture.alt; figure.append(img);
                  if (picture.alt) { const caption = make('figcaption'); caption.textContent = picture.alt; figure.append(caption); }
                  body.append(figure); if (index === p.index) shown = figure;
                });
                if (shown) requestAnimationFrame(() => shown.scrollIntoView());
              } else if (p.kind === 'demo' && p.gif) {
                const img = make('img'); img.src = p.src; img.alt = p.caption; body.append(img);
              } else if (p.kind === 'demo') {
                const video = make('video'); video.controls = true; video.playsInline = true;
                if (p.poster) video.poster = p.poster;
                video.src = p.src; body.append(video);
                if (p.play) video.play().catch(() => {});
              } else if (p.kind === 'sound') {
                const audio = make('audio'); audio.controls = true; audio.src = p.src; body.append(audio);
                audio.play().catch(() => {});
              } else if (p.kind === 'log') {
                const pre = make('pre'); body.append(pre);
                fetch(p.src).then((r) => r.ok ? r.text() : Promise.reject()).then((text) => { pre.textContent = text; }, () => { pre.textContent = words.failed; });
              }
            };
            </script></head><body></body></html>
        """.trimIndent()
    }
}
