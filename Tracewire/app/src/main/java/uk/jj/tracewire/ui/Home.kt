// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import uk.jj.tracewire.data.Collapse
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.graph
import uk.jj.tracewire.service.Monitor
import uk.jj.tracewire.service.TracewireVpn
import uk.jj.tracewire.ui.theme.LocalTw
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun Home(nav: Nav) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val status by g.monitor.status.collectAsState()
    val speed by g.monitor.speed.collectAsState()
    val today by g.monitor.today.collectAsState()
    val live by g.monitor.live.collectAsState()
    val recent by g.monitor.recent.collectAsState()

    LazyColumn(Modifier.testTag("home_list"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)).uppercase(), style = MaterialTheme.typography.labelSmall, color = tw.faint)
                    Text("Tracewire", style = MaterialTheme.typography.displaySmall, color = tw.text)
                }
                Bell { nav.open(Route.Alerts) }
            }
        }
        item { StatusHero(status, live.size) }
        item { ProtectionCard(nav) }
        item { NightCard(nav) }
        item { SpeedCard(speed, status.phase == Monitor.Phase.RUNNING) }
        item {
            val totalDown = today.values.sumOf { it.down }; val totalUp = today.values.sumOf { it.up }
            Row2 {
                Glass(Modifier.weight(1f).testTag("data_tile"), padding = PaddingValues(16.dp), onClick = { nav.open(Route.Usage) }) {
                    Text("Data today", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                    Spacer(Modifier.height(6.dp))
                    TickingBytes(totalDown + totalUp, MaterialTheme.typography.headlineSmall, tw.text, tw.dim)
                    Spacer(Modifier.height(4.dp))
                    Text("↓ ${Fmt.bytes(totalDown)}  ↑ ${Fmt.bytes(totalUp)}", style = MaterialTheme.typography.bodySmall, color = tw.dim)
                }
                Glass(Modifier.weight(1f), padding = PaddingValues(16.dp)) {
                    Text("Connections today", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                    Spacer(Modifier.height(6.dp))
                    Text("%,d".format(today.values.sumOf { it.conns }), style = MaterialTheme.typography.headlineSmall, color = tw.text)
                    Spacer(Modifier.height(4.dp))
                    Text("from ${today.values.count { it.conns > 0 }} apps", style = MaterialTheme.typography.bodySmall, color = tw.dim)
                }
            }
        }
        item { PlanCard(nav) }
        item { TopApps(today.values.sortedByDescending { it.total }.take(5), nav) }
        item { TrackersToday(live, nav) }
        item { Latest(live, recent, status.phase == Monitor.Phase.RUNNING, nav) }
    }
}

@Composable
private fun StatusHero(status: Monitor.Status, open: Int) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val running = status.phase == Monitor.Phase.RUNNING
    val start = rememberStarter()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) { while (running) { now = System.currentTimeMillis(); delay(1000) } }
    Glass(Modifier.fillMaxWidth().testTag("status_card"), padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Orb(running, Modifier.size(92.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                AnimatedContent(status.phase, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) }, label = "ph") { ph ->
                    Text(
                        when (ph) { Monitor.Phase.RUNNING -> "Watching"; Monitor.Phase.STARTING -> "Starting…"; else -> "Not watching" },
                        style = MaterialTheme.typography.headlineSmall, color = if (ph == Monitor.Phase.RUNNING) tw.text else tw.dim,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (running) "For ${Fmt.duration(now - status.since)} · $open open now"
                    else "Tap Start to see every app's connections",
                    style = MaterialTheme.typography.bodyMedium, color = tw.dim,
                )
            }
        }
        if (!running && status.message != null) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tw.warn.copy(alpha = 0.12f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Info, null, tint = tw.warn, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text(status.message, style = MaterialTheme.typography.bodySmall, color = tw.text)
            }
        }
        Spacer(Modifier.height(16.dp))
        val bg by animateColorAsState(if (running) tw.card else tw.accent, tween(300), label = "btn")
        val fg by animateColorAsState(if (running) tw.text else tw.onAccent, tween(300), label = "btnfg")
        Box(
            Modifier.fillMaxWidth().clip(CircleShape).background(bg)
                .border(1.dp, if (running) tw.border else Color.Transparent, CircleShape)
                .clickable { if (running) TracewireVpn.stop(ctx) else start() }
                .padding(vertical = 14.dp)
                .testTag("start_stop"),
            contentAlignment = Alignment.Center,
        ) { Text(if (running) "Stop watching" else "Start watching", style = MaterialTheme.typography.labelLarge, color = fg) }
    }
}

