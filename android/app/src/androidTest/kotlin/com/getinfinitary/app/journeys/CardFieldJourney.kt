package com.getinfinitary.app.journeys

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.getinfinitary.app.CardFileStore
import com.getinfinitary.app.PhoneCardWords
import org.junit.After
import java.io.File
import java.util.regex.Pattern

/**
 * What the card journeys that work a card's field share: a press on the body's words through the system's touch path,
 * a note made by Point at or by the selection's Annotate, and a photo the system's picker hands back.
 */
abstract class CardFieldJourney : CardJourney() {
    private var picker: Picker? = null

    @After fun stopPicking() { picker?.let(instrumentation::removeMonitor) }

    /**
     * The body's words as a person sees them, once the card's scroller shows its body: a node on the screen whose text or
     * label is those words, in spaces as a form's label may hold them. The wait runs on Compose's clock, as `waitInView`'s.
     */
    protected fun words(words: String): UiObject2 {
        // The body is tagged `card-body-drawing` until it has measured its height.
        waitFor("the card's body to draw") { exists(hasTestTag("card-body")) }
        compose.onNodeWithTag("card-body").performScrollTo()
        val shown = Pattern.compile("\\s*${Pattern.quote(words)}\\s*")
        var found: UiObject2? = null
        waitFor("the body to show \"$words\"") {
            found = (device.findObjects(By.text(shown)) + device.findObjects(By.desc(shown))).firstOrNull { node ->
                val bounds = node.visibleBounds
                !bounds.isEmpty && bounds.top >= 0 && bounds.bottom <= device.displayHeight
            }
            found != null
        }
        return found!!
    }

    /** Point at, then a press on a part of the body, opens the note editor under it. */
    protected fun pointAt(part: String) {
        compose.onNodeWithTag("point-at").performScrollTo().performClick()
        waitFor("Point at on") { exists(hasTestTag("point-at") and isSelected()) }
        words(part).click()
        waitFor("the note editor from Point at") { exists(hasTestTag("note-editor")) }
    }

    /** Words long-pressed in the body, then Annotate in the selection's menu, past its overflow where it sits there. */
    protected fun annotate(words: String) {
        holdOn(words(words))
        val annotate = device.wait(Until.findObject(By.text(PhoneCardWords.annotate)), 3_000) ?: run {
            (device.wait(Until.findObject(By.desc("More options")), WAIT_MS) ?: throw AssertionError("The selection's menu never opened")).click()
            device.wait(Until.findObject(By.text(PhoneCardWords.annotate)), WAIT_MS) ?: throw AssertionError("The selection's menu offers no Annotate")
        }
        annotate.click()
        waitFor("the note editor from Annotate") { exists(hasTestTag("note-editor")) }
    }

    /**
     * A press held on a node's first word. A wrapped paragraph's centre can fall past the end of its last line, where a hold
     * selects nothing; the hold goes through the shell's input, the path a finger's touch takes.
     */
    private fun holdOn(node: UiObject2) {
        val bounds = node.visibleBounds
        val inset = (12 * instrumentation.targetContext.resources.displayMetrics.density).toInt()
        val x = bounds.left + inset
        val y = bounds.top + minOf(bounds.height() / 2, inset)
        device.executeShellCommand("input swipe $x $y $x $y 1000")
    }

    protected fun queueNote() {
        compose.onNodeWithTag("note-queue").performClick()
        waitFor("the note editor to close") { !exists(hasTestTag("note-editor")) }
    }

    /**
     * A photo added from the reply field's Photos button. The system's picker is another app the journey cannot drive the
     * same way on every image, so a monitor answers its request with a JPEG the app reads through its own provider.
     */
    protected fun addPhoto() {
        val photo = harbourPhoto()
        val answer = Picker(Intent().setData(photo)).also { picker?.let(instrumentation::removeMonitor); picker = it }
        instrumentation.addMonitor(answer)
        val before = compose.onAllNodes(hasTestTag("reply-photo"), useUnmergedTree = true).fetchSemanticsNodes().size
        compose.onNodeWithTag("reply-photos").performScrollTo().performClick()
        waitFor("the photo in the reply field") {
            compose.onAllNodes(hasTestTag("reply-photo"), useUnmergedTree = true).fetchSemanticsNodes().size > before
        }
    }

    /** A camera-sized picture of a harbour's sky and sea with a buoy, as a JPEG in the card files' folder (`CardFileStore`). */
    private fun harbourPhoto(): Uri {
        val context = instrumentation.targetContext
        val file = File(CardFileStore.folder(context, "journey-photos"), "harbour.jpg")
        val picture = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        Canvas(picture).apply {
            drawColor(Color.rgb(120, 170, 210))
            drawRect(0f, 700f, 1600f, 1200f, Paint().apply { color = Color.rgb(30, 80, 120) })
            drawCircle(1100f, 760f, 60f, Paint().apply { color = Color.rgb(220, 60, 40) })
        }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        return CardFileStore.uri(context, file)
    }

    /** Answers the system picker's request, on every version's way of asking for images, with `result`. */
    private class Picker(private val result: Intent) : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
            if (intent.action in PICKS) Instrumentation.ActivityResult(Activity.RESULT_OK, result) else null
    }

    private companion object {
        val PICKS = setOf("android.provider.action.PICK_IMAGES", Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT, "androidx.activity.result.contract.action.PICK_IMAGES")
    }
}
