// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.graph
import uk.jj.tracewire.intel.Flags
import uk.jj.tracewire.service.Night
import uk.jj.tracewire.service.Notifier
import uk.jj.tracewire.service.Watchdog
import uk.jj.tracewire.ui.theme.LocalTw
import java.time.LocalDateTime
import kotlin.math.sin
import kotlin.random.Random

// ===================================================================== alerts

private fun kindIcon(kind: String): ImageVector = when (kind) {
    Watchdog.NEW_APP -> Icons.Rounded.NewReleases
    Watchdog.NEW_COUNTRY -> Icons.Rounded.Public
    Watchdog.BACKGROUND -> Icons.Rounded.ScreenLockPortrait
    Watchdog.TRACKER -> Icons.Rounded.Visibility
    Watchdog.SPIKE -> Icons.Rounded.TrendingUp
    Watchdog.PLAN -> Icons.Rounded.DataUsage
    Watchdog.NIGHT -> Icons.Rounded.Bedtime
    else -> Icons.Rounded.NotificationsNone
}

@Composable
fun AlertsScreen(nav: Nav, onBack: () -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val ver by g.alertsVersion.collectAsState()
    var list by remember { mutableStateOf<List<Db.Alert>>(emptyList()) }
    LaunchedEffect(ver) {
        list = withContext(Dispatchers.IO) { g.db.alerts(300).also { g.db.markAlertsSeen() } }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Alerts", onBack = onBack) {
            if (list.isNotEmpty()) Text("Clear", style = MaterialTheme.typography.labelLarge, color = tw.accent,
                modifier = Modifier.clip(CircleShape).clickable { g.db.clearAlerts(); g.alertsVersion.value++ }.padding(horizontal = 12.dp, vertical = 8.dp))
        }
        if (list.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(72.dp).clip(CircleShape).background(tw.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.NotificationsNone, null, tint = tw.accent, modifier = Modifier.size(36.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("No alerts", style = MaterialTheme.typography.titleMedium, color = tw.text)
                Spacer(Modifier.height(4.dp))
                Text("You'll hear when an app goes online for the first time, reaches a new country, or uses a lot of data with the screen off. Choose which in Settings.",
                    style = MaterialTheme.typography.bodyMedium, color = tw.dim)
            }
            return@Column
        }
        LazyColumn(Modifier.testTag("alerts_list"), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            list.groupBy { Fmt.date(it.at) }.forEach { (day, items) ->
                item(key = "d$day") { SectionLabel(if (day == Fmt.date(System.currentTimeMillis())) "Today" else day, Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp)) }
                items(items, key = { it.id }) { a ->
                    Row(
                        Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(16.dp)).clickable {
                            when (val t = Notifier.target(uk.jj.tracewire.service.Fired(a.kind, a.uid, a.title, a.body, a.ref))) {
                                "plan" -> nav.open(Route.Plan); "night" -> nav.open(Route.Night); "alerts" -> {}
                                else -> t.removePrefix("app:").toIntOrNull()?.let { nav.open(Route.App(it)) }
                            }
                        }.padding(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(contentAlignment = Alignment.BottomEnd) {
                            if (a.uid >= 0) AppIcon(a.uid, 40.dp)
                            else Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tw.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                                Icon(kindIcon(a.kind), null, tint = tw.accent, modifier = Modifier.size(22.dp))
                            }
                            if (a.uid >= 0) Box(Modifier.size(18.dp).clip(CircleShape).background(tw.card), contentAlignment = Alignment.Center) {
                                Icon(kindIcon(a.kind), null, tint = tw.warn, modifier = Modifier.size(13.dp))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Text(a.title, style = MaterialTheme.typography.titleSmall, color = tw.text, modifier = Modifier.weight(1f))
                                Text(Fmt.hm(a.at), style = MaterialTheme.typography.bodySmall, color = tw.faint)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(a.body, style = MaterialTheme.typography.bodyMedium, color = tw.dim)
                        }
                    }
                }
            }
        }
    }
}

