package com.getinfinitary.android.ui

import com.getinfinitary.android.net.CARD_READ_CHANNELS
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.android.R
import com.getinfinitary.android.net.SampleHome
import com.getinfinitary.android.net.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * The Android card body hosts every card the iPhone's does (the goal of this change, measured against the iPhone's
 * `CardWebHost` in ios/Infinitary/InfinitaryApp/CardWebView.swift and its runtime in ios/Infinitary/CardRuntime): a
 * card's declared live reads and views, a body choice, a draft, a task key, and the pictures, demos, sound clips and
 * proof logs a body opens. The bridge is driven against the sample computer, which answers on this phone as a computer would.
 */
@RunWith(RobolectricTestRunner::class)
class CardWebViewTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val session = Session(context, SampleHome.mac(context), SampleHome(context)) {}
    private val answers = mutableMapOf<Int, Pair<Any?, String?>>()

    @After
    fun end() { scope.cancel() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun started(): Session { session.start(); idle(); return session }

    private fun bridge(card: JSONObject) = CardBridge(context, session, card, scope) { id, value, error -> answers[id] = value to error }

    /** A crewmate's card as the computer sends it, with the live reads and views its crewmate declared (`cards.live_reads_json`). */
    private fun readingCard(extra: String = "") = JSONObject(
        """{"id":"c-7f3a","author":"crewmate","taskId":"t-41","title":"Board this week","body":"<div id=\"board\"></div><script>inf.subscribe('tasks.board', {}, draw)</script>",
           "actions":[{"id":"looks-right","label":"Looks right","default":true}],"reads":["tasks.board","feed.recent"],"sql":["v_tasks_v1"]$extra}""",
    )

    private fun ask(bridge: CardBridge, id: Int, channel: String) =
        bridge.handle(id, JSONObject().put("type", "ask").put("channel", channel).put("args", JSONArray()))

    @Test
    fun anOpenCardsDeclaredReadsAndViewsReachItsBodysMount() {
        val input = cardMountInput(readingCard(), "dark", null, 1.0, "en", emptyList(), cardLiveReads(readingCard()))
        assertEquals(listOf("tasks.board", "feed.recent"), input.getJSONArray("reads").let { list -> (0 until list.length()).map { list.getString(it) } })
        assertEquals("v_tasks_v1", input.getJSONArray("sql").getString(0))
    }

    @Test
    fun anEndedOrPastCardGrantsNoReads() {
        assertEquals(0, cardLiveReads(readingCard(""","ended":{"at":1764000000000}""")).length())
        assertEquals(0, cardLiveReads(readingCard(""","ending":{"kind":"chosen","actionId":"looks-right"}""")).length())
    }

    @Test
    fun theReadChannelsABodyMayAskAreTheIphonesGeneratedList() {
        // Gradle runs the app's tests from android/app; the iPhone's contract, generated from the read catalog, is at the repository's root.
        val swift = File("../../ios/Infinitary/InfinitaryKit/Sources/InfinitaryKit/PhoneContract.generated.swift").readText()
        val panel = swift.substringAfter("public enum PhonePanelRequest")
        val channels = Regex("case `(\\w+)` = \"([^\"]+)\"").findAll(panel.substringBefore("public var changes")).associate { it.groupValues[1] to it.groupValues[2] }
        val cardReads = Regex("cardReads: Set<PhonePanelRequest> = \\[([^]]*)]").find(panel)!!.groupValues[1]
            .split(",").map { channels.getValue(it.trim().removePrefix(".")) }.toSet()
        assertEquals(cardReads, CARD_READ_CHANNELS)
    }

    @Test
    fun aDeclaredReadIsAnsweredWithTheComputersBoard() {
        started()
        val bridge = bridge(readingCard())
        ask(bridge, 1, "inf:tasks:board")
        idle()
        val board = answers.getValue(1).first as JSONObject
        assertEquals(listOf("GDN-1", "GDN-2", "GDN-3", "GDN-4"), board.getJSONArray("tasks").let { tasks -> (0 until tasks.length()).map { tasks.getJSONObject(it).getString("key") } })
    }

    @Test
    fun aBodyMayNotAskAChangeOrReadWhenItsCardDeclaredNone() {
        started()
        val photo = session.cards.first { it.getString("id") == "sample-photo" }
        ask(bridge(readingCard()), 1, "inf:cards:act")
        ask(bridge(photo), 2, "inf:tasks:board")
        idle()
        assertEquals(CardBridge.CANNOT_DO, answers.getValue(1).second)
        assertEquals(CardBridge.CANNOT_DO, answers.getValue(2).second)
        assertTrue(session.cards.any { it.getString("id") == "sample-photo" })
    }

    @Test
    fun aBodyChoiceIsSentOnceAndASecondPressWaitsForIt() {
        started()
        val bridge = bridge(session.cards.first { it.getString("id") == "sample-photo" })
        val press = JSONObject().put("type", "action").put("id", "sunflowers")
        bridge.handle(1, press)
        bridge.handle(2, press)
        assertEquals(CardBridge.CHOICE_IN_PROGRESS, answers.getValue(2).second)
        idle()
        assertNull(answers.getValue(1).second)
        assertEquals(listOf("sample-friday", "sample-swap"), session.cards.map { it.getString("id") })
        // The card's choice was taken, so the body cannot make another.
        bridge.handle(3, press)
        assertEquals(CardBridge.CHOICE_IN_PROGRESS, answers.getValue(3).second)
    }

    @Test
    fun aBodyChoiceWaitsWhileTheCardsFooterIsSending() {
        // The card's one change at a time is shared with its footer buttons (the card's CardAnswer), as the iPhone's is.
        started()
        val card = session.cards.first { it.getString("id") == "sample-photo" }
        val footer = CardAnswer(card.getString("id"), { error("the footer sends nothing here") }, session::ask)
        val bridge = bridge(card).apply { lock = footer }
        val press = JSONObject().put("type", "action").put("id", "sunflowers")
        assertTrue(footer.begin())
        bridge.handle(1, press)
        assertEquals(CardBridge.CHOICE_IN_PROGRESS, answers.getValue(1).second)
        footer.end()
        bridge.handle(2, press)
        // The body's press holds the footer until the computer answers it.
        assertTrue(footer.busy)
        idle()
        assertNull(answers.getValue(2).second)
        assertEquals(false, footer.busy)
    }

    @Test
    fun aChoiceWithAnEffectOrOnAPastCardStaysWithTheCardsOwnButtons() {
        started()
        val merge = JSONObject(readingCard().toString()).put("actions", JSONArray().put(JSONObject().put("id", "merge").put("effect", JSONObject().put("kind", "merge"))))
        bridge(merge).handle(1, JSONObject().put("type", "action").put("id", "merge"))
        bridge(readingCard(""","ending":{"kind":"chosen"}""")).handle(2, JSONObject().put("type", "action").put("id", "looks-right"))
        assertEquals(CardBridge.FOOTER_ONLY, answers.getValue(1).second)
        assertEquals(CardBridge.FOOTER_ONLY, answers.getValue(2).second)
    }

    @Test
    fun aChoiceWhileTheComputerIsOutOfReachIsRefusedInThePhonesWords() {
        bridge(readingCard()).handle(1, JSONObject().put("type", "action").put("id", "looks-right"))
        assertEquals(context.getString(R.string.phoneJoinUnavailable), answers.getValue(1).second)
    }

    @Test
    fun aChoiceOrReadTheComputerRefusesCarriesTheComputersOwnWords() {
        started()
        // The sample computer has no card c-7f3a and no automation list, so it refuses both in its own words.
        val bridge = bridge(readingCard())
        bridge.handle(1, JSONObject().put("type", "action").put("id", "looks-right"))
        ask(bridge, 2, "inf:automation:list")
        idle()
        val refused = context.getString(R.string.phoneSampleRefused)
        assertEquals(refused, answers.getValue(1).second)
        assertEquals(refused, answers.getValue(2).second)
    }

    @Test
    fun aDraftStartsTheMessageOnlyWhereTheCardHasOne() {
        val heard = mutableListOf<String>()
        val bridge = bridge(readingCard())
        bridge.handle(1, JSONObject().put("type", "draft").put("text", "Start the release notes"))
        bridge.onDraft = { heard += it }
        bridge.handle(2, JSONObject().put("type", "draft").put("text", "Start the release notes"))
        assertEquals(CardBridge.CANNOT_DO, answers.getValue(1).second)
        assertEquals(listOf("Start the release notes"), heard)
    }

    @Test
    fun aTaskKeyOpensOnlyAKeyTheBodyWasGiven() {
        val opened = mutableListOf<String>()
        val bridge = bridge(readingCard())
        bridge.onTask = { opened += it }
        bridge.keys = listOf("GDN-1")
        bridge.handle(1, JSONObject().put("type", "task").put("key", "GDN-1").put("gesture", "open"))
        bridge.handle(2, JSONObject().put("type", "task").put("key", "GDN-9").put("gesture", "open"))
        assertEquals(listOf("GDN-1"), opened)
        assertEquals(CardBridge.CANNOT_DO, answers.getValue(2).second)
    }

    @Test
    fun aSoundClipPlaysOnlyFromAnOpenCardAndAClipTheComputerNamed() {
        val played = mutableListOf<String>()
        val clip = "app-frame://media/narration-0f8e5b1c9d2a4e6b8c7d1e2f3a4b5c6d.m4a"
        fun press(card: JSONObject, id: Int, src: String) = bridge(card).apply { onPresent = { played += it.getString("src") } }
            .handle(id, JSONObject().put("type", "sound").put("src", src).put("caption", "What changed").put("durationMs", 9000))
        press(readingCard(), 1, clip)
        press(readingCard(""","ending":{"kind":"chosen"}"""), 2, clip)
        press(readingCard(), 3, "app-frame://media/../narration.m4a")
        assertEquals(listOf(clip), played)
        assertEquals(CardBridge.CANNOT_DO, answers.getValue(2).second)
        assertEquals(CardBridge.CANNOT_DO, answers.getValue(3).second)
    }

    @Test
    fun theViewerShowsTheComputersFilesAndDrawingsAndNothingFromElsewhere() {
        val shown = viewerPresentation(JSONObject().put("type", "image").put("index", 2).put("pictures", JSONArray()
            .put(JSONObject().put("src", "app-frame://images/before-6d1f0c2b9a8e4f7d3c5b1a0e9f8d7c6b.png").put("alt", "Before"))
            .put(JSONObject().put("src", "https://example.com/tracker.png").put("alt", "Elsewhere"))
            .put(JSONObject().put("src", "data:image/svg+xml;base64,PHN2Zy8+").put("alt", "The flow"))))!!
        val pictures = shown.getJSONArray("pictures")
        assertEquals(2, pictures.length())
        assertEquals("${CardWebView.PAGE_ORIGIN}files/images/before-6d1f0c2b9a8e4f7d3c5b1a0e9f8d7c6b.png", pictures.getJSONObject(0).getString("src"))
        assertEquals(1, shown.getInt("index"))
        assertNull(viewerPresentation(JSONObject().put("type", "log").put("src", "app-frame://logs/check-short.txt").put("name", "check")))
        assertNull(viewerPresentation(JSONObject().put("type", "demo").put("src", "javascript:alert(1)").put("play", true)))
    }

    @Test
    fun aPlayerSeekingInARecordingGetsThePartItAskedFor() {
        assertEquals(0..1023, byteRange("bytes=0-1023", 4096))
        assertEquals(4000..4095, byteRange("bytes=4000-", 4096))
        assertEquals(3996..4095, byteRange("bytes=-100", 4096))
        assertEquals(2048..4095, byteRange("bytes=2048-9999", 4096))
        assertNull(byteRange("bytes=5000-", 4096))
        assertNull(byteRange("bytes=0-1,4-5", 4096))
        assertNull(byteRange(null, 4096))
    }
}
