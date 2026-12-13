package com.getinfinitary.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.getinfinitary.kit.JoinLink
import com.getinfinitary.kit.PhoneSshComputer
import com.getinfinitary.kit.PhoneSshNearby
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket

/** What the sweep of this network is doing. */
sealed interface Sweep {
    data object Idle : Sweep
    data class Sweeping(val addresses: Int) : Sweep
    data object Done : Sweep
    data object NoNetwork : Sweep
}

/**
 * Join by its address lists the computers on this network with Remote Login on (`_ssh._tcp`) while its sheet is open
 * (the iPhone's `NearbyComputers`). Only on the person's yes does it also try each address on this network for a sign-in
 * banner. It says where to try, never who to trust: the sign-in still asks for the fingerprint.
 */
class NearbySshComputers(context: Context, private val scope: CoroutineScope) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val announced = NearbyComputers(context, "_ssh._tcp.")
    private val answered = MutableStateFlow<List<PhoneSshComputer>>(emptyList())
    private val _sweep = MutableStateFlow<Sweep>(Sweep.Idle)
    val sweep: StateFlow<Sweep> = _sweep.asStateFlow()
    private var sweeping: Job? = null

    /** Whether Android refused the look at this network. */
    val failed: StateFlow<Boolean> = announced.refused

    val computers: StateFlow<List<PhoneSshComputer>> = combine(announced.found, answered) { found, swept ->
        PhoneSshNearby.merged(
            found.mapNotNull { computer ->
                val host = JoinLink.host(computer.address) ?: return@mapNotNull null
                PhoneSshComputer(computer.name, host, computer.address.substringAfterLast(':').toInt())
            },
            swept,
        )
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun start() = announced.start()

    fun stop() {
        announced.stop()
        sweeping?.cancel(); sweeping = null
        answered.value = emptyList()
        _sweep.value = Sweep.Idle
    }

    /** The person said yes: try each address on this phone's own private network for a sign-in banner. */
    fun sweepNetwork() {
        if (sweeping != null || _sweep.value == Sweep.Done) return
        val targets = localTargets()
        if (targets.isEmpty()) { _sweep.value = Sweep.NoNetwork; return }
        _sweep.value = Sweep.Sweeping(targets.size)
        sweeping = scope.launch {
            // A few at a time, so the sweep stays a gentle one on someone's network.
            val limit = Semaphore(24)
            coroutineScope {
                targets.map { host ->
                    async(Dispatchers.IO) {
                        if (limit.withPermit { answersSignIn(host) }) answered.update { (it + PhoneSshComputer(host, host, 22, swept = true)).sortedBy { computer -> computer.host } }
                    }
                }.awaitAll()
            }
            sweeping = null
            _sweep.value = Sweep.Done
        }
    }

    /**
     * The other addresses of the phone's own local network: Wi-Fi or Ethernet, never mobile data or a VPN, whose
     * neighbours are a carrier's or a far network's machines, not the person's computers.
     */
    private fun localTargets(): List<String> = runCatching {
        val network = connectivity.activeNetwork ?: return@runCatching emptyList()
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return@runCatching emptyList()
        val local = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!local || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@runCatching emptyList()
        connectivity.getLinkProperties(network)?.linkAddresses.orEmpty()
            .filter { it.address is Inet4Address }
            .flatMap { PhoneSshNearby.sweepTargets(it.address.address.fold(0) { value, byte -> value shl 8 or (byte.toInt() and 0xFF) }, it.prefixLength) }
            .distinct()
    }.getOrDefault(emptyList())

    /** Whether an address answers on port 22 with an SSH banner (`SSH-`), within a few seconds. */
    private fun answersSignIn(host: String): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, 22), 2000)
            socket.soTimeout = 2000
            val bytes = ByteArray(255)
            PhoneSshNearby.isBanner(bytes, socket.getInputStream().read(bytes))
        }
    }.getOrDefault(false)
}
