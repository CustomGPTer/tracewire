// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.tracewire.data.AppDay
import uk.jj.tracewire.data.AppInfo
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.data.DomainCount
import uk.jj.tracewire.graph
import uk.jj.tracewire.ui.theme.LocalTw
import java.time.format.TextStyle
import java.util.Locale

enum class Period(val label: String, val days: Int) { TODAY("Today", 1), WEEK("7 days", 7), MONTH("30 days", 30) }

@Composable
fun AppsScreen(nav: Nav) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val today by g.monitor.today.collectAsState()
    val ver by g.monitor.historyVersion.collectAsState()
    var period by rememberSaveable { mutableStateOf(Period.TODAY) }
    var range by remember { mutableStateOf<List<AppDay>>(emptyList()) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(period, ver / 10) {
        if (period != Period.TODAY) {
            val to = Days.today(); val from = Days.ofDate(Days.toDate(to).minusDays(period.days - 1L))
            range = withContext(Dispatchers.IO) { g.db.usageByApp(from, to) }
        }
    }
    val list = (if (period == Period.TODAY) today.values.sortedByDescending { it.total } else range)
        .filter { query.isBlank() || g.apps.get(it.uid).label.contains(query.trim(), ignoreCase = true) }
    val max = (list.maxOfOrNull { it.total } ?: 1L).coerceAtLeast(1L)

    Column(Modifier.fillMaxSize()) {
        TopBar("Apps")
        SearchField(query, { query = it }, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), hint = "Search apps")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Period.entries) { p -> Chip(p.label, period == p) { period = p } }
        }
        LazyColumn(Modifier.weight(1f).testTag("apps_list"), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp, top = 4.dp)) {
            if (list.isEmpty()) item {
                Text("No app has used data in this period yet.", color = tw.dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
            }
            items(list, key = { it.uid }) { a ->
                val info = g.apps.get(a.uid)
                Row(
                    Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(18.dp)).clickable { nav.open(Route.App(a.uid)) }.padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(a.uid, 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(info.label, style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(Fmt.bytes(a.total), style = MaterialTheme.typography.labelLarge, color = tw.text)
                        }
                        Spacer(Modifier.height(6.dp))
                        Bar(a.total.toFloat() / max, if (info.kind == AppInfo.Kind.APP) tw.accent else tw.up)
                        Spacer(Modifier.height(4.dp))
                        Text("↓ ${Fmt.bytes(a.down)}  ↑ ${Fmt.bytes(a.up)}  ·  ${"%,d".format(a.conns)} ${if (a.conns == 1) "connection" else "connections"}", style = MaterialTheme.typography.bodySmall, color = tw.dim)
                    }
                }
            }
        }
    }
}

/** Seven bars, one per day, rising into place; today includes connections still open. */
@Composable
fun WeekChart(days: List<AppDay>, today: AppDay?) {
    val tw = LocalTw.current
    val end = Days.toDate(Days.today())
    val values = (6 downTo 0).map { back ->
        val d = Days.ofDate(end.minusDays(back.toLong()))
        if (back == 0 && today != null) today.total else days.firstOrNull { it.day == d }?.total ?: 0L
    }
    val labels = (6 downTo 0).map { end.minusDays(it.toLong()).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.UK) }
    val max = (values.maxOrNull() ?: 1L).coerceAtLeast(1L)
    val growA = remember { Animatable(0f) }
    LaunchedEffect(Unit) { growA.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val grow = growA.value
    Glass(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Last 7 days", style = MaterialTheme.typography.titleMedium, color = tw.text, modifier = Modifier.weight(1f))
            Text(Fmt.bytes(values.sum()), style = MaterialTheme.typography.labelLarge, color = tw.dim)
        }
        Spacer(Modifier.height(14.dp))
        Canvas(Modifier.fillMaxWidth().height(110.dp)) {
            val n = values.size
            val gap = size.width * 0.04f
            val bw = (size.width - gap * (n - 1)) / n
            values.forEachIndexed { i, v ->
                val h = (v.toFloat() / max) * size.height * grow
                val x = i * (bw + gap)
                drawRoundRect(tw.border, Offset(x, 0f), Size(bw, size.height), CornerRadius(12f))
                if (h > 0) drawRoundRect(
                    Brush.verticalGradient(listOf(tw.accent, tw.accentDeep), startY = size.height - h, endY = size.height),
                    Offset(x, size.height - h), Size(bw, h), CornerRadius(12f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, l ->
                Text(l, style = MaterialTheme.typography.labelMedium, color = if (i == labels.lastIndex) tw.accent else tw.faint,
                    modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}
