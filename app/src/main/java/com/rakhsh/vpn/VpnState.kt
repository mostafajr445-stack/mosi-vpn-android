package com.rakhsh.vpn

/** Tiny shared state the activity polls for the status line. */
object VpnState {
    @Volatile
    var status: String = "Disconnected"

    @Volatile
    var connected: Boolean = false

    @Volatile
    var busy: Boolean = false

    @Volatile
    var pingMs: Int? = null

    fun set(value: String) {
        status = value
    }

    fun markConnected(value: Boolean) {
        connected = value
    }

    fun markBusy(value: Boolean) {
        busy = value
    }

    fun setPing(value: Int?) {
        pingMs = value
    }
}
