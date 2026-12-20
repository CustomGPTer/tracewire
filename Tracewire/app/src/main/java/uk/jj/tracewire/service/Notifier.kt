// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import uk.jj.tracewire.MainActivity
import uk.jj.tracewire.R

/** Shows alerts as notifications, each kind on its own channel so it can be silenced separately in Android. */
object Notifier {
    const val EXTRA_OPEN = "open"
    private val channels = listOf(
        Triple("alert_new", "New apps and countries", "When an app goes online for the first time, or reaches a new country"),
        Triple("alert_background", "Data with the screen off", "When an app uses a lot of data while the phone isn't being used"),
        Triple("alert_plan", "Data plan", "As you pass 50%, 80% and 100% of your mobile data"),
        Triple("alert_trackers", "Trackers and spikes", "New tracker companies and unusual data use"),
        Triple("night", "While you slept", "A short morning report of what your phone did overnight"),
    )

    fun ensure(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        for ((id, name, desc) in channels) if (nm.getNotificationChannel(id) == null) {
            val imp = if (id == "night") NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT
            nm.createNotificationChannel(NotificationChannel(id, name, imp).apply { description = desc })
        }
    }

    private fun channel(kind: String) = when (kind) {
        Watchdog.NEW_APP, Watchdog.NEW_COUNTRY -> "alert_new"
        Watchdog.BACKGROUND -> "alert_background"
        Watchdog.PLAN -> "alert_plan"
        Watchdog.NIGHT -> "night"
        else -> "alert_trackers"
    }

    /** Where tapping the notification should land: an app's page, the plan, the night report or the alerts list. */
    fun target(f: Fired) = when {
        f.kind == Watchdog.PLAN -> "plan"
        f.kind == Watchdog.NIGHT -> "night"
        f.uid >= 0 -> "app:${f.uid}"
        else -> "alerts"
    }

    fun post(ctx: Context, f: Fired) {
        ensure(ctx)
        val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_OPEN, target(f))
        val id = (f.kind + f.uid + (f.ref ?: "")).hashCode()
        val pi = PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, channel(f.kind))
            .setSmallIcon(R.drawable.ic_stat_trace)
            .setColor(0xFF22D3EE.toInt())
            .setContentTitle(f.title)
            .setContentText(f.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(f.body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .apply {
                when (f.ask) {
                    Ask.WAITING -> {
                        addAction(0, "Allow", RuleReceiver.intent(ctx, RuleReceiver.ALLOW, f.uid, id))
                        addAction(0, "Allow 15 min", RuleReceiver.intent(ctx, RuleReceiver.ALLOW15, f.uid, id))
                        addAction(0, "Keep blocked", RuleReceiver.intent(ctx, RuleReceiver.BLOCK, f.uid, id))
                    }
                    Ask.ALLOW_BLOCK -> {
                        addAction(0, "Block", RuleReceiver.intent(ctx, RuleReceiver.BLOCK, f.uid, id))
                        addAction(0, "Allow", RuleReceiver.intent(ctx, RuleReceiver.ALLOW, f.uid, id))
                    }
                    null -> {}
                }
            }
            .build()
        try { ctx.getSystemService(NotificationManager::class.java).notify(id, n) } catch (_: SecurityException) {}
    }
}
