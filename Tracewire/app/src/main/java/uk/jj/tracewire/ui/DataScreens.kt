// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uk.jj.tracewire.data.AndroidUsage
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.data.Plan
import uk.jj.tracewire.data.PlanMath
import uk.jj.tracewire.graph
import uk.jj.tracewire.ui.theme.LocalTw
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

private fun ordinal(n: Int) = n.toString() + when { n % 100 in 11..13 -> "th"; n % 10 == 1 -> "st"; n % 10 == 2 -> "nd"; n % 10 == 3 -> "rd"; else -> "th" }

// ===================================================================== data plan

/** A ring that fills to what has been used, with a tick where the current pace will finish. */
@Composable
fun PlanGauge(f: PlanMath.Forecast, modifier: Modifier = Modifier) {
    val tw = LocalTw.current
    val a = remember { Animatable(0f) }
    val target = f.fraction.toFloat().coerceIn(0f, 1f)
    LaunchedEffect(target) { a.animateTo(target, tween(1200, easing = FastOutSlowInEasing)) }
    val col = when (f.status) {
        PlanMath.Status.FINE -> tw.accent; PlanMath.Status.WATCH -> tw.warn; else -> tw.bad
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val st = 12.dp.toPx()
            val tl = Offset(st / 2, st / 2); val sz = Size(size.width - st, size.height - st)
            drawArc(tw.border, 135f, 270f, false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
            drawArc(Brush.sweepGradient(listOf(col.copy(alpha = 0.55f), col, col.copy(alpha = 0.55f))), 135f, 270f * a.value, false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
            // where the current pace ends up
            if (f.allowance > 0) {
                val p = (f.projected.toFloat() / f.allowance).coerceIn(0f, 1.02f)
                rotate(135f + 270f * p, center) {
                    drawLine(tw.text, Offset(size.width - st * 1.6f, center.y), Offset(size.width + st * 0.1f, center.y), 3.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            TickingBytes(f.used, MaterialTheme.typography.headlineMedium, tw.text, tw.dim)
            Text(if (f.allowance > 0) "of ${Fmt.bytes(f.allowance)}" else "used", style = MaterialTheme.typography.bodySmall, color = tw.dim)
        }
    }
}

fun forecastText(f: PlanMath.Forecast, plan: Plan): String = when {
    plan.unlimited -> "On track for about ${Fmt.bytes(f.projected)} this month."
    f.status == PlanMath.Status.USED_UP -> "All used. It resets in ${f.daysLeft} ${if (f.daysLeft == 1) "day" else "days"}."
    f.runOut != null -> "At this rate it runs out on ${f.runOut.format(dayMonth)}. Keep to ${Fmt.bytes(f.perDayLeft)} a day to last."
    else -> "On track: about ${Fmt.bytes(f.projected)} by the end. You can use ${Fmt.bytes(f.perDayLeft)} a day."
}

@Composable
fun PlanCard(nav: Nav) {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    val s by g.settings.state.collectAsState()
    val today by g.monitor.today.collectAsState()
    var used by remember { mutableStateOf(0L) }
    LaunchedEffect(s.plan, today.values.sumOf { it.mobile } / 1_000_000) { used = withContext(Dispatchers.IO) { g.watchdog.mobileUsed() } }
    if (!s.plan.enabled) {
        Glass(Modifier.fillMaxWidth().testTag("plan_card"), onClick = { nav.open(Route.Plan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mobile data plan", style = MaterialTheme.typography.titleMedium, color = tw.text)
                    Text("Add your allowance to see how long it will last", style = MaterialTheme.typography.bodySmall, color = tw.dim)
                }
                Pill("Set up", tw.accent)
            }
        }
        return
    }
    val f = PlanMath.forecast(used, s.plan, Instant.now())
    Glass(Modifier.fillMaxWidth().testTag("plan_card"), onClick = { nav.open(Route.Plan) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mobile data plan", style = MaterialTheme.typography.titleMedium, color = tw.text, modifier = Modifier.weight(1f))
            Text("${f.daysLeft} ${if (f.daysLeft == 1) "day" else "days"} left", style = MaterialTheme.typography.labelLarge, color = tw.dim)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlanGauge(f, Modifier.size(132.dp))
            Spacer(Modifier.width(16.dp))
            Text(forecastText(f, s.plan), style = MaterialTheme.typography.bodyMedium, color = tw.text, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
fun PlanScreen(onBack: () -> Unit) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val s by g.settings.state.collectAsState()
    val today by g.monitor.today.collectAsState()
    val plan = s.plan
    var used by remember { mutableStateOf(0L) }
    var daily by remember { mutableStateOf<List<Pair<Int, Long>>>(emptyList()) }
    val granted = remember { g.usage.granted() }
    LaunchedEffect(plan, today.values.sumOf { it.mobile } / 1_000_000) {
        withContext(Dispatchers.IO) {
            used = g.watchdog.mobileUsed()
            val c = PlanMath.cycle(Days.toDate(Days.today()), plan.billingDay)
            val days = generateSequence(c.start) { it.plusDays(1) }.takeWhile { it.isBefore(c.end) && !it.isAfter(Days.toDate(Days.today())) }.toList()
            daily = days.map { d ->
                val day = Days.ofDate(d)
                val st = Days.startOfDay(day)
                day to if (granted) g.usage.device(st, minOf(st + 86_400_000L, System.currentTimeMillis())).mobile
                else (if (day == Days.today()) today.values.sumOf { it.mobile } else g.db.totalsBetween(day, day).sumOf { it.mobile })
            }
        }
    }
    val f = PlanMath.forecast(used, plan, Instant.now())
    val c = PlanMath.cycle(Days.toDate(Days.today()), plan.billingDay)

    Column(Modifier.fillMaxSize()) {
        TopBar("Mobile data plan", onBack = onBack)
        LazyColumn(Modifier.weight(1f).testTag("plan_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (plan.enabled) item {
                Glass(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { PlanGauge(f, Modifier.size(190.dp)) }
                    Spacer(Modifier.height(8.dp))
                    Text(forecastText(f, plan), style = MaterialTheme.typography.bodyLarge, color = tw.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(14.dp))
                    Row2 {
                        Stat("This cycle", "${c.start.format(dayMonth)} – ${c.end.minusDays(1).format(dayMonth)}", Modifier.weight(1.4f))
                        Stat("Left", if (plan.unlimited) "Unlimited" else Fmt.bytes((plan.allowance - f.used).coerceAtLeast(0)), Modifier.weight(1f), tw.good)
                    }
                    Spacer(Modifier.height(16.dp))
                    PaceChart(daily, plan, c.days)
                    Spacer(Modifier.height(8.dp))
                    Text(if (granted) "Counted by Android, so it includes times Tracewire wasn't watching." else "Counted by Tracewire while it watches. Turn on Usage access in Data use for Android's complete count.",
                        style = MaterialTheme.typography.bodySmall, color = tw.faint)
                }
            }
            item {
                SectionLabel("Your plan")
                Glass(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { g.settings.setPlan(plan.copy(enabled = !plan.enabled)) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Track my mobile data", style = MaterialTheme.typography.titleSmall, color = tw.text)
                            Text("Warns you at 50%, 80% and 100%", style = MaterialTheme.typography.bodySmall, color = tw.dim)
                        }
                        Switch(plan.enabled, { g.settings.setPlan(plan.copy(enabled = it)) }, Modifier.testTag("plan_switch"),
                            colors = SwitchDefaults.colors(checkedThumbColor = tw.onAccent, checkedTrackColor = tw.accent, uncheckedTrackColor = tw.card, uncheckedBorderColor = tw.border))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Allowance each month", style = MaterialTheme.typography.titleSmall, color = tw.text)
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 5, 10, 15, 20, 30, 50, 100).forEach { gb ->
                            Chip("$gb GB", plan.allowance == gb * 1_000_000_000L) { g.settings.setPlan(plan.copy(enabled = true, allowance = gb * 1_000_000_000L)) }
                        }
                        Chip("Unlimited", plan.unlimited) { g.settings.setPlan(plan.copy(enabled = true, allowance = 0)) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Stepper("Fine tune", if (plan.unlimited) "Unlimited" else Fmt.bytes(plan.allowance),
                        onMinus = { g.settings.setPlan(plan.copy(allowance = (plan.allowance - 500_000_000L).coerceAtLeast(500_000_000L))) },
                        onPlus = { g.settings.setPlan(plan.copy(allowance = (plan.allowance.coerceAtLeast(0) + 500_000_000L))) })
                    Spacer(Modifier.height(16.dp))
                    Text("Your allowance resets on the", style = MaterialTheme.typography.titleSmall, color = tw.text)
                    Spacer(Modifier.height(6.dp))
                    Stepper("Billing day", "${ordinal(plan.billingDay)} of each month",
                        onMinus = { g.settings.setPlan(plan.copy(billingDay = if (plan.billingDay <= 1) 31 else plan.billingDay - 1)) },
                        onPlus = { g.settings.setPlan(plan.copy(billingDay = if (plan.billingDay >= 31) 1 else plan.billingDay + 1)) })
                    Spacer(Modifier.height(6.dp))
                    Text("It's on your bill or in your network's app. Days past the end of a short month count as its last day.", style = MaterialTheme.typography.bodySmall, color = tw.faint)
                }
            }
        }
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val tw = LocalTw.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tw.bg.copy(alpha = 0.4f)).border(1.dp, tw.border, RoundedCornerShape(16.dp)).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(tw.card).clickable(onClick = onMinus), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Remove, "Less", tint = tw.text) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = tw.faint)
            Text(value, style = MaterialTheme.typography.titleMedium, color = tw.text)
        }
        Box(Modifier.size(40.dp).clip(CircleShape).background(tw.card).clickable(onClick = onPlus), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, "More", tint = tw.text) }
    }
}

/** Each day's mobile data this cycle, with the line an even pace would follow. */
@Composable
private fun PaceChart(daily: List<Pair<Int, Long>>, plan: Plan, cycleDays: Int) {
    val tw = LocalTw.current
    val grow = remember { Animatable(0f) }
    LaunchedEffect(daily.size) { grow.snapTo(0f); grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val evenPerDay = if (plan.unlimited) 0L else plan.allowance / cycleDays.coerceAtLeast(1)
    val max = maxOf(daily.maxOfOrNull { it.second } ?: 0L, evenPerDay * 2, 1L)
    Text("Each day this cycle", style = MaterialTheme.typography.labelMedium, color = tw.faint)
    Spacer(Modifier.height(8.dp))
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        val n = cycleDays.coerceAtLeast(daily.size).coerceAtLeast(1)
        val gap = 2.dp.toPx(); val bw = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val x = i * (bw + gap)
            drawRoundRect(if (i < daily.size) tw.border else tw.border.copy(alpha = tw.border.alpha * 0.4f), Offset(x, 0f), Size(bw, size.height), CornerRadius(3.dp.toPx()))
            val v = daily.getOrNull(i)?.second ?: continue
            val h = v.toFloat() / max * size.height * grow.value
            val over = evenPerDay > 0 && v > evenPerDay
            drawRoundRect(if (over) tw.warn else tw.up, Offset(x, size.height - h), Size(bw, h), CornerRadius(3.dp.toPx()))
        }
        if (evenPerDay > 0) {
            val y = size.height - evenPerDay.toFloat() / max * size.height
            drawLine(tw.text.copy(alpha = 0.55f), Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
    }
    if (evenPerDay > 0) Text("Dashed line: ${Fmt.bytes(evenPerDay)} a day lasts the month", style = MaterialTheme.typography.bodySmall, color = tw.faint, modifier = Modifier.padding(top = 4.dp))
}

// ===================================================================== data use

enum class Net(val label: String) { ALL("All"), MOBILE("Mobile"), WIFI("Wi-Fi") }
enum class Span(val label: String, val days: Int) { TODAY("Today", 1), WEEK("7 days", 7), MONTH("30 days", 30), QUARTER("90 days", 90) }

@Composable
fun UsageScreen(nav: Nav, onBack: () -> Unit) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    var granted by remember { mutableStateOf(g.usage.granted()) }
    var span by rememberSaveable { mutableStateOf(Span.WEEK) }
    var net by rememberSaveable { mutableStateOf(Net.ALL) }
    var perApp by remember { mutableStateOf<Map<Int, AndroidUsage.Split>>(emptyMap()) }
    var daily by remember { mutableStateOf<List<Pair<Int, AndroidUsage.Split>>>(emptyList()) }
    // Re-check the permission whenever the screen comes back (after Android's settings page).
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { granted = g.usage.granted(); onPauseOrDispose { } }
    LaunchedEffect(span, granted) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val from = Days.startOfDay(Days.ofDate(Days.toDate(Days.today()).minusDays(span.days - 1L)))
            if (granted) {
                perApp = g.usage.perApp(from, now)
                daily = g.usage.daily(maxOf(span.days, 14).coerceAtMost(30))
            } else {
                // Tracewire's own record: total and the mobile part counted while watching.
                val to = Days.today(); val fd = Days.ofDate(Days.toDate(to).minusDays(span.days - 1L))
                perApp = g.db.usageByApp(fd, to).associate { it.uid to AndroidUsage.Split(it.mobile.coerceAtMost(it.total), (it.total - it.mobile).coerceAtLeast(0)) }
                val n = maxOf(span.days, 14).coerceAtMost(30)
                val fd2 = Days.ofDate(Days.toDate(to).minusDays(n - 1L))
                val rows = g.db.totalsBetween(fd2, to).associateBy { it.day }
                daily = (n - 1 downTo 0).map { back -> val d = Days.ofDate(Days.toDate(to).minusDays(back.toLong())); d to (rows[d]?.let { AndroidUsage.Split(it.mobile.coerceAtMost(it.total), (it.total - it.mobile).coerceAtLeast(0)) } ?: AndroidUsage.Split(0, 0)) }
            }
        }
    }
    fun pick(s: AndroidUsage.Split) = when (net) { Net.ALL -> s.total; Net.MOBILE -> s.mobile; Net.WIFI -> s.wifi }
    val list = perApp.entries.map { it.key to it.value }.filter { pick(it.second) > 0 }.sortedByDescending { pick(it.second) }
    val totalMobile = perApp.values.sumOf { it.mobile }; val totalWifi = perApp.values.sumOf { it.wifi }
    val max = (list.maxOfOrNull { pick(it.second) } ?: 1L).coerceAtLeast(1L)

    Column(Modifier.fillMaxSize()) {
        TopBar("Data use", onBack = onBack)
        LazyColumn(Modifier.weight(1f).testTag("usage_list"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!granted) item {
                Glass(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Info, null, tint = tw.accent, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("See every app's full history", style = MaterialTheme.typography.titleSmall, color = tw.text)
                            Text("Android keeps months of mobile and Wi-Fi totals for every app, even from before Tracewire was watching. Allow \"Usage access\" to show them. Only the totals are read, on the phone.",
                                style = MaterialTheme.typography.bodySmall, color = tw.dim)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    BigButton("Allow usage access", Modifier.fillMaxWidth().testTag("grant_usage")) {
                        try { ctx.startActivity(g.usage.permissionIntent()) } catch (_: Exception) {
                            ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(Span.entries) { sp -> Chip(sp.label, span == sp) { span = sp } } }
            }
            item {
                Glass(Modifier.fillMaxWidth()) {
                    Text(if (granted) "All data, counted by Android" else "Counted by Tracewire while watching", style = MaterialTheme.typography.labelMedium, color = tw.faint)
                    Spacer(Modifier.height(6.dp))
                    TickingBytes(totalMobile + totalWifi, MaterialTheme.typography.displaySmall, tw.text, tw.dim)
                    Spacer(Modifier.height(12.dp))
                    SplitBar(totalMobile, totalWifi)
                    Spacer(Modifier.height(8.dp))
                    Row2 {
                        Legend("Mobile", Fmt.bytes(totalMobile), tw.up, Modifier.weight(1f))
                        Legend(if (granted) "Wi-Fi" else "Wi-Fi and other", Fmt.bytes(totalWifi), tw.accent, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(16.dp))
                    DailyStack(daily)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Net.entries.forEach { n -> Chip(n.label, net == n) { net = n } } }
            }
            if (list.isEmpty()) item { Text("Nothing recorded for this period yet.", color = tw.dim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp)) }
            items(list, key = { it.first }) { (uid, split) ->
                Row(Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(16.dp)).clickable { nav.open(Route.App(uid)) }.padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(uid, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(g.apps.get(uid).label, style = MaterialTheme.typography.titleSmall, color = tw.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(Fmt.bytes(pick(split)), style = MaterialTheme.typography.labelLarge, color = tw.text)
                        }
                        Spacer(Modifier.height(6.dp))
                        Bar(pick(split).toFloat() / max, if (net == Net.MOBILE) tw.up else tw.accent, height = 5.dp)
                        Spacer(Modifier.height(3.dp))
                        Text("Mobile ${Fmt.bytes(split.mobile)}  ·  Wi-Fi ${Fmt.bytes(split.wifi)}", style = MaterialTheme.typography.bodySmall, color = tw.faint)
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend(label: String, value: String, color: Color, modifier: Modifier) {
    val tw = LocalTw.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text("$label  ", style = MaterialTheme.typography.bodySmall, color = tw.dim)
        Text(value, style = MaterialTheme.typography.labelLarge, color = tw.text)
    }
}

@Composable
private fun SplitBar(mobile: Long, wifi: Long) {
    val tw = LocalTw.current
    val a = remember { Animatable(0f) }
    val target = if (mobile + wifi == 0L) 0f else mobile.toFloat() / (mobile + wifi)
    LaunchedEffect(target) { a.animateTo(target, tween(800, easing = FastOutSlowInEasing)) }
    Canvas(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)) {
        drawRect(if (mobile + wifi == 0L) tw.border else tw.accent)
        drawRect(tw.up, size = Size(size.width * a.value, size.height))
    }
}

/** Each day as a bar of Wi-Fi with mobile stacked on top. */
@Composable
private fun DailyStack(daily: List<Pair<Int, AndroidUsage.Split>>) {
    val tw = LocalTw.current
    val grow = remember { Animatable(0f) }
    LaunchedEffect(daily.size) { grow.snapTo(0f); grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val max = (daily.maxOfOrNull { it.second.total } ?: 1L).coerceAtLeast(1L)
    Canvas(Modifier.fillMaxWidth().height(100.dp)) {
        val n = daily.size.coerceAtLeast(1)
        val gap = 3.dp.toPx(); val bw = (size.width - gap * (n - 1)) / n
        daily.forEachIndexed { i, (_, s) ->
            val x = i * (bw + gap)
            val hw = s.wifi.toFloat() / max * size.height * grow.value
            val hm = s.mobile.toFloat() / max * size.height * grow.value
            drawRoundRect(tw.border, Offset(x, 0f), Size(bw, size.height), CornerRadius(3.dp.toPx()))
            if (hw > 0) drawRoundRect(tw.accent, Offset(x, size.height - hw), Size(bw, hw), CornerRadius(3.dp.toPx()))
            if (hm > 0) drawRoundRect(tw.up, Offset(x, size.height - hw - hm), Size(bw, hm), CornerRadius(3.dp.toPx()))
        }
    }
    if (daily.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(Days.toDate(daily.first().first).format(dayMonth), style = MaterialTheme.typography.labelMedium, color = tw.faint, modifier = Modifier.weight(1f))
        Text("Today", style = MaterialTheme.typography.labelMedium, color = tw.accent)
    }
}
