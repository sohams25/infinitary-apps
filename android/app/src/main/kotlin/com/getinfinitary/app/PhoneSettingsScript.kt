package com.getinfinitary.app

import android.annotation.SuppressLint
import android.content.Context
import android.icu.util.ULocale
import android.webkit.WebView
import com.getinfinitary.kit.PhoneJson
import com.getinfinitary.kit.PhoneSettingsWords
import com.getinfinitary.kit.text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import org.xmlpull.v1.XmlPullParser

/**
 * The computer's own Settings rules, run on this phone (docs/android.md, "Settings pages in the computer's words"): the
 * generated `SettingsWords.generated.js` in a WebView that loads no page and reaches no network, as the iPhone runs it in
 * JavaScriptCore. The WebView and the script load with the first page asked, and go when the session that asked ends
 * (`close`); the WebView is used on the main thread alone, and the script's file is read off it.
 */
@SuppressLint("SetJavaScriptEnabled")
class PhoneSettingsScript(
    private val context: Context,
    /** Where the script's file, about a megabyte, is read. */
    private val reading: CoroutineDispatcher = Dispatchers.IO,
) : PhoneSettingsWords {
    private val made = lazy {
        WebView(context.applicationContext).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
        }
    }
    internal val web: WebView by made
    private var loaded: CompletableDeferred<Boolean>? = null
    private var closed = false
    /** The answers the WebView still owes: a destroyed WebView calls back no more, so `close` answers them null. */
    private val owed = mutableSetOf<CompletableDeferred<String>>()

    override suspend fun page(name: String, input: String): String? {
        if (closed || !ready()) return null
        val call = "PhoneSettingsWords.page(${quote(name)}, ${quote(input)})"
        // evaluateJavascript hands back the page's JSON text as a JSON string, and a script that threw as null.
        return PhoneJson.parse(evaluate("(function(){try{return $call}catch(e){return null}})()")).text
    }

    fun close() {
        closed = true
        owed.toList().forEach { it.complete("null") }
        if (made.isInitialized()) web.destroy()
    }

    /** Loads the script once, in the app's language; false when it does not load, and every page then stays unread. */
    private suspend fun ready(): Boolean {
        loaded?.let { return it.await() }
        val loading = CompletableDeferred<Boolean>().also { loaded = it }
        // Every later page waits on this load, so it finishes even when the page that started it is no longer wanted.
        withContext(NonCancellable) {
            val source = withContext(reading) { context.assets.open(ASSET).use { it.readBytes().decodeToString() } }
            loading.complete(evaluate("$source\n;PhoneSettingsWords.language(${quote(language())}); typeof PhoneSettingsWords.page === 'function'") == "true")
        }
        return loading.await()
    }

    // A WebView takes calls on the main thread alone, and a caller may resume elsewhere after the file is read: a Compose
    // test's clock resumes it on the reading thread.
    private suspend fun evaluate(script: String): String = withContext(Dispatchers.Main.immediate) {
        if (closed) return@withContext "null"
        val answer = CompletableDeferred<String>().also(owed::add)
        web.evaluateJavascript(script) { answer.complete(it ?: "null") }
        try { answer.await() } finally { owed.remove(answer) }
    }

    /**
     * The catalog language the app's words are in, as the script names its languages: the first of the phone's languages
     * one of the catalog's own (the generated `locales_config`) speaks, by language and script as its resources match, so
     * Austrian German reads `de` and Taiwan's Chinese `zh-Hant`; English where none does.
     */
    private fun language(): String {
        val catalog = buildList {
            context.resources.getXml(R.xml.locales_config).use { xml ->
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType == XmlPullParser.START_TAG && xml.name == "locale") add(xml.getAttributeValue(ANDROID, "name"))
                }
            }
        }
        val spoken = catalog.associateWith { ULocale.addLikelySubtags(ULocale.forLanguageTag(it)) }
        val phone = context.resources.configuration.locales
        for (index in 0 until phone.size()) {
            val wanted = ULocale.addLikelySubtags(ULocale.forLocale(phone[index]))
            spoken.entries.firstOrNull { (_, it) -> it.language == wanted.language && it.script == wanted.script }?.let { return it.key }
        }
        return "en"
    }

    private fun quote(text: String): String = PhoneJson.write(JsonPrimitive(text))

    private companion object {
        const val ASSET = "SettingsWords.generated.js"
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
