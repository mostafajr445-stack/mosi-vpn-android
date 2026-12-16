package com.rakhsh.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import hev.htproxy.TProxyService
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

/**
 * System-wide VPN:
 *
 *   apps -> VpnService tun fd -> hev-socks5-tunnel (lwip tun2socks)
 *        -> SOCKS5 127.0.0.1:1080 (rakhsh mixed inbound)
 *        -> rakhsh entry -> tunnel (shabdiz / carriers) -> exit server
 */
class RakhshVpnService : VpnService() {

    private var tun: ParcelFileDescriptor? = null

    @Volatile
    private var running = false

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Rakhsh VPN", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIF_ID, buildNotification("Connecting..."))
        val configPath = intent?.getStringExtra(EXTRA_CONFIG)
            ?: File(filesDir, "entry.toml").absolutePath

        if (!running) {
            running = true
            thread(name = "rakhsh-vpn-start") { startVpn(configPath) }
        }
        return START_STICKY
    }

    private fun startVpn(configPath: String) {
        try {
            if (!File(configPath).exists()) {
                throw IllegalStateException("config not found: $configPath")
            }
            VpnState.set("Starting rakhsh entry...")
            val rc = NativeBridge.nativeStart(configPath)
            if (rc != 0) {
                throw IllegalStateException("rakhsh entry failed to start (code $rc)")
            }
            if (!waitForSocks(SOCKS_WAIT_MS)) {
                throw IllegalStateException(
                    "rakhsh did not open 127.0.0.1:1080; check the [[inbound]] section of the config"
                )
            }
            if (!running) return

            VpnState.set("Opening VPN interface...")
            val builder = Builder()
                .setSession("Rakhsh VPN")
                .setMtu(MTU)
                .addAddress("198.18.0.1", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addAddress("fc00::1", 64)
                .addRoute("::", 0)
                .addDnsServer("2606:4700:4700::1111")
            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: Exception) {
                // keep going; some ROMs dislike addDisallowedApplication here
            }
            val pfd = builder.establish()
                ?: throw IllegalStateException("VPN permission was not granted")
            tun = pfd

            val configFile = File(cacheDir, "hev-socks5-tunnel.yml")
            configFile.writeText(
                """
                tunnel:
                  mtu: $MTU
                  ipv4: 198.18.0.1
                  ipv6: 'fc00::1'
                socks5:
                  port: $SOCKS_PORT
                  address: 127.0.0.1
                  udp: 'udp'
                misc:
                  log-level: warn
                """.trimIndent()
            )

            val ok = TProxyService.TProxyStartService(configFile.absolutePath, pfd.fd)
            if (!ok) {
                throw IllegalStateException("hev-socks5-tunnel failed to start")
            }

            VpnState.set("Connected")
            updateNotification("Connected")
        } catch (e: Exception) {
            VpnState.set("Error: ${e.message}")
            stopVpn()
            stopSelf()
        }
    }

    private fun waitForSocks(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress("127.0.0.1", SOCKS_PORT), 200)
                }
                return true
            } catch (_: Exception) {
                Thread.sleep(200)
            }
        }
        return false
    }

    private fun stopVpn() {
        try {
            TProxyService.TProxyStopService()
        } catch (_: Throwable) {
        }
        try {
            tun?.close()
        } catch (_: Throwable) {
        }
        tun = null
        try {
            NativeBridge.nativeStop()
        } catch (_: Throwable) {
        }
        if (running) {
            running = false
            VpnState.set("Disconnected")
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onRevoke() {
        stopVpn()
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    private fun buildNotification(text: String): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Rakhsh VPN")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification(text))
    }

    companion object {
        const val ACTION_STOP = "com.rakhsh.vpn.STOP"
        const val EXTRA_CONFIG = "config"
        private const val CHANNEL_ID = "rakhsh_vpn"
        private const val NOTIF_ID = 1
        private const val SOCKS_PORT = 1080
        private const val MTU = 1500
        private const val SOCKS_WAIT_MS = 15_000L
    }
}
