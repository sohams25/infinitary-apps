package com.getinfinitary.android.net

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.getinfinitary.android.Foreground
import com.getinfinitary.android.NoticeService
import com.getinfinitary.android.Notices
import com.getinfinitary.android.Saved
import com.getinfinitary.android.glance.GlanceStore
import com.getinfinitary.android.glance.GlanceWriter

/**
 * The connections the app holds (docs/android.md, "Card notifications"). The computer shown has the one the screens and
 * the service share: each holder takes it with [open] and gives it back with [release], and it ends when the last one
 * has. Each other kept computer has one of its own while the service runs ([watch]), which only listens for its cards.
 * A computer never has two: showing one ends its listening connection first, and the one shown before is listened to.
 */
object Connection {
    private var session: Session? = null
    private var notices: Notices? = null
    private var glance: GlanceWriter? = null
    private var holders = 0
    private val watched = mutableMapOf<String, Session>()

    /**
     * Told, with the computer's name, when a computer removed this phone and was forgotten, so the screens show what is
     * left; `shown` says whether it was the computer shown, the only one the screens then name.
     */
    var onRemoved: ((name: String, shown: Boolean) -> Unit)? = null

    /**
     * The newest card news of the computer shown while Infinitary is on screen, which the in-app notice shows in the
     * notification's place (docs/ios.md, "Changes show at the tap", the in-app notice); null once read or gone.
     */
    var inApp by mutableStateOf<CardNotice?>(null)
    /** Moves with each news [inApp] shows, so a reply's notice that repeats the last one's words still gets its own wait. */
    var inAppHeard by mutableStateOf(0)
        private set

    fun open(context: Context, mac: JoinedMac, sample: Boolean = false): Session {
        val app = context.applicationContext
        val kept = session
        // A computer is its pin: a record renamed once the computer told its name is still the connection that is held.
        if (kept != null && kept.mac.pin == mac.pin) { holders++; return kept }
        end()
        watched.remove(mac.pin)?.stop()
        holders = 1
        // The sample sends no card news and is never removed by a computer (docs/android.md, "The sample").
        return Session(app, mac, if (sample) SampleHome(app) else null) { removed(app, mac) }.also {
            if (!sample) {
                val shown = Notices(app, mac.pin, it::computerName, quietInFront = true).also { notices = it }
                // Shown on screen, such as after a tap on its notification, its cards are on Home: what waited in the shade is read.
                if (Foreground.visible) shown.clear()
                it.onNews = { news -> shown.deliver(news); heard(news) }
                it.onRoutes = readdress(app, mac)
                // The Home Screen widget's record follows this connection; the sample writes nothing (docs/android.md).
                glance = GlanceWriter(app, it).also { writer -> writer.start() }
            }
            session = it
            it.start()
        }
    }

    /**
     * Listens to each of [others] for its cards, apart from the computer shown, and lets go of any computer no longer
     * among them. Each is a connection of its own, as the shown one is, and its notifications show even while
     * Infinitary is on screen, since no screen shows that computer.
     */
    fun watch(context: Context, others: List<JoinedMac>) {
        val app = context.applicationContext
        val wanted = others.filter { it.pin != session?.mac?.pin }.associateBy { it.pin }
        (watched.keys - wanted.keys).forEach { watched.remove(it)?.stop() }
        for ((pin, mac) in wanted) {
            if (pin in watched) continue
            watched[pin] = Session(app, mac) { removed(app, mac) }.also {
                it.onNews = Notices(app, pin, it::computerName, quietInFront = false)::deliver
                it.onRoutes = readdress(app, mac)
                it.start()
            }
        }
    }

    /** A welcome's addresses outlive the app, so a computer whose address changed is still reached on relaunch. */
    private fun readdress(app: Context, mac: JoinedMac): (List<String>) -> Unit =
        { routes -> Saved(app).let { saved -> saved.kept = saved.kept.readdressed(mac.pin, routes) } }

    /** Lets go of every listening connection; the one shown stays with its holders. */
    fun unwatchAll() {
        watched.values.forEach(Session::stop)
        watched.clear()
    }

    /** Whether a computer has a listening connection now. */
    fun watching(pin: String) = pin in watched

    private fun heard(news: CardNews) {
        val showing = inApp
        if (showing != null && showing.cardId in news.gone) inApp = null
        if (Foreground.visible) news.notices.lastOrNull()?.let { inApp = it; inAppHeard++ }
    }

    /** Gives back a holder of [held]; a holder of a connection that another computer's replaced has nothing to give back. */
    fun release(held: Session) {
        if (session === held && holders > 0 && --holders == 0) end()
    }

    /** Whether [held] is still the connection the app holds. */
    fun isCurrent(held: Session) = session === held

    /** The app is in front: Home shows the cards, so the notifications waiting for them are read. */
    fun read() { notices?.clear() }

    /** The app is in front again: the held connection looks at once instead of waiting out its pause. */
    fun look() { session?.look(); watched.values.forEach(Session::look) }

    /** Writes the widget's record from what the held connection knows now (Check what's waiting does, once its reads answered). */
    fun writeGlance() { glance?.write(force = true) }

    /** The app goes to the background: the widget's record is written once more. */
    fun background() { glance?.write(force = true) }

    private fun end() {
        glance?.stop(); glance = null
        session?.stop(); session = null
        notices = null
        inApp = null
        holders = 0
    }

    // The computer took this phone off its list: that computer alone is forgotten, with the screens up or not.
    private fun removed(app: Context, mac: JoinedMac) {
        val saved = Saved(app)
        val shown = saved.kept.shown?.pin == mac.pin
        saved.kept = saved.kept.forget(mac.pin)
        Notices.forget(app, mac.pin)
        if (session?.mac?.pin == mac.pin) end()
        watched.remove(mac.pin)?.stop()
        // The computer removed this phone: the widget names no computer until another shows and is read.
        if (saved.kept.shown == null || GlanceStore.read(app)?.computer?.pin == mac.pin) GlanceStore.clear(app)
        if (saved.kept.shown == null) NoticeService.stop(app)
        else if (NoticeService.running) NoticeService.start(app)
        onRemoved?.invoke(mac.name, shown)
    }
}
