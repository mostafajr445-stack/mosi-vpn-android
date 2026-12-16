package com.rakhsh.vpn

/** Tiny shared state the activity polls for the status line. */
object VpnState {
    @Volatile
    var status: String = "Disconnected"

    fun set(value: String) {
        status = value
    }
}
