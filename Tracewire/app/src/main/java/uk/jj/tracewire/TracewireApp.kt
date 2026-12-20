// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import android.app.Application
import android.content.Context
import uk.jj.tracewire.data.Apps
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.data.Settings
import uk.jj.tracewire.intel.IntelStore
import uk.jj.tracewire.service.Monitor

/** The few long-lived objects every screen and the service share. */
class Graph(ctx: Context, dbName: String? = "tracewire.db") {
    val settings = Settings(ctx)
    val db = Db(ctx, dbName)
    val apps = Apps(ctx, db)
    val intel = IntelStore(ctx)
    val monitor = Monitor(db, intel)
    val usage = uk.jj.tracewire.data.AndroidUsage(ctx)
    val firewall = uk.jj.tracewire.firewall.Firewall(db, settings, ctx.packageManager, intel)
    /** Where a tapped notification asked to go ("app:123", "plan", "night", "alerts"); the screens consume it. */
    val deepLink = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** Set when the tile or widget was tapped while another VPN is on: the app opens and asks first. */
    val askStart = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** Bumps when alerts change, so the bell badge refreshes. */
    val alertsVersion = kotlinx.coroutines.flow.MutableStateFlow(0L)
    /** True while the optional app lock is covering the screens. */
    val locked = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** When the app last went out of sight (for "lock after"). 0 = not yet opened this run. */
    @Volatile var leftAt = 0L
    /** Packet capture (.pcap). */
    val pcap = uk.jj.tracewire.export.Pcap(java.io.File(ctx.filesDir, "exports"))
    /** How encrypted DNS is doing, while monitoring runs (for the Protection page). */
    @Volatile var dohHealth: kotlinx.coroutines.flow.StateFlow<uk.jj.tracewire.service.Doh.Health>? = null
    private val appCtx = ctx.applicationContext
    val watchdog = uk.jj.tracewire.service.Watchdog(db, settings, apps, monitor, usage, { intel.homeCountry() }, { f ->
        alertsVersion.value++
        uk.jj.tracewire.service.Notifier.post(appCtx, f)
    })

    /** Opens the lists and fills in history saved before they existed. Run off the main thread. */
    fun warmUp() {
        try { intel.open() } catch (_: Exception) { return }
        while (true) {
            val rows = db.unlabelled(500)
            if (rows.isEmpty()) break
            db.saveLabels(rows.map { intel.enrich(it) })
            if (rows.size < 500) break
        }
    }
}

class TracewireApp : Application() {
    lateinit var graph: Graph

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
        Thread {
            try { graph.monitor.loadToday() } catch (_: Exception) {}
            graph.warmUp()
        }.start()
    }
}

val Context.graph: Graph get() = (applicationContext as TracewireApp).graph
