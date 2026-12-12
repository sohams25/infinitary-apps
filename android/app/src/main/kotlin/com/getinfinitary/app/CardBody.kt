package com.getinfinitary.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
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
import com.getinfinitary.kit.PhoneDraftSync
import com.getinfinitary.kit.PhoneJson
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.bool
import com.getinfinitary.kit.get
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
 * filling the view.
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
) : WebView(context) {
    /** What the body tells the card around it. */
    interface Events {
        fun drawn(height: Int)
        fun answers(reading: JsonElement)
        fun draft(text: String)
        fun link(uri: Uri)
        fun notice(words: String)
        /** A picture, diagram, recording or proof log the captain pressed, as the page described it. */
        fun present(presentation: JsonElement)
        /** A sound clip the captain pressed Listen on, a minted clip's name this card's body names. */
        fun sound(clip: JsonElement)
        /** In a card, a part pressed to open live in its cover, where it stands; in a cover, where its part stands now. */
        fun expand(place: PhoneCardPlace)
        /** A choice the body's own button made; answers the computer's result, or throws its refusal. */
        suspend fun action(id: String, value: JsonElement): JsonElement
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
        }
        loadDataWithBaseURL("$ORIGIN/card/", page(dark), "text/html", "utf-8", null)
    }

    fun close() {
        if (closed) return
        closed = true
        seen -= this
        loading.cancel()
        // An ask still waiting hears no answer, as its doc says, rather than its caller being cancelled.
        waiting.values.forEach { it.complete(JsonNull) }
        main.removeCallbacksAndMessages(null)
        stopLoading()
        destroy()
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
            "readOnly" to JsonPrimitive(covering == null && card.isPast),
            "fill" to fill,
            "actions" to JsonArray((if (card.isPast || covering != null) emptyList() else actions).map(::JsonPrimitive)),
            "width" to (card.value["width"]?.takeUnless { it is JsonNull } ?: JsonPrimitive("wide")),
            "keys" to JsonArray(emptyList()),
        )
        if (covering == null) {
            val facts = mutableMapOf<String, JsonElement>("actions" to JsonArray(card.actions))
            for (key in listOf("reviewTaskId", "risk")) card.value[key]?.takeUnless { it is JsonNull }?.let { facts[key] = it }
            fields["card"] = JsonObject(facts)
            fields["marks"] = card.value["changes"]["marks"]?.takeUnless { it is JsonNull } ?: JsonArray(emptyList())
        } else fields["expanded"] = covering.json
        evaluateJavascript("window.phoneCard.mount(${PhoneJson.write(JsonObject(fields))})", null)
        mounted = true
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
            "ready" -> { ready = true; answer(null) }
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
            "answered" -> { payload["token"].whole?.let { waiting[it]?.complete(payload["value"] ?: JsonNull) }; answer(null) }
            "pong", "mounted", "questioned", "annotation-idle", "point-exit" -> answer(null)
            // Live reads and notes on a card arrive with the screens that show them.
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
