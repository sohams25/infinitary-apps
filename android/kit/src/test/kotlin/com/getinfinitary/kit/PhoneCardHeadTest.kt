package com.getinfinitary.kit

import com.getinfinitary.kit.PhoneCard.Kind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * What a card's head and its after-merge strip read of the card's own facts (docs/ios.md, "Cards"; the iPhone's
 * `PhoneCard.captainSteps` and `PhonePastEnding`): the kind chip, whether a merge is what the steps wait for, and how a
 * past card ended in words.
 */
class PhoneCardHeadTest {
    @Before fun words() = EnglishWords.use()

    private val steps = JsonArray(listOf(PhoneJson.obj("title" to JsonPrimitive("Sign the release"), "target" to JsonPrimitive("Apple"))))

    private fun card(vararg more: Pair<String, JsonElement>, author: String = "crewmate", body: String = "<p>Body</p>",
                     actions: List<JsonElement> = listOf(PhoneJson.obj("id" to JsonPrimitive("ok")))): PhoneCard = PhoneCard.read(PhoneJson.obj(
        "id" to JsonPrimitive("c1"), "title" to JsonPrimitive("Merge the chart"), "author" to JsonPrimitive(author),
        "body" to JsonPrimitive(body), "actions" to JsonArray(actions), *more,
    ))

    @Test fun theKindFollowsTheCardsOwnFacts() {
        assertEquals(Kind.Decision, card().kind)
        assertEquals(Kind.Note, card(actions = emptyList()).kind)
        assertEquals(Kind.Attention, card(author = "host").kind)
        assertEquals(Kind.Ended, card("ended" to PhoneJson.obj("at" to JsonPrimitive(1)), actions = emptyList()).kind)
        assertEquals(Kind.Past, card("ending" to PhoneJson.obj("how" to JsonPrimitive("dismissed")), actions = emptyList()).kind)
    }

    @Test fun aMergeButtonOrTheRiskOnlyAMergeCardCarriesMakesTheStepsWaitForTheMerge() {
        val merge = PhoneJson.obj("id" to JsonPrimitive("merge"), "effect" to PhoneJson.obj("kind" to JsonPrimitive("merge")))
        val settleMerge = PhoneJson.obj("id" to JsonPrimitive("s"), "effect" to PhoneJson.obj("kind" to JsonPrimitive("settle"), "mode" to JsonPrimitive("merge")))
        val settleDiscard = PhoneJson.obj("id" to JsonPrimitive("d"), "effect" to PhoneJson.obj("kind" to JsonPrimitive("settle"), "mode" to JsonPrimitive("discard")))
        assertTrue(card(actions = listOf(merge)).merges)
        assertTrue(card(actions = listOf(settleMerge)).merges)
        assertFalse(card(actions = listOf(settleDiscard)).merges)
        assertTrue("A card whose buttons went keeps the risk", card("risk" to PhoneJson.obj("declared" to JsonNull), actions = emptyList()).merges)
        assertFalse(card().merges)
    }

    @Test fun aPlanThatDrawsItsStepsInItsBodyLeavesThemOutOfTheLead() {
        val inBody = """<p>Plan</p><section class="plan" data-inf-plan-steps="1">Steps</section>"""
        assertEquals(emptyList<JsonElement>(), card("requiredActions" to steps, body = inBody).captainSteps())
        assertEquals(steps.toList(), card("requiredActions" to steps, body = "<p>Plan</p>").captainSteps())
        // A merge card keeps them, since its strip follows the body.
        val merge = PhoneJson.obj("id" to JsonPrimitive("merge"), "effect" to PhoneJson.obj("kind" to JsonPrimitive("merge")))
        assertEquals(steps.toList(), card("requiredActions" to steps, body = inBody, actions = listOf(merge)).captainSteps())
    }

    @Test fun aPastCardSaysWhoEndedItAndAFrameIsItsAuthor() {
        fun ending(by: String, author: String) = card("ending" to PhoneJson.obj(
            "how" to JsonPrimitive("chose"), "by" to JsonPrimitive(by), "label" to JsonPrimitive("Hold"),
        ), author = author, actions = emptyList()).endingWords
        assertEquals("You chose Hold", ending("captain", "crewmate"))
        assertEquals("Its crewmate chose Hold", ending("frame", "crewmate"))
        assertEquals("Your first mate chose Hold", ending("frame", "firstmate"))
    }
}
