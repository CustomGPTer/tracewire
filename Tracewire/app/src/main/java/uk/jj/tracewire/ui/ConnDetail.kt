// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.graph
import uk.jj.tracewire.intel.Flags
import uk.jj.tracewire.intel.Names
import androidx.compose.ui.text.style.TextOverflow
import uk.jj.tracewire.ui.theme.LocalTw
import uk.jj.tracewire.ui.theme.Mono

@Composable
fun ConnDetail(id: Long, nav: Nav, onBack: () -> Unit) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val live by g.monitor.live.collectAsState()
    val recent by g.monitor.recent.collectAsState()
    var stored by remember { mutableStateOf<FlowRow?>(null) }
    val f = live.firstOrNull { it.id == id } ?: recent.firstOrNull { it.id == id } ?: stored
    LaunchedEffect(id, f == null) { if (f == null) stored = withContext(Dispatchers.IO) { g.db.flow(id) } }

    Column(Modifier.fillMaxSize()) {
        TopBar("Connection", onBack = onBack)
        if (f == null) {
            Text("This connection is no longer in your history.", color = tw.dim, modifier = Modifier.padding(24.dp))
            return@Column
        }
        val app = g.apps.get(f.uid)
        val stColor = when (f.state) {
            FlowRecord.ST_OPEN, FlowRecord.ST_CONNECTING -> tw.good
            FlowRecord.ST_FAILED, FlowRecord.ST_BLOCKED -> tw.bad
            else -> tw.faint
        }
        LazyColumn(Modifier.testTag("conn_scroll"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(f.uid, 56.dp)
                        Wire(f.live, Modifier.weight(1f).height(56.dp).padding(horizontal = 10.dp))
                        Box(Modifier.size(56.dp).clip(CircleShape).background(Brush.linearGradient(listOf(tw.up.copy(alpha = 0.3f), tw.accent.copy(alpha = 0.25f)))),
                            contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Public, null, tint = tw.text, modifier = Modifier.size(30.dp)) }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(f.host, style = MaterialTheme.typography.headlineSmall, color = tw.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    if (f.domain != null) Text(f.dstIp, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono), color = tw.dim, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { Pill(Fmt.state(f), stColor, live = f.live) }
                }
            }
            item {
                Glass(Modifier.fillMaxWidth()) {
                    Row2 {
                        Stat("Downloaded", Fmt.bytes(f.down), Modifier.weight(1f), tw.accent)
                        Stat("Uploaded", Fmt.bytes(f.up), Modifier.weight(1f), tw.up)
                    }
                    Spacer(Modifier.height(14.dp))
                    Row2 {
                        Stat("Duration", Fmt.duration((if (f.live || f.end == 0L) System.currentTimeMillis() else f.end) - f.start), Modifier.weight(1f))
                        Stat("Packets", "%,d".format(f.pktsDown + f.pktsUp), Modifier.weight(1f))
                    }
                }
            }
            if (f.appProto != "DNS") item { ConnControls(f, nav) }
            item { WhoCard(f) }
            item {
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    InfoLine("App", app.label, app.pkg ?: if (f.uid >= 0) "User id ${f.uid}" else null, onClick = { nav.open(Route.App(f.uid)) })
                    InfoLine(if (f.appProto == "DNS") "Name looked up" else "Server name", f.domain ?: "Not known", Fmt.howNamed(f.domainSource), onClick = f.domain?.let { d -> { copy(ctx, d) } })
                    if (f.cname != null && f.cname != f.domain) InfoLine("Really served by", f.cname, "The name this one points to")
                    InfoLine(if (f.appProto == "DNS") "DNS server address" else "Server address", f.dstIp, "Tap to copy", mono = true, onClick = { copy(ctx, f.dstIp) })
                    InfoLine("Port", f.dstPort.toString(), Fmt.service(f.dstPort, f.proto))
                    InfoLine("Protocol", listOfNotNull(Fmt.proto(f.proto), f.appProto).joinToString(" · "), if (f.srcIp.contains(':')) "IPv6" else "IPv4")
                    InfoLine("Started", Fmt.full(f.start))
                    if (!f.live && f.end > 0) InfoLine("Ended", Fmt.full(f.end))
                    Fmt.error(f.error)?.let { InfoLine("What happened", it) }
                    InfoLine("Your phone's side", "${f.srcIp} · port ${f.srcPort}", mono = true)
                }
            }
        }
    }
}

