package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * INF-7399, from a report of an iPhone Duo whose "N new" went round its new cards without end, skipping some, with its
 * count never falling. Four new cards: with the computer taking each sighting three presses show the other three in order
 * as the count falls to none; with it refusing every sighting they show each of the other three once and then "N new"
 * goes away; and a first card pressed past before its body drew comes back once. The iPhone's `testNewCardsWalk`, which
 * drives the same rule through the screen.
 */
class PhoneNewCardsTest {
    private fun card(id: String, seen: Boolean = false, update: String = "u1") = PhoneCard.read(
        json(mapOf("id" to id, "title" to id, "author" to "firstmate", "body" to "b", "actions" to emptyList<Any>(), "currentUpdateId" to update, "currentUpdateSeen" to seen)),
    )

    private fun stack(seen: Set<String>) = listOf("a", "b", "c", "d").map { card(it, it in seen) }

    @Test fun eachPressShowsTheNextNewCardAsTheComputerTakesItsSighting() {
        val new = PhoneNewCards()
        val seen = mutableSetOf("a")
        var shown = stack(seen).first()
        assertEquals(listOf("b", "c", "d"), new.fresh(stack(seen), shown).map { it.id })
        for ((next, left) in listOf("b" to 2, "c" to 1, "d" to 0)) {
            shown = new.press(stack(seen), shown)!!
            assertEquals(next, shown.id)
            seen += next
            shown = stack(seen).first { it.id == next }
            new.drew(shown)
            assertEquals(left, new.fresh(stack(seen), shown).size)
        }
        assertEquals(emptyList<String>(), new.unshown(stack(seen), shown).map { it.id })
    }

    @Test fun whenTheComputerRefusesEverySightingEachNewCardShowsOnceThenNNewGoesAway() {
        val new = PhoneNewCards()
        var shown = stack(emptySet()).first()
        new.drew(shown)
        val walked = mutableListOf<String>()
        while (true) {
            shown = new.press(stack(emptySet()), shown)?.also { new.drew(it) } ?: break
            walked += shown.id
        }
        assertEquals(listOf("b", "c", "d"), walked)
        assertEquals(emptyList<String>(), new.unshown(stack(emptySet()), shown).map { it.id })
    }

    @Test fun aCardPassedBeforeItsBodyDrewComesBackOnceThenNNewGoesAway() {
        val new = PhoneNewCards()
        var shown = stack(emptySet()).first()
        val walked = mutableListOf<String>()
        while (true) {
            shown = new.press(stack(emptySet()), shown)?.also { new.drew(it) } ?: break
            walked += shown.id
        }
        // The first card never drew while shown at rest, so after the other three the press comes back to it, once.
        assertEquals(listOf("b", "c", "d", "a"), walked)
    }

    @Test fun anUpdateThatArrivesLaterIsNewAgain() {
        val new = PhoneNewCards()
        val seenB = listOf(card("a", seen = true), card("b", seen = false))
        val shown = new.press(seenB, seenB[0])!!
        new.drew(shown)
        assertEquals(emptyList<String>(), new.unshown(seenB, seenB[0]).map { it.id })
        val revised = listOf(card("a", seen = true), card("b", seen = false, update = "u2"))
        assertEquals(listOf("b"), new.unshown(revised, revised[0]).map { it.id })
    }
}
