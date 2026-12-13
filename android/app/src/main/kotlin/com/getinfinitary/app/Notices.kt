// Ported from the community Android app by Leonardo Diego (upstream pull request #421, MIT License).
package com.getinfinitary.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.getinfinitary.kit.PhoneCardNews
import com.getinfinitary.kit.PhoneCardNotice
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneReach
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Card notifications (`docs/android.md`, "Card notifications"): one for each card a computer sends and each answered
 * reply, in the words the computer's own notification shows, and a tap opens that card on its computer. Each is tagged with
 * its computer's pin, so a card leaving one computer's stage, or forgetting a computer, takes down only that computer's.
 */
class CardNotices(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(NotificationChannel(CARDS, PhoneMessages.`phoneSettingsNotifications`(), NotificationManager.IMPORTANCE_HIGH))
    }

    /**
     * Raises what [news] says for the computer with [pin]: a card that left the stage, was answered, closed or read has
     * nothing left to say, so its notification goes; [quiet] holds back the new ones while Home shows the cards itself.
     */
    fun deliver(pin: String, computer: String, news: PhoneCardNews, quiet: Boolean, several: Boolean) {
        news.gone.forEach { manager.cancel(tag(pin, it), NOTICE_ID) }
        if (quiet || !allowed(context)) return
        news.notices.forEach { post(pin, computer.takeIf { several }, it) }
    }

    /** Takes down what one computer raised and is still in the shade, such as when it is shown or forgotten; no other computer's is touched. */
    fun clear(pin: String) {
        manager.activeNotifications.filter { it.id == NOTICE_ID && it.tag?.startsWith("$pin/") == true }.forEach { manager.cancel(it.tag, NOTICE_ID) }
    }

    private fun post(pin: String, computer: String?, notice: PhoneCardNotice) {
        val tag = tag(pin, notice.cardId)
        // Each card's tap carries its own address, so Android never folds two cards' taps into one PendingIntent.
        val tap = PendingIntent.getActivity(context, 0, open(context, pin, notice.cardId).setData(Uri.fromParts("infinitary-card", tag, null)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(tag, NOTICE_ID, Notification.Builder(context, CARDS)
            .setSmallIcon(R.drawable.ic_stat_infinitary)
            .setContentTitle(notice.title)
            .setContentText(notice.body.substringBefore('\n'))
            .setStyle(Notification.BigTextStyle().bigText(notice.body))
            // With more than one computer kept, the notification names the one it came from, as the iPhone's subtitle does.
            .apply { computer?.let(::setSubText) }
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build())
    }

    companion object {
        const val CARDS = "cards"
        const val CONNECTION = "connection"
        const val OPEN_CARD = "com.getinfinitary.app.OPEN_CARD"
        const val EXTRA_PIN = "pin"
        const val EXTRA_CARD = "card"
        private const val NOTICE_ID = 1

        private fun tag(pin: String, cardId: String) = "$pin/$cardId"

        /** The launch a tap sends: the card on its computer, shown first when another computer is shown. */
        fun open(context: Context, pin: String, cardId: String): Intent =
            Intent(OPEN_CARD, null, context, MainActivity::class.java).putExtra(EXTRA_PIN, pin).putExtra(EXTRA_CARD, cardId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        /** Whether the person lets Infinitary show card notifications: the app's notifications, and its cards channel, on. */
        fun allowed(context: Context): Boolean {
            val compat = NotificationManagerCompat.from(context)
            return compat.areNotificationsEnabled() && compat.getNotificationChannel(CARDS)?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }
}

/**
 * Keeps each kept computer's session connected while the app is in the background, so a new card reaches the phone and
 * [CardNotices] can raise it. Android requires the standing notification a foreground service shows; it names the computer
 * shown and whether it is in reach, and sits quietly at the bottom of the shade. It replaces the wake Firebase Cloud
 * Messaging would give (`docs/android.md`, "Card notifications"): nothing of the person's work passes through a service of ours.
 */
class NoticeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val home get() = (application as PhoneApp).home
    private var watching: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (home.kept.value.shown == null) { stopSelf(); return START_NOT_STICKY }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CardNotices.CONNECTION, PhoneMessages.`phoneComputerTitle`(), NotificationManager.IMPORTANCE_MIN))
        startForeground(STANDING_ID, standing(home.kept.value.shown!!.name, null),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        home.listen(true)
        watching?.cancel()
        watching = scope.launch {
            // The service never outlives the last computer kept, however it was forgotten.
            launch { home.kept.collect { if (it.shown == null) stopSelf() } }
            home.screen.flatMapLatest { screen ->
                val session = (screen as? PhoneHome.Screen.Joined)?.session
                if (session == null) flowOf(null) else combine(session.mac, session.reach) { mac, reach -> mac.name to reach }
            }.collect { standing -> standing?.let { manager.notify(STANDING_ID, standing(it.first, it.second)) } }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        home.listen(false)
    }

    private fun standing(name: String, reach: PhoneReach?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val state = when (reach) {
            PhoneReach.InReach -> PhoneMessages.`phoneReachLive`()
            PhoneReach.Reaching, PhoneReach.CatchingUp -> PhoneMessages.`phoneReachReaching`()
            else -> PhoneMessages.`phoneReachOutOfReach`()
        }
        return Notification.Builder(this, CardNotices.CONNECTION)
            .setSmallIcon(R.drawable.ic_stat_infinitary).setContentTitle(name).setContentText(state)
            .setContentIntent(open).setOngoing(true).build()
    }

    companion object {
        private const val STANDING_ID = 2

        /** Starts the service, or has a running one read the kept computers again, while a computer is kept and notifications are on; otherwise stops it. */
        fun keep(context: Context, kept: Boolean) {
            val service = Intent(context, NoticeService::class.java)
            if (kept && CardNotices.allowed(context)) ContextCompat.startForegroundService(context, service) else context.stopService(service)
        }
    }
}

/**
 * Starts the listening again after the phone restarts or Infinitary is updated, which end the service, so notifications
 * keep arriving without the person opening the app first. A phone whose maker blocks starting at boot hears nothing until
 * Infinitary is opened.
 */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val home = (context.applicationContext as PhoneApp).home
        runCatching { NoticeService.keep(context, home.kept.value.shown != null) }
    }
}
