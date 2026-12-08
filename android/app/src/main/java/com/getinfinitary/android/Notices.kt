package com.getinfinitary.android

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import com.getinfinitary.android.glance.GlanceLink
import com.getinfinitary.android.net.CardNews
import com.getinfinitary.android.net.CardNotice
import com.getinfinitary.android.net.Connection
import com.getinfinitary.android.net.Reach
import com.getinfinitary.android.net.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Whether Infinitary is on screen: while it is, Home shows each card itself and no notification is raised. */
object Foreground {
    var visible by mutableStateOf(false)
    /** Counts each return to the front, so Settings reads the notification switch again after the person used Android's. */
    var resumes by mutableIntStateOf(0)
}

/**
 * Card notifications (docs/android-app.md, "Card notifications"): one for each new card and each answered reply from one kept
 * computer, in the words the computer's own notification shows, and a tap opens that card on Home on that computer.
 * The iPhone is woken by Apple through Infinitary's relay; Android has no wake of ours, so [NoticeService] keeps the
 * phone's connections and this raises the notifications on the phone, from what each computer sends.
 *
 * The computer shown says nothing while Infinitary is on screen, where Home and the in-app notice show its cards; another
 * kept computer has no screen showing it, so it notifies on screen too, as an iPhone push from a computer not shown does.
 * Each notification is tagged with its computer's pin, so clearing one computer never touches another's.
 */
class Notices(private val context: Context, private val pin: String, private val name: () -> String, private val quietInFront: Boolean) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(NotificationChannel(CARDS, context.getString(R.string.phoneSettingsNotifications), NotificationManager.IMPORTANCE_HIGH))
    }

    fun deliver(news: CardNews) {
        // A card that left the stage, answered or closed anywhere, has nothing left to say.
        news.gone.forEach { manager.cancel(tag(pin, it), NOTICE_ID) }
        if ((quietInFront && Foreground.visible) || !allowed(context)) return
        news.notices.forEach(::post)
    }

    /** What this computer raised and is still in the shade is read. */
    fun clear() = forget(context, pin)

    private fun post(notice: CardNotice) {
        val tag = tag(pin, notice.cardId)
        val tap = PendingIntent.getActivity(context, tag.hashCode(), openCard(context, notice.cardId, pin),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(tag, NOTICE_ID, Notification.Builder(context, CARDS)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(context.getString(notice.ask))
            .setContentText(notice.body.substringBefore('\n'))
            .setStyle(Notification.BigTextStyle().bigText(notice.body))
            // With more than one computer kept, the notification names the one it came from, as the iPhone's subtitle does.
            .apply { if (Saved(context).kept.all.size > 1) setSubText(name()) }
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build())
    }

    companion object {
        const val CARDS = "cards"
        const val CONNECTION = "connection"
        const val NOTICE_ID = 1

        private fun tag(pin: String, cardId: String) = "$pin/$cardId"

        /**
         * The launch a notification's tap sends: the widget's card link, so a card of a computer not shown shows that
         * computer first, and a computer no longer kept ends at Home (docs/android-app.md, "The widget and the shortcuts").
         */
        fun openCard(context: Context, cardId: String, pin: String): Intent =
            Intent(Intent.ACTION_VIEW, GlanceLink.Card(cardId, pin).uri(), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        /** Removes every notification one computer raised, such as when it is forgotten; no other computer's is touched. */
        fun forget(context: Context, pin: String) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.activeNotifications.filter { it.id == NOTICE_ID && it.tag?.startsWith("$pin/") == true }.forEach { manager.cancel(it.tag, NOTICE_ID) }
        }

        /** Whether the person lets Infinitary show notifications: Android 13 asks, older Android allows them. */
        fun allowed(context: Context): Boolean =
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
}

/**
 * Keeps the phone's connections while the app is in the background, so a new card reaches it and [Notices] can raise it:
 * the computer shown, held with the screens through [Connection], and each other kept computer, which [Connection.watch]
 * listens to for its cards alone. Android requires the standing notification a foreground service shows; it names the
 * computer shown and whether it is in reach, and sits quietly at the bottom of the shade.
 */
class NoticeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching: Job? = null
    private var held: Session? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val kept = Saved(this).kept
        val mac = kept.shown ?: return START_NOT_STICKY.also { stopSelf() }
        // Another computer may show since the last start: the connection is then the new one's, taken afresh.
        val session = held?.takeIf { Connection.isCurrent(it) && it.mac.pin == mac.pin } ?: Connection.open(this, mac).also { held = it }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(Notices.CONNECTION, getString(R.string.phoneComputerTitle), NotificationManager.IMPORTANCE_MIN))
        startForeground(STANDING_ID, standing(session.computerName, session.reach),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        // Each start reads the kept list again, so a computer joined, shown, forgotten or removed since is listened to or let go.
        Connection.watch(this, kept.others)
        watching?.cancel()
        watching = scope.launch {
            snapshotFlow { session.computerName to session.reach }.collect { (name, reach) -> manager.notify(STANDING_ID, standing(name, reach)) }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        Connection.unwatchAll()
        // The connection ends with its last holder: the screens while the app is up, this service when it is not.
        held?.let(Connection::release)
        held = null
    }

    private fun standing(name: String, reach: Reach): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val state = getString(when (reach) { Reach.Live -> R.string.phoneReachLive; Reach.Reaching -> R.string.phoneReachReaching; Reach.OutOfReach -> R.string.phoneReachOutOfReach })
        return Notification.Builder(this, Notices.CONNECTION)
            .setSmallIcon(R.drawable.ic_notice).setContentTitle(name).setContentText(state)
            .setContentIntent(open).setOngoing(true).build()
    }

    companion object {
        private const val STANDING_ID = 2
        @Volatile var running = false
            private set

        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, NoticeService::class.java))

        /** Starts the service, or has a running one read the kept list again, while a computer is kept and notifications are on. */
        fun keep(context: Context) {
            if (Saved(context).kept.shown != null && Notices.allowed(context)) start(context) else stop(context)
        }
        fun stop(context: Context) { context.stopService(Intent(context, NoticeService::class.java)) }
    }
}

/**
 * Starts the listening again after the phone restarts or Infinitary is updated, which end the service, so notifications
 * keep arriving without the person opening the app first. Android lets a foreground service start from these two
 * broadcasts; a phone whose maker blocks starting at boot hears nothing until Infinitary is opened.
 */
class RestartReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching { NoticeService.keep(context) }
    }
}