// ===================================================================== while you slept

@Composable
fun rememberNight(): Night.Report? {
    val g = LocalContext.current.graph
    val s by g.settings.state.collectAsState()
    val ver by g.monitor.historyVersion.collectAsState()
    var r by remember { mutableStateOf<Night.Report?>(null) }
    LaunchedEffect(s.nightStart, s.nightEnd, ver / 30) {
        r = withContext(Dispatchers.IO) {
            val w = Night.lastNight(LocalDateTime.now(), s.nightStart, s.nightEnd)
            Night.report(w, (g.db.between(w.from, w.to) + g.monitor.live.value.filter { it.start < w.to }).distinctBy { it.id })
        }
    }
    return r
}

/** Shown on Home in the morning (until noon) when something happened overnight. */
@Composable
fun NightCard(nav: Nav) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val s by g.settings.state.collectAsState()
    val hour = LocalDateTime.now().hour
    if (!s.night || hour < s.nightEnd || hour >= 12) return
    val r = rememberNight() ?: return
    if (r.quiet) return
    Glass(Modifier.fillMaxWidth().testTag("night_card"), padding = PaddingValues(0.dp), onClick = { nav.open(Route.Night) }) {
        Box(Modifier.fillMaxWidth().height(150.dp)) {
            Stars(Modifier.matchParentSize())
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Bedtime, null, tint = Color(0xFFFDE68A), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("While you slept", style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.weight(1f))
                    SeeAll { nav.open(Route.Night) }
                }
                Spacer(Modifier.height(10.dp))
                Text("${r.apps.size} ${if (r.apps.size == 1) "app" else "apps"} used ${Fmt.bytes(r.bytes)}", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Spacer(Modifier.height(4.dp))
                Text(
                    (r.apps.firstOrNull()?.let { "Most of all ${g.apps.get(it.uid).label}. " } ?: "") +
                        if (r.trackerConns > 0) "${r.trackerConns} tracker connections." else "No trackers.",
                    style = MaterialTheme.typography.bodyMedium, color = Color(0xFFC7D2FE), maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A slowly twinkling night sky behind the morning report. */
@Composable
private fun Stars(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "stars")
    val p by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "tw")
    val stars = remember { val r = Random(3); List(46) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }
    Canvas(modifier.clip(RoundedCornerShape(24.dp))) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0B1033), Color(0xFF1E1B4B), Color(0xFF312E81))))
        for ((x, y, k) in stars) {
            val a = 0.35f + 0.65f * ((sin(p * (1 + k * 2) + k * 10) + 1) / 2)
            drawCircle(Color.White.copy(alpha = a * 0.9f), (0.8f + k * 1.6f) * density, Offset(x * size.width, y * size.height))
        }
        val c = Offset(size.width * 0.86f, size.height * 0.28f)
        drawCircle(Color(0xFFFDE68A).copy(alpha = 0.15f), 34f * density, c)
        drawCircle(Color(0xFFFDE68A), 16f * density, c)
        drawCircle(Color(0xFF1E1B4B), 14f * density, Offset(c.x + 7f * density, c.y - 4f * density))
    }
}

