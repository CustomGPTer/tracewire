// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import uk.jj.tracewire.graph

/** The Allow / Block buttons on new-app notifications. Not exported: only Tracewire's own notifications can send these. */
class RuleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val uid = i.getIntExtra(EXTRA_UID, -1)
        if (uid < 0) return
        val fw = ctx.graph.firewall
        when (i.action) {
            ALLOW -> fw.approve(uid)
            ALLOW15 -> fw.allowFor(uid, 15)
            BLOCK -> fw.blockAll(uid)
        }
        ctx.graph.alertsVersion.value++
        ctx.getSystemService(NotificationManager::class.java).cancel(i.getIntExtra(EXTRA_NOTIF, 0))
    }

    companion object {
        const val ALLOW = "uk.jj.tracewire.rule.ALLOW"
        const val ALLOW15 = "uk.jj.tracewire.rule.ALLOW15"
        const val BLOCK = "uk.jj.tracewire.rule.BLOCK"
        private const val EXTRA_UID = "uid"
        private const val EXTRA_NOTIF = "notif"

        fun intent(ctx: Context, action: String, uid: Int, notif: Int): PendingIntent {
            val i = Intent(ctx, RuleReceiver::class.java).setAction(action).putExtra(EXTRA_UID, uid).putExtra(EXTRA_NOTIF, notif)
            return PendingIntent.getBroadcast(ctx, (action + uid).hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
