package com.getinfinitary.app

import android.Manifest
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.graphics.Color as AndroidColor
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.getinfinitary.kit.PhoneGlanceLink
import androidx.fragment.app.FragmentActivity

/** The one window: joining, Home or the removed screen, as PhoneHome says. */
class MainActivity : FragmentActivity() {
    private val home get() = (application as PhoneApp).home
    // Android 13 and later ask once, after the first computer is joined, whether card notifications may show.
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { keepListening() }
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { runOnUiThread { home.networkChanged() } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) intent?.let(::read)
        setContent {
            val appearance = (application as PhoneApp).appearance
            PhoneLook(appearance = appearance) {
                // The system bars' icons follow the look on screen, not only the system's own setting.
                val dark = LocalDark.current
                LaunchedEffect(dark) {
                    val bars = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                        else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    enableEdgeToEdge(bars, bars)
                }
                val screen by home.screen.collectAsState()
                val kept by home.kept.collectAsState()
                val adding by home.adding.collectAsState()
                // Own themes from a computer that was left or forgotten leave Yours with it.
                val pins = kept.all.map { it.pin }.toSet()
                LaunchedEffect(pins) { appearance.kept(pins); keepListening(); asked(pins) }
                when (val shown = screen) {
                    PhoneHome.Screen.Join -> JoinScreen(home)
                    is PhoneHome.Screen.Joined -> if (adding) JoinScreen(home) else key(shown.session) { PhoneWorkspace(home, shown.session, appearance) }
                    PhoneHome.Screen.Removed -> RemovedScreen(home)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    /**
     * An infinitary://join link opened from outside the app waits for the person's Join like a scanned one; an
     * infinitary://open link, which the widget and the shortcuts hold, opens the place it names; a tap on a card's
     * notification shows that card on its computer.
     */
    private fun read(intent: Intent) {
        if (intent.action == CardNotices.OPEN_CARD) {
            val pin = intent.getStringExtra(CardNotices.EXTRA_PIN) ?: return
            val card = intent.getStringExtra(CardNotices.EXTRA_CARD) ?: return
            home.openCard(pin, card)
            return
        }
        val link = intent.data ?: return
        if (intent.action != Intent.ACTION_VIEW || link.scheme != "infinitary") return
        if (link.host == "open") PhoneGlanceLink.parse(link.toString())?.let(home::tapped) else home.offer(link.toString())
    }

    /** The notification service runs while a computer is kept and notifications are allowed. */
    private fun keepListening() = NoticeService.keep(this, home.kept.value.shown != null)

    /** Asks Android once, as the iPhone asks once, once a computer is kept. */
    private fun asked(pins: Set<String>) {
        val saved = (application as PhoneApp).saved
        if (pins.isEmpty() || Build.VERSION.SDK_INT < 33 || saved.read(PhoneHome.ASKED_NOTIFICATIONS) != null) return
        saved.write(PhoneHome.ASKED_NOTIFICATIONS, "1")
        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onStart() {
        super.onStart()
        home.front()
        // Notifications turned on or off in Android's own settings while the app was away start or stop the listening here.
        keepListening()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
    }

    override fun onStop() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        (application as PhoneApp).glance.leaving()
        home.back()
        super.onStop()
    }
}
