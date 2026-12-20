// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import uk.jj.tracewire.MainActivity
import uk.jj.tracewire.R
import uk.jj.tracewire.graph

/** The Quick Settings tile: tap to start or stop watching; shows the live download speed. */
class WatchTile : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        val g = graph
        s.launch { combine(g.monitor.status, g.monitor.speed) { st, sp -> st to sp.lastOrNull() }.collect { (st, sp) -> show(st.phase == Monitor.Phase.RUNNING, sp) } }
    }

    override fun onStopListening() { scope?.cancel(); scope = null }

    private fun show(running: Boolean, sp: Monitor.Speed?) {
        val t = qsTile ?: return
        t.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = getString(R.string.tile_label)
        t.icon = Icon.createWithResource(this, R.drawable.ic_stat_trace)
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (!running) "Off" else sp?.let { "↓ " + Widgets.rate(it.down) } ?: "Watching"
        t.contentDescription = if (running) "Tracewire is watching" else "Tracewire is off"
        t.updateTile()
    }

    override fun onClick() {
        val running = graph.monitor.status.value.phase == Monitor.Phase.RUNNING
        if (running) { TracewireVpn.stop(this); return }
        val ask = try { VpnService.prepare(this) } catch (_: Exception) { null }
        if (ask == null && !OtherVpn.isOn(this)) { TracewireVpn.start(this); return }
        // Android needs to ask once, or another VPN is on: open the app, which explains and asks.
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(OtherVpn.EXTRA_ASK_START, true)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 41, open, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(open)
    }

    companion object {
        /** Asks the system to refresh the tile (after watching starts or stops). */
        fun refresh(ctx: Context) {
            try { requestListeningState(ctx, ComponentName(ctx, WatchTile::class.java)) } catch (_: Exception) {}
        }
    }
}
