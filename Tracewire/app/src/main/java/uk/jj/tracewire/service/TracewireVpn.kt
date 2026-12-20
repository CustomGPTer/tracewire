// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uk.jj.tracewire.MainActivity
import uk.jj.tracewire.R
import uk.jj.tracewire.TracewireApp
import uk.jj.tracewire.engine.Engine
import uk.jj.tracewire.engine.EngineConfig
import uk.jj.tracewire.engine.Ip
import uk.jj.tracewire.engine.NetHooks
import uk.jj.tracewire.engine.Proto
import uk.jj.tracewire.engine.TunIO
import uk.jj.tracewire.ui.Fmt
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * The local VPN. Nothing is sent to any server of ours: the tunnel exists only on the phone so
 * Tracewire can see each app's connections, and every packet is forwarded to where it was going.
 */
class TracewireVpn : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunFd: ParcelFileDescriptor? = null
    private var engine: Engine? = null
    private var collector: Monitor.Collector? = null
    private var loop: Job? = null
    @Volatile private var onMobile = false
    @Volatile private var onWifi = true
    @Volatile private var roaming = false
    @Volatile private var screenOn = true
    @Volatile private var foreground: Int? = null
    private var doh: Doh? = null
    private var screenReceiver: android.content.BroadcastReceiver? = null
    private val ruleListener: () -> Unit = { engine?.recheck() }
    @Volatile private var upstream: InetAddress = InetAddress.getByAddress(byteArrayOf(9, 9, 9, 9))
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private val graph get() = (application as TracewireApp).graph

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { graph.settings.setWantRunning(false); shutdown(null); return START_NOT_STICKY }
            null -> {
                // Android restarting the service after it was killed. Tracewire only starts when the
                // user asks (in the app, the tile or the widget), so it never knocks another VPN off by itself.
                stopSelf(startId); return START_NOT_STICKY
            }
            else -> start() // ACTION_START, or Android's own "Always-on VPN" setting if the user turned it on
        }
        return START_NOT_STICKY
    }

    private fun start() {
        startForegroundCompat(buildNotification(null))
        if (engine?.isRunning == true) return
        graph.monitor.setStatus(Monitor.Status(Monitor.Phase.STARTING))
        val pfd = try {
            Builder()
                .setSession("Tracewire")
                .setMtu(MTU)
                .addAddress(TUN4, 24)
                .addAddress(TUN6, 64)
                .addRoute("0.0.0.0", 0)
                .addRoute("::", 0)
                .addDnsServer(DNS4)
                .addDnsServer(DNS6)
                .addDisallowedApplication(packageName)
                .setBlocking(true)
                .setMetered(false)
                .setConfigureIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                .establish()
        } catch (e: Exception) { null }
        if (pfd == null) {
            shutdown("Android did not allow the monitor to start. Open Tracewire and tap Start.")
            return
        }
        tunFd = pfd
        watchNetwork()
        val tun = object : TunIO {
            val input = FileInputStream(pfd.fileDescriptor)
            val output = FileOutputStream(pfd.fileDescriptor)
            override fun read(buf: ByteArray): Int = input.read(buf)
            override fun write(buf: ByteArray, off: Int, len: Int) = output.write(buf, off, len)
            override fun close() { try { pfd.close() } catch (_: Exception) {} }
        }
        val cm = getSystemService(ConnectivityManager::class.java)
        val hooks = object : NetHooks {
            override fun protect(s: Socket) = this@TracewireVpn.protect(s)
            override fun protect(s: DatagramSocket) = this@TracewireVpn.protect(s)
            override fun uidFor(proto: Int, local: InetSocketAddress, remote: InetSocketAddress): Int =
                cm.getConnectionOwnerUid(if (proto == Proto.TCP) OsConstants.IPPROTO_TCP else OsConstants.IPPROTO_UDP, local, remote)
            override fun upstreamDns(): InetAddress = upstream
            override fun verdict(flow: uk.jj.tracewire.engine.FlowRecord, named: Boolean) = graph.firewall.verdict(flow, named)
            override fun resolve(query: ByteArray, done: (ByteArray?) -> Unit) = doh?.resolve(query, done) ?: false
        }
        doh = Doh({ graph.settings.v.dns }, { upstream }).also { graph.dohHealth = it.health }
        screenOn = getSystemService(android.os.PowerManager::class.java).isInteractive
        watchScreen()
        graph.firewall.situation = {
            uk.jj.tracewire.firewall.Situation(
                net = if (onMobile) uk.jj.tracewire.firewall.Net.MOBILE else if (onWifi) uk.jj.tracewire.firewall.Net.WIFI else uk.jj.tracewire.firewall.Net.OTHER,
                roaming = roaming, screenOn = screenOn, foreground = foreground, now = System.currentTimeMillis(),
                isNewApp = graph.firewall::isNewApp,
            )
        }
        graph.firewall.onChange(ruleListener)
        val e = Engine(tun, hooks, EngineConfig(Ip.parse(DNS4), Ip.parse(DNS6), MTU))
        engine = e
        val cap = graph.pcap
        e.tap = { b, o, l -> cap.write(b, o, l) }
        val c = graph.monitor.Collector(e, onMobile = { onMobile })
        collector = c
        e.start()
        graph.settings.setWantRunning(true)
        graph.settings.markWatched()
        val since = System.currentTimeMillis()
        graph.monitor.setStatus(Monitor.Status(Monitor.Phase.RUNNING, since))
        WatchTile.refresh(this); try { Widgets.update(this) } catch (_: Exception) {}
        loop = scope.launch {
            var n = 0
            val power = getSystemService(android.os.PowerManager::class.java)
            while (isActive) {
                // Once a second while the screen is on; every 5 seconds when it's off, to save battery.
                val awake = power.isInteractive
                delay(if (awake) 1000 else 5000)
                try {
                    if (awake) refreshForeground()
                    val batch = c.collect()
                    graph.watchdog.onBatch(batch, awake)
                    if (awake) morningReport()
                } catch (_: Exception) {}
                if (!e.isRunning) { launch(Dispatchers.Main) { shutdown(e.stoppedReason ?: "Monitoring stopped") }; break }
                n++
                if (awake && n % 2 == 0) { updateNotification(); try { Widgets.update(this@TracewireVpn) } catch (_: Exception) {} }
                if (n % 1800 == 1) purgeOld()
            }
        }
    }

    /** Once each morning, when the phone is first used after the night ends, sum up the night. */
    private fun morningReport() {
        val s = graph.settings.v
        if (!s.night) return
        val now = java.time.LocalDateTime.now()
        if (now.hour < s.nightEnd || now.hour >= 12) return
        val w = Night.lastNight(now, s.nightStart, s.nightEnd)
        val key = "night_${w.morning}"
        if (graph.settings.getMark(key) != 0L) return
        graph.settings.setMark(key, 1)
        val flows = graph.db.between(w.from, w.to) + graph.monitor.live.value.filter { it.start < w.to }
        val r = Night.report(w, flows.distinctBy { it.id })
        if (r.quiet) return
        val top = r.apps.firstOrNull()?.let { graph.apps.get(it.uid).label }
        val body = "${r.apps.size} ${if (r.apps.size == 1) "app" else "apps"} used ${Fmt.bytes(r.bytes)}" +
            (top?.let { ", most of all $it" } ?: "") +
            (if (r.trackerConns > 0) ". ${r.trackerConns} connections went to advertising or analytics companies." else ".")
        graph.db.addAlert(System.currentTimeMillis(), Watchdog.NIGHT, -1, "While you slept", body)
        graph.alertsVersion.value++
        Notifier.post(this, Fired(Watchdog.NIGHT, -1, "While you slept", body))
    }

    private fun purgeOld() {
        val days = graph.settings.v.retentionDays
        if (days > 0) graph.db.purgeBefore(System.currentTimeMillis() - days * 86_400_000L)
    }

    /** Which app is on screen, for the "off when not on screen" rule. Needs Usage access; only looked up when a rule uses it. */
    private var lastFgCheck = 0L
    private fun refreshForeground() {
        if (graph.firewall.rules.value.apps.values.none { !it.background }) { foreground = null; return }
        if (!graph.usage.granted()) { foreground = null; return }
        val now = System.currentTimeMillis()
        val um = getSystemService(android.app.usage.UsageStatsManager::class.java) ?: return
        val ev = um.queryEvents(if (lastFgCheck == 0L) now - 60_000 else lastFgCheck - 2_000, now)
        lastFgCheck = now
        val e = android.app.usage.UsageEvents.Event()
        var pkg: String? = null
        while (ev.hasNextEvent()) { ev.getNextEvent(e); if (e.eventType == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED) pkg = e.packageName }
        if (pkg != null) {
            val uid = try { packageManager.getApplicationInfo(pkg, 0).uid } catch (_: Exception) { null }
            if (uid != null && uid != foreground) { foreground = uid; engine?.recheck() }
        }
    }

    private fun watchScreen() {
        val r = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val on = i.action != Intent.ACTION_SCREEN_OFF
                if (on != screenOn) { screenOn = on; engine?.recheck() }
            }
        }
        val f = android.content.IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(this, r, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenReceiver = r
    }

    /** Keeps the DNS server we forward lookups to in step with the phone's real network. */
    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        fun apply(nc: NetworkCapabilities?) {
            val m = nc?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            val w = nc?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true || nc?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
            val ro = m && nc?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING) == false
            val changed = m != onMobile || w != onWifi || ro != roaming
            onMobile = m; onWifi = w; roaming = ro
            if (changed) engine?.recheck()
        }
        fun caps(n: Network?) = apply(n?.let { cm.getNetworkCapabilities(it) })
        caps(cm.activeNetwork)
        fun pick(lp: LinkProperties?) {
            val servers = lp?.dnsServers.orEmpty()
            (servers.firstOrNull { it is Inet4Address } ?: servers.firstOrNull())?.let { upstream = it }
        }
        // Tracewire itself is outside the tunnel, so its default network is the real one.
        cm.activeNetwork?.let { pick(cm.getLinkProperties(it)) }
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, nc: NetworkCapabilities) {
                if (!nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) apply(nc)
            }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                val caps = cm.getNetworkCapabilities(network)
                if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) pick(lp)
            }
        }
        try { cm.registerDefaultNetworkCallback(cb); netCallback = cb } catch (_: Exception) {}
    }

    private fun shutdown(message: String?) {
        loop?.cancel(); loop = null
        engine?.let { e ->
            e.stop()
            try { collector?.finishAll() } catch (_: Exception) {}
        }
        engine = null; collector = null
        if (graph.pcap.recording) graph.pcap.stop("Stopped when watching stopped")
        graph.firewall.removeListener(ruleListener)
        doh?.shutdown(); doh = null
        screenReceiver?.let { try { unregisterReceiver(it) } catch (_: Exception) {} }; screenReceiver = null
        try { tunFd?.close() } catch (_: Exception) {}
        tunFd = null
        netCallback?.let { try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } catch (_: Exception) {} }
        netCallback = null
        graph.monitor.setStatus(Monitor.Status(Monitor.Phase.STOPPED, message = message))
        WatchTile.refresh(this); try { Widgets.update(this) } catch (_: Exception) {}
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (message != null && graph.settings.v.wantRunning) postStoppedNotice(message)
        stopSelf()
    }

    override fun onRevoke() {
        // Another VPN app took over, or the user switched Tracewire off in Android's settings.
        shutdown("Another VPN app took over, or the VPN was switched off in Android's settings.")
        graph.settings.setWantRunning(false)
    }

    override fun onDestroy() {
        if (engine != null) shutdown(null)
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- notification

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, n)
    }

    private var lastText: String? = null

    private fun updateNotification() {
        val s = graph.monitor.speed.value.lastOrNull()
        val text = if (graph.settings.v.notifSpeed && s != null)
            "↓ ${Fmt.rate(s.down)}   ↑ ${Fmt.rate(s.up)}   ·   ${graph.monitor.live.value.size} open"
        else "${graph.monitor.live.value.size} connections open"
        if (text == lastText) return
        lastText = text
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String?): Notification {
        ensureChannels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, TracewireVpn::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CH_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_trace)
            .setColor(0xFF22D3EE.toInt())
            .setContentTitle("Watching every connection")
            .setContentText(text ?: "Starting…")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun postStoppedNotice(message: String) {
        ensureChannels(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_trace)
            .setColor(0xFF22D3EE.toInt())
            .setContentTitle("Tracewire stopped watching")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_STOPPED, n)
    }

    companion object {
        const val ACTION_START = "uk.jj.tracewire.START"
        const val ACTION_STOP = "uk.jj.tracewire.STOP"
        const val MTU = 1500
        const val TUN4 = "10.111.222.1"
        const val TUN6 = "fd74:7277:6972::1"
        const val DNS4 = "10.111.222.53"
        const val DNS6 = "fd74:7277:6972::53"
        const val CH_MONITOR = "monitor"
        const val CH_ALERTS = "alerts"
        private const val NOTIF_ID = 1
        private const val NOTIF_STOPPED = 2

        fun ensureChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH_MONITOR) == null) {
                nm.createNotificationChannel(NotificationChannel(CH_MONITOR, "Monitoring", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows that Tracewire is watching, with the live speed"; setShowBadge(false)
                })
            }
            if (nm.getNotificationChannel(CH_ALERTS) == null) {
                nm.createNotificationChannel(NotificationChannel(CH_ALERTS, "Alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "When monitoring stops unexpectedly"
                })
            }
        }

        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, TracewireVpn::class.java).setAction(ACTION_START))
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, TracewireVpn::class.java).setAction(ACTION_STOP)) }
    }
}
