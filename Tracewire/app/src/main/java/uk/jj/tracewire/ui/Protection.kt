// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ScreenLockPortrait
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import uk.jj.tracewire.data.AppInfo
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.data.Dns
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.firewall.AppRule
import uk.jj.tracewire.firewall.Decide
import uk.jj.tracewire.firewall.NewApps
import uk.jj.tracewire.graph
import uk.jj.tracewire.intel.Flags
import uk.jj.tracewire.service.Doh
import uk.jj.tracewire.ui.theme.LocalTw
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------------------------------- art

/**
 * The protection shield. When on, a slow scanning ring circles it and small sparks fly in and
 * glance off its edge. Off, it rests as a quiet outline.
 */
@Composable
fun ShieldArt(on: Boolean, lockdown: Boolean, modifier: Modifier = Modifier) {
    val tw = LocalTw.current
    val t = rememberInfiniteTransition(label = "shield")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "spin")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "p")
    val power by animateFloatAsState(if (on) 1f else 0f, tween(700, easing = FastOutSlowInEasing), label = "power")
    val main = if (lockdown) tw.warn else tw.accent
    val second = if (lockdown) tw.bad else tw.good
    Canvas(modifier) {
        val s = min(size.width, size.height)
        val c = Offset(size.width / 2, size.height / 2)
        val w = s * 0.50f; val h = s * 0.58f
        val top = c.y - h * 0.52f
        val shield = Path().apply {
            moveTo(c.x, top)
            cubicTo(c.x + w * 0.30f, top + h * 0.10f, c.x + w * 0.48f, top + h * 0.10f, c.x + w * 0.50f, top + h * 0.12f)
            cubicTo(c.x + w * 0.52f, top + h * 0.55f, c.x + w * 0.30f, top + h * 0.86f, c.x, top + h)
            cubicTo(c.x - w * 0.30f, top + h * 0.86f, c.x - w * 0.52f, top + h * 0.55f, c.x - w * 0.50f, top + h * 0.12f)
            cubicTo(c.x - w * 0.48f, top + h * 0.10f, c.x - w * 0.30f, top + h * 0.10f, c.x, top)
            close()
        }
        // Glow
        drawCircle(Brush.radialGradient(listOf(main.copy(alpha = 0.30f * power), Color.Transparent), c, s * 0.5f), s * 0.5f, c)
        // Scanning ring
        val r = s * 0.44f
        drawCircle(tw.border, r, c, style = Stroke(1.2f * density))
        if (power > 0.01f) rotate(spin, c) {
            drawArc(
                Brush.sweepGradient(listOf(Color.Transparent, main.copy(alpha = 0.9f * power), Color.Transparent), c),
                0f, 110f, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(2.6f * density, cap = StrokeCap.Round),
            )
        }
        // Sparks glancing off the shield
        if (power > 0.01f) for (i in 0 until 6) {
            val ph = (p + i / 6f) % 1f
            val ang = (i * 61f + 17f) * (PI / 180).toFloat()
            val inward = if (ph < 0.6f) ph / 0.6f else 1f - (ph - 0.6f) / 0.4f
            val dist = s * (0.50f - 0.14f * inward)
            val a = ang + (if (ph >= 0.6f) (ph - 0.6f) * 1.2f else 0f)
            val pt = Offset(c.x + cos(a) * dist, c.y + sin(a) * dist)
            val alpha = (if (ph < 0.6f) ph / 0.6f else 1f - (ph - 0.6f) / 0.4f) * power
            drawCircle(second.copy(alpha = 0.85f * alpha), 2.4f * density, pt)
        }
        // Shield body
        drawPath(shield, Brush.verticalGradient(listOf(main.copy(alpha = 0.10f + 0.28f * power), second.copy(alpha = 0.05f + 0.22f * power)), top, top + h))
        drawPath(shield, if (power > 0.5f) main else tw.faint, style = Stroke(2.2f * density, join = StrokeJoin.Round))
        // Mark: a tick when on, a padlock in Lockdown, a dash when off
        val mk = tw.text.copy(alpha = 0.35f + 0.65f * power)
        val mc = Offset(c.x, top + h * 0.48f)
        if (lockdown && on) {
            val bw = w * 0.34f; val bh = h * 0.22f
            drawRoundRect(mk, Offset(mc.x - bw / 2, mc.y - bh * 0.15f), Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(3 * density))
            drawArc(mk, 180f, 180f, false, Offset(mc.x - bw * 0.32f, mc.y - bh * 0.85f), Size(bw * 0.64f, bh * 1.3f), style = Stroke(2.2f * density))
        } else if (on) {
            val tick = Path().apply {
                moveTo(mc.x - w * 0.17f, mc.y)
                lineTo(mc.x - w * 0.04f, mc.y + h * 0.12f)
                lineTo(mc.x + w * 0.19f, mc.y - h * 0.12f)
            }
            drawPath(tick, mk, style = Stroke(3.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawLine(mk, Offset(mc.x - w * 0.14f, mc.y), Offset(mc.x + w * 0.14f, mc.y), 3f * density, StrokeCap.Round)
        }
    }
}

// ---------------------------------------------------------------------------------------- data

/** Connections blocked since midnight: saved history plus anything not yet saved. */
@Composable
fun rememberBlockedToday(): List<FlowRow> {
    val g = LocalContext.current.graph
    val ver by g.monitor.historyVersion.collectAsState()
    val recent by g.monitor.recent.collectAsState()
    var saved by remember { mutableStateOf<List<FlowRow>>(emptyList()) }
    LaunchedEffect(ver / 3) {
        saved = withContext(Dispatchers.IO) { try { g.db.blocked(Days.startOfDay(Days.today()), 2000) } catch (_: Exception) { emptyList() } }
    }
    val since = remember { Days.startOfDay(Days.today()) }
    return remember(saved, recent) {
        val byId = LinkedHashMap<Long, FlowRow>()
        for (r in recent) if (r.state == FlowRecord.ST_BLOCKED && r.start >= since) byId[r.id] = r
        for (r in saved) byId.putIfAbsent(r.id, r)
        byId.values.sortedByDescending { it.start }
    }
}

private fun FlowRow.blockedAsTracker() = error?.endsWith(" blocked") == true && category?.tracker == true

// ---------------------------------------------------------------------------------------- Home card

@Composable
fun ProtectionCard(nav: Nav) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val rules by g.firewall.rules.collectAsState()
    val s by g.settings.state.collectAsState()
    val blocked = rememberBlockedToday()
    val on = rules.blockTrackers || rules.lockdown || rules.apps.values.any { it.restricted } || rules.sites.isNotEmpty() || rules.countries.isNotEmpty()
    val n by animateIntAsState(blocked.size, tween(700), label = "n")
    Glass(Modifier.fillMaxWidth().testTag("protection_card"), padding = PaddingValues(16.dp), onClick = { nav.open(Route.Protection) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShieldArt(on, rules.lockdown, Modifier.size(70.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (rules.lockdown) "Lockdown is on" else "Protection", style = MaterialTheme.typography.titleMedium, color = tw.text)
                Spacer(Modifier.height(2.dp))
                val parts = buildList {
                    if (rules.lockdown) add("${rules.apps.values.count { it.lockdownOk }} apps allowed")
                    add(if (rules.blockTrackers) "Ads & trackers blocked" else "Ad blocker off")
                    add(if (s.dns == Dns.OFF) "Normal DNS" else "Encrypted DNS")
                }
                Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = tw.dim, maxLines = 2)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text("%,d".format(n), style = MaterialTheme.typography.headlineSmall, color = if (n > 0) tw.bad else tw.text)
                Text("blocked today", style = MaterialTheme.typography.bodySmall, color = tw.faint)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------- Protection page

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProtectionScreen(nav: Nav, onBack: () -> Unit) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val fw = g.firewall
    val rules by fw.rules.collectAsState()
    val s by g.settings.state.collectAsState()
    val status by g.monitor.status.collectAsState()
    val blocked = rememberBlockedToday()
    var pickLockdown by remember { mutableStateOf(false) }
    var pickCountry by remember { mutableStateOf(false) }
    val on = rules.blockTrackers || rules.lockdown || rules.apps.values.any { it.restricted } || rules.sites.isNotEmpty() || rules.countries.isNotEmpty()

    Column(Modifier.fillMaxSize()) {
        TopBar("Protection", onBack = onBack)
        LazyColumn(Modifier.weight(1f).testTag("protection_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Glass(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
                    ShieldArt(on, rules.lockdown, Modifier.fillMaxWidth().height(170.dp))
                    val n by animateIntAsState(blocked.size, tween(900), label = "n")
                    Text("%,d".format(n), style = MaterialTheme.typography.displaySmall, color = tw.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Text("connections blocked today", style = MaterialTheme.typography.bodyMedium, color = tw.dim, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    val trackers = blocked.count { it.blockedAsTracker() }
                    if (blocked.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("$trackers ads and trackers · ${blocked.size - trackers} by your rules", style = MaterialTheme.typography.bodySmall,
                            color = tw.faint, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                    if (status.phase != uk.jj.tracewire.service.Monitor.Phase.RUNNING) {
                        Spacer(Modifier.height(12.dp))
                        Text("Protection works while Tracewire is watching. Start it on Home.", style = MaterialTheme.typography.bodySmall,
                            color = tw.warn, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            // Ad & tracker blocker
            item {
                Glass(Modifier.fillMaxWidth()) {
                    BigSwitch(Icons.Rounded.Shield, "Block ads and trackers", rules.blockTrackers, tw.accent, "switch_trackers") { fw.setBlockTrackers(it) }
                    Spacer(Modifier.height(8.dp))
                    Text("Stops every app reaching the advertising and analytics companies on Tracewire's list. If an app stops working properly, let it through from its page.",
                        style = MaterialTheme.typography.bodySmall, color = tw.dim)
                    val exceptions = rules.apps.values.filter { it.trackersOk }
                    AnimatedVisibility(rules.blockTrackers && exceptions.isNotEmpty()) {
                        Column {
                            Spacer(Modifier.height(12.dp))
                            Text("Let through for", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                exceptions.forEach { a -> AppChip(a.uid) { nav.open(Route.App(a.uid)) } }
                            }
                        }
                    }
                }
            }
            // Lockdown
            item {
                Glass(Modifier.fillMaxWidth()) {
                    BigSwitch(Icons.Rounded.Lock, "Lockdown", rules.lockdown, tw.warn, "switch_lockdown") { fw.setLockdown(it) }
                    Spacer(Modifier.height(8.dp))
                    Text("Only the apps you choose can go online. Every other app is cut off, on Wi-Fi and mobile data. Android's own services keep working.",
                        style = MaterialTheme.typography.bodySmall, color = tw.dim)
                    Spacer(Modifier.height(12.dp))
                    val allowed = rules.apps.values.filter { it.lockdownOk }
                    if (allowed.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            allowed.forEach { a -> AppChip(a.uid) { nav.open(Route.App(a.uid)) } }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    ActionButton(if (allowed.isEmpty()) "Choose the apps that stay online" else "Change apps", Icons.Rounded.Add, tw.warn, Modifier.testTag("choose_lockdown")) { pickLockdown = true }
                }
            }
            // New apps
            item {
                Glass(Modifier.fillMaxWidth()) {
                    SectionLabel("Newly installed apps")
                    Spacer(Modifier.height(6.dp))
                    Choice("Allow, and tell me", "A notification when a new app first goes online, with a Block button", rules.newApps == NewApps.ALLOW_TELL) { fw.setNewApps(NewApps.ALLOW_TELL) }
                    Choice("Block until I allow", "New apps stay offline until you tap Allow on the notification", rules.newApps == NewApps.BLOCK_ASK) { fw.setNewApps(NewApps.BLOCK_ASK) }
                    Choice("Allow quietly", "No notification", rules.newApps == NewApps.ALLOW_SILENT) { fw.setNewApps(NewApps.ALLOW_SILENT) }
                }
            }
            // Encrypted DNS
            item { DnsCard(s.dns) { g.settings.setDns(it) } }
            // Blocked sites
            item { SitesRulesCard(nav) }
            // Countries
            item {
                Glass(Modifier.fillMaxWidth()) {
                    SectionLabel("Blocked countries")
                    Spacer(Modifier.height(6.dp))
                    Text("No app can use a server in these countries. Worldwide networks can place a server's registered country far from where it really is.",
                        style = MaterialTheme.typography.bodySmall, color = tw.dim)
                    Spacer(Modifier.height(10.dp))
                    if (rules.countries.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rules.countries.sortedBy { Flags.name(it) }.forEach { cc ->
                                RemovableChip("${Flags.emoji(cc)}  ${Flags.name(cc)}") { fw.setCountry(cc, false) }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    ActionButton("Block a country", Icons.Rounded.Public, tw.bad) { pickCountry = true }
                }
            }
            // Most blocked
            if (blocked.isNotEmpty()) item {
                Glass(Modifier.fillMaxWidth()) {
                    SectionLabel("Most blocked today")
                    Spacer(Modifier.height(4.dp))
                    blocked.groupBy { it.uid }.entries.sortedByDescending { it.value.size }.take(8).forEach { (uid, list) ->
                        val top = list.groupingBy { it.error }.eachCount().maxByOrNull { it.value }?.key
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { nav.open(Route.App(uid)) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(uid, 36.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(g.apps.get(uid).label, style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (top != null) Text(top, style = MaterialTheme.typography.bodySmall, color = tw.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("%,d".format(list.size), style = MaterialTheme.typography.labelLarge, color = tw.bad)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    ActionButton("See every blocked connection", Icons.Rounded.Block, tw.accent) { nav.liveFilter.value = LiveFilter.BLOCKED; nav.tab(Tab.LIVE) }
                }
            }
            item {
                Text("All blocking happens on your phone. Nothing about what's blocked is sent anywhere.",
                    style = MaterialTheme.typography.bodySmall, color = tw.faint, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(8.dp))
            }
        }
    }
    if (pickLockdown) AppPicker("Apps that stay online in Lockdown", rules.apps.values.filter { it.lockdownOk }.map { it.uid }.toSet(), { pickLockdown = false }) { chosen ->
        val before = rules.apps.values.filter { it.lockdownOk }.map { it.uid }.toSet()
        (before - chosen).forEach { uid -> fw.update(uid) { it.copy(lockdownOk = false) } }
        (chosen - before).forEach { uid -> fw.update(uid) { it.copy(lockdownOk = true) } }
    }
    if (pickCountry) CountryPicker(rules.countries, { pickCountry = false }) { cc ->
        fw.setCountry(cc, true)
        Toast.makeText(ctx, "Servers in ${Flags.name(cc)} are now blocked", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun DnsCard(current: Dns, onPick: (Dns) -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val flow = g.dohHealth
    var health by remember { mutableStateOf<Doh.Health?>(null) }
    LaunchedEffect(flow) { flow?.collect { health = it } }
    Glass(Modifier.fillMaxWidth().testTag("dns_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(tw.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Dns, null, tint = tw.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Encrypted DNS", style = MaterialTheme.typography.titleMedium, color = tw.text)
                val h = health
                val line = when {
                    current == Dns.OFF -> "Off"
                    h == null || h.state == Doh.State.IDLE -> "Starts when watching starts"
                    h.state == Doh.State.WORKING -> "Working · %,d lookups encrypted".format(h.ok) + (if (h.lastMs > 0) " · ${h.lastMs} ms" else "")
                    h.state == Doh.State.FALLING_BACK -> "Couldn't reach ${current.label} just now, so normal DNS is being used"
                    else -> current.label
                }
                val good = current != Dns.OFF && h?.state == Doh.State.WORKING
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (current != Dns.OFF) { PulseDot(if (good) tw.good else tw.warn, 3.dp, live = good); Spacer(Modifier.width(4.dp)) }
                    Text(line, style = MaterialTheme.typography.bodySmall, color = if (current == Dns.OFF) tw.faint else tw.dim)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Every time an app looks up a website's address, the request is encrypted so your mobile network or Wi-Fi can't read it or change it. If the service can't be reached, your normal DNS is used so nothing stops working.",
            style = MaterialTheme.typography.bodySmall, color = tw.dim)
        Spacer(Modifier.height(8.dp))
        Dns.entries.forEach { d -> Choice(d.label + if (d == Dns.QUAD9) " (recommended)" else "", d.about, d == current) { onPick(d) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SitesRulesCard(nav: Nav) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val rules by g.firewall.rules.collectAsState()
    var text by remember { mutableStateOf("") }
    fun add() {
        val d = cleanDomain(text) ?: run { Toast.makeText(ctx, "Type a site such as example.com", Toast.LENGTH_SHORT).show(); return }
        g.firewall.setSite(d, -1, true); text = ""
    }
    Glass(Modifier.fillMaxWidth().testTag("sites_card")) {
        SectionLabel("Blocked sites")
        Spacer(Modifier.height(6.dp))
        Text("Blocking a site also blocks everything under it: example.com covers ads.example.com.", style = MaterialTheme.typography.bodySmall, color = tw.dim)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(CircleShape).background(tw.card).border(1.dp, tw.border, CircleShape).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) Text("Block a site for every app", style = MaterialTheme.typography.bodyMedium, color = tw.faint)
                BasicTextField(text, { text = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = tw.text),
                    cursorBrush = SolidColor(tw.accent), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }), modifier = Modifier.fillMaxWidth().testTag("site_input"))
            }
            Box(Modifier.size(36.dp).clip(CircleShape).background(tw.accent).clickable { add() }.testTag("site_add"), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, "Add", tint = tw.onAccent, modifier = Modifier.size(20.dp))
            }
        }
        if (rules.sites.isNotEmpty()) Spacer(Modifier.height(8.dp))
        rules.sites.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(30.dp).clip(CircleShape).background((if (r.block) tw.bad else tw.good).copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                    Icon(if (r.block) Icons.Rounded.Block else Icons.Rounded.Check, null, tint = if (r.block) tw.bad else tw.good, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).clickable(enabled = r.uid >= 0) { nav.open(Route.App(r.uid)) }) {
                    Text(r.domain, style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((if (r.block) "Blocked" else "Always allowed") + " · " + (if (r.uid < 0) "every app" else g.apps.get(r.uid).label),
                        style = MaterialTheme.typography.bodySmall, color = tw.dim)
                }
                Icon(Icons.Rounded.Close, "Remove", tint = tw.faint, modifier = Modifier.size(32.dp).clip(CircleShape).clickable { g.firewall.removeSite(r.domain, r.uid) }.padding(6.dp))
            }
        }
    }
}

/** A domain typed by hand, tidied: no scheme, path or port. Null if it doesn't look like one. */
fun cleanDomain(raw: String): String? {
    var d = raw.trim().lowercase().substringAfter("://").substringBefore('/').substringBefore(':').trimEnd('.')
    if (d.startsWith("*.")) d = d.drop(2)
    return d.takeIf { it.contains('.') && it.all { ch -> ch.isLetterOrDigit() || ch == '.' || ch == '-' } && !it.startsWith('.') }
}

/** The part of a name a person would call "the site": ads.tracker.example.co.uk → example.co.uk. */
fun siteOf(host: String): String {
    val parts = host.lowercase().trimEnd('.').split('.')
    if (parts.size <= 2) return host
    val two = parts.takeLast(2).joinToString(".")
    val shortSecond = parts[parts.size - 2] in setOf("co", "com", "org", "net", "ac", "gov", "edu", "ltd", "plc", "me", "ne", "or")
    return if (shortSecond && parts.last().length == 2) parts.takeLast(3).joinToString(".") else two
}

// ---------------------------------------------------------------------------------------- an app's firewall

@Composable
fun AppFirewallCard(uid: Int) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val fw = g.firewall
    val rules by fw.rules.collectAsState()
    val a = rules.app(uid)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(a.until) { while (a.until > System.currentTimeMillis()) { now = System.currentTimeMillis(); delay(1000) }; now = System.currentTimeMillis() }
    val temp = a.until > now
    val status = when {
        temp -> "Everything allowed for ${Fmt.duration(a.until - now)} more"
        rules.lockdown && !a.lockdownOk && uid >= 10_000 -> "Offline: Lockdown is on"
        a.blocksAll -> "Blocked completely"
        a.restricted -> "Some connections blocked"
        else -> "Everything allowed"
    }
    val statusColor = when { temp -> tw.accent; a.blocksAll || (rules.lockdown && !a.lockdownOk && uid >= 10_000) -> tw.bad; a.restricted -> tw.warn; else -> tw.good }
    Glass(Modifier.fillMaxWidth().testTag("app_firewall")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Firewall", style = MaterialTheme.typography.titleMedium, color = tw.text, modifier = Modifier.weight(1f))
            Pill(status, statusColor)
        }
        Spacer(Modifier.height(4.dp))
        Text("Tap to switch each one off or on.", style = MaterialTheme.typography.bodySmall, color = tw.dim)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RuleTile(Icons.Rounded.Wifi, "Wi-Fi", a.wifi, Modifier.weight(1f)) { fw.update(uid) { r -> r.copy(wifi = !r.wifi) } }
            RuleTile(Icons.Rounded.SignalCellularAlt, "Mobile", a.mobile, Modifier.weight(1f)) { fw.update(uid) { r -> r.copy(mobile = !r.mobile) } }
            RuleTile(Icons.Rounded.TravelExplore, "Roaming", a.roaming, Modifier.weight(1f)) { fw.update(uid) { r -> r.copy(roaming = !r.roaming) } }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RuleTile(Icons.Rounded.ScreenLockPortrait, "Screen off", a.screenOff, Modifier.weight(1f)) { fw.update(uid) { r -> r.copy(screenOff = !r.screenOff) } }
            RuleTile(Icons.Rounded.Layers, "Not on screen", a.background, Modifier.weight(1f)) { fw.update(uid) { r -> r.copy(background = !r.background) } }
            Box(Modifier.weight(1f))
        }
        if (!a.background && !g.usage.granted()) {
            Spacer(Modifier.height(8.dp))
            Text("\"Not on screen\" needs Usage access to know which app you're using. Allow it from Data use.", style = MaterialTheme.typography.bodySmall, color = tw.warn)
        }
        if (uid in 0 until 10_000) {
            Spacer(Modifier.height(8.dp))
            Text("This is part of Android. Blocking it can stop things like the clock, updates or calls over Wi-Fi from working.", style = MaterialTheme.typography.bodySmall, color = tw.warn)
        }
        Spacer(Modifier.height(10.dp))
        if (rules.blockTrackers) SmallSwitch("Let ads and trackers through", "For apps that stop working with the blocker on", a.trackersOk) { v -> fw.update(uid) { it.copy(trackersOk = v) } }
        SmallSwitch("Stays online in Lockdown", if (rules.lockdown) "Lockdown is on now" else "For when you turn Lockdown on", a.lockdownOk) { v -> fw.update(uid) { it.copy(lockdownOk = v) } }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (a.blocksAll) ActionButton("Allow all", Icons.Rounded.LockOpen, tw.good, Modifier.weight(1f)) { fw.update(uid) { it.copy(wifi = true, mobile = true, approved = true) } }
            else ActionButton("Block all", Icons.Rounded.Block, tw.bad, Modifier.weight(1f).testTag("block_all")) { fw.blockAll(uid) }
            if (temp) ActionButton("End now", Icons.Rounded.Timer, tw.accent, Modifier.weight(1f)) { fw.update(uid) { it.copy(until = 0) } }
            else ActionButton("Allow 15 min", Icons.Rounded.Timer, tw.accent, Modifier.weight(1f).testTag("allow15")) { fw.allowFor(uid, 15) }
        }
        val own = rules.sites.filter { it.uid == uid }
        if (own.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("Sites blocked for this app", style = MaterialTheme.typography.labelMedium, color = tw.faint)
            own.forEach { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(r.domain, style = MaterialTheme.typography.bodyMedium, color = tw.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.Close, "Remove", tint = tw.faint, modifier = Modifier.size(30.dp).clip(CircleShape).clickable { fw.removeSite(r.domain, r.uid) }.padding(6.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------- a connection's controls

@Composable
fun ConnControls(f: FlowRow, nav: Nav) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val fw = g.firewall
    val rules by fw.rules.collectAsState()
    val app = g.apps.get(f.uid).label
    val blocked = f.state == FlowRecord.ST_BLOCKED
    val site = f.domain?.let { Decide.site(rules.sites, it, f.uid) }
    fun done(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    Glass(Modifier.fillMaxWidth().testTag("conn_controls")) {
        if (blocked) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tw.bad.copy(alpha = 0.10f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, null, tint = tw.bad, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Blocked by Tracewire", style = MaterialTheme.typography.titleSmall, color = tw.text)
                    Text(f.error ?: "By your rules", style = MaterialTheme.typography.bodySmall, color = tw.dim)
                }
            }
            Spacer(Modifier.height(10.dp))
            val e = f.error.orEmpty()
            when {
                site != null && site.block -> ActionButton("Unblock ${site.domain}", Icons.Rounded.LockOpen, tw.good) { fw.removeSite(site.domain, site.uid); done("${site.domain} unblocked") }
                f.blockedAsTracker() -> ActionButton("Let $app use trackers", Icons.Rounded.LockOpen, tw.good) { fw.update(f.uid) { it.copy(trackersOk = true) }; done("Trackers allowed for $app") }
                e.startsWith("Servers in ") && f.cc != null && f.cc in rules.countries -> ActionButton("Unblock ${Flags.name(f.cc)}", Icons.Rounded.LockOpen, tw.good) { fw.setCountry(f.cc!!, false); done("${Flags.name(f.cc)} unblocked") }
                e == Decide.WAITING -> ActionButton("Allow $app", Icons.Rounded.LockOpen, tw.good) { fw.approve(f.uid); done("$app allowed") }
                e.startsWith("Lockdown") -> ActionButton("Keep $app online in Lockdown", Icons.Rounded.LockOpen, tw.good) { fw.update(f.uid) { it.copy(lockdownOk = true) }; done("$app stays online in Lockdown") }
                else -> ActionButton("Open $app's firewall", Icons.Rounded.Shield, tw.accent) { nav.open(Route.App(f.uid)) }
            }
            if (f.domain != null && (site == null || !site.block) && rules.blockTrackers && f.blockedAsTracker()) {
                Spacer(Modifier.height(8.dp))
                ActionButton("Always allow ${f.domain}", Icons.Rounded.Check, tw.accent) { fw.setSite(f.domain, -1, false); done("${f.domain} always allowed") }
            }
        } else {
            SectionLabel("Block")
            Spacer(Modifier.height(8.dp))
            val host = f.domain
            if (host != null) {
                val base = siteOf(host)
                ActionButton("Block $base for $app", Icons.Rounded.Block, tw.bad, Modifier.testTag("block_site_app")) { fw.setSite(base, f.uid, true); done("$base blocked for $app") }
                Spacer(Modifier.height(8.dp))
                ActionButton("Block $base for every app", Icons.Rounded.Block, tw.bad) { fw.setSite(base, -1, true); done("$base blocked for every app") }
                Spacer(Modifier.height(8.dp))
            }
            f.cc?.let { cc ->
                ActionButton("Block every server in ${Flags.name(cc)}", Icons.Rounded.Public, tw.bad) { fw.setCountry(cc, true); done("Servers in ${Flags.name(cc)} blocked") }
                Spacer(Modifier.height(8.dp))
            }
            ActionButton("Block $app completely", Icons.Rounded.Lock, tw.bad) { fw.blockAll(f.uid); done("$app blocked") }
            if (host == null) {
                Spacer(Modifier.height(8.dp))
                Text("The server's name isn't known, so only the whole app or country can be blocked.", style = MaterialTheme.typography.bodySmall, color = tw.faint)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------- pickers

@Composable
private fun AppPicker(title: String, initial: Set<Int>, onDismiss: () -> Unit, onSave: (Set<Int>) -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    var apps by remember { mutableStateOf<List<AppInfo>?>(null) }
    var chosen by remember { mutableStateOf(initial) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { g.apps.choosable(g.db.knownApps().keys) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                SearchField(q, { q = it }, hint = "Search apps")
                Spacer(Modifier.height(8.dp))
                val list = apps?.filter { q.isBlank() || it.label.contains(q.trim(), ignoreCase = true) }
                if (list == null) Text("Loading…", color = tw.dim, modifier = Modifier.padding(16.dp))
                else LazyColumn(Modifier.heightIn(max = 380.dp).testTag("app_picker")) {
                    items(list, key = { it.uid }) { a ->
                        val on = a.uid in chosen
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { chosen = if (on) chosen - a.uid else chosen + a.uid }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(a.uid, 34.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(a.label, style = MaterialTheme.typography.bodyMedium, color = tw.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Checkbox(on, { chosen = if (on) chosen - a.uid else chosen + a.uid }, colors = CheckboxDefaults.colors(checkedColor = tw.accent, checkmarkColor = tw.onAccent))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(chosen); onDismiss() }) { Text("Save (${chosen.size})", color = tw.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        containerColor = tw.cardHi,
    )
}

@Composable
private fun CountryPicker(already: Set<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    var q by remember { mutableStateOf("") }
    var seen by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { seen = withContext(Dispatchers.IO) { g.db.countries(System.currentTimeMillis() - 30 * 86_400_000L).mapNotNull { it.cc } } }
    val all = remember { java.util.Locale.getISOCountries().toList() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Block a country") },
        text = {
            Column {
                SearchField(q, { q = it }, hint = "Search countries")
                Spacer(Modifier.height(8.dp))
                val ordered = (seen + all.sortedBy { Flags.name(it) }).distinct().filter { it !in already }
                    .filter { q.isBlank() || Flags.name(it).contains(q.trim(), ignoreCase = true) }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    if (q.isBlank() && seen.isNotEmpty()) item { Text("Used by your apps lately", style = MaterialTheme.typography.labelMedium, color = tw.faint, modifier = Modifier.padding(vertical = 4.dp)) }
                    items(ordered, key = { it }) { cc ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(cc); onDismiss() }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(Flags.emoji(cc), fontSize = 20.sp)
                            Spacer(Modifier.width(12.dp))
                            Text(Flags.name(cc), style = MaterialTheme.typography.bodyMedium, color = tw.text, modifier = Modifier.weight(1f))
                            if (cc in seen) Text("seen", style = MaterialTheme.typography.bodySmall, color = tw.faint)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        containerColor = tw.cardHi,
    )
}

// ---------------------------------------------------------------------------------------- small parts

@Composable
private fun BigSwitch(icon: ImageVector, title: String, value: Boolean, color: Color, tag: String, onChange: (Boolean) -> Unit) {
    val tw = LocalTw.current
    val bg by animateColorAsState(if (value) color.copy(alpha = 0.18f) else tw.border, tween(300), label = "bg")
    val fg by animateColorAsState(if (value) color else tw.faint, tween(300), label = "fg")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onChange(!value) }.testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) { Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = tw.text)
            Text(if (value) "On" else "Off", style = MaterialTheme.typography.bodySmall, color = fg)
        }
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedThumbColor = tw.onAccent, checkedTrackColor = color, uncheckedTrackColor = tw.card, uncheckedBorderColor = tw.border))
    }
}

@Composable
private fun SmallSwitch(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val tw = LocalTw.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(!value) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = tw.text)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = tw.dim)
        }
        Spacer(Modifier.width(12.dp))
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedThumbColor = tw.onAccent, checkedTrackColor = tw.accent, uncheckedTrackColor = tw.card, uncheckedBorderColor = tw.border))
    }
}

/** A radio-style choice row. */
@Composable
private fun Choice(title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    val tw = LocalTw.current
    val ring by animateColorAsState(if (selected) tw.accent else tw.faint, tween(220), label = "ring")
    val dot by animateFloatAsState(if (selected) 1f else 0f, tween(220), label = "dot")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(22.dp)) {
            drawCircle(ring, size.minDimension / 2 - 1.5f * density, style = Stroke(2f * density))
            if (dot > 0f) drawCircle(ring, (size.minDimension / 2 - 5.5f * density) * dot)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = tw.text)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = tw.dim)
        }
    }
}

/** One firewall switch as a tile: lit when allowed, crossed out in red when blocked. */
@Composable
private fun RuleTile(icon: ImageVector, label: String, allowed: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tw = LocalTw.current
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val col by animateColorAsState(if (allowed) tw.good else tw.bad, tween(260), label = "col")
    val cross by animateFloatAsState(if (allowed) 0f else 1f, tween(320, easing = FastOutSlowInEasing), label = "cross")
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(shape).background(col.copy(alpha = 0.10f)).border(1.dp, col.copy(alpha = 0.35f), shape)
            .clickable { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onClick() }
            .padding(vertical = 12.dp).testTag("rule_$label"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = col, modifier = Modifier.size(22.dp))
            if (cross > 0f) Canvas(Modifier.size(26.dp)) {
                drawLine(col, Offset(size.width * 0.12f, size.height * 0.12f),
                    Offset(size.width * (0.12f + 0.76f * cross), size.height * (0.12f + 0.76f * cross)), 2.4f * density, StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tw.text, maxLines = 1)
        Text(if (allowed) "Allowed" else "Blocked", style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = col)
    }
}

@Composable
fun ActionButton(text: String, icon: ImageVector, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.12f)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AppChip(uid: Int, onClick: () -> Unit) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    Row(Modifier.clip(CircleShape).background(tw.card).border(1.dp, tw.border, CircleShape).clickable(onClick = onClick).padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        AppIcon(uid, 24.dp)
        Spacer(Modifier.width(6.dp))
        Text(g.apps.get(uid).label, style = MaterialTheme.typography.labelMedium, color = tw.text, maxLines = 1)
    }
}

@Composable
private fun RemovableChip(text: String, onRemove: () -> Unit) {
    val tw = LocalTw.current
    Row(Modifier.clip(CircleShape).background(tw.bad.copy(alpha = 0.12f)).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = tw.text)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Rounded.Close, "Remove", tint = tw.dim, modifier = Modifier.size(24.dp).clip(CircleShape).clickable(onClick = onRemove).padding(4.dp))
    }
}