private fun copy(ctx: Context, text: String) {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Tracewire", text))
    Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
}

/** Animated dashes flowing between the app and the server while the connection is open. */
@Composable
private fun Wire(live: Boolean, modifier: Modifier) {
    val tw = LocalTw.current
    val t = rememberInfiniteTransition(label = "wire")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "p")
    Canvas(modifier) {
        val y = size.height / 2
        val col = if (live) tw.accent else tw.faint
        drawLine(col.copy(alpha = 0.18f), Offset(0f, y), Offset(size.width, y), 8f)
        drawLine(col, Offset(0f, y), Offset(size.width, y), 3f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), if (live) -p * 24f else 0f))
        if (live) {
            val x = size.width * ((p * 1.0f) % 1f)
            drawCircle(tw.up, 4.5f, Offset(size.width - x, y))
        }
    }
}

/** Who is behind the server: company and what it does, country, and the network that runs it. */
@Composable
fun WhoCard(f: FlowRow) {
    val tw = LocalTw.current
    val cat = f.category
    Glass(Modifier.fillMaxWidth()) {
        SectionLabel("Who's behind it")
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).background((cat?.color(tw) ?: tw.accent).copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Text((f.company ?: f.host).first().uppercase(), style = MaterialTheme.typography.titleLarge, color = cat?.color(tw) ?: tw.accent)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(f.company ?: "Not known", style = MaterialTheme.typography.titleLarge, color = tw.text)
                Spacer(Modifier.height(4.dp))
                if (cat != null) CatTag(cat) else Text("Not on the tracker lists", style = MaterialTheme.typography.bodySmall, color = tw.dim)
            }
        }
        if (cat != null) {
            Spacer(Modifier.height(10.dp))
            Text(cat.explain, style = MaterialTheme.typography.bodyMedium, color = tw.dim)
        }
        Spacer(Modifier.height(14.dp))
        Row2 {
            Column(Modifier.weight(1f)) {
                Text("Country", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                Spacer(Modifier.height(4.dp))
                Text("${Flags.emoji(f.cc)}  ${Flags.name(f.cc)}", style = MaterialTheme.typography.titleSmall, color = tw.text)
            }
            Column(Modifier.weight(1f)) {
                Text("Network", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                Spacer(Modifier.height(4.dp))
                Text(Names.company(f.org) ?: "Not known", style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (f.asn > 0) Text("AS${f.asn}", style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono), color = tw.dim)
            }
        }
        if (f.isDirectLookup) {
            Spacer(Modifier.height(10.dp))
            Text("This was a name lookup the app sent straight to a DNS server, so the country and network above are that DNS server's, not the site's. The site's own country shows on the connection the app makes next.",
                style = MaterialTheme.typography.bodySmall, color = tw.faint)
        } else if (f.appProto == "DNS") {
            Spacer(Modifier.height(10.dp))
            Text("This was a name lookup answered through Tracewire, so it has no server country of its own. The site's country shows on the connection the app makes next.",
                style = MaterialTheme.typography.bodySmall, color = tw.faint)
        }
        if (Names.isGlobalNetwork(f.asn)) {
            Spacer(Modifier.height(10.dp))
            Text("This is a worldwide network, so the server you reached is probably nearer than its registered country.",
                style = MaterialTheme.typography.bodySmall, color = tw.faint)
        }
    }
}
