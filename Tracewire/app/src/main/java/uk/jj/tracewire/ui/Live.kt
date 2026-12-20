// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.graph
import uk.jj.tracewire.ui.theme.LocalTw

enum class LiveFilter(val label: String) { ALL("All"), OPEN("Open now"), BLOCKED("Blocked"), TRACKERS("Trackers"), WEB("Web"), DNS("Lookups"), FAILED("Failed") }

/** Live connections merged with recent history, newest first, with search and filters. */
@Composable
fun Live(nav: Nav, uid: Int? = null) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val live by g.monitor.live.collectAsState()
    val recent by g.monitor.recent.collectAsState()
    val ver by g.monitor.historyVersion.collectAsState()
    var history by remember { mutableStateOf<List<FlowRow>>(emptyList()) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by nav.liveFilter

    // Read history at most every few seconds; the live list itself updates every second.
    LaunchedEffect(ver / 5, uid) {
        history = withContext(Dispatchers.IO) { g.db.recent(600, uid, System.currentTimeMillis() - 86_400_000L) }
        delay(250)
    }

    val rows = remember(live, recent, history, query, filter, uid) {
        val byId = LinkedHashMap<Long, FlowRow>()
        for (r in live) if (uid == null || r.uid == uid) byId[r.id] = r
        for (r in recent) if (uid == null || r.uid == uid) byId.putIfAbsent(r.id, r)
        for (r in history) byId.putIfAbsent(r.id, r)
        val q = query.trim().lowercase()
        byId.values.filter { f ->
            val okF = when (filter) {
                LiveFilter.ALL -> true
                LiveFilter.OPEN -> f.live
                LiveFilter.TRACKERS -> f.isTracker
                LiveFilter.WEB -> f.appProto?.startsWith("HTTP") == true || f.appProto == "QUIC" || f.dstPort == 443 || f.dstPort == 80
                LiveFilter.DNS -> f.appProto == "DNS"
                LiveFilter.BLOCKED -> f.state == FlowRecord.ST_BLOCKED
                LiveFilter.FAILED -> f.state == FlowRecord.ST_FAILED
            }
            okF && (q.isEmpty() || f.host.lowercase().contains(q) || f.dstIp.contains(q) || g.apps.get(f.uid).label.lowercase().contains(q) ||
                f.company?.lowercase()?.contains(q) == true || (f.cc != null && uk.jj.tracewire.intel.Flags.name(f.cc).lowercase().contains(q)))
        }
    }
    val open = rows.filter { it.live }.sortedByDescending { it.start }
    val earlier = remember(rows) { uk.jj.tracewire.data.Collapse.lookups(rows.filter { !it.live }.sortedByDescending { it.start }) }

    Column(Modifier.fillMaxSize()) {
        if (uid == null) TopBar("Live") { Pill("${live.size} open", tw.good, Modifier.padding(end = 8.dp), live = live.isNotEmpty()) }
        SearchField(query, { query = it }, Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(LiveFilter.entries) { f -> Chip(f.label, filter == f) { filter = f } }
        }
        LazyColumn(Modifier.weight(1f).testTag("live_list"), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 24.dp)) {
            if (open.isNotEmpty()) {
                item(key = "h_open") { SectionLabel("Open now · ${open.size}", Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp).animateItem()) }
                items(open, key = { it.id }) { f -> Box(Modifier.animateItem()) { ConnRow(f, showApp = uid == null) { nav.open(Route.Conn(f.id)) } } }
            }
            if (earlier.isNotEmpty()) {
                item(key = "h_earlier") { SectionLabel("Earlier · last 24 hours", Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp).animateItem()) }
                items(earlier, key = { it.row.id }) { e -> Box(Modifier.animateItem()) { ConnRow(e.row, showApp = uid == null, times = e.times) { nav.open(Route.Conn(e.row.id)) } } }
            }
            if (rows.isEmpty()) item(key = "empty") {
                Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Orb(false, Modifier.size(84.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(if (query.isNotBlank() || filter != LiveFilter.ALL) "Nothing matches" else "No connections yet",
                        style = MaterialTheme.typography.titleMedium, color = tw.text)
                    Spacer(Modifier.height(4.dp))
                    Text(if (query.isNotBlank() || filter != LiveFilter.ALL) "Try a different search or filter." else "Start watching on Home, then use any app.",
                        style = MaterialTheme.typography.bodyMedium, color = tw.dim)
                }
            }
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "Search apps, sites, companies, countries") {
    val tw = LocalTw.current
    Row(
        modifier.fillMaxWidth().clip(CircleShape).background(tw.card).border(1.dp, tw.border, CircleShape).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = tw.faint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = tw.faint)
            BasicTextField(value, onChange, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = tw.text),
                cursorBrush = SolidColor(tw.accent), modifier = Modifier.fillMaxWidth().testTag("search"))
        }
        if (value.isNotEmpty()) Icon(Icons.Rounded.Close, "Clear", tint = tw.faint, modifier = Modifier.size(20.dp).clip(CircleShape).clickable { onChange("") })
    }
}
