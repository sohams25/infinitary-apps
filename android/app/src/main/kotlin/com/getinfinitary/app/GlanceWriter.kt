package com.getinfinitary.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.getinfinitary.kit.PhoneGlance
import com.getinfinitary.kit.PhoneLook as LookChoice
import com.getinfinitary.kit.PhoneSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * The app's side of the widget's record (docs/android.md, "The Home Screen widget"), the iPhone's `PhoneGlanceWriter`.
 * While a joined computer shows and its board is read, each change of what Home shows writes the record; leaving or
 * forgetting the computer, showing none at launch and the computer removing the phone write a record that names no
 * computer, so the widget keeps no card of a computer the phone let go of. The sample writes nothing. Each write is
 * stamped with the last time the computer was heard, never later than the write, so facts kept while it is out of reach
 * never read as true just now. `keep` stores a record and draws the widget again.
 */
class GlanceWriter(
    private val scope: CoroutineScope,
    screen: StateFlow<PhoneHome.Screen>,
    private val appearance: PhoneAppearance,
    private val keep: suspend (PhoneGlance) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** What the screen shows now, and the session whose last heard time stamps it; its `at` is set as it is written. */
    private data class Facts(val session: PhoneSession?, val glance: PhoneGlance)

    private var latest: Facts? = null
    private val writing = Mutex()

    private val colors: Flow<PhoneGlance.Colors> = combine(appearance.look, appearance.ownThemes) { look, _ -> colorsOf(look) }

    init {
        scope.launch { facts(screen).distinctUntilChanged().collect { latest = it; write(it) } }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun facts(screen: Flow<PhoneHome.Screen>): Flow<Facts> = screen.flatMapLatest { shown ->
        val session = (shown as? PhoneHome.Screen.Joined)?.session
        when {
            session?.isSample == true -> emptyFlow()
            session != null -> combine(session.mac, session.cards, session.taskBoard, colors) { _, _, _, look ->
                glanceOf(session, 0, look)?.let { Facts(session, it) }
            }.filterNotNull()
            else -> colors.map { Facts(null, PhoneGlance.none(0, it)) }
        }
    }

    /** The app left the screen: the computer shown is written once more, with the time it was last heard. */
    fun leaving() {
        latest?.takeIf { it.session != null }?.let { scope.launch { write(it) } }
    }

    private suspend fun write(facts: Facts) = writing.withLock {
        val written = now()
        // A board the session never heard has no time its facts were true; the last record stays, with its own.
        val at = facts.session?.let { minOf(it.heardAt.value ?: return@withLock, written) } ?: written
        // A write the disk refuses is tried again at the next change.
        try { keep(facts.glance.copy(at = at)) } catch (_: IOException) {}
    }

    /**
     * The app's colors in each base, as the window draws them under the phone's own look: a look that sets its base draws
     * in that base whatever the device's appearance, so both of the record's palettes hold it.
     */
    private fun colorsOf(look: LookChoice) = PhoneGlance.Colors(dark = palette(look, systemDark = true), light = palette(look, systemDark = false))

    private fun palette(look: LookChoice, systemDark: Boolean): PhoneGlance.Palette = with(appearance.palette(look, systemDark)) {
        PhoneGlance.Palette(
            hex(background), hex(surface), hex(line), hex(text), hex(secondary), hex(muted), hex(accent), hex(hot), hex(wire), hex(wireDim),
        )
    }

    /** `#rrggbbaa`, as the widget reads it. */
    private fun hex(color: Color): String = color.toArgb().let { "#%02x%02x%02x%02x".format(it shr 16 and 0xff, it shr 8 and 0xff, it and 0xff, it ushr 24) }
}

/** What the computer shown holds now, or null while its board is unread; `colors` is null where only the words are used. */
internal fun glanceOf(session: PhoneSession, at: Long, colors: PhoneGlance.Colors?): PhoneGlance? =
    session.taskBoard.value?.let {
        PhoneGlance.of(PhoneGlance.Computer(session.mac.value.pin, session.mac.value.name), it, onStage(session.cards.value), at, colors)
    }
