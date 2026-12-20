// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import uk.jj.tracewire.BuildConfig
import uk.jj.tracewire.data.Intro
import uk.jj.tracewire.data.ThemeMode
import uk.jj.tracewire.graph
import kotlinx.coroutines.launch
import uk.jj.tracewire.ui.theme.LocalTw

@Composable
fun SettingsScreen(nav: uk.jj.tracewire.ui.Nav) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val s by g.settings.state.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    var showLicences by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Settings")
        LazyColumn(Modifier.weight(1f).testTag("settings_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                SectionLabel("Protection")
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    val r by g.firewall.rules.collectAsState()
                    Nav("Firewall, blocker and encrypted DNS",
                        listOf(if (r.blockTrackers) "Ads and trackers blocked" else "Ad blocker off", if (r.lockdown) "Lockdown on" else null, s.dns.label).filterNotNull().joinToString(" · ")) {
                        nav.open(Route.Protection)
                    }
                }
            }
            item {
                SectionLabel("Monitoring")
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    Toggle("Start again when you open Tracewire", "If it was watching before the phone restarted or Tracewire updated, it starts again the next time you open it. It never starts on its own.", s.autoStart) { g.settings.setAutoStart(it) }
                    Toggle("Live speed in the notification", "Shows download and upload speed while watching", s.notifSpeed) { g.settings.setNotifSpeed(it) }
                    Nav("Keep Tracewire always on", "Opens Android's VPN settings. Tap the cog by Tracewire and turn on \"Always-on VPN\".") {
                        ctx.startActivity(Intent(AndroidSettings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
            item {
                SectionLabel("Data")
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    val granted = remember { g.usage.granted() }
                    Nav("Data use", if (granted) "Mobile and Wi-Fi for every app, from Android's records" else "Usage access is off: allow it for complete history") { nav.open(Route.Usage) }
                    Nav("Mobile data plan", if (s.plan.enabled) (if (s.plan.unlimited) "Unlimited" else "${Fmt.bytes(s.plan.allowance)} a month") + ", resets on day ${s.plan.billingDay}" else "Not set up") { nav.open(Route.Plan) }
                }
            }
            item {
                SectionLabel("Alerts")
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    Toggle("An app goes online for the first time", "So you know what newly installed apps do", s.alertNewApp) { g.settings.setAlert("aNewApp", it) }
                    Toggle("An app reaches a new country", "The first time an app uses a server abroad", s.alertNewCountry) { g.settings.setAlert("aNewCountry", it) }
                    Toggle("Data with the screen off", "When an app uses ${s.backgroundMb} MB or more while the phone isn't being used", s.alertBackground) { g.settings.setAlert("aBackground", it) }
                    if (s.alertBackground) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        listOf(5, 20, 50, 100).forEach { mb -> Chip("$mb MB", s.backgroundMb == mb) { g.settings.setBackgroundMb(mb) } }
                    }
                    Toggle("Data plan warnings", "At 50%, 80% and 100% of your allowance", s.alertPlan) { g.settings.setAlert("aPlan", it) }
                    Toggle("New tracker companies", "Each time an app starts talking to a new advertising or analytics company", s.alertTrackers) { g.settings.setAlert("aTrackers", it) }
                    Toggle("Unusual data use", "When an app uses far more than it normally does in a day", s.alertSpike) { g.settings.setAlert("aSpike", it) }
                    Text("Nothing \"first time\" is sent in your first day of watching, while Tracewire learns what's normal for your phone.",
                        style = MaterialTheme.typography.bodySmall, color = tw.faint, modifier = Modifier.padding(vertical = 8.dp))
                }
            }
            item {
                SectionLabel("While you slept")
                Glass(Modifier.fillMaxWidth()) {
                    Toggle("Morning report", "A short summary of what your phone did overnight", s.night) { g.settings.setNight(it) }
                    if (s.night) {
                        Spacer(Modifier.height(8.dp))
                        Text("Night starts", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(21, 22, 23, 0).forEach { h -> Chip("%02d:00".format(h), s.nightStart == h) { g.settings.setNight(true, start = h) } } }
                        Spacer(Modifier.height(12.dp))
                        Text("Night ends", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(5, 6, 7, 8).forEach { h -> Chip("%02d:00".format(h), s.nightEnd == h) { g.settings.setNight(true, end = h) } } }
                    }
                }
            }
            item {
                SectionLabel("Appearance")
                Glass(Modifier.fillMaxWidth()) {
                    Text("Theme", style = MaterialTheme.typography.titleSmall, color = tw.text)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Match phone", s.theme == ThemeMode.SYSTEM) { g.settings.setTheme(ThemeMode.SYSTEM) }
                        Chip("Dark", s.theme == ThemeMode.DARK) { g.settings.setTheme(ThemeMode.DARK) }
                        Chip("Light", s.theme == ThemeMode.LIGHT) { g.settings.setTheme(ThemeMode.LIGHT) }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Opening animation", style = MaterialTheme.typography.titleSmall, color = tw.text)
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Full first, then short", s.intro == Intro.SMART) { g.settings.setIntro(Intro.SMART) }
                        Chip("Always full", s.intro == Intro.FULL) { g.settings.setIntro(Intro.FULL) }
                        Chip("Always short", s.intro == Intro.SHORT) { g.settings.setIntro(Intro.SHORT) }
                        Chip("Off", s.intro == Intro.OFF) { g.settings.setIntro(Intro.OFF) }
                    }
                }
            }
            item {
                SectionLabel("Security")
                LockCard()
            }
            item {
                SectionLabel("Shortcuts")
                ShortcutsCard()
            }
            item {
                SectionLabel("Reports and exports")
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    Nav("Privacy report, connection list, packet capture", "PDF, CSV and PCAP, to keep or share") { nav.open(Route.Export) }
                }
            }
            item {
                SectionLabel("History")
                Glass(Modifier.fillMaxWidth()) {
                    Text("Keep each connection's details for", style = MaterialTheme.typography.titleSmall, color = tw.text)
                    Spacer(Modifier.height(4.dp))
                    Text("Daily totals for each app are always kept.", style = MaterialTheme.typography.bodySmall, color = tw.dim)
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7 to "7 days", 30 to "30 days", 90 to "90 days", 0 to "Forever").forEach { (d, l) ->
                            Chip(l, s.retentionDays == d) { g.settings.setRetentionDays(d) }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tw.bad.copy(alpha = 0.10f))
                            .clickable { confirmClear = true }.padding(14.dp),
                    ) { Text("Clear all history", style = MaterialTheme.typography.labelLarge, color = tw.bad) }
                }
            }
            item { ListsCard() }
            item {
                Glass(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VerifiedUser, null, tint = tw.good, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Your data stays on this phone", style = MaterialTheme.typography.titleSmall, color = tw.text)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Tracewire has no servers, no account, no ads and no analytics. Every connection is passed straight on to where the app was sending it, and your history never leaves the phone.",
                        style = MaterialTheme.typography.bodyMedium, color = tw.dim,
                    )
                }
            }
            item {
                SectionLabel("About")
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    InfoLine("Version", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    InfoLine("Developed by", "Jonathan Jackson")
                    val ctx = LocalContext.current
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    var update by remember { mutableStateOf<String?>(null) }
                    var checking by remember { mutableStateOf(false) }
                    fun web(u: String) = try {
                        val i = if (u.startsWith("mailto:")) android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse(u))
                        else android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u))
                        ctx.startActivity(i)
                    } catch (_: Exception) {}
                    // Checks torusapps.com only when tapped.
                    val newer = update?.takeIf { newerVersion(it, BuildConfig.VERSION_NAME) }
                    Nav(
                        if (newer != null) "Update available" else "Check for app updates",
                        when {
                            checking -> "Checking torusapps.com..."
                            newer != null -> "Tracewire $newer is ready. Tap to open its page and download it."
                            update != null -> "You have the latest version (${BuildConfig.VERSION_NAME})"
                            else -> "Looks at torusapps.com only when you tap here"
                        },
                    ) {
                        if (newer != null) web(uk.jj.tracewire.TorusLinks.PAGE)
                        else if (!checking) {
                            checking = true
                            scope.launch {
                                val v = uk.jj.tracewire.TorusLinks.latestVersion()
                                checking = false
                                if (v == null) android.widget.Toast.makeText(ctx, "Couldn't reach torusapps.com. Try again later.", android.widget.Toast.LENGTH_SHORT).show()
                                update = v
                            }
                        }
                    }
                    Nav("Website", uk.jj.tracewire.TorusLinks.PAGE.removePrefix("https://")) { web(uk.jj.tracewire.TorusLinks.PAGE) }
                    Nav("More apps", "All Jonathan Jackson's apps on torusapps.com") { web(uk.jj.tracewire.TorusLinks.HOME) }
                    Nav("Privacy policy", uk.jj.tracewire.TorusLinks.PRIVACY.removePrefix("https://")) { web(uk.jj.tracewire.TorusLinks.PRIVACY) }
                    Nav("Email", uk.jj.tracewire.TorusLinks.EMAIL) { web("mailto:" + uk.jj.tracewire.TorusLinks.EMAIL) }
                    Nav("Open source (GPL-3.0)", "View source and licence") { web(uk.jj.tracewire.TorusLinks.SOURCE) }
                    Nav("Open-source licences", "The free software Tracewire is built with") { showLicences = true }
                    InfoLine("Credit", uk.jj.tracewire.TorusLinks.CREDIT)
                }
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear all history?") },
        text = { Text("Every saved connection and every app's daily totals will be deleted from this phone. This can't be undone.") },
        confirmButton = { TextButton(onClick = { g.monitor.clearAll(); confirmClear = false }) { Text("Clear", color = tw.bad) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
        containerColor = tw.cardHi,
    )
    if (showLicences) AlertDialog(
        onDismissRequest = { showLicences = false },
        title = { Text("Open-source licences") },
        text = {
            Text(
                "Tracewire's connection engine is its own. It is built with:\n\n" +
                    "• Android Jetpack (AndroidX, Jetpack Compose, Material 3): Apache License 2.0, The Android Open Source Project\n" +
                    "• Kotlin and kotlinx.coroutines: Apache License 2.0, JetBrains\n" +
                    "• Material Symbols icons: Apache License 2.0, Google\n\n" +
                    "Lists:\n" +
                    "• Company and tracker list: AdGuard companies database, based on WhoTracks.me, licensed CC BY-SA 4.0, with Tracewire's own additions (shared under the same licence)\n" +
                    "• Server country and network owner: ip-location-db (server-country, origin-asn), public domain (PDDL 1.0), built from Route Views, RIPE RIS, the five Regional Internet Registries / NRO and public geofeeds\n" +
                    "• World map: Natural Earth, public domain",
            )
        },
        confirmButton = { TextButton(onClick = { showLicences = false }) { Text("Close") } },
        containerColor = tw.cardHi,
    )
}