/** The status orb: a radar sweep and rings while watching; still when not. */
@Composable
fun Orb(active: Boolean, modifier: Modifier) {
    val tw = LocalTw.current
    val t = rememberInfiniteTransition(label = "orb")
    val sweep by t.animateFloat(0f, 360f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "sweep")
    val ring by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "ring")
    val on by animateFloatAsState(if (active) 1f else 0f, tween(600), label = "on")
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val R = size.minDimension / 2
        val col = lerpColor(tw.faint, tw.accent, on)
        for (i in 0..1) {
            val p = (ring + i * 0.5f) % 1f
            drawCircle(col.copy(alpha = 0.35f * (1 - p) * on), R * (0.45f + 0.55f * p), c, style = Stroke(2f))
        }
        drawCircle(col.copy(alpha = 0.10f + 0.06f * on), R * 0.98f, c)
        drawCircle(col.copy(alpha = 0.25f), R * 0.98f, c, style = Stroke(1.5f))
        drawCircle(col.copy(alpha = 0.18f), R * 0.66f, c, style = Stroke(1.2f))
        if (on > 0f) rotate(sweep, c) {
            drawArc(
                Brush.sweepGradient(listOf(Color.Transparent, tw.accent.copy(alpha = 0.0f), tw.accent.copy(alpha = 0.45f * on)), center = c),
                startAngle = -100f, sweepAngle = 100f, useCenter = true, topLeft = Offset(c.x - R * 0.97f, c.y - R * 0.97f),
                size = androidx.compose.ui.geometry.Size(R * 1.94f, R * 1.94f),
            )
        }
        // the mark in the middle
        val u = R / 34f
        val l = Offset(c.x - 13 * u, c.y - 7 * u); val r = Offset(c.x + 13 * u, c.y - 7 * u); val j = Offset(c.x, c.y - 7 * u); val b = Offset(c.x, c.y + 13 * u)
        drawLine(col, l, r, 3.2f * u, StrokeCap.Round); drawLine(col, j, b, 3.2f * u, StrokeCap.Round)
        drawCircle(tw.card, 3.2f * u, l); drawCircle(col, 3.2f * u, l, style = Stroke(1.8f * u))
        drawCircle(tw.card, 3.2f * u, r); drawCircle(col, 3.2f * u, r, style = Stroke(1.8f * u))
        drawCircle(col, 3.8f * u, b)
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha + (b.alpha - a.alpha) * t,
)

@Composable
private fun SpeedCard(speed: List<Monitor.Speed>, running: Boolean) {
    val tw = LocalTw.current
    val last = speed.lastOrNull()
    Glass(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Live speed", style = MaterialTheme.typography.titleMedium, color = tw.text, modifier = Modifier.weight(1f))
            if (running) Pill("Live", tw.accent, live = true) else Pill("Paused", tw.faint)
        }
        Spacer(Modifier.height(12.dp))
        Row {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ArrowDownward, null, tint = tw.accent, modifier = Modifier.size(16.dp))
                    Text(" Download", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                }
                TickingBytes(if (running) last?.down ?: 0 else 0, MaterialTheme.typography.headlineMedium, tw.text, tw.dim, rate = true)
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ArrowUpward, null, tint = tw.up, modifier = Modifier.size(16.dp))
                    Text(" Upload", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                }
                TickingBytes(if (running) last?.up ?: 0 else 0, MaterialTheme.typography.headlineMedium, tw.text, tw.dim, rate = true)
            }
        }
        Spacer(Modifier.height(14.dp))
        SpeedChart(if (running) speed else emptyList(), Modifier.fillMaxWidth().height(120.dp))
        Spacer(Modifier.height(6.dp))
        Text("Last 60 seconds", style = MaterialTheme.typography.bodySmall, color = tw.faint)
    }
}

