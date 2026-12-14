package com.getinfinitary.kit

import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INF-9611's approved plan for Swipe to decide, the iPhone's `PhoneSwipeToDecideTests`: the pure resolver over real card
 * shapes, the safety rules as exhaustive bounded checks, and the held choice's single send.
 */
class PhoneSwipeToDecideTest {
    private fun makeCard(
        id: String = "card-1", author: String = "crewmate", actions: List<JsonElement> = emptyList(),
        noteDoneLabel: String? = null, isPast: Boolean = false,
    ): PhoneCard {
        val fields = mutableMapOf<String, Any?>(
            "id" to id, "title" to "Test card", "author" to author, "body" to "<p>Body</p>", "actions" to actions, "offerId" to "offer-1",
        )
        if (noteDoneLabel != null) fields["noteDone"] = mapOf("label" to noteDoneLabel, "restWords" to "", "closesTask" to false)
        if (isPast) fields["ending"] = mapOf("how" to "acted", "actionId" to "ok")
        return PhoneCard.read(json(fields))
    }

    private fun action(
        id: String, label: String, default: Boolean = false, declines: Boolean = false, danger: Boolean = false,
        variant: String? = null, effect: Map<String, Any?>? = null,
    ): JsonElement {
        val fields = mutableMapOf<String, Any?>("id" to id, "label" to label)
        if (default) fields["default"] = true
        if (declines) fields["declines"] = true
        if (danger) fields["danger"] = true
        if (variant != null) fields["variant"] = variant
        if (effect != null) fields["effect"] = effect
        return json(fields)
    }

    private fun row(action: JsonElement, danger: Boolean = false) = PhoneSwipeMenuRow(action, danger)
    private fun resolve(card: PhoneCard, side: PhoneSwipeSide, state: PhoneSwipeCardState = PhoneSwipeCardState()) = PhoneSwipeDecision.resolve(card, side, state)
    private val main = PhoneSwipeSide.TowardMain
    private val other = PhoneSwipeSide.TowardOther

    /** The captain: "when i'm looking at the chat thread of a card, swipe cannot trigger the same decision actions." The thread's foot shows the face's choices, so a throw there presses what a throw on the face presses. */
    @Test fun throwFromTheThreadPressesTheSameChoicesAsTheFace() {
        val approve = action("approve", "Approve and build", default = true)
        val later = action("later", "Save and defer")
        val card = makeCard(actions = listOf(later, approve))
        val thread = PhoneSwipeCardState(showsBack = true)
        assertEquals(PhoneSwipeOutcome.PressAction(approve), resolve(card, main, thread))
        assertEquals(PhoneSwipeOutcome.PressAction(later), resolve(card, other, thread))
    }