@Composable
private fun Toggle(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val tw = LocalTw.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(!value) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = tw.text)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = tw.dim)
        }
        Spacer(Modifier.width(12.dp))
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedThumbColor = tw.onAccent, checkedTrackColor = tw.accent, uncheckedTrackColor = tw.card, uncheckedBorderColor = tw.border))
    }
}

@Composable
private fun Nav(title: String, sub: String, onClick: () -> Unit) {
    val tw = LocalTw.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = tw.text)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = tw.dim)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = tw.faint)
    }
}

/** The offline lists: how current they are, a one-tap update, and monthly checks. */
@Composable
private fun ListsCard() {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val s by g.settings.state.collectAsState()
    val v by g.intel.versions.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    fun date(d: Int) = if (d <= 0) "not loaded" else java.time.LocalDate.of(d / 10000, (d / 100) % 100, d % 100)
        .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.UK))
    SectionLabel("Tracker and location lists")
    Glass(Modifier.fillMaxWidth()) {
        Text("Kept on your phone, so no lookups ever leave it.", style = MaterialTheme.typography.bodySmall, color = tw.dim)
        Spacer(Modifier.height(10.dp))
        Row2 {
            Stat("Trackers list", date(v.trackers), Modifier.weight(1f))
            Stat("Locations list", date(v.geo), Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Text(if (v.lastCheck == 0L) "Never checked for updates" else "Last checked ${Fmt.ago(v.lastCheck)}", style = MaterialTheme.typography.bodySmall, color = tw.faint)
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tw.accent.copy(alpha = 0.12f))
                .clickable(enabled = !busy) {
                    busy = true; msg = null
                    scope.launch {
                        msg = when (val r = g.intel.update()) {
                            is uk.jj.tracewire.intel.IntelStore.UpdateResult.Updated -> "Updated to the latest lists."
                            is uk.jj.tracewire.intel.IntelStore.UpdateResult.UpToDate -> "You already have the latest lists."
                            is uk.jj.tracewire.intel.IntelStore.UpdateResult.Failed -> r.why
                        }
                        busy = false
                    }
                }.padding(14.dp).testTag("check_lists"),
        ) { Text(if (busy) "Checking…" else "Check for updates", style = MaterialTheme.typography.labelLarge, color = tw.accent) }
        msg?.let { Spacer(Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.bodySmall, color = tw.dim) }
        Spacer(Modifier.height(6.dp))
        Toggle("Check every month", "Only downloads from Tracewire's page on torusapps.com", s.listsAuto) { g.settings.setListsAuto(it) }
    }
}

