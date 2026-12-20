// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.data

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Process
import android.provider.Settings as AndroidSettings

/**
 * Android keeps its own count of every app's mobile and Wi-Fi data, for months, whether or not
 * Tracewire was watching. Reading it needs the "Usage access" permission, which the person
 * grants in Android's settings. Everything here returns empty results when it isn't granted.
 */
class AndroidUsage(private val ctx: Context) {
    private val nsm get() = ctx.getSystemService(NetworkStatsManager::class.java)

    fun granted(): Boolean = try {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) { false }

    /** Opens Android's "Usage access" page, straight at Tracewire where the phone allows it. */
    fun permissionIntent(): Intent =
        Intent(AndroidSettings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    data class Split(val mobile: Long, val wifi: Long) { val total get() = mobile + wifi }

    /** Whole-phone data between two times. */
    fun device(start: Long, end: Long): Split = Split(deviceType(ConnectivityManager.TYPE_MOBILE, start, end), deviceType(ConnectivityManager.TYPE_WIFI, start, end))

    @Suppress("DEPRECATION")
    private fun deviceType(type: Int, start: Long, end: Long): Long = try {
        nsm.querySummaryForDevice(type, null, start, end)?.let { it.rxBytes + it.txBytes } ?: 0L
    } catch (_: Exception) { 0L }

    /** Each app's data between two times. */
    fun perApp(start: Long, end: Long): Map<Int, Split> {
        val m = HashMap<Int, LongArray>()
        @Suppress("DEPRECATION")
        for ((type, slot) in listOf(ConnectivityManager.TYPE_MOBILE to 0, ConnectivityManager.TYPE_WIFI to 1)) {
            try {
                nsm.querySummary(type, null, start, end)?.use { st ->
                    val b = NetworkStats.Bucket()
                    while (st.hasNextBucket()) {
                        st.getNextBucket(b)
                        m.getOrPut(b.uid) { LongArray(2) }[slot] += b.rxBytes + b.txBytes
                    }
                }
            } catch (_: Exception) {}
        }
        return m.mapValues { Split(it.value[0], it.value[1]) }.filterValues { it.total > 0 }
    }

    /** Whole-phone data for each of the last [days] days (oldest first). */
    fun daily(days: Int): List<Pair<Int, Split>> {
        val today = Days.today()
        return (days - 1 downTo 0).map { back ->
            val day = Days.ofDate(Days.toDate(today).minusDays(back.toLong()))
            val s = Days.startOfDay(day)
            day to device(s, minOf(s + 86_400_000L, System.currentTimeMillis()))
        }
    }
}
