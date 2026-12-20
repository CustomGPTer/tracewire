// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Process
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap

/** Who an app is, for display. */
data class AppInfo(
    val uid: Int,
    val label: String,
    val pkg: String?,
    val system: Boolean,
    val kind: Kind = Kind.APP,
) {
    enum class Kind { APP, SYSTEM, DNS, UNKNOWN, REMOVED }
}

/** Turns Linux user ids into app names and icons. Cached; safe from any thread. */
class Apps(private val ctx: Context, private val db: Db?) {
    private val pm: PackageManager = ctx.packageManager
    private val info = ConcurrentHashMap<Int, AppInfo>()
    private val icons = ConcurrentHashMap<Int, ImageBitmap>()

    fun get(uid: Int): AppInfo = info.getOrPut(uid) { resolve(uid) }

    fun forget() { info.clear(); icons.clear() }

    /** Every app with an icon in the app drawer, plus any app already seen online, sorted by name. For choosing apps. */
    fun choosable(seen: Collection<Int> = emptyList()): List<AppInfo> {
        val uids = HashSet<Int>(seen.filter { it >= Process.FIRST_APPLICATION_UID })
        try {
            val launcher = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            for (ri in pm.queryIntentActivities(launcher, 0)) uids += ri.activityInfo.applicationInfo.uid
        } catch (_: Exception) {}
        val own = ctx.applicationInfo.uid
        return uids.filter { it != own }.map { get(it) }.filter { it.kind != AppInfo.Kind.REMOVED }.sortedBy { it.label.lowercase() }
    }

    private fun resolve(uid: Int): AppInfo {
        when (uid) {
            -1 -> return AppInfo(uid, "Unknown app", null, true, AppInfo.Kind.UNKNOWN)
            0 -> return AppInfo(uid, "Android (core)", null, true, AppInfo.Kind.SYSTEM)
            Process.SYSTEM_UID -> return AppInfo(uid, "Android system", "android", true, AppInfo.Kind.SYSTEM)
            1051 -> return AppInfo(uid, "Android DNS", null, true, AppInfo.Kind.DNS)
            1073 -> return AppInfo(uid, "Network stack", null, true, AppInfo.Kind.SYSTEM)
            1013 -> return AppInfo(uid, "Media server", null, true, AppInfo.Kind.SYSTEM)
            1021 -> return AppInfo(uid, "Location (GPS)", null, true, AppInfo.Kind.SYSTEM)
        }
        val pkgs = try { pm.getPackagesForUid(uid) } catch (_: Exception) { null }
        if (pkgs.isNullOrEmpty()) {
            db?.knownApp(uid)?.let { (pkg, label) -> return AppInfo(uid, label, pkg, false, AppInfo.Kind.REMOVED) }
            return AppInfo(uid, if (uid < Process.FIRST_APPLICATION_UID) "System service ($uid)" else "App $uid", null, true,
                if (uid < Process.FIRST_APPLICATION_UID) AppInfo.Kind.SYSTEM else AppInfo.Kind.UNKNOWN)
        }
        // Several packages can share one id; show the one with a launcher icon first.
        val best = pkgs.sortedBy { if (pm.getLaunchIntentForPackage(it) != null) 0 else 1 }.first()
        return try {
            val ai = pm.getApplicationInfo(best, 0)
            val label = pm.getApplicationLabel(ai).toString().ifBlank { best }
            val system = ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val shownLabel = if (pkgs.size > 1 && uid < Process.FIRST_APPLICATION_UID) "Android system" else label
            db?.rememberApp(uid, best, shownLabel)
            AppInfo(uid, shownLabel, best, system, if (system && pm.getLaunchIntentForPackage(best) == null) AppInfo.Kind.SYSTEM else AppInfo.Kind.APP)
        } catch (_: Exception) {
            AppInfo(uid, best, best, true)
        }
    }

    fun icon(uid: Int, sizePx: Int = 96): ImageBitmap? {
        icons[uid]?.let { return it }
        val pkg = get(uid).pkg ?: return null
        return try {
            val d = pm.getApplicationIcon(pkg)
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            d.setBounds(0, 0, sizePx, sizePx); d.draw(c)
            bmp.asImageBitmap().also { icons[uid] = it }
        } catch (_: Exception) { null }
    }
}