    /** The thread's foot leaves out Save secret, so its menu does too. */
    @Test fun throwFromTheThreadLeavesOutSaveSecret() {
        val offer = """{"fields":[{"id":"f1","name":"API_TOKEN"}]}"""
        val keep = action("keep-pass", "Save secret", effect = mapOf("kind" to "host", "op" to "secrets-keep", "arg" to offer))
        val notNow = action("not-now", "Not now", declines = true)
        val chat = action("chat", "Answer in chat")
        val card = makeCard(author = "host", actions = listOf(keep, chat, notNow))
        assertEquals("keep-pass", PhoneSecretAsk.pass(card))

        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(keep), row(chat), row(notNow))), resolve(card, other))
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(chat), row(notNow))), resolve(card, other, PhoneSwipeCardState(showsBack = true)))
    }

    /** The thread's foot leaves out Bring into Secrets too. The shipping bring card makes Bring its default, which a throw never presses; here it is one of three other buttons, so it would reach the menu. */
    @Test fun throwFromTheThreadLeavesOutBringIntoSecrets() {
        val offer = """{"rows":[{"id":"s1","name":"Staging token","place":"Staging","ticked":true}]}"""
        val bring = action("pass-go", "Bring into Secrets", effect = mapOf("kind" to "host", "op" to "secrets-bring", "arg" to offer))
        val dont = action("pass-dont", "Don't bring", declines = true, variant = "ghost")
        val chat = action("chat", "Answer in chat")
        val card = makeCard(id = "card-secrets-bring-t1-staging-keys", author = "host", actions = listOf(dont, bring, chat))
        assertEquals("pass-go", PhoneSecretBring.pass(card))

        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(bring), row(chat), row(dont))), resolve(card, other))
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(chat), row(dont))), resolve(card, other, PhoneSwipeCardState(showsBack = true)))
    }

    @Test fun switchDefaultsToOffAndSavesLocally() {
        val saved = object : PhoneSaved {
            val values = mutableMapOf<String, String>()
            override fun read(key: String) = values[key]
            override fun write(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
        }
        assertFalse(PhoneSwipeToDecide.saved(saved))
        PhoneSwipeToDecide.save(true, saved)
        assertTrue(PhoneSwipeToDecide.saved(saved))
        PhoneSwipeToDecide.save(false, saved)
        assertFalse(PhoneSwipeToDecide.saved(saved))
    }

    @Test fun motionThresholdsFollowSubmittedSettings() {
        // 40% of 320 dp is 128 dp, under the 160 dp cap; 40% of 560 dp is 224 dp, capped at 160 dp.
        assertEquals(128.0, PhoneSwipeDecideMotion.decideDistance(320.0), 0.0)
        assertEquals(160.0, PhoneSwipeDecideMotion.decideDistance(560.0), 0.0)

        // Past the decide line decides even with no speed.
        assertTrue(PhoneSwipeDecideMotion.decides(128.0, 0.0, 320.0))
        assertFalse(PhoneSwipeDecideMotion.decides(127.0, 0.0, 320.0))
        // A flick of 800 dp a second the same way with 10% travel decides.
        assertTrue(PhoneSwipeDecideMotion.decides(32.0, 800.0, 320.0))
        // Under 10% travel does not decide even with a fast flick.
        assertFalse(PhoneSwipeDecideMotion.decides(31.0, 1200.0, 320.0))
        // The opposite direction does not decide.
        assertFalse(PhoneSwipeDecideMotion.decides(40.0, -1000.0, 320.0))
        // A cancelled drag under the line does not decide.
        assertFalse(PhoneSwipeDecideMotion.decides(100.0, null, 320.0))
    }

    @Test fun sidesMirrorInRightToLeftLayouts() {
        assertEquals(main, PhoneSwipeSide.from(20.0, rightToLeft = false))
        assertEquals(other, PhoneSwipeSide.from(-20.0, rightToLeft = false))
        assertEquals(main, PhoneSwipeSide.from(-20.0, rightToLeft = true))
        assertEquals(other, PhoneSwipeSide.from(20.0, rightToLeft = true))
        assertNull(PhoneSwipeSide.from(0.0, rightToLeft = false))
        assertEquals(1.0, main.physicalDirection(rightToLeft = false), 0.0)
        assertEquals(-1.0, main.physicalDirection(rightToLeft = true), 0.0)
        assertEquals(1.0, other.physicalDirection(rightToLeft = true), 0.0)
    }

    /** Real merge card shape from crewmateCards.ts: Discard carries `danger: true` alone (no `variant: "danger"`). */
    @Test fun mergeCardWithDiscardOpensOneRowRedMenuOnOtherSide() {
        val discard = action("discard", "Discard", declines = true, danger = true)
        val merge = action("merge", "Merge", default = true, effect = mapOf("kind" to "merge"))
        val card = makeCard(actions = listOf(discard, merge))
        assertEquals(PhoneSwipeOutcome.PressAction(merge), resolve(card, main))
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(discard, danger = true))), resolve(card, other))
        assertEquals(PhoneSwipeTapDirection.TowardMain, PhoneSwipeDecision.tapDirection(merge, card))
        assertEquals(PhoneSwipeTapDirection.Downward, PhoneSwipeDecision.tapDirection(discard, card))
    }

    @Test fun mergeCardWithNotNowAndReviewCarefullyOrdersNoLast() {
        val notNow = action("not-now", "Not now")
        val review = action("review-carefully", "Review carefully")
        val merge = action("merge", "Merge", default = true, effect = mapOf("kind" to "merge"))
        val card = makeCard(actions = listOf(notNow, review, merge))
        assertEquals(PhoneSwipeOutcome.PressAction(merge), resolve(card, main))
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(review), row(notNow))), resolve(card, other))
        assertEquals(PhoneSwipeTapDirection.TowardMain, PhoneSwipeDecision.tapDirection(merge, card))
        assertEquals(PhoneSwipeTapDirection.TowardOther, PhoneSwipeDecision.tapDirection(notNow, card))
        assertEquals(PhoneSwipeTapDirection.Downward, PhoneSwipeDecision.tapDirection(review, card))
    }

    /** #426, "Critique on plan cards": the core's host-only Critique, placed after the plan's other non-default actions. */
    private val critique = json(mapOf("id" to "critique", "label" to "Critique", "critique" to true))

    /** #426: the footer keeps the Mac's order, Critique just before the default. */
    @Test fun critiqueSitsJustBeforeThePlansDefault() {
        val card = makeCard(actions = listOf(
            action("abandon", "Abandon", declines = true), action("defer", "Save and defer"), critique, action("approve", "Approve and build", default = true),
        ))
        assertEquals(listOf("abandon", "defer", "critique", "approve"), PhoneSwipeDecision.footerOrder(card).map { it["id"].text })
    }

    /** #426: a throw only decides the plan, so its menu leaves Critique out. */
    @Test fun throwMenuLeavesCritiqueOut() {
        val abandon = action("abandon", "Abandon", declines = true)
        val defer = action("defer", "Save and defer")
        val approve = action("approve", "Approve and build", default = true)
        val card = makeCard(actions = listOf(abandon, defer, critique, approve))
        assertEquals(PhoneSwipeOutcome.PressAction(approve), resolve(card, main))
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(defer), row(abandon))), resolve(card, other))
    }

    /** #426: with one plan choice beside Critique, the other side presses that choice as before. */
    @Test fun throwPressesTheLonePlanChoiceBesideCritique() {
        val abandon = action("abandon", "Abandon", declines = true)
        val card = makeCard(actions = listOf(abandon, critique, action("approve", "Approve and build", default = true)))
        assertEquals(PhoneSwipeOutcome.PressAction(abandon), resolve(card, other))
        assertEquals(PhoneSwipeOutcome.PressAction(abandon), resolve(card, other, PhoneSwipeCardState(showsBack = true)))
    }

    /** #426: a tap on Critique leaves the card up, so it has no fly-off; the plan's own buttons keep theirs. */
    @Test fun critiqueTapFliesNothing() {
        val abandon = action("abandon", "Abandon", declines = true)
        val approve = action("approve", "Approve and build", default = true)
        val card = makeCard(actions = listOf(abandon, critique, approve))
        assertTrue(PhoneSwipeDecision.isCritique(critique))
        assertFalse(PhoneSwipeDecision.isCritique(approve))
        assertNull(PhoneSwipeDecision.tapDirection(critique, card))
        assertEquals(PhoneSwipeTapDirection.TowardMain, PhoneSwipeDecision.tapDirection(approve, card))
        assertEquals(PhoneSwipeTapDirection.TowardOther, PhoneSwipeDecision.tapDirection(abandon, card))
    }

    @Test fun noteCardPressesNoteOnMainAndPutsAsideOnOther() {
        val card = makeCard(noteDoneLabel = "Got it")
        assertEquals(PhoneSwipeOutcome.PressNote("Got it"), resolve(card, main))
        assertEquals(PhoneSwipeOutcome.PutAside, resolve(card, other))
    }

    /** Real appDeclineOf shape from cardDecline.ts: `{ id: "app-decline", label: "Decline", variant: "ghost", declines: true }`. */
    @Test fun consentCardWithAppDeclinePressesDeclineDirectlyAndGuardsRequiredQuestion() {
        val decline = action("app-decline", "Decline", declines = true, variant = "ghost")
        val use = action("use", "Use this length", default = true)
        val card = makeCard(actions = listOf(decline, use))
        assertEquals(PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.AnswerFirst), resolve(card, main, PhoneSwipeCardState(requiredUnanswered = true)))
        assertEquals(PhoneSwipeOutcome.PressAction(use), resolve(card, main, PhoneSwipeCardState(requiredUnanswered = false)))
        assertEquals(PhoneSwipeOutcome.PressAction(decline), resolve(card, other, PhoneSwipeCardState(requiredUnanswered = true)))
    }

    @Test fun secretsApprovalSaveAndBringNeverPressOnThrowAlone() {
        val decision = mapOf("kind" to "host", "op" to "secrets-decision")
        val deny = action("deny:p1", "Not now", declines = true, effect = decision)
        val allow = action("allow-once:p1", "Only this time", default = true, effect = decision)
        val approvalCard = makeCard(author = "host", actions = listOf(deny, allow))
        val approval = PhoneSwipeCardState(isSecretsApproval = true)
        assertEquals(PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.TakesATap), resolve(approvalCard, main, approval))
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(deny))), resolve(approvalCard, other, approval))

        val save = action("keep:p1", "Save secret", default = true, effect = mapOf("kind" to "host", "op" to "secrets-keep"))
        assertEquals(PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.TakesATap), resolve(makeCard(author = "host", actions = listOf(save)), main))

        val bring = action("bring:p1", "Bring into Secrets", default = true, effect = mapOf("kind" to "host", "op" to "secrets-bring"))
        assertEquals(PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.TakesATap), resolve(makeCard(author = "host", actions = listOf(bring)), main))
    }

    @Test fun onMacMainResistsWithOnComputerWhileOtherPressesNotNow() {
        val notNow = action("later", "Not now", declines = true)
        val openSettings = action("open", "Open Settings", default = true, effect = mapOf("kind" to "open", "target" to "settings"))
        val card = makeCard(author = "host", actions = listOf(notNow, openSettings))
        assertEquals(PhoneSwipeOutcome.Resist(PhoneSwipeBlockReason.OnComputer), resolve(card, main))
        assertEquals(PhoneSwipeOutcome.PressAction(notNow), resolve(card, other))
    }

    /**
     * INF-9611 rule 1: a lone other button handled on the computer is never pressed by a throw, so it opens its one-row menu;
     * each exemption (a saved browser sign-in, a Secrets ask's decline, a bring's decision) is pressed like any other choice.
     */
    @Test fun aLoneOtherChoiceOnTheComputerOpensTheMenuUnlessExempt() {
        val main = action("go", "Go ahead", default = true)
        fun lone(other: JsonElement, id: String = "card-1", author: String = "crewmate", vararg more: JsonElement) =
            makeCard(id = id, author = author, actions = listOf(other, *more, main))

        val settings = action("open-settings", "Open Settings", effect = mapOf("kind" to "open", "target" to "settings"))
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(settings))), resolve(lone(settings), other))

        val restore = action("restore", "Restore", effect = mapOf("kind" to "host", "op" to "restore-account"))
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(restore))), resolve(lone(restore), other))

        val decision = mapOf("kind" to "host", "op" to "secrets-decision")
        val deny = action("deny:p1", "Not now", declines = true, effect = decision)
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(deny))), resolve(lone(deny, author = "host"), other))

        val savedSignIn = action("sign-in", "Sign in", effect = mapOf("kind" to "open", "target" to "browser", "savedSignIn" to true))
        assertEquals(PhoneSwipeOutcome.PressAction(savedSignIn), resolve(lone(savedSignIn), other))

        // The ask's own decline hands nothing out: it is the ask's Save secret that a throw never presses.
        val keep = action("keep:p1", "Save secret", default = true, effect = mapOf("kind" to "host", "op" to "secrets-keep",
            "arg" to """{"fields":[{"id":"f1","name":"API_TOKEN"}]}"""))
        assertEquals(PhoneSwipeOutcome.PressAction(deny), resolve(makeCard(author = "host", actions = listOf(deny, keep)), other))

        val bring = action("bring:p1", "Bring into Secrets", default = true, effect = mapOf("kind" to "host", "op" to "secrets-bring",
            "arg" to """{"rows":[{"id":"s1","name":"Staging token","place":"Staging","ticked":true}]}"""))
        val dont = action("pass-dont", "Don't bring", declines = true, effect = decision)
        val bringCard = makeCard(id = "card-secrets-bring-t1-staging-keys", author = "host", actions = listOf(dont, bring))
        assertEquals(PhoneSwipeOutcome.PressAction(dont), resolve(bringCard, other))
    }

    @Test fun menuPlacesDangerFirstThenMiddleThenNo() {
        val no = action("not-now", "Not now", declines = true)
        val middle = action("review", "Review carefully")
        val danger = action("discard", "Discard", danger = true)
        val merge = action("merge", "Merge", default = true, effect = mapOf("kind" to "merge"))
        val card = makeCard(actions = listOf(no, middle, danger, merge))
        assertEquals(PhoneSwipeOutcome.OpenMenu(listOf(row(danger, danger = true), row(middle), row(no))), resolve(card, other))
    }

    /**
     * Bounded check for INF-9611 Rule 1: "A throw alone sends only a choice that a tap on the same card could send at that
     * moment, and never one marked danger; a menu row sends exactly what a tap on its button sends." It checks every 1-, 2-
     * and 3-action ordered combination from 7 distinct action kinds (including danger-flag-only and danger-variant-only)
     * plus 3 note fixtures, across all 2^7 = 128 combinations of the 7 live card state flags and both throw sides (67,072
     * cases). Expected danger, onMac, secret, tap sendability and menu order are derived independently from each fixture's
     * own tags rather than from the code under test.
     */
    @Test fun formalRule1ThrowAndMenuSafetyBoundedCheck() {
        class Spec(
            val tag: String, val default: Boolean, val declines: Boolean, val dangerFlag: Boolean, val variant: String?,
            val effect: Map<String, Any?>?, val expectedDanger: Boolean, val expectedOnMac: Boolean, val expectedSecret: Boolean,
        )
        val kinds = listOf(
            Spec("def", true, false, false, null, null, false, false, false),
            Spec("def-mac", true, false, false, null, mapOf("kind" to "open", "target" to "settings"), false, true, false),
            Spec("other", false, false, false, null, null, false, false, false),
            Spec("no", false, true, false, "ghost", null, false, false, false),
            // Real crewmateCards.ts Discard carries only `danger: true` (no variant).
            Spec("danger-flag", false, true, true, null, null, true, false, false),
            // A separate variant-only danger makes breaking either half of isDanger fail.
            Spec("danger-variant", false, false, false, "danger", null, true, false, false),
            Spec("secret-keep", true, false, false, null, mapOf("kind" to "host", "op" to "secrets-keep"), false, false, true),
        )

        class Fixture(
            val card: PhoneCard, val isPast: Boolean, val hasNoteDone: Boolean, val specs: Map<String, Spec>,
            val orderedOthers: List<Pair<String, Spec>>, val expectedNoId: String?,
        )

        fun build(id: String, chosen: List<Spec>): Fixture {
            val entries = chosen.mapIndexed { position, spec -> "${spec.tag}-$position" to spec }
            val card = makeCard(id = id, actions = entries.map { (actionId, spec) ->
                action(actionId, spec.tag, spec.default, spec.declines, spec.dangerFlag, spec.variant, spec.effect)
            })
            // Independent footer order: ghost first, then non-ghost non-default, then non-ghost default.
            val ordered = entries.filter { it.second.variant == "ghost" } +
                entries.filter { it.second.variant != "ghost" && !it.second.default } +
                entries.filter { it.second.variant != "ghost" && it.second.default }
            val others = ordered.filter { !it.second.default }
            return Fixture(card, false, false, entries.toMap(), others, others.firstOrNull { it.second.declines }?.first)
        }

        val fixtures = mutableListOf(
            Fixture(makeCard(id = "note-live", noteDoneLabel = "Got it"), false, true, emptyMap(), emptyList(), null),
            Fixture(makeCard(id = "note-past", noteDoneLabel = "Got it", isPast = true), true, true, emptyMap(), emptyList(), null),
            Fixture(makeCard(id = "note-no-done"), false, false, emptyMap(), emptyList(), null),
        )
        // All 1-, 2- and 3-action ordered combinations of distinct kinds (7 + 42 + 210 = 259 action cards).
        for (i in kinds.indices) {
            fixtures += build("c1-$i", listOf(kinds[i]))
            for (j in kinds.indices) if (j != i) {
                fixtures += build("c2-$i-$j", listOf(kinds[i], kinds[j]))
                for (k in kinds.indices) if (k != i && k != j) fixtures += build("c3-$i-$j-$k", listOf(kinds[i], kinds[j], kinds[k]))
            }
        }

        // All 2^7 = 128 combinations of the 7 live card state flags.
        val states = (0 until 128).map { mask ->
            PhoneSwipeCardState(
                canChange = mask and 1 != 0, changing = mask and 2 != 0, revealed = mask and 4 != 0, showsBack = mask and 8 != 0,
                requiredUnanswered = mask and 16 != 0, carryHolds = mask and 32 != 0, isSecretsApproval = mask and 64 != 0,
            )
        }

        var checked = 0
        for (fixture in fixtures) for (state in states) for (side in listOf(main, other)) {
            checked += 1
            when (val outcome = resolve(fixture.card, side, state)) {
                is PhoneSwipeOutcome.PressAction -> {
                    val id = outcome.action["id"].text.orEmpty()
                    val spec = fixture.specs[id] ?: error("Throw pressed an action not in fixture: ${fixture.card.id}")
                    // Independent tap-sendability oracle matching the card's footer gate. The thread's foot carries the
                    // same choice row as the face, so showing the back gates nothing.
                    val footerEnabled = !fixture.isPast && state.canChange && !state.changing && state.revealed && !state.carryHolds
                    val tapAllowed = footerEnabled && !spec.expectedOnMac && !(spec.default && state.requiredUnanswered)
                    assertTrue("Throw pressed an action a tap could not send: ${fixture.card.id} $id", tapAllowed)
                    assertFalse("Throw alone pressed a danger action: ${fixture.card.id} $id", spec.expectedDanger)
                    assertTrue("Throw alone pressed a secret action: ${fixture.card.id} $id", !spec.expectedSecret && !state.isSecretsApproval)
                }
                is PhoneSwipeOutcome.PressNote -> {
                    val tapAllowed = !fixture.isPast && fixture.specs.isEmpty() && fixture.hasNoteDone && state.canChange && !state.changing && !state.carryHolds
                    assertTrue("Throw pressed note when tap could not: ${fixture.card.id}", tapAllowed)
                }
                PhoneSwipeOutcome.PutAside -> {
                    val tapAllowed = !fixture.isPast && fixture.specs.isEmpty() && state.canChange && !state.changing
                    assertTrue("Throw put aside when tap could not: ${fixture.card.id}", tapAllowed)
                }
                is PhoneSwipeOutcome.OpenMenu -> {
                    val rows = outcome.rows
                    assertEquals("Menu only opens on the other side", other, side)
                    assertTrue("Menu must never be empty", rows.isNotEmpty())
                    assertEquals("Menu must contain every other footer button", fixture.orderedOthers.size, rows.size)
                    assertEquals("Menu must not duplicate rows", rows.map { it.id }.toSet().size, rows.size)
                    var seenNonDanger = false
                    for (row in rows) {
                        val spec = fixture.specs[row.id] ?: error("Menu row must be an exact non-default footer action")
                        assertFalse("Menu must never include a default action", spec.default)
                        assertEquals("Menu row danger flag must match fixture spec", spec.expectedDanger, row.isDanger)
                        if (!spec.expectedDanger) seenNonDanger = true else assertFalse("Danger rows must precede non-danger rows", seenNonDanger)
                    }
                    val no = fixture.expectedNoId
                    if (no != null && fixture.specs[no]?.expectedDanger == false) assertEquals("Non-danger card's no must sit last", no, rows.last().id)
                }
                is PhoneSwipeOutcome.Resist -> {}
            }
        }
        // (3 notes + 7 + 42 + 210) * 128 states * 2 sides = 67,072 exhaustive cases.
        assertEquals(67_072, checked)
    }

    /** Bounded check for INF-9611 Rule 2: "A held choice is sent at most once, and never after Undo, after its card changed, or after the phone lost its computer." */
    @Test fun formalRule2HeldChoiceAtMostOnceAndCancellationBoundedCheck() {
        val events = listOf("holdNew", "undo", "timerCurrent", "timerStale", "flush", "cardChanged", "cardClosed", "connectionLost")
        class Tracker { var sent = 0; var undone = false; var invalidated = false; var lost = false }
        var checked = 0

        fun run(sequence: List<String>) {
            val machine = PhoneSwipeHold<String>()
            val trackers = mutableMapOf<Long, Tracker>()
            var latest: Long? = null
            var previous: Long? = null
            var cardNumber = 1
            for (event in sequence) {
                val effect: PhoneSwipeHold.Effect<String> = when (event) {
                    "holdNew" -> {
                        val version = PhoneSwipeCardVersion(cardId = "c-$cardNumber", offerId = "o-1", body = "b-1")
                        cardNumber += 1
                        val (token, effect) = machine.hold(version, "Merge", version.cardId)
                        previous = latest
                        latest = token
                        trackers[token] = Tracker()
                        effect
                    }
                    "undo" -> { machine.current?.token?.let { trackers[it]?.undone = true }; machine.undo() }
                    "timerCurrent" -> latest?.let(machine::timerFired) ?: PhoneSwipeHold.Effect.None
                    "timerStale" -> previous?.let(machine::timerFired) ?: PhoneSwipeHold.Effect.None
                    "flush" -> machine.flush()
                    "cardChanged" -> {
                        val held = machine.current
                        if (held != null) {
                            trackers[held.token]?.invalidated = true
                            machine.stackChanged(listOf(PhoneSwipeCardVersion(cardId = held.version.cardId, offerId = "o-2", body = "b-changed")))
                        } else machine.stackChanged(emptyList())
                    }
                    "cardClosed" -> { machine.current?.token?.let { trackers[it]?.invalidated = true }; machine.stackChanged(emptyList()) }
                    else -> { machine.current?.token?.let { trackers[it]?.lost = true }; machine.reachChanged(canChange = false) }
                }
                if (effect is PhoneSwipeHold.Effect.Send) {
                    val record = trackers.getValue(effect.entry.token)
                    record.sent += 1
                    assertTrue("$sequence: held choice sent more than once for token ${effect.entry.token}", record.sent <= 1)
                    assertFalse("$sequence: held choice sent after Undo for token ${effect.entry.token}", record.undone)
                    assertFalse("$sequence: held choice sent after card changed or closed for token ${effect.entry.token}", record.invalidated)
                    assertFalse("$sequence: held choice sent after connection lost for token ${effect.entry.token}", record.lost)
                }
            }
            checked += 1
        }

        fun explore(prefix: List<String>) {
            if (prefix.size == 5) { run(prefix); return }
            for (event in events) explore(prefix + event)
        }
        explore(emptyList())
        // 8^5 = 32,768 complete event sequences of length 5, checked exhaustively.
        assertEquals(32_768, checked)
    }
}
