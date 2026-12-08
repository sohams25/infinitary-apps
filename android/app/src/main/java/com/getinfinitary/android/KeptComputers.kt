package com.getinfinitary.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.getinfinitary.android.net.KeptMacs

/**
 * The one writer of the computers the phone keeps (docs/android-app.md, "Several computers"). A join, a switch, a rename, a
 * welcome's new addresses and a removal each change the list as it is saved now, so no holder of an older copy writes
 * it back over a change another made; the screens read the list from here and redraw when [revision] moves.
 */
object KeptComputers {
    /** Moves with each change, so a screen that read the list reads it again. */
    var revision by mutableIntStateOf(0)
        private set

    fun now(context: Context): KeptMacs = Saved(context).kept

    /** Applies [step] to the list as saved and keeps the result; the list before and after, for what the change ends. */
    @Synchronized
    fun change(context: Context, step: (KeptMacs) -> KeptMacs): Pair<KeptMacs, KeptMacs> {
        val saved = Saved(context)
        val before = saved.kept
        val after = step(before)
        if (after != before) { saved.kept = after; revision++ }
        return before to after
    }
}