@Composable
fun NightScreen(nav: Nav, onBack: () -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val s by g.settings.state.collectAsState()
    val r = rememberNight()
    Column(Modifier.fillMaxSize()) {
        TopBar("While you slept", onBack = onBack)
        if (r == null) return@Column
        LazyColumn(Modifier.testTag("night_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    Box(Modifier.fillMaxWidth().height(170.dp)) {
                        Stars(Modifier.matchParentSize())
                        Column(Modifier.padding(20.dp)) {
                            Text("%02d:00 to %02d:00".format(s.nightStart, s.nightEnd) + " · " + Fmt.date(r.window.to), style = MaterialTheme.typography.labelLarge, color = Color(0xFFC7D2FE))
                            Spacer(Modifier.height(10.dp))
                            Text(if (r.quiet) "A quiet night" else Fmt.bytes(r.bytes), style = MaterialTheme.typography.displaySmall, color = Color.White)
                            Text(if (r.quiet) "Nothing used the internet." else "used by ${r.apps.size} ${if (r.apps.size == 1) "app" else "apps"} over ${r.conns} connections",
                                style = MaterialTheme.typography.bodyMedium, color = Color(0xFFC7D2FE))
                        }
                    }
                }
            }
            if (!r.quiet) {
                item {
                    Glass(Modifier.fillMaxWidth()) {
                        Row2 {
                            Stat("Trackers", r.trackerConns.toString(), Modifier.weight(1f), if (r.trackerConns > 0) tw.warn else tw.good)
                            Stat("Countries", r.countries.size.toString(), Modifier.weight(1f))
                            Stat("Busiest", r.busiestHour?.let { "%02d:00".format(it) } ?: "–", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(16.dp))
                        NightHours(r, s.nightStart)
                    }
                }
                item {
                    Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)) {
                        SectionLabel("Apps awake overnight", Modifier.padding(start = 6.dp))
                        val max = (r.apps.maxOfOrNull { it.bytes } ?: 1L).coerceAtLeast(1L)
                        r.apps.take(12).forEach { a ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { nav.open(Route.App(a.uid)) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(a.uid, 38.dp)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row {
                                        Text(g.apps.get(a.uid).label, style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text(Fmt.bytes(a.bytes), style = MaterialTheme.typography.labelLarge, color = tw.text)
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    Bar(a.bytes.toFloat() / max, Color(0xFF818CF8), height = 4.dp)
                                    Spacer(Modifier.height(3.dp))
                                    Text("${a.conns} ${if (a.conns == 1) "connection" else "connections"}" + (if (a.trackers > 0) " · ${a.trackers} to trackers" else "") +
                                        " · ${Fmt.hm(a.first)}–${Fmt.hm(a.last)}", style = MaterialTheme.typography.bodySmall, color = tw.faint)
                                }
                            }
                        }
                    }
                }
                if (r.trackerCompanies.isNotEmpty() || r.countries.isNotEmpty()) item {
                    Glass(Modifier.fillMaxWidth()) {
                        if (r.trackerCompanies.isNotEmpty()) {
                            SectionLabel("Tracker companies contacted")
                            Spacer(Modifier.height(6.dp))
                            Text(r.trackerCompanies.joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = tw.text)
                            Spacer(Modifier.height(14.dp))
                        }
                        SectionLabel("Countries")
                        Spacer(Modifier.height(6.dp))
                        Text(r.countries.joinToString("   ") { "${Flags.emoji(it)} ${Flags.name(it)}" }, style = MaterialTheme.typography.bodyMedium, color = tw.text)
                    }
                }
            }
        }
    }
}

@Composable
private fun NightHours(r: Night.Report, startHour: Int) {
    val tw = LocalTw.current
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val max = (r.hours.maxOrNull() ?: 1L).coerceAtLeast(1L)
    Canvas(Modifier.fillMaxWidth().height(70.dp)) {
        val n = r.hours.size
        val gap = 4.dp.toPx(); val bw = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val x = i * (bw + gap)
            drawRoundRect(tw.border, Offset(x, 0f), Size(bw, size.height), CornerRadius(5.dp.toPx()))
            val h = if (r.hours[i] == 0L) 0f else (0.1f + 0.9f * r.hours[i].toFloat() / max) * size.height * grow.value
            if (h > 0) drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFA5B4FC), Color(0xFF6366F1))), Offset(x, size.height - h), Size(bw, h), CornerRadius(5.dp.toPx()))
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        for (i in r.hours.indices) Text("%02d".format((startHour + i) % 24), style = MaterialTheme.typography.labelMedium, color = tw.faint, modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
