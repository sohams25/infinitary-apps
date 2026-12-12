package com.getinfinitary.kit

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Several computers (`docs/ios.md`, "Several computers"; the iPhone's `PhoneKeptMacsTests` is the oracle for the list's
 * rules): the phone keeps every computer it joined, shows one at a time, names a computer by its pin, saves the list in one
 * record and looks at the others without ever switching by itself.
 */
class PhoneKeptMacsTest {
    @get:Rule val folder = TemporaryFolder()

    private val studio = JoinedMac(listOf("100.82.4.17:47120"), "c2VwYXJhdGUtc3R1ZGlvLXBpbg", "phone-on-studio", "Personal server")
    private val office = JoinedMac(listOf("10.20.1.9:47120"), "c2VwYXJhdGUtb2ZmaWNlLXBpbg", "phone-on-office", "Work computer")
    private val lab = JoinedMac(listOf("192.168.1.40:47120"), "c2VwYXJhdGUtbGFiLXBpbi0", "phone-on-lab", "Lab Mac")

    @Test
    fun joiningAnotherKeepsTheFirstAndShowsTheNew() {
        val kept = PhoneKeptMacs(studio).joined(office)
        assertEquals(office, kept.shown)
        assertEquals(listOf(studio), kept.others)
    }

    @Test
    fun showingAnotherLeavesTheOneBeforeFirstAmongTheOthers() {
        val kept = PhoneKeptMacs(studio).joined(office).joined(lab).show(studio.pin)
        assertEquals(studio, kept.shown)
        assertEquals(listOf(lab, office), kept.others)
    }

    @Test
    fun showingAComputerThatIsNotKeptChangesNothing() {
        val kept = PhoneKeptMacs(studio).joined(office)
        assertEquals(kept, kept.show("not-kept"))
    }

    @Test
    fun aComputerThatAnswersElsewhereKeepsItsNewRecordShownOrNot() {
        val moved = listOf("100.82.4.30:47120", "192.168.1.12:47120")
        val kept = PhoneKeptMacs(studio).joined(office)
        assertEquals(office.copy(addresses = moved), kept.updated(office.copy(addresses = moved)).shown)
        assertEquals(listOf(studio.copy(addresses = moved)), kept.updated(studio.copy(addresses = moved)).others)
        assertEquals(kept, kept.updated(lab))
    }

    @Test
    fun joiningAComputerAgainReplacesItsRecordInsteadOfAddingASecond() {
        val renamed = office.copy(name = "Work laptop")
        val kept = PhoneKeptMacs(studio).joined(office).joined(lab).show(studio.pin).joined(renamed)
        assertEquals(renamed, kept.shown)
        assertEquals(listOf(studio, lab), kept.others)
        assertEquals(3, kept.all.size)
    }

    @Test
    fun forgettingTheShownShowsTheOneShownMostRecentlyAndKeepsTheRest() {
        val kept = PhoneKeptMacs(lab, listOf(office, studio)).forget(lab.pin)
        assertEquals(office, kept.shown)
        assertEquals(listOf(studio), kept.others)
    }

    @Test
    fun forgettingTheLastComputerLeavesNoneShown() {
        val kept = PhoneKeptMacs(studio).forget(studio.pin)
        assertNull(kept.shown)
        assertTrue(kept.all.isEmpty())
    }

    @Test
    fun forgettingAnotherComputerByItsPinLeavesTheShownOneAlone() {
        val kept = PhoneKeptMacs(lab, listOf(office, studio)).forget(office.pin)
        assertEquals(lab, kept.shown)
        assertEquals(listOf(studio), kept.others)
    }

    @Test
    fun aRecordListingTheShownComputerAmongTheOthersToo_showsItOnce() {
        val kept = PhoneKeptMacs.of(studio, listOf(studio, office, office))
        assertEquals(studio, kept.shown)
        assertEquals(listOf(office), kept.others)
    }

    @Test
    fun savesTheWholeListAndReadsItBack() {
        val files = PhoneKeptMacsFiles(folder.root)
        val kept = PhoneKeptMacs(lab, listOf(office, studio))
        files.save(kept)
        assertEquals(kept, files.read())
    }

    @Test
    fun aPhoneThatKeptOneComputerBeforeReadsItAsShownUntilTheFirstSave() {
        File(folder.root, "joined.json").writeText(PhoneJson.format.encodeToString(JoinedMac.serializer(), studio))
        val files = PhoneKeptMacsFiles(folder.root)
        assertEquals(PhoneKeptMacs(studio), files.read())
        files.save(PhoneKeptMacs(studio).joined(office))
        assertFalse("The earlier record goes once the list holds it", File(folder.root, "joined.json").exists())
        assertEquals(PhoneKeptMacs(office, listOf(studio)), files.read())
    }

    @Test
    fun aDamagedRecordOfOneComputerDropsThatComputerOnly() {
        val good = PhoneJson.format.encodeToString(JoinedMac.serializer(), office)
        File(folder.root, "kept.json").writeText("""{"shown":$good,"others":[{"addresses":"not a list"},${PhoneJson.format.encodeToString(JoinedMac.serializer(), studio)}]}""")
        assertEquals(PhoneKeptMacs(office, listOf(studio)), PhoneKeptMacsFiles(folder.root).read())
    }

    @Test
    fun aComputerAnswersWhenAnyOfItsAddressesDoes_evenIfAnotherNeverReplies() = runBlocking {
        val both = JoinedMac(listOf("10.0.0.5:47120", "192.168.1.20:47120"), "c2FtZS1jb21wdXRlci1waW4", "phone-on-both", "Both routes")
        val marks = mutableMapOf<String, Boolean>()
        lookAtComputers(listOf(both), { _, address -> if (address.startsWith("10.")) { delay(60_000); false } else true }) { pin, answered -> marks[pin] = answered }
        assertEquals(mapOf(both.pin to true), marks)
    }

    @Test
    fun eachComputerIsMarkedByItsOwnAnswer() = runBlocking {
        val marks = mutableMapOf<String, Boolean>()
        lookAtComputers(listOf(office, lab), { mac, _ -> mac.pin == office.pin }) { pin, answered -> marks[pin] = answered }
        assertTrue(marks.getValue(office.pin))
        assertFalse(marks.getValue(lab.pin))
    }
}
