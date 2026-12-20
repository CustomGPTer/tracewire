// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.tracewire.data.AppDay
import uk.jj.tracewire.data.AppInfo
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.data.DomainCount
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.graph
import uk.jj.tracewire.intel.Cat
import uk.jj.tracewire.intel.Flags
import uk.jj.tracewire.intel.Grade
import uk.jj.tracewire.intel.Report
import uk.jj.tracewire.ui.theme.LocalTw
import uk.jj.tracewire.ui.theme.Tw
import java.util.Calendar

enum class AppTab(val label: String) { SITES("Sites"), TRACKERS("Trackers"), COUNTRIES("Countries"), CONNS("Connections") }

@Composable
fun AppDetail(uid: Int, nav: Nav, onBack: () -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val info = remember(uid) { g.apps.get(uid) }
    val today by g.monitor.today.collectAsState()
    val ver by g.monitor.historyVersion.collectAsState()
    val liveAll by g.monitor.live.collectAsState()
    val live = liveAll.filter { it.uid == uid }
    var week by remember { mutableStateOf<List<AppDay>>(emptyList()) }
    var domains by remember { mutableStateOf<List<DomainCount>>(emptyList()) }
    var history by remember { mutableStateOf<List<FlowRow>>(emptyList()) }
    var facts by remember { mutableStateOf<Db.Facts?>(null) }
    var trackers by remember { mutableStateOf<List<Db.Named>>(emptyList()) }
    var hours by remember { mutableStateOf(Array(24) { LongArray(2) }) }
    val home = remember { g.intel.homeCountry() }
    LaunchedEffect(uid, ver / 10) {
        val to = Days.today(); val from = Days.ofDate(Days.toDate(to).minusDays(6))
        val since = System.currentTimeMillis() - 7 * 86_400_000L
        withContext(Dispatchers.IO) {
            week = g.db.usageFor(uid, from, to)
            domains = g.db.domainsFor(uid, since, 40)
            history = g.db.recent(300, uid)
            facts = g.db.facts(uid, since)
            trackers = g.db.trackers(uid, since)
            hours = g.db.hourly(uid, to)
        }
    }
    // Fold connections that are still open into everything read from history.
    val liveWeb = live.filter { it.appProto != "DNS" }
    val trackerNames = (trackers.map { it.key } + liveWeb.filter { it.isTracker }.mapNotNull { it.company }).distinct()
    val report = facts?.let { f ->
        Grade.of(
            f.copy(conns = f.conns + liveWeb.size, trackerConns = f.trackerConns + liveWeb.count { it.isTracker },
                countries = (f.countries + liveWeb.mapNotNull { it.cc }).distinct(), plainHttp = f.plainHttp + liveWeb.count { it.appProto == "HTTP" }),
            trackerNames, home,
        )
    }
    val t = today[uid]
    var tab by rememberSaveable { mutableStateOf(AppTab.SITES) }

    Column(Modifier.fillMaxSize()) {
        TopBar(info.label, onBack = onBack)
        LazyColumn(Modifier.weight(1f).testTag("app_detail"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Glass(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(uid, 64.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(info.label, style = MaterialTheme.typography.titleLarge, color = tw.text)
                            Text(info.pkg ?: "User id $uid", style = MaterialTheme.typography.bodySmall, color = tw.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            when (info.kind) {
                                AppInfo.Kind.SYSTEM, AppInfo.Kind.DNS -> Pill("Part of Android", tw.up)
                                AppInfo.Kind.REMOVED -> Pill("Uninstalled", tw.warn)
                                AppInfo.Kind.UNKNOWN -> Pill("Unknown", tw.faint)
                                else -> if (info.system) Pill("Came with phone", tw.up) else Pill("Installed app", tw.accent)
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row2 {
                        Stat("Today", Fmt.bytes(t?.total ?: 0), Modifier.weight(1f))
                        Stat("Downloaded", Fmt.bytes(t?.down ?: 0), Modifier.weight(1f), tw.accent)
                        Stat("Uploaded", Fmt.bytes(t?.up ?: 0), Modifier.weight(1f), tw.up)
                    }
                }
            }
            if (report != null) item { ReportCard(report) }
            if (uid >= 0) item { AppFirewallCard(uid) }
            item { ActivityToday(hours, live) }
            item { WeekChart(week, t) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AppTab.entries) { at -> Chip(at.label, tab == at) { tab = at } }
                }
            }
            when (tab) {
                AppTab.SITES -> item { SitesCard(domains, liveWeb) }
                AppTab.TRACKERS -> item { TrackersCard(trackers, liveWeb) }
                AppTab.COUNTRIES -> item { CountriesCard(history, liveWeb, home) }
                AppTab.CONNS -> {
                    val rows = (live + history).distinctBy { it.id }.sortedByDescending { it.start }
                    if (rows.isEmpty()) item { Text("No connections recorded yet.", color = tw.dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp)) }
                    // grouped by the hour they started in: a timeline of what the app did
                    rows.groupBy { it.start / 3_600_000L }.forEach { (hourKey, list) ->
                        item(key = "h$hourKey") {
                            val from = hourKey * 3_600_000L
                            SectionLabel("${Fmt.date(from)} · ${Fmt.hm(from)}–${Fmt.hm(from + 3_600_000L)} · ${list.size}", Modifier.padding(top = 6.dp).animateItem())
                        }
                        items(list, key = { it.id }) { f -> Box(Modifier.animateItem()) { ConnRow(f, showApp = false) { nav.open(Route.Conn(f.id)) } } }
                    }
                }
            }
        }
    }
}

