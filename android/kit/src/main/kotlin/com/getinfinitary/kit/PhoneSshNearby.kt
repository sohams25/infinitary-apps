package com.getinfinitary.kit

/** A computer on this network that takes a sign-in, announced with Remote Login on or answering the sweep. */
data class PhoneSshComputer(val name: String, val host: String, val port: Int, val swept: Boolean = false) {
    val id: String get() = "$host:$port"
}

/** The rules of Join by its address's list (the iPhone's `NearbyComputers`): which computers show, and which addresses the sweep tries. */
object PhoneSshNearby {
    /** The announced computers first, then each swept address no announcement already named. */
    fun merged(announced: List<PhoneSshComputer>, answered: List<PhoneSshComputer>): List<PhoneSshComputer> {
        val hosts = announced.map { it.host }.toSet()
        return announced + answered.filter { it.host !in hosts }
    }

    /**
     * The other addresses of this phone's own private IPv4 network (10/8, 172.16/12 and 192.168/16), at most the 254
     * around it, none for a network that is not private or too small to hold another computer.
     */
    fun sweepTargets(own: Int, prefix: Int): List<String> {
        val private = own ushr 24 == 10 || own ushr 20 == 0xAC1 || own ushr 16 == 0xC0A8
        if (!private) return emptyList()
        val mask = -1 shl (32 - prefix.coerceAtLeast(24))
        val network = own and mask
        val broadcast = network or mask.inv()
        return (network + 1 until broadcast).filter { it != own }.map(::text)
    }

    private fun text(value: Int) = "${value ushr 24}.${value ushr 16 and 0xFF}.${value ushr 8 and 0xFF}.${value and 0xFF}"

    /** Whether the bytes an address answered with begin an SSH banner. */
    fun isBanner(bytes: ByteArray, count: Int) = count >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "SSH-"
}
