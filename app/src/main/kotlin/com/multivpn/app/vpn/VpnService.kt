package com.multivpn.app.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService as AndroidVpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.multivpn.app.R
import com.multivpn.app.config.ProfileStore
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.network.ConnectionTrackerHolder
import com.multivpn.app.ui.MainActivity
import timber.log.Timber
import java.io.File
import java.net.DatagramSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * VPN service that runs the selected core binary as a local proxy process
 * and routes system traffic through it:
 *
 *  apps -> TUN (this service) -> [VpnPacketForwarder] -> SOCKS5 on
 *  127.0.0.1:10808 -> core binary -> upstream server.
 *
 * All blocking work (config write, process start/stop, tunnel setup) runs
 * on a single background executor; `onStartCommand` itself never blocks.
 */
class MultiVpnService : AndroidVpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var packetForwarder: VpnPacketForwarder? = null
    private val coreRunner = CoreProcessRunner()
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "vpn-service").apply { isDaemon = true }
    }
    private val limitExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "vpn-data-limit").apply { isDaemon = true }
    }
    private var limitTask: ScheduledFuture<*>? = null
    @Volatile
    private var limitReached = false
    private val stateLock = Any()
    private val destroyed = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat(buildNotification("Starting VPN..."))
        Timber.d("VPN Service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CONNECT -> executor.execute { connectAsync(intent) }
            ACTION_DISCONNECT -> executor.execute { disconnectAsync() }
            null -> {
                // START_STICKY restart without parameters: we have no binary
                // to run, so do not sit in the foreground doing nothing.
                Timber.w("Service restarted without intent, stopping")
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun connectAsync(intent: Intent) {
        val binaryPath = intent.getStringExtra(EXTRA_BINARY_PATH)
        if (binaryPath.isNullOrEmpty()) {
            Timber.e("No core binary path provided")
            updateNotification("No core selected")
            VpnState.update(this, VpnState.ERROR, "No core selected")
            stopSelf()
            return
        }

        val coreId = intent.getStringExtra(EXTRA_CORE_ID)
        if (!CoreConfig.isSupportedProxyCore(coreId)) {
            Timber.e("Unsupported core for VPN connection: $coreId")
            val message = "Unsupported core: $coreId — use sing-box, Xray or mihomo"
            updateNotification(message)
            VpnState.update(this, VpnState.ERROR, message)
            stopSelf()
            return
        }

        VpnState.update(this, VpnState.CONNECTING, coreId?.let { "Core: $it" } ?: "")

        if (coreRunner.isRunning()) {
            Timber.d("Core already running")
            return
        }

        ConnectionTrackerHolder.tracker.start()
        limitReached = false

        val prefs = PreferenceHelper(this)
        val settings = prefs.coreSettings(coreId ?: "sing-box")
        val profile = ProfileStore(this).activeProfile()
        val isMihomo = coreId.equals("clash", ignoreCase = true) ||
            coreId.equals("mihomo", ignoreCase = true)
        val configPath = File(filesDir, if (isMihomo) "core-config.yaml" else "core-config.json")
        try {
            configPath.writeText(
                CoreConfig.build(profile, settings, prefs.customConfig, coreId)
            )
        } catch (e: Exception) {
            Timber.e(e, "Failed to write core config")
            updateNotification("Failed to write core config: ${e.message}")
            VpnState.update(this, VpnState.ERROR, "Failed to write core config: ${e.message}")
            cleanup()
            stopSelf()
            return
        }

        try {
            coreRunner.start(binaryPath, configPath.absolutePath, coreId) { line ->
                Timber.d("core: $line")
                recordDomainFromLog(line)
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to start core")
            updateNotification("Core failed to start: ${e.message}")
            VpnState.update(this, VpnState.ERROR, "Core failed to start: ${e.message}")
            cleanup()
            stopSelf()
            return
        }

        if (!establishTunnel(prefs, settings.port)) {
            // Tunnel could not be created: do not leave a core running and a
            // foreground notification claiming the VPN is up.
            cleanup()
            updateNotification("Failed to establish tunnel")
            VpnState.update(this, VpnState.ERROR, "Failed to establish tunnel")
            stopSelf()
            return
        }

        updateNotification(
            "VPN active — traffic routed via ${CoreConfig.LOCAL_HOST}:${settings.port}"
        )
        val detail = buildString {
            append("Core: $coreId")
            if (profile != null) append(" • ${profile.name}")
        }
        VpnState.update(this, VpnState.CONNECTED, detail)
        startDataLimitMonitor(prefs.dataLimitMb)
    }

    private fun establishTunnel(prefs: PreferenceHelper, proxyPort: Int): Boolean {
        return synchronized(stateLock) {
            if (vpnInterface != null) return@synchronized true

            val builder = Builder()
                .setSession(getString(R.string.app_name))
                .setMtu(prefs.mtu.coerceIn(68, 1500))
                .addAddress(VPN_ADDRESS, 32)
                .addRoute("0.0.0.0", 0)
                // No "::/0" route: the packet forwarder is IPv4-only, an IPv6
                // default route would silently black-hole v6 traffic.
                .addDnsServer(validDnsOrFallback(prefs.dns))
                .addSearchDomain(DEFAULT_DOMAIN)

            // Per-app split tunneling: either selected apps bypass the tunnel
            // or they are the only apps routed through it.
            val splitMode = prefs.splitTunnelMode
            val splitPackages = prefs.perAppPackages
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (splitMode == "only") {
                splitPackages.forEach { pkg ->
                    try {
                        builder.addAllowedApplication(pkg)
                    } catch (e: Exception) {
                        Timber.w(e, "Invalid allowed package '$pkg', skipping")
                    }
                }
            } else if (splitMode == "bypass") {
                splitPackages.forEach { pkg ->
                    try {
                        builder.addDisallowedApplication(pkg)
                    } catch (e: Exception) {
                        Timber.w(e, "Invalid disallowed package '$pkg', skipping")
                    }
                }
            }

            if (prefs.bypassLan) {
                // Allow LAN traffic to bypass the tunnel.
                builder.addRoute("192.168.0.0", 16)
                builder.addRoute("10.0.0.0", 8)
                builder.addRoute("172.16.0.0", 12)
                // allowFamily() requires API 29; minSdk is 24.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    builder.allowFamily(android.system.OsConstants.AF_INET)
                }
            }

            val tun = try {
                builder.establish()
            } catch (e: Exception) {
                Timber.e(e, "Failed to establish VPN interface")
                null
            }
            if (tun == null) {
                Timber.e("Failed to establish VPN interface")
                return@synchronized false
            }
            vpnInterface = tun

            val forwarder = VpnPacketForwarder(
                tun,
                protectSocket = { socket: Socket -> protect(socket) },
                protectDatagram = { datagram: DatagramSocket -> protect(datagram) },
                proxyPort = proxyPort
            )
            packetForwarder = forwarder
            forwarder.start()
            true
        }
    }

    /**
     * `Builder.addDnsServer()` throws on anything that is not an IP literal
     * (hostnames, DoH URLs typed into Settings, ...). Validate up front and
     * fall back instead of crashing tunnel setup.
     */
    private fun validDnsOrFallback(raw: String): String {
        val dns = raw.trim()
        if (isIpv4Literal(dns)) return dns
        if (dns.isNotEmpty()) {
            Timber.w("DNS setting '$raw' is not an IPv4 literal, falling back to 8.8.8.8")
        }
        return DEFAULT_DNS
    }

    private fun isIpv4Literal(value: String): Boolean {
        val parts = value.split(".")
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } &&
                (part.toIntOrNull() ?: -1) in 0..255
        }
    }

    private fun recordDomainFromLog(line: String) {
        val match = DOMAIN_REGEX.find(line) ?: return
        val domain = match.groupValues[1]
        if (domain.equals("localhost", ignoreCase = true)) return
        try {
            ConnectionTrackerHolder.tracker.recordDomain(domain)
        } catch (e: Exception) {
            Timber.d(e, "Connection tracker not ready")
        }
    }

    private fun disconnectAsync() {
        Timber.d("Disconnecting VPN...")
        val wasLimitReached = limitReached
        cleanup()
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (wasLimitReached) {
            VpnState.update(this, VpnState.ERROR, getString(R.string.data_limit_reached))
        } else {
            VpnState.update(this, VpnState.DISCONNECTED)
        }
        stopSelf()
    }

    /**
     * Stops the tunnel once the configured traffic budget is used up.
     * TrafficStats deltas cover both directions since the tunnel started.
     */
    private fun startDataLimitMonitor(limitMb: Int) {
        stopDataLimitMonitor()
        if (limitMb <= 0) return
        val limitBytes = limitMb.toLong() * 1024L * 1024L
        limitTask = limitExecutor.scheduleWithFixedDelay(Runnable {
            if (!destroyed.get()) {
                val totals = try {
                    ConnectionTrackerHolder.tracker.currentTotals()
                } catch (e: Exception) {
                    null
                }
                val used = totals?.let { it.first + it.second }
                if (used != null && used >= limitBytes) {
                    limitReached = true
                    updateNotification(getString(R.string.data_limit_reached))
                    try {
                        executor.execute { disconnectAsync() }
                    } catch (e: Exception) {
                        Timber.w(e, "Could not schedule disconnect after data limit")
                    }
                    stopDataLimitMonitor()
                }
            }
        }, 5L, 5L, TimeUnit.SECONDS)
    }

    private fun stopDataLimitMonitor() {
        limitTask?.cancel(false)
        limitTask = null
    }

    /** Idempotent teardown of forwarder / tunnel / core, safe from any thread. */
    private fun cleanup() {
        stopDataLimitMonitor()
        synchronized(stateLock) {
            try {
                packetForwarder?.stop()
            } catch (e: Exception) {
                Timber.d(e, "Packet forwarder stop failed")
            }
            packetForwarder = null
            coreRunner.stop()
            try {
                vpnInterface?.close()
            } catch (e: Exception) {
                Timber.d(e, "TUN close failed")
            }
            vpnInterface = null
        }
        try {
            ConnectionTrackerHolder.tracker.stop()
        } catch (e: Exception) {
            Timber.d(e, "Connection tracker stop failed")
        }
    }

    override fun onDestroy() {
        destroyed.set(true)
        executor.shutdownNow()
        limitExecutor.shutdownNow()
        cleanup()
        // Keep an ERROR visible; otherwise the service ending means "off".
        if (VpnState.state != VpnState.ERROR) {
            VpnState.update(this, VpnState.DISCONNECTED)
        }
        super.onDestroy()
        Timber.d("VPN Service destroyed")
    }

    override fun onRevoke() {
        executor.execute { disconnectAsync() }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(text: String): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "VPN service", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        if (destroyed.get()) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    companion object {
        const val ACTION_CONNECT = "com.multivpn.app.VPN_CONNECT"
        const val ACTION_DISCONNECT = "com.multivpn.app.VPN_DISCONNECT"
        const val EXTRA_BINARY_PATH = "extra_binary_path"
        const val EXTRA_CORE_ID = "extra_core_id"
        private const val CHANNEL_ID = "vpn_service"
        private const val NOTIFICATION_ID = 1
        private const val VPN_ADDRESS = "10.8.0.2"
        private const val DEFAULT_DOMAIN = "."
        private const val DEFAULT_DNS = "8.8.8.8"
        private val DOMAIN_REGEX = Regex("([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+)")
    }
}