/** Adds the Quick Settings tile or a home-screen widget in one tap, where the phone allows it. */
@Composable
private fun ShortcutsCard() {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
        Nav("Quick Settings tile", "Start or stop watching from the pull-down panel, with live speed") {
            val ok = if (android.os.Build.VERSION.SDK_INT >= 33) try {
                ctx.getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
                    android.content.ComponentName(ctx, uk.jj.tracewire.service.WatchTile::class.java), ctx.getString(uk.jj.tracewire.R.string.tile_label),
                    android.graphics.drawable.Icon.createWithResource(ctx, uk.jj.tracewire.R.drawable.ic_stat_trace), ctx.mainExecutor, { }
                ); true
            } catch (_: Exception) { false } else false
            if (!ok) android.widget.Toast.makeText(ctx, "Pull down Quick Settings, tap the pencil and drag Tracewire in", android.widget.Toast.LENGTH_LONG).show()
        }
        Nav("Status widget", "Speed, blocked today and a start/stop button") { pinWidget(ctx, uk.jj.tracewire.service.StatusWidget::class.java) }
        Nav("Small speed widget", "Download speed at a glance") { pinWidget(ctx, uk.jj.tracewire.service.SpeedWidget::class.java) }
    }
}

private fun pinWidget(ctx: android.content.Context, cls: Class<*>) {
    val m = android.appwidget.AppWidgetManager.getInstance(ctx)
    val ok = try { m.isRequestPinAppWidgetSupported && m.requestPinAppWidget(android.content.ComponentName(ctx, cls), null, null) } catch (_: Exception) { false }
    if (!ok) android.widget.Toast.makeText(ctx, "Touch and hold your home screen, tap Widgets and find Tracewire", android.widget.Toast.LENGTH_LONG).show()
}

/** True when [latest] is a higher version than [current] (1.0.10 > 1.0.9). */
internal fun newerVersion(latest: String, current: String): Boolean {
    val a = latest.split('.').map { it.toIntOrNull() ?: 0 }
    val b = current.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}