@Composable
private fun TopApps(apps: List<uk.jj.tracewire.data.AppDay>, nav: Nav) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    Glass(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Top apps today", style = MaterialTheme.typography.titleMedium, color = tw.text, modifier = Modifier.weight(1f))
            SeeAll { nav.tab(Tab.APPS) }
        }
        Spacer(Modifier.height(8.dp))
        if (apps.isEmpty()) {
            Text("Apps that use data will appear here.", style = MaterialTheme.typography.bodyMedium, color = tw.dim, modifier = Modifier.padding(vertical = 8.dp))
        }
        val max = (apps.maxOfOrNull { it.total } ?: 1L).coerceAtLeast(1L)
        apps.forEach { a ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { nav.open(Route.App(a.uid)) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(a.uid, 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(g.apps.get(a.uid).label, style = MaterialTheme.typography.titleSmall, color = tw.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Fmt.bytes(a.total), style = MaterialTheme.typography.labelLarge, color = tw.text)
                    }
                    Spacer(Modifier.height(6.dp))
                    Bar(a.total.toFloat() / max, tw.accent)
                }
            }
        }
    }
}

@Composable
fun SeeAll(onClick: () -> Unit) {
    val tw = LocalTw.current
    Row(Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("See all", style = MaterialTheme.typography.labelLarge, color = tw.accent)
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = tw.accent, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun Latest(live: List<FlowRow>, recent: List<FlowRow>, watching: Boolean, nav: Nav) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val ver by g.monitor.historyVersion.collectAsState()
    // Saved history as well as this session, so the card still shows the day after watching stops or the app restarts.
    var saved by remember { mutableStateOf<List<FlowRow>>(emptyList()) }
    LaunchedEffect(ver / 5) {
        saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { g.db.recent(40, null, System.currentTimeMillis() - 86_400_000L) }
    }
    val rows = remember(live, recent, saved) {
        val byId = LinkedHashMap<Long, FlowRow>()
        for (r in live + recent + saved) byId.putIfAbsent(r.id, r)
        val now = System.currentTimeMillis()
        Collapse.lookups(byId.values.sortedByDescending { if (it.live) Long.MAX_VALUE - (now - it.start) else it.start }).take(6)
    }
    Glass(Modifier.fillMaxWidth(), padding = PaddingValues(start = 10.dp, end = 10.dp, top = 18.dp, bottom = 10.dp)) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Latest connections", style = MaterialTheme.typography.titleMedium, color = tw.text, modifier = Modifier.weight(1f))
            SeeAll { nav.tab(Tab.LIVE) }
        }
        Spacer(Modifier.height(6.dp))
        if (rows.isEmpty()) Text(if (watching) "Nothing yet. Use any app and its connections appear here." else "Nothing in the last 24 hours. Start watching and use any app.",
            style = MaterialTheme.typography.bodyMedium, color = tw.dim, modifier = Modifier.padding(8.dp))
        else if (!watching) Text("Not watching now. These are the last ones saved.", style = MaterialTheme.typography.bodySmall, color = tw.faint,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
        rows.forEach { ConnRow(it.row, times = it.times) { nav.open(Route.Conn(it.row.id)) } }
    }
}

/** One connection in a list: app icon, where it went, which app, how much. */
@Composable
fun ConnRow(f: FlowRow, showApp: Boolean = true, times: Int = 1, onClick: () -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(f.uid, 38.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.host, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = tw.text, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                f.category?.takeIf { it.tracker }?.let { Spacer(Modifier.width(6.dp)); CatTag(it) }
                if (f.state == uk.jj.tracewire.engine.FlowRecord.ST_BLOCKED) { Spacer(Modifier.width(6.dp)); BlockedTag() }
            }
            val parts = buildList {
                if (showApp) add(g.apps.get(f.uid).label)
                if (f.isDirectLookup) {
                    // A lookup sent straight to a DNS server: the country and network are the DNS server's, not the site's.
                    add("via " + listOfNotNull(f.cc?.let { uk.jj.tracewire.intel.Flags.emoji(it) }, uk.jj.tracewire.intel.Names.company(f.org)).joinToString(" "))
                } else {
                    val who = listOfNotNull(f.cc?.let { uk.jj.tracewire.intel.Flags.emoji(it) }, f.company).joinToString(" ")
                    if (who.isNotBlank()) add(who)
                }
                add((f.appProto ?: Fmt.proto(f.proto)) + if (times > 1) " ×$times" else "")
                if (f.state == uk.jj.tracewire.engine.FlowRecord.ST_FAILED) add("failed")
            }
            Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = tw.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.bytes(f.total), style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), color = tw.text)
            if (f.live) Row(verticalAlignment = Alignment.CenterVertically) { PulseDot(tw.good, 3.dp); Text(" open", style = MaterialTheme.typography.bodySmall, color = tw.good) }
            else Text(Fmt.ago(f.start), style = MaterialTheme.typography.bodySmall, color = tw.faint)
        }
    }
}

