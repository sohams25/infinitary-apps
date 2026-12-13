package com.getinfinitary.app

import android.annotation.SuppressLint
import android.content.Context
import android.icu.util.ULocale
import android.webkit.WebView
import com.getinfinitary.kit.PhoneJson
import com.getinfinitary.kit.PhoneSettingsWords
import com.getinfinitary.kit.text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonPrimitive
import org.xmlpull.v1.XmlPullParser

/**
 * The computer's own Settings rules, run on this phone (docs/android.md, "Settings pages in the computer's words"): the
 * generated `SettingsWords.generated.js` in a WebView that loads no page and reaches no network, as the iPhone runs it in
 * JavaScriptCore. The WebView and the script load with the first page asked; everything here runs on the main thread.
 */
@SuppressLint("SetJavaScriptEnabled")
class PhoneSettingsScript(private val context: Context) : PhoneSettingsWords {
    internal val web: WebView by lazy {
        WebView(context.applicationContext).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
        }
    }
    private var loaded: CompletableDeferred<Boolean>? = null

    override suspend fun page(name: String, input: String): String? {
        if (!ready()) return null
        val call = "PhoneSettingsWords.page(${quote(name)}, ${quote(input)})"
        // evaluateJavascript hands back the page's JSON text as a JSON string, and a script that threw as null.
        return PhoneJson.parse(evaluate("(function(){try{return $call}catch(e){return null}})()")).text
    }

    fun close() {
        if (loaded != null) web.destroy()
    }

    /** Loads the script once, in the app's language; false when it does not load, and every page then stays unread. */
    private suspend fun ready(): Boolean {
        loaded?.let { return it.await() }
        val loading = CompletableDeferred<Boolean>().also { loaded = it }
        val source = context.assets.open(ASSET).use { it.readBytes().decodeToString() }
        web.evaluateJavascript("$source\n;PhoneSettingsWords.language(${quote(language())}); typeof PhoneSettingsWords.page === 'function'") {
            loading.complete(it == "true")
        }
        return loading.await()
    }

    private suspend fun evaluate(script: String): String {
        val answer = CompletableDeferred<String>()
        web.evaluateJavascript(script) { answer.complete(it ?: "null") }
        return answer.await()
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
