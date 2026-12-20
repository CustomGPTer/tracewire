// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.graph
import uk.jj.tracewire.intel.Flags
import uk.jj.tracewire.intel.World
import uk.jj.tracewire.ui.theme.LocalTw
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/** Data for one country on the map. */
data class Place(val cc: String, val conns: Int, val bytes: Long, val live: Int)

@Composable
fun MapScreen(nav: Nav) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val live by g.monitor.live.collectAsState()
    val ver by g.monitor.historyVersion.collectAsState()
    var today by rememberSaveable { mutableStateOf(true) }
    var world by remember { mutableStateOf<World?>(null) }
    var dbPlaces by remember { mutableStateOf<List<Db.CountryCount>>(emptyList()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val home = remember { g.intel.homeCountry() }
    LaunchedEffect(Unit) { world = withContext(Dispatchers.IO) { try { g.intel.world() } catch (_: Exception) { null } } }
    LaunchedEffect(ver / 5, today) {
        if (today) dbPlaces = withContext(Dispatchers.IO) { g.db.countries(Days.startOfDay(Days.today())) }
    }
    val places = remember(live, dbPlaces, today) {
        val m = HashMap<String, Place>()
        if (today) for (c in dbPlaces) { val cc = c.cc ?: continue; m[cc] = Place(cc, c.conns, c.bytes, 0) }
        for (f in live) {
            if (f.appProto == "DNS") continue
            val cc = f.cc ?: continue
            val p = m[cc] ?: Place(cc, 0, 0, 0)
            // Open connections aren't in history until they finish, so they add on in both views.
            m[cc] = p.copy(conns = p.conns + 1, bytes = p.bytes + f.total, live = p.live + 1)
        }
        m.values.sortedByDescending { it.bytes }
    }
    val total = places.sumOf { it.bytes }.coerceAtLeast(1)

    Column(Modifier.fillMaxSize()) {
        TopBar("Map") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(end = 4.dp)) {
                Chip("Right now", !today) { today = false; selected = null }
                Chip("Today", today) { today = true; selected = null }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            val h = maxWidth * ((World.BOTTOM - World.TOP) / (2 * World.HALF_W))
            Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(22.dp)).background(tw.card)) {
                world?.let { WorldCanvas(it, places, home, selected, Modifier.fillMaxSize()) { selected = it } }
            }
        }
        AnimatedContent(selected, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) }, label = "sel", modifier = Modifier.weight(1f)) { sel ->
            if (sel != null) CountryPanel(sel, places.firstOrNull { it.cc == sel }, today, nav) { selected = null }
            else LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp), modifier = Modifier.testTag("map_list")) {
                item {
                    val top = places.firstOrNull()
                    Text(
                        if (places.isEmpty()) (if (today) "No connections yet today." else "Nothing open right now.")
                        else "Servers in ${places.size} ${if (places.size == 1) "country" else "countries"}" +
                            (top?.let { " · ${(it.bytes * 100 / total)}% of data from ${Flags.name(it.cc)}" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium, color = tw.dim, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                    )
                }
                items(places, key = { it.cc }) { p ->
                    Row(
                        Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(16.dp)).clickable { selected = p.cc }.padding(horizontal = 6.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(Flags.emoji(p.cc), style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(Flags.name(p.cc), style = MaterialTheme.typography.titleSmall, color = tw.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Fmt.bytes(p.bytes), style = MaterialTheme.typography.labelLarge, color = tw.text)
                            }
                            Spacer(Modifier.height(5.dp))
                            Bar(p.bytes.toFloat() / (places.first().bytes.coerceAtLeast(1)), if (p.cc == home) tw.good else tw.accent, height = 4.dp)
                            Spacer(Modifier.height(3.dp))
                            Text("${"%,d".format(p.conns)} ${if (p.conns == 1) "connection" else "connections"}" + (if (p.live > 0) " · ${p.live} open" else "") + (if (p.cc == home) " · your country" else ""),
                                style = MaterialTheme.typography.bodySmall, color = tw.dim)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The world, drawn in the Natural Earth projection. Arcs fly from your country to every
 * country your apps are talking to, with light travelling along them; pinch to zoom, tap a
 * country to see who is there.
 */
@Composable
private fun WorldCanvas(world: World, places: List<Place>, home: String, selected: String?, modifier: Modifier, onTap: (String?) -> Unit) {
    val tw = LocalTw.current
    val density = LocalDensity.current
    var scale by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    val t = rememberInfiniteTransition(label = "map")
    val flow by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "flow")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "pulse")
    // Projected outlines, built once per size.
    var cache by remember { mutableStateOf<Pair<Float, List<Pair<String, Path>>>?>(null) }
    val maxBytes = places.maxOfOrNull { it.bytes }?.coerceAtLeast(1) ?: 1
    val byCc = places.associateBy { it.cc }
    val tmp = remember { FloatArray(2) }

    fun toScreen(lon: Float, lat: Float, w: Float): Offset {
        World.project(lon, lat, tmp)
        val h = w * (World.BOTTOM - World.TOP) / (2 * World.HALF_W)
        return Offset((tmp[0] + World.HALF_W) / (2 * World.HALF_W) * w, (tmp[1] - World.TOP) / (World.BOTTOM - World.TOP) * h)
    }

    Canvas(
        modifier
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val ns = (scale * zoom).coerceIn(1f, 6f)
                    // keep the point under the fingers still while zooming
                    off = (off - centroid) * (ns / scale) + centroid + pan
                    scale = ns
                    val maxX = size.width * (scale - 1); val maxY = size.height * (scale - 1)
                    off = Offset(off.x.coerceIn(-maxX, 0f), off.y.coerceIn(-maxY, 0f))
                }
            }
            .pointerInput(places, scale, off) {
                detectTapGestures(
                    onDoubleTap = { scale = 1f; off = Offset.Zero },
                    onTap = { p ->
                        val w = size.width.toFloat()
                        val hit = places.minByOrNull { pl ->
                            val s = world[pl.cc] ?: return@minByOrNull Float.MAX_VALUE
                            val o = toScreen(s.lon, s.lat, w) * scale + off
                            hypot(o.x - p.x, o.y - p.y)
                        }
                        val ok = hit?.let { pl ->
                            val s = world[pl.cc]!!
                            val o = toScreen(s.lon, s.lat, w) * scale + off
                            hypot(o.x - p.x, o.y - p.y) < with(density) { 28.dp.toPx() }
                        } == true
                        onTap(if (ok) hit!!.cc else null)
                    },
                )
            }
            .testTag("world_map"),
    ) {
        val w = size.width
        val paths = cache?.takeIf { it.first == w }?.second ?: world.countries.filter { it.cc != "AQ" }.map { c ->
            val p = Path()
            for (r in c.rings) {
                for (i in 0 until r.size / 2) {
                    val o = toScreen(r[i * 2], r[i * 2 + 1], w)
                    if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y)
                }
                p.close()
            }
            c.cc to p
        }.also { cache = w to it }

        val px = 1f / scale
        val u = density.density / scale   // one dp, kept the same size on screen when zoomed
        withTransform({ translate(off.x, off.y); scale(scale, scale, Offset.Zero) }) {
            // graticule
            for (lon in -150..150 step 30) {
                val a = toScreen(lon.toFloat(), 75f, w); val b = toScreen(lon.toFloat(), -58f, w)
                drawLine(tw.border.copy(alpha = 0.5f), a, b, 1f * px)
            }
            for (lat in listOf(-30, 0, 30, 60)) {
                val pth = Path()
                for (lon in -180..180 step 10) { val o = toScreen(lon.toFloat(), lat.toFloat(), w); if (lon == -180) pth.moveTo(o.x, o.y) else pth.lineTo(o.x, o.y) }
                drawPath(pth, tw.border.copy(alpha = if (lat == 0) 0.9f else 0.5f), style = Stroke(1f * px))
            }
            // countries
            val land = if (tw.dark) Color(0xFF1A2540) else Color(0xFFDDE5F2)
            for ((cc, p) in paths) {
                val pl = byCc[cc]
                val fill = when {
                    cc == selected -> tw.accent.copy(alpha = 0.65f)
                    pl != null -> tw.accent.copy(alpha = 0.18f + 0.42f * (ln(1.0 + pl.bytes).toFloat() / ln(1.0 + maxBytes).toFloat()))
                    cc == home -> tw.good.copy(alpha = 0.22f)
                    else -> land
                }
                drawPath(p, fill)
                drawPath(p, if (tw.dark) Color(0xFF2A3A5E) else Color(0xFFB8C6DD), style = Stroke(0.6f * u))
            }
            // arcs from home
            val hs = world[home]
            val ho = hs?.let { toScreen(it.lon, it.lat, w) }
            if (ho != null) {
                places.forEachIndexed { i, pl ->
                    if (pl.cc == home) return@forEachIndexed
                    val s = world[pl.cc] ?: return@forEachIndexed
                    val to = toScreen(s.lon, s.lat, w)
                    val d = hypot(to.x - ho.x, to.y - ho.y)
                    val ctrl = Offset((ho.x + to.x) / 2, (ho.y + to.y) / 2 - d * 0.35f)
                    val arc = Path().apply { moveTo(ho.x, ho.y); quadraticTo(ctrl.x, ctrl.y, to.x, to.y) }
                    val strength = sqrt(pl.bytes.toFloat() / maxBytes).coerceIn(0.15f, 1f)
                    val col = if (pl.cc == selected) Color.White else tw.accent
                    drawPath(arc, col.copy(alpha = 0.12f * strength + 0.06f), style = Stroke(5f * u, cap = StrokeCap.Round))
                    drawPath(arc, Brush.linearGradient(listOf(tw.good.copy(alpha = 0.7f), col.copy(alpha = 0.5f + 0.5f * strength)), ho, to), style = Stroke(1.4f * u, cap = StrokeCap.Round))
                    val dots = if (pl.live > 0) 3 else 1
                    for (k in 0 until dots) {
                        val q = (flow + k / dots.toFloat() + i * 0.137f) % 1f
                        val m = 1 - q
                        val pos = Offset(m * m * ho.x + 2 * m * q * ctrl.x + q * q * to.x, m * m * ho.y + 2 * m * q * ctrl.y + q * q * to.y)
                        drawCircle(col.copy(alpha = 0.35f), 3.5f * u, pos)
                        drawCircle(Color.White.copy(alpha = 0.95f), 1.5f * u, pos)
                    }
                }
                // home
                drawCircle(tw.good.copy(alpha = 0.35f * (1 - pulse)), (4f + 10f * pulse) * u, ho)
                drawCircle(tw.good, 4f * u, ho)
                drawCircle(Color.White, 1.6f * u, ho)
            }
            // markers
            for (pl in places) {
                if (pl.cc == home) continue
                val s = world[pl.cc] ?: continue
                val o = toScreen(s.lon, s.lat, w)
                val r = (2.5f + 5f * sqrt(pl.bytes.toFloat() / maxBytes)) * u
                if (pl.live > 0) drawCircle(tw.accent.copy(alpha = 0.4f * (1 - pulse)), r + 8f * pulse * u, o)
                drawCircle(tw.accent.copy(alpha = 0.25f), r * 1.8f, o)
                drawCircle(if (pl.cc == selected) Color.White else tw.accent, r, o)
            }
        }
    }
}

