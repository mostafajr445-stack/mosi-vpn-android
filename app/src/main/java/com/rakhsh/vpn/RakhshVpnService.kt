package com.rakhsh.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import hev.htproxy.TProxyService
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.net.InetAddress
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

    @Volatile
    private var nativeStarted = false

    @Volatile
    private var tproxyStarted = false

    @Volatile
    private var pingStop = true

    @Volatile
    private var lastError: String? = null

    private var pingThread: Thread? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIF_ID, buildNotification("Connecting…"))
        val configPath = intent?.getStringExtra(EXTRA_CONFIG)
            ?: File(filesDir, "entry.toml").absolutePath

        if (!running) {
            running = true
            lastError = null
            VpnState.markBusy(true)
            VpnState.markConnected(false)
            VpnState.setPing(null)
            VpnState.set("Starting rakhsh entry…")
            thread(name = "rakhsh-vpn-start") { startVpn(configPath) }
        }
        return START_STICKY
    }

    private fun startVpn(configPath: String) {
        try {
            if (!File(configPath).exists()) {
                throw IllegalStateException("config not found: $configPath")
            }
            val settings = Prefs.load(this)

            val rc = NativeBridge.nativeStart(configPath)
            if (rc != 0) {
                throw IllegalStateException("rakhsh entry failed to start (code $rc)")
            }
            nativeStarted = true
            if (!running) return

            VpnState.set("Waiting for local proxy…")
            if (!waitForSocks(SOCKS_WAIT_MS)) {
                throw IllegalStateException(
                    "rakhsh did not open 127.0.0.1:1080; check the [[inbound]] section of the config"
                )
            }
            if (!running) return

            VpnState.set("Opening VPN interface…")
            val builder = Builder()
                .setSession("Rakhsh VPN")
                .setMtu(settings.mtu)
                .addAddress("198.18.0.1", 32)
                .addRoute("0.0.0.0", 0)

            val dns = settings.dns
                .split(',', ' ', '\n', '\t')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            val v4Dns = dns.filter { isIpv4(it) }.take(4)
            val v6Dns = dns.filter { it.contains(':') }.take(4)
            (v4Dns.ifEmpty { listOf("1.1.1.1") }).forEach { addDns(builder, it) }

            // The exit in this setup has no IPv6. Routing IPv6 into the VPN
            // makes IPv6-first apps (Google, Speedtest, ...) hang, so it is
            // opt-in and off by default.
            if (settings.ipv6) {
                builder.addAddress("fc00::1", 64)
                builder.addRoute("::", 0)
                (v6Dns.ifEmpty { listOf("2606:4700:4700::1111") }).forEach { addDns(builder, it) }
            }

            if (settings.bypassLan && Build.VERSION.SDK_INT >= 33) {
                applyLanBypass(builder)
            }
            applySplitTunnel(builder, settings)

            val pfd = builder.establish()
                ?: throw IllegalStateException("VPN permission was not granted")
            tun = pfd
            if (!running) {
                pfd.close()
                tun = null
                return
            }

            val configFile = File(cacheDir, "hev-socks5-tunnel.yml")
            configFile.writeText(
                """
                tunnel:
                  mtu: ${settings.mtu}
                  ipv4: 198.18.0.1
                  ipv6: 'fc00::1'
                socks5:
                  port: $SOCKS_PORT
                  address: 127.0.0.1
                  udp: 'udp'
                misc:
                  connect-timeout: 10000
                  tcp-read-write-timeout: 300000
                  udp-read-write-timeout: 120000
                  log-level: warn
                """.trimIndent()
            )

            val ok = TProxyService.TProxyStartService(configFile.absolutePath, pfd.fd)
            if (!ok) {
                throw IllegalStateException("hev-socks5-tunnel failed to start")
            }
            tproxyStarted = true

            if (!running) {
                stopVpn()
                return
            }

            VpnState.set("Connected")
            VpnState.markConnected(true)
            VpnState.markBusy(false)
            updateNotification("Connected")
            startPingLoop()
        } catch (e: Exception) {
            val message = e.message ?: e.javaClass.simpleName
            lastError = "Error: $message"
            VpnState.set(lastError!!)
            stopVpn(keepStatus = true)
            stopSelf()
        }
    }

    private fun applySplitTunnel(builder: Builder, settings: Settings) {
        when (settings.splitMode) {
            Settings.MODE_ONLY -> {
                if (settings.splitApps.isEmpty()) {
                    throw IllegalStateException("Per-app proxy: no apps selected")
                }
                var added = 0
                settings.splitApps.forEach { pkg ->
                    try {
                        builder.addAllowedApplication(pkg)
                        added++
                    } catch (_: Exception) {
                        // App was uninstalled since it was selected.
                    }
                }
                if (added == 0) {
                    throw IllegalStateException("Per-app proxy: selected apps are not installed")
                }
            }
            Settings.MODE_EXCLUDE -> {
                try {
                    builder.addDisallowedApplication(packageName)
                } catch (_: Exception) {
                }
                settings.splitApps.forEach { pkg ->
                    if (pkg != packageName) {
                        try {
                            builder.addDisallowedApplication(pkg)
                        } catch (_: Exception) {
                        }
                    }
                }
            }
            else -> {
                // Never route this app's own socket to the tunnel server.
                try {
                    builder.addDisallowedApplication(packageName)
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun applyLanBypass(builder: Builder) {
        // VpnService.Builder.excludeRoute / IpPrefix need Android 13.
        val prefixes = listOf(
            "10.0.0.0/8",
            "172.16.0.0/12",
            "192.168.0.0/16",
            "169.254.0.0/16",
            "224.0.0.0/4",
            "255.255.255.255/32"
        )
        prefixes.forEach { prefix ->
            try {
                val address = prefix.substringBefore('/')
                val length = prefix.substringAfter('/').toInt()
                builder.excludeRoute(IpPrefix(InetAddress.getByName(address), length))
            } catch (_: Exception) {
            }
        }
    }

    private fun addDns(builder: Builder, server: String) {
        try {
            builder.addDnsServer(server)
        } catch (_: Exception) {
            // Skip malformed DNS entries; at least one valid server is added above.
        }
    }

    private fun isIpv4(value: String): Boolean {
        val parts = value.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 &&
                part.all { it.isDigit() } && part.toInt() in 0..255
        }
    }

    private fun waitForSocks(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (!running) return false
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", SOCKS_PORT), 200)
                }
                return true
            } catch (_: Exception) {
                Thread.sleep(200)
            }
        }
        return false
    }

    // ---------------------------------------------------------------- ping

    private fun startPingLoop() {
        pingStop = false
        pingThread = thread(name = "rakhsh-ping") {
            while (!pingStop) {
                val ms = measurePing()
                if (pingStop) break
                VpnState.setPing(ms)
                updateNotification(if (ms != null) "Connected · $ms ms" else "Connected")
                try {
                    Thread.sleep(PING_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
    }

    private fun measurePing(): Int? {
        val targets = listOf(
            Triple(byteArrayOf(1, 1, 1, 1), 80, "one.one.one.one"),
            Triple(byteArrayOf(8, 8, 8, 8), 80, "dns.google")
        )
        for ((ip, port, host) in targets) {
            if (pingStop) return null
            val rtt = measureSocksRequest(ip, port, host)
            if (rtt != null) return rtt
        }
        return null
    }

    /**
     * SOCKS5 CONNECT to a real host plus an HTTP HEAD request through the
     * tunnel. The CONNECT reply is produced by the local entry and comes back
     * in ~0 ms, so it is useless as a latency value; the first byte of the
     * HTTP response has actually travelled entry -> exit -> target and back.
     */
    private fun measureSocksRequest(ip: ByteArray, port: Int, host: String): Int? {
        return try {
            Socket().use { socket ->
                socket.soTimeout = 3000
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress("127.0.0.1", SOCKS_PORT), 1500)
                val out = socket.getOutputStream()
                val input = socket.getInputStream()

                out.write(byteArrayOf(5, 1, 0))
                out.flush()
                val greeting = ByteArray(2)
                readFully(input, greeting)
                if ((greeting[0].toInt() and 0xff) != 5 || greeting[1].toInt() != 0) {
                    return null
                }

                val request = ByteArray(4 + ip.size + 2)
                request[0] = 5
                request[1] = 1
                request[2] = 0
                request[3] = 1
                ip.copyInto(request, 4)
                request[4 + ip.size] = (port shr 8).toByte()
                request[5 + ip.size] = port.toByte()
                out.write(request)
                out.flush()

                val head = ByteArray(4)
                readFully(input, head)
                if ((head[0].toInt() and 0xff) != 5 || head[1].toInt() != 0) {
                    return null
                }
                val addressLength = when (head[3].toInt() and 0xff) {
                    1 -> 4
                    4 -> 16
                    3 -> {
                        val length = input.read()
                        if (length < 0) return null
                        length
                    }
                    else -> return null
                }
                readFully(input, ByteArray(addressLength + 2))

                val http = (
                    "HEAD / HTTP/1.1\r\n" +
                        "Host: $host\r\n" +
                        "User-Agent: RakhshPing\r\n" +
                        "Connection: close\r\n\r\n"
                    ).toByteArray(Charsets.US_ASCII)
                val started = System.nanoTime()
                out.write(http)
                out.flush()
                if (input.read() < 0) return null
                ((System.nanoTime() - started) / 1_000_000L).toInt()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray) {
        var offset = 0
        while (offset < buffer.size) {
            val count = input.read(buffer, offset, buffer.size - offset)
            if (count < 0) throw EOFException()
            offset += count
        }
    }

    // --------------------------------------------------------------- stop

    @Synchronized
    private fun stopVpn(keepStatus: Boolean = false) {
        running = false
        pingStop = true
        pingThread?.interrupt()
        pingThread = null
        VpnState.setPing(null)

        if (tproxyStarted) {
            try {
                TProxyService.TProxyStopService()
            } catch (_: Throwable) {
            }
            tproxyStarted = false
        }
        try {
            tun?.close()
        } catch (_: Throwable) {
        }
        tun = null
        if (nativeStarted) {
            try {
                NativeBridge.nativeStop()
            } catch (_: Throwable) {
            }
            nativeStarted = false
        }

        VpnState.markConnected(false)
        VpnState.markBusy(false)
        if (!keepStatus) {
            VpnState.set(lastError ?: "Disconnected")
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onRevoke() {
        VpnState.set("VPN permission revoked")
        stopVpn(keepStatus = true)
        stopSelf()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    // --------------------------------------------------------- notification

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, RakhshVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Rakhsh VPN")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_rakhsh)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(
                Notification.Action.Builder(R.drawable.ic_stat_rakhsh, "Disconnect", stop).build()
            )
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
    }

    companion object {
        const val ACTION_STOP = "com.rakhsh.vpn.STOP"
        const val EXTRA_CONFIG = "config"
        private const val CHANNEL_ID = "rakhsh_vpn"
        private const val NOTIF_ID = 1
        private const val SOCKS_PORT = 1080
        private const val SOCKS_WAIT_MS = 15_000L
        private const val PING_INTERVAL_MS = 4000L
    }
}
