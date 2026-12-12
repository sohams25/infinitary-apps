package com.getinfinitary.kit

/**
 * What a card's choice or a note's own button does with the photos and queued notes waiting in the card's field
 * (`choice-attachments`, docs/card-authoring.md, "The card's one field"), as the Mac's footer decides it and the
 * iPhone's `PhoneChoiceCarry` does.
 */
sealed interface PhoneChoiceCarry {
    /** Only words wait, or nothing: the button sends as it always has. */
    data object Nothing : PhoneChoiceCarry

    /** The computer takes them with a press: the button carries them, and the footer names what goes. */
    data class Carries(val line: String) : PhoneChoiceCarry

    /** The computer does not list the change and would refuse them: the buttons wait until they go as a reply. */
    data class Holds(val notesFirst: Boolean) : PhoneChoiceCarry

    val holds: Boolean get() = this is Holds

    companion object {
        fun reading(photos: Int, notes: Int, homeTakes: Boolean): PhoneChoiceCarry = when {
            photos == 0 && notes == 0 -> Nothing
            !homeTakes -> Holds(notesFirst = notes > 0)
            else -> Carries(line(photos, notes))
        }

        /** The Mac's `carriedWithChoiceWords`: what goes with whichever button is pressed, by kind and count. */
        internal fun line(photos: Int, notes: Int): String {
            val items = listOfNotNull(
                PhoneMessages.`cardCarriedPictures`(photos).takeIf { photos > 0 },
                PhoneMessages.`cardCarriedNotes`(notes).takeIf { notes > 0 },
            )
            return PhoneMessages.`cardCarriedWithChoice`(photos + notes, PhoneFormats.list(items))
        }
    }
}