@Composable
private fun CountryPanel(cc: String, place: Place?, today: Boolean, nav: Nav, onClose: () -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val live by g.monitor.live.collectAsState()
    var apps by remember(cc) { mutableStateOf<List<Pair<Int, Db.Named>>>(emptyList()) }
    var companies by remember(cc) { mutableStateOf<List<Db.Named>>(emptyList()) }
    LaunchedEffect(cc, today) {
        val since = if (today) Days.startOfDay(Days.today()) else System.currentTimeMillis() - 60_000
        withContext(Dispatchers.IO) { apps = g.db.appsIn(cc, since); companies = g.db.companiesIn(cc, since) }
    }
    // Merge in what is open right now.
    val liveHere = live.filter { it.cc == cc && it.appProto != "DNS" }
    val appRows = (apps.map { it.first to it.second.bytes } + liveHere.groupBy { it.uid }.map { (u, l) -> u to l.sumOf { it.total } })
        .groupBy({ it.first }, { it.second }).map { (u, b) -> u to b.sum() }.sortedByDescending { it.second }.take(8)
    val compRows = (companies.map { Triple(it.key, it.conns, it.cat) } + liveHere.groupBy { it.company ?: it.host }.map { (k, l) -> Triple(k, l.size, l.firstOrNull()?.cat) })
        .groupBy { it.first }.map { (k, l) -> Triple(k, l.sumOf { it.second }, l.firstNotNullOfOrNull { it.third }) }.sortedByDescending { it.second }.take(8)

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Glass(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Flags.emoji(cc), style = MaterialTheme.typography.displaySmall)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(Flags.name(cc), style = MaterialTheme.typography.titleLarge, color = tw.text)
                        Text(if (today) "Today" else "Right now", style = MaterialTheme.typography.bodySmall, color = tw.dim)
                    }
                    Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, "Close", tint = tw.dim)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row2 {
                    Stat("Data", Fmt.bytes(max(place?.bytes ?: 0, liveHere.sumOf { it.total })), Modifier.weight(1f), tw.accent)
                    Stat("Connections", "%,d".format(max(place?.conns ?: 0, liveHere.size)), Modifier.weight(1f))
                    Stat("Open now", liveHere.size.toString(), Modifier.weight(1f), tw.good)
                }
            }
        }
        item {
            Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)) {
                SectionLabel("Apps talking to ${Flags.name(cc)}", Modifier.padding(start = 6.dp))
                if (appRows.isEmpty()) Text("None recorded.", color = tw.dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
                appRows.forEach { (uid, bytes) ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { nav.open(Route.App(uid)) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(uid, 34.dp); Spacer(Modifier.width(12.dp))
                        Text(g.apps.get(uid).label, style = MaterialTheme.typography.titleSmall, color = tw.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(Fmt.bytes(bytes), style = MaterialTheme.typography.labelLarge, color = tw.dim)
                    }
                }
            }
        }
        item {
            Glass(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                SectionLabel("Companies there")
                if (compRows.isEmpty()) Text("None recorded.", color = tw.dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                compRows.forEach { (name, n, cat) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        uk.jj.tracewire.intel.Cat.of(cat)?.let { Spacer(Modifier.width(8.dp)); CatTag(it) }
                        Spacer(Modifier.weight(1f))
                        Text("$n×", style = MaterialTheme.typography.labelLarge, color = tw.dim)
                    }
                }
            }
        }
    }
}
