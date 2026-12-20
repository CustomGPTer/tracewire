// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.widget.RemoteViews
import uk.jj.tracewire.MainActivity
import uk.jj.tracewire.R
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.graph

/** Shared by both home-screen widgets: what they show, and the start/stop button. */
object Widgets {
    const val ACTION_TOGGLE = "uk.jj.tracewire.widget.TOGGLE"
    private const val CYAN = 0xFF22D3EE.toInt()
    private const val GREEN = 0xFF34D399.toInt()
    private const val GREY = 0x80FFFFFF.toInt()

    private var blockedAt = 0L
    private var blockedToday = 0

    /** Redraws every widget. Cheap when there are none. */
    fun update(ctx: Context) {
        val m = AppWidgetManager.getInstance(ctx) ?: return
        val big = m.getAppWidgetIds(ComponentName(ctx, StatusWidget::class.java))
        val small = m.getAppWidgetIds(ComponentName(ctx, SpeedWidget::class.java))
        if (big.isEmpty() && small.isEmpty()) return
        val g = ctx.graph
        val running = g.monitor.status.value.phase == Monitor.Phase.RUNNING
        val sp = g.monitor.speed.value.lastOrNull()
        val now = System.currentTimeMillis()
        if (now - blockedAt > 10_000) {
            blockedAt = now
            blockedToday = try { g.db.blockedSince(Days.startOfDay(Days.today())) } catch (_: Exception) { 0 }
        }
        val open = g.monitor.live.value.size
        val status = if (running) "Watching" else "Paused"
        val dot = if (running) GREEN else GREY
        val down = if (running && sp != null) rate(sp.down) else "–"
        val up = if (running && sp != null) rate(sp.up) else "–"
        val sub = buildList {
            if (running) add("$open open")
            add(when (blockedToday) { 0 -> "Nothing blocked today"; 1 -> "1 blocked today"; else -> "%,d blocked today".format(blockedToday) })
        }.joinToString("  ·  ")

        for (id in big) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_status)
            v.setInt(R.id.w_dot, "setColorFilter", dot)
            v.setTextViewText(R.id.w_status, status)
            v.setTextViewText(R.id.w_down, down)
            v.setTextViewText(R.id.w_up, up)
            v.setTextViewText(R.id.w_sub, sub)
            v.setTextViewText(R.id.w_toggle, if (running) "Stop" else "Start")
            v.setInt(R.id.w_toggle, "setBackgroundResource", if (running) R.drawable.widget_pill_off else R.drawable.widget_pill)
            v.setTextColor(R.id.w_toggle, if (running) 0xFFFFFFFF.toInt() else 0xFF060A14.toInt())
            v.setOnClickPendingIntent(R.id.w_root, open(ctx))
            v.setOnClickPendingIntent(R.id.w_toggle, toggle(ctx, StatusWidget::class.java))
            m.updateAppWidget(id, v)
        }
        for (id in small) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_small)
            v.setInt(R.id.w_dot, "setColorFilter", dot)
            v.setTextViewText(R.id.w_status, status)
            v.setTextViewText(R.id.w_down, if (running) "↓ $down" else "Tap to start")
            v.setTextViewText(R.id.w_sub, if (blockedToday > 0) "%,d blocked today".format(blockedToday) else if (running) "$open open" else "")
            v.setInt(R.id.w_toggle_icon, "setColorFilter", if (running) CYAN else GREY)
            v.setOnClickPendingIntent(R.id.w_root, open(ctx))
            v.setOnClickPendingIntent(R.id.w_toggle_icon, toggle(ctx, SpeedWidget::class.java))
            m.updateAppWidget(id, v)
        }
    }

    fun rate(bps: Long): String = when {
        bps >= 1_000_000 -> "%.1f MB/s".format(bps / 1e6)
        bps >= 1_000 -> "%.0f KB/s".format(bps / 1e3)
        else -> "$bps B/s"
    }

    private fun open(ctx: Context) = PendingIntent.getActivity(ctx, 40, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun toggle(ctx: Context, cls: Class<*>) = PendingIntent.getBroadcast(ctx, cls.name.hashCode(), Intent(ctx, cls).setAction(ACTION_TOGGLE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Starts or stops watching. If Android hasn't yet allowed Tracewire to watch, the app opens to ask. */
    fun toggle(ctx: Context) {
        val running = ctx.graph.monitor.status.value.phase == Monitor.Phase.RUNNING
        if (running) { TracewireVpn.stop(ctx); return }
        val ask = try { VpnService.prepare(ctx) } catch (_: Exception) { null }
        val other = OtherVpn.isOn(ctx)
        if (ask == null && !other) TracewireVpn.start(ctx)
        // Android needs to ask first, or another VPN is on: open the app, which explains and asks.
        else ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(OtherVpn.EXTRA_ASK_START, true))
    }
}

open class BaseWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = Widgets.update(ctx)
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action == Widgets.ACTION_TOGGLE) { Widgets.toggle(ctx); Widgets.update(ctx); return }
        super.onReceive(ctx, i)
    }
}

class StatusWidget : BaseWidget()
class SpeedWidget : BaseWidget()