/** A small red "Blocked" tag with a shield, for connections the firewall stopped. */
@Composable
fun BlockedTag() {
    val tw = LocalTw.current
    Row(Modifier.clip(RoundedCornerShape(6.dp)).background(tw.bad.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Shield, null, tint = tw.bad, modifier = Modifier.size(10.dp))
        Spacer(Modifier.width(3.dp))
        Text("Blocked", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.4.sp), color = tw.bad)
    }
}

/** Today's advertising and analytics activity across every app. */
@Composable
private fun TrackersToday(live: List<FlowRow>, nav: Nav) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val ver by g.monitor.historyVersion.collectAsState()
    var saved by remember { mutableStateOf<List<uk.jj.tracewire.data.Db.Named>>(emptyList()) }
    LaunchedEffect(ver / 5) {
        saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            g.db.trackers(null, uk.jj.tracewire.data.Days.startOfDay(uk.jj.tracewire.data.Days.today()), 40)
        }
    }
    val rows = (saved.map { Triple(it.key, it.conns, it.cat) } +
        live.filter { it.isTracker }.groupBy { it.company ?: it.host }.map { (k, l) -> Triple(k, l.size, l.first().cat) })
        .groupBy { it.first }.map { (k, l) -> Triple(k, l.sumOf { it.second }, l.firstNotNullOfOrNull { it.third }) }
        .sortedByDescending { it.second }
    val total = rows.sumOf { it.second }
    Glass(Modifier.fillMaxWidth().testTag("trackers_card"), onClick = { nav.liveFilter.value = LiveFilter.TRACKERS; nav.tab(Tab.LIVE) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Trackers today", style = MaterialTheme.typography.titleMedium, color = tw.text, modifier = Modifier.weight(1f))
            SeeAll { nav.liveFilter.value = LiveFilter.TRACKERS; nav.tab(Tab.LIVE) }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("%,d".format(total), style = MaterialTheme.typography.headlineMedium, color = if (total > 0) tw.warn else tw.good)
            Spacer(Modifier.width(8.dp))
            Text(
                if (total == 0) "No advertising or analytics connections yet"
                else "connections to ${rows.size} advertising and analytics ${if (rows.size == 1) "company" else "companies"}",
                style = MaterialTheme.typography.bodyMedium, color = tw.dim, modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        if (rows.isNotEmpty()) Spacer(Modifier.height(10.dp))
        val max = (rows.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
        rows.take(5).forEach { (name, n, cat) ->
            val c = uk.jj.tracewire.intel.Cat.of(cat)
            Column(Modifier.padding(vertical = 5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    c?.let { Spacer(Modifier.width(8.dp)); CatTag(it) }
                    Spacer(Modifier.weight(1f))
                    Text("$n×", style = MaterialTheme.typography.labelLarge, color = tw.dim)
                }
                Spacer(Modifier.height(5.dp))
                Bar(n.toFloat() / max, c?.color(tw) ?: tw.warn, height = 4.dp)
            }
        }
    }
}

/** The alerts bell, with a count of unread alerts. */
@Composable
private fun Bell(onClick: () -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val ver by g.alertsVersion.collectAsState()
    var unseen by remember { mutableStateOf(0) }
    LaunchedEffect(ver) { unseen = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { g.db.unseenAlerts() } }
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick).testTag("bell"), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.NotificationsNone, "Alerts", tint = tw.text, modifier = Modifier.size(26.dp))
        if (unseen > 0) Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp).size(18.dp).clip(CircleShape).background(tw.bad), contentAlignment = Alignment.Center) {
            Text(if (unseen > 9) "9+" else unseen.toString(), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.sp), color = androidx.compose.ui.graphics.Color.White)
        }
    }
}
