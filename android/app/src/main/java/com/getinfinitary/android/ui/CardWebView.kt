package com.getinfinitary.android.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.getinfinitary.android.R
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.getinfinitary.android.net.Session
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
    var beginChange: () -> Boolean = { true }
    var endChange: () -> Unit = {}
    /** The body asked for something only the computer itself does. */
    var onMacOnly: () -> Unit = {}
    private var mountedTheme: String? = null
    private var mountedColors: Any? = null
    private fun sameColors(a: Any?, b: Any?) = a?.toString() == b?.toString()
    private var replies: JavaScriptReplyProxy? = null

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
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = asset(request.url)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            override fun onPageFinished(view: WebView, url: String?) { mount() }
        }
    }

    fun load(theme: String, colorTheme: Any? = null) {
        mountedTheme = theme; mountedColors = colorTheme
        // The page is served from shouldInterceptRequest at its own https origin, so the message listener's origin rule and the page's CSP both hold.
        loadUrl(PAGE_ORIGIN)
    }

    /** The base and the color theme on it, which `phoneThemeRule` turns into the body's colors: a built-in theme's id or an own theme's tokens. */
    fun theme(theme: String, colorTheme: Any? = null) {
        if (theme == mountedTheme && sameColors(colorTheme, mountedColors)) return
        mountedTheme = theme; mountedColors = colorTheme
        evaluateJavascript("document.documentElement.style.colorScheme=${JSONObject.quote(theme)};window.phoneCard && window.phoneCard.theme(${JSONObject.quote(theme)}, ${JSONObject.wrap(colorTheme) ?: "null"})", null)
    }

    private fun mount() {
        val effects = card.optJSONArray("actions")?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it) } } ?: emptyList()
        val input = JSONObject()
            .put("body", card.optString("body")).put("theme", mountedTheme ?: "dark").put("colorTheme", mountedColors ?: JSONObject.NULL)
            .put("textScale", resources.configuration.fontScale.toDouble())
            .put("language", resources.configuration.locales[0].toLanguageTag())
            .put("readOnly", !card.isNull("ending"))
            .put("fill", card.optJSONArray("answers") ?: JSONArray())
            .put("actions", JSONArray(effects.filter { it.isNull("effect") }.map { it.optString("id") }))
            .put("width", card.optString("width").ifEmpty { "wide" })
            .put("card", JSONObject().put("actions", JSONArray(effects)))
            // The new parts since the captain last looked get a change bar (the body's `marks`).
            .put("marks", card.optJSONObject("changes")?.optJSONArray("marks") ?: JSONArray())
        // A frame whose color-scheme differs from its page gets an opaque backing in Chromium, as in WebKit (panelHost.ts).
        evaluateJavascript("document.documentElement.style.colorScheme=${JSONObject.quote(mountedTheme ?: "dark")};window.phoneCard.mount($input)", null)
    }

    /** The body's current answers, read fresh from the frame (the iPhone's `collect`). */
    suspend fun collect(): JSONObject {
        val seq = ++nextCollection
        val waiter = CompletableDeferred<JSONObject>()
        collections[seq] = waiter
        evaluateJavascript(
            "window.phoneCard.collect().then(r => infinitaryAndroid.postMessage(JSON.stringify({collected: $seq, reading: JSON.stringify(r)})), () => infinitaryAndroid.postMessage(JSON.stringify({collected: $seq, reading: ''})))",
            null,
        )
        return withTimeout(4_000) { waiter.await() }
    }

    /** How the card's notes stand, for the body to light: Point at, the queued notes and the one being written (`annotate(mode:queued:current:)`). */
    fun annotate(mode: Boolean, queued: List<JSONObject>, current: JSONObject?, clearsSelection: Boolean = false) {
        if (!drawn) return
        val state = JSONObject().put("mode", mode).put("queued", JSONArray(queued))
        if (clearsSelection) state.put("clear", true)
        if (current != null) state.put("current", current)
        evaluateJavascript("window.phoneCard.annotate($state)", null)
    }

    /** The selection menu's Annotate: the body reads the words selected now. */
    private fun annotateSelection() {
        if (annotates && drawn) evaluateJavascript("window.phoneCard && window.phoneCard.annotateSelection()", null)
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
        evaluateJavascript(
            "window.phoneCard.reveal(${note}).then(r => infinitaryAndroid.postMessage(JSON.stringify({collected: $seq, reading: JSON.stringify({value: r})})), () => infinitaryAndroid.postMessage(JSON.stringify({collected: $seq, reading: JSON.stringify({value: 'unavailable'})})))",
            null,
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
        replies = null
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
            url.scheme == "app-frame" && url.host == "fonts" && Regex("^/[a-z0-9-]+\\.woff2$").matches(path) ->
                runCatching { WebResourceResponse("font/woff2", null, context.assets.open("card$path")) }.getOrElse { deny() }
            url.scheme == "app-frame" -> cardFile(url)?.let { (bytes, type) ->
                WebResourceResponse(type.substringBefore(';').trim(), if (type.contains("charset")) "utf-8" else null, bytes.inputStream())
            } ?: deny()
            else -> deny()
        // The body runs in a frame of its own origin, and Chromium loads a web font across origins only when the answer allows it.
        }.also { it?.responseHeaders = mapOf("Access-Control-Allow-Origin" to "*", "X-Content-Type-Options" to "nosniff") }
    }

    /**
     * A file the card's body names - a picture, a typeface, a demo or sound, a proof log - read from the computer over the
     * connection, as the iPhone's `CardFileLoader` does: only by a name the computer gives such files, never a path, and
     * kept for the card's life within [FILE_CACHE_BYTES]. WebView asks from a thread of its own, so waiting here holds no screen.
     */
    private fun cardFile(url: Uri): Pair<ByteArray, String>? {
        val name = url.lastPathSegment ?: return null
        if (url.userInfo != null || url.port != -1 || url.query != null || url.fragment != null || url.pathSegments.size != 1) return null
        val (channel, extensions) = when (url.host) {
            "images" -> "inf:cards:picture" to "png|jpg|webp"
            "typefaces" -> "inf:cards:typeface" to "woff2|woff|ttf|otf"
            "media" -> "inf:cards:media" to "mp4|gif|m4a|mp3|wav"
            "logs" -> "inf:cards:log" to "txt|log|json"
            else -> return null
        }
        // A proof log is named by its own SHA-256; every other file by a short name and 32 hex digits.
        val digits = if (url.host == "logs") 64 else 32
        if (!Regex("^[A-Za-z0-9_-]{1,64}-[0-9a-f]{$digits}\\.($extensions)$").matches(name)) return null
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

    private fun deny() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), null)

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
            "action" -> {
                val actionId = message.optString("id")
                val actions = card.optJSONArray("actions") ?: JSONArray()
                val allowed = (0 until actions.length()).map { actions.getJSONObject(it) }.any { it.optString("id") == actionId && it.isNull("effect") }
                if (!allowed || !card.isNull("ending")) return reply(id, null, "footer only")
                if (!beginChange()) return reply(id, null, "busy")
                scope.launch {
                    runCatching {
                        session.change("inf:cards:act", JSONArray().put(card.optString("id")).put(actionId).put("frame")
                            .put(message.opt("value") ?: JSONObject.NULL).put(submission(null)))
                    }.onSuccess { reply(id, it) }.onFailure { reply(id, null, it.message ?: "refused") }
                    endChange()
                }
            }
            "data" -> {
                val name = message.optString("name")
                if (!Regex("^[A-Za-z0-9_-]{1,64}-[0-9a-f]{32}\\.json$").matches(name)) return reply(id, null, "no such file")
                scope.launch {
                    runCatching { (session.invoke("inf:cards:data", JSONArray().put(name)) as JSONObject).getString("data") }
                        .onSuccess { reply(id, it) }.onFailure { reply(id, null, it.message ?: "unreadable") }
                }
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
            "ask" -> reply(id, null, "unavailable")
            // What the phone draws itself or leaves to the computer: heard, with nothing more to do here.
            "ready", "pong", "mounted", "draft", "task", "sound", "expand", "questioned", "image", "demo", "log" -> reply(id, true)
            "mac-only" -> { onMacOnly(); reply(id, true) }
            else -> reply(id, null, "unknown")
        }
    }

    /** What a press says about the answers it carries, as the iPhone's `submission(reading:fresh:)`. */
    fun submission(fresh: JSONObject?): JSONObject {
        val fields = JSONObject().put("id", java.util.UUID.randomUUID().toString()).put("reading", if (fresh == null) "none" else "fresh")
        for (key in listOf("offerId", "lifecycleId")) if (!card.isNull(key)) fields.put(key, card.get(key))
        if (fresh != null) for (key in listOf("questions", "questionsGap")) if (!fresh.isNull(key)) fields.put(key, fresh.get(key))
        return fields
    }

    companion object {
        private const val ANNOTATE_ITEM = 0x1a77
        private const val PAGE_ORIGIN = "https://card.infinitary.invalid/"
        private const val FILE_WAIT_MS = 30_000L
        private const val FILE_CACHE_BYTES = 32 * 1024 * 1024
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