private fun gradeColor(g: String, tw: Tw): Color = when (g) {
    "A" -> tw.good; "B" -> Color(0xFF2DD4BF); "C" -> tw.warn; "D" -> Color(0xFFFB923C); "E", "F" -> tw.bad; else -> tw.faint
}

/** The privacy report card: a ring that fills to the score, the grade, and why. */
@Composable
fun ReportCard(r: Report) {
    val tw = LocalTw.current
    val col = gradeColor(r.grade, tw)
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(r.score) { sweep.animateTo(r.score / 100f, tween(1100, easing = FastOutSlowInEasing)) }
    Glass(Modifier.fillMaxWidth().testTag("report_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val st = 7.dp.toPx()
                    drawArc(tw.border, -90f, 360f, false, style = Stroke(st, cap = StrokeCap.Round), topLeft = Offset(st / 2, st / 2), size = Size(size.width - st, size.height - st))
                    if (r.enough) drawArc(Brush.sweepGradient(listOf(col.copy(alpha = 0.6f), col, col.copy(alpha = 0.6f))), -90f, 360f * sweep.value, false,
                        style = Stroke(st, cap = StrokeCap.Round), topLeft = Offset(st / 2, st / 2), size = Size(size.width - st, size.height - st))
                }
                Text(r.grade, style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold, fontSize = 36.sp), color = col)
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Privacy grade", style = MaterialTheme.typography.titleMedium, color = tw.text)
                Text(if (r.enough) "${r.score} out of 100, from the last 7 days" else "Waiting for more activity", style = MaterialTheme.typography.bodySmall, color = tw.dim)
            }
        }
        Spacer(Modifier.height(12.dp))
        r.reasons.forEach { re ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Icon(if (re.good) Icons.Rounded.CheckCircle else Icons.Rounded.Error, null, tint = if (re.good) tw.good else tw.warn, modifier = Modifier.size(18.dp).padding(top = 1.dp))
                Spacer(Modifier.width(10.dp))
                Text(re.text, style = MaterialTheme.typography.bodyMedium, color = tw.text)
            }
        }
    }
}

/** Today hour by hour: when this app was using the network. */
@Composable
private fun ActivityToday(hours: Array<LongArray>, live: List<FlowRow>) {
    val tw = LocalTw.current
    val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val values = LongArray(24) { hours[it][0] }
    values[nowHour] += live.sumOf { it.total }
    val max = (values.maxOrNull() ?: 1L).coerceAtLeast(1L)
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    Glass(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Activity today", style = MaterialTheme.typography.titleMedium, color = tw.text, modifier = Modifier.weight(1f))
            val busiest = values.indices.maxByOrNull { values[it] }?.takeIf { values[it] > 0 }
            Text(busiest?.let { "Busiest %02d:00".format(it) } ?: "Quiet so far", style = MaterialTheme.typography.labelLarge, color = tw.dim)
        }
        Spacer(Modifier.height(14.dp))
        Canvas(Modifier.fillMaxWidth().height(64.dp)) {
            val gap = 3.dp.toPx()
            val bw = (size.width - gap * 23) / 24
            for (i in 0 until 24) {
                val x = i * (bw + gap)
                val h = if (values[i] == 0L) 0f else (0.12f + 0.88f * (values[i].toFloat() / max)) * size.height * grow.value
                drawRoundRect(if (i > nowHour) tw.border.copy(alpha = 0.4f) else tw.border, Offset(x, 0f), Size(bw, size.height), CornerRadius(4.dp.toPx()))
                if (h > 0) drawRoundRect(if (i == nowHour) tw.accent else tw.accent.copy(alpha = 0.65f), Offset(x, size.height - h), Size(bw, h), CornerRadius(4.dp.toPx()))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            listOf("00", "06", "12", "18", "24").forEachIndexed { i, l ->
                Text(l, style = MaterialTheme.typography.labelMedium, color = tw.faint, modifier = Modifier.weight(1f),
                    textAlign = when (i) { 0 -> TextAlign.Start; 4 -> TextAlign.End; else -> TextAlign.Center })
            }
        }
    }
}

