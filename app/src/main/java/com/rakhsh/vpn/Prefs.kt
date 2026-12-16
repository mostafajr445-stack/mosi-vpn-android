package com.rakhsh.vpn

import android.content.Context

/**
 * User-tunable settings. Everything here is applied when the VPN starts, so
 * the UI tells the user to reconnect after changing something.
 */
data class Settings(
    val dns: String = "1.1.1.1, 8.8.8.8",
    val mtu: Int = 1500,
    val ipv6: Boolean = false,
    val bypassLan: Boolean = false,
    val splitMode: String = MODE_ALL,
    val splitApps: Set<String> = emptySet(),
) {
    companion object {
        const val MODE_ALL = "all"
        const val MODE_ONLY = "only"
        const val MODE_EXCLUDE = "exclude"

        val MODES = setOf(MODE_ALL, MODE_ONLY, MODE_EXCLUDE)
    }
}

object Prefs {
    private const val FILE = "rakhsh_settings"
    private const val KEY_DNS = "dns"
    private const val KEY_MTU = "mtu"
    private const val KEY_IPV6 = "ipv6"
    private const val KEY_BYPASS_LAN = "bypass_lan"
    private const val KEY_SPLIT_MODE = "split_mode"
    private const val KEY_SPLIT_APPS = "split_apps"

    const val DEFAULT_DNS = "1.1.1.1, 8.8.8.8"
    const val DEFAULT_MTU = 1500

    fun load(ctx: Context): Settings {
        val sp = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val mode = sp.getString(KEY_SPLIT_MODE, Settings.MODE_ALL) ?: Settings.MODE_ALL
        return Settings(
            dns = sp.getString(KEY_DNS, DEFAULT_DNS) ?: DEFAULT_DNS,
            mtu = sp.getInt(KEY_MTU, DEFAULT_MTU).coerceIn(1280, 9000),
            ipv6 = sp.getBoolean(KEY_IPV6, false),
            bypassLan = sp.getBoolean(KEY_BYPASS_LAN, false),
            splitMode = if (mode in Settings.MODES) mode else Settings.MODE_ALL,
            splitApps = sp.getStringSet(KEY_SPLIT_APPS, emptySet())?.toSet() ?: emptySet(),
        )
    }

    fun save(ctx: Context, settings: Settings) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_DNS, settings.dns)
            .putInt(KEY_MTU, settings.mtu.coerceIn(1280, 9000))
            .putBoolean(KEY_IPV6, settings.ipv6)
            .putBoolean(KEY_BYPASS_LAN, settings.bypassLan)
            .putString(KEY_SPLIT_MODE, settings.splitMode)
            .putStringSet(KEY_SPLIT_APPS, settings.splitApps)
            .apply()
    }

    fun splitLabel(ctx: Context): String {
        val settings = load(ctx)
        return when (settings.splitMode) {
            Settings.MODE_ONLY -> "Only ${settings.splitApps.size} selected app(s)"
            Settings.MODE_EXCLUDE -> "All apps except ${settings.splitApps.size}"
            else -> "All apps"
        }
    }
}