@Composable
private fun SitesCard(domains: List<DomainCount>, live: List<FlowRow>) {
    val tw = LocalTw.current
    val now = System.currentTimeMillis()
    val merged = (domains.associateBy { it.domain }.toMutableMap()).also { m ->
        live.forEach { f ->
            val d = m[f.host]
            m[f.host] = if (d == null) DomainCount(f.host, 1, f.total, now) else d.copy(conns = d.conns + 1, bytes = d.bytes + f.total, last = now)
        }
    }.values.sortedByDescending { it.conns }.take(40)
    Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionLabel("Sites it talks to · last 7 days")
        if (merged.isEmpty()) Text("Nothing recorded yet.", color = tw.dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 10.dp))
        val m = (merged.maxOfOrNull { it.conns } ?: 1).coerceAtLeast(1)
        merged.forEach { d ->
            Column(Modifier.padding(vertical = 8.dp)) {
                Row {
                    Text(d.domain, style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("${d.conns}×", style = MaterialTheme.typography.labelLarge, color = tw.dim)
                }
                Spacer(Modifier.height(5.dp))
                Bar(d.conns.toFloat() / m, tw.up, height = 4.dp)
                Spacer(Modifier.height(3.dp))
                Text("${Fmt.bytes(d.bytes)} · last ${Fmt.ago(d.last)}", style = MaterialTheme.typography.bodySmall, color = tw.faint)
            }
        }
    }
}

@Composable
private fun TrackersCard(saved: List<Db.Named>, live: List<FlowRow>) {
    val tw = LocalTw.current
    val rows = (saved.map { Triple(it.key, it.conns, it.cat) } + live.filter { it.isTracker }.groupBy { it.company ?: it.host }.map { (k, l) -> Triple(k, l.size, l.first().cat) })
        .groupBy { it.first }.map { (k, l) -> Triple(k, l.sumOf { it.second }, l.firstNotNullOfOrNull { it.third }) }.sortedByDescending { it.second }
    Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionLabel("Advertising and analytics · last 7 days")
        if (rows.isEmpty()) {
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = tw.good, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("No trackers seen from this app.", color = tw.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        rows.forEach { (name, n, cat) ->
            val c = Cat.of(cat)
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(CircleShape).background((c?.color(tw) ?: tw.warn).copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Text(name.first().uppercase(), color = c?.color(tw) ?: tw.warn, style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    c?.let { Text(it.explain, style = MaterialTheme.typography.bodySmall, color = tw.dim, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                Spacer(Modifier.width(8.dp))
                Text("$n×", style = MaterialTheme.typography.labelLarge, color = tw.dim)
            }
        }
    }
}

@Composable
private fun CountriesCard(history: List<FlowRow>, live: List<FlowRow>, home: String) {
    val tw = LocalTw.current
    val rows = (history.filter { it.appProto != "DNS" } + live).distinctBy { it.id }.groupBy { it.cc }
        .map { (cc, l) -> Triple(cc, l.size, l.sumOf { it.total }) }.sortedByDescending { it.third }
    val max = (rows.maxOfOrNull { it.third } ?: 1L).coerceAtLeast(1L)
    Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        SectionLabel("Where its servers are")
        if (rows.isEmpty()) Text("Nothing recorded yet.", color = tw.dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 10.dp))
        rows.forEach { (cc, n, bytes) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Flags.emoji(cc), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(Flags.name(cc) + if (cc == home) " (yours)" else "", style = MaterialTheme.typography.titleSmall, color = tw.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Fmt.bytes(bytes), style = MaterialTheme.typography.labelLarge, color = tw.text)
                    }
                    Spacer(Modifier.height(5.dp))
                    Bar(bytes.toFloat() / max, if (cc == home) tw.good else tw.accent, height = 4.dp)
                    Spacer(Modifier.height(3.dp))
                    Text("$n ${if (n == 1) "connection" else "connections"}", style = MaterialTheme.typography.bodySmall, color = tw.faint)
                }
            }
        }
    }
}
