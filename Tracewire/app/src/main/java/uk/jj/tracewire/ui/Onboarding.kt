// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.rounded.Info
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import uk.jj.tracewire.graph
import uk.jj.tracewire.service.OtherVpn
import uk.jj.tracewire.service.TracewireVpn
import uk.jj.tracewire.ui.theme.LocalTw
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Returns a function that starts monitoring, asking Android for VPN permission first if needed.
 * If another VPN is on, it first explains politely that starting Tracewire will switch that VPN off.
 */
@Composable
fun rememberStarter(onStarted: () -> Unit = {}, onDeclined: () -> Unit = {}): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) { TracewireVpn.start(ctx); onStarted() } else onDeclined()
    }
    val go = {
        val intent = try { VpnService.prepare(ctx) } catch (_: Exception) { null }
        if (intent == null) { TracewireVpn.start(ctx); onStarted() } else launcher.launch(intent)
    }
    var ask by remember { mutableStateOf(false) }
    if (ask) OtherVpnNote(onStart = { ask = false; go() }, onCancel = { ask = false; onDeclined() })
    return { if (OtherVpn.isOn(ctx)) ask = true else go() }
}

/** The polite note shown before Tracewire switches another VPN off. */
@Composable
fun OtherVpnNote(onStart: () -> Unit, onCancel: () -> Unit) {
    val tw = LocalTw.current
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onCancel,
        icon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Info, null, tint = tw.accent) },
        title = { Text("This will turn off your other VPN") },
        text = {
            Text(
                "Android only lets one VPN run at a time. Tracewire sees each app's connections through its own " +
                    "private VPN, which stays on this phone and sends nothing anywhere.\n\n" +
                    "Starting Tracewire will switch off the VPN you're using now. When you've finished, stop " +
                    "Tracewire and turn your usual VPN back on.",
                modifier = Modifier.testTag("other_vpn_note"),
            )
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onStart, modifier = Modifier.testTag("other_vpn_start")) { Text("Start watching", color = tw.accent) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onCancel) { Text("Not now", color = tw.dim) } },
        containerColor = tw.cardHi,
    )
}

@Composable
fun Onboarding(onFinished: () -> Unit) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val pager = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    val start = rememberStarter(onStarted = { ctx.graph.settings.setOnboarded(true); onFinished() })
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }
    val begin = {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notif.launch(Manifest.permission.POST_NOTIFICATIONS) else start()
    }

    Backdrop {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                when (page) {
                    0 -> Page({ RadiateArt() }, "See every connection",
                        "Tracewire shows you, live, which apps on this phone are talking to which servers, and how much data each one uses.")
                    1 -> Page({ LocalArt() }, "It all stays on your phone",
                        "Android will call Tracewire a VPN. That's only how Android lets an app see connections. Your traffic is never sent to us or anyone else. There's no account, and nothing leaves the phone.")
                    else -> Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), verticalArrangement = Arrangement.Center) {
                        Text("Ready when you are", style = MaterialTheme.typography.headlineMedium, color = tw.text)
                        Spacer(Modifier.height(10.dp))
                        Text("Two quick permissions from Android:", style = MaterialTheme.typography.bodyLarge, color = tw.dim)
                        Spacer(Modifier.height(24.dp))
                        Need(Icons.Rounded.Shield, "Monitoring", "Android shows a \"Connection request\". Tap OK so Tracewire can see connections.")
                        Spacer(Modifier.height(14.dp))
                        Need(Icons.Rounded.NotificationsActive, "Notifications", "For the live speed in your notification bar, and to tell you if monitoring stops.")
                        Spacer(Modifier.height(14.dp))
                        Need(Icons.Rounded.Lock, "Nothing else", "No account, no tracking, no ads. Your history is kept only on this phone.")
                    }
                }
            }
            // dots
            Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalArrangement = Arrangement.Center) {
                repeat(3) { i ->
                    val w by animateFloatAsState(if (pager.currentPage == i) 26f else 8f, tween(300), label = "dot")
                    Box(Modifier.padding(horizontal = 4.dp).height(8.dp).width(w.dp).clip(CircleShape)
                        .background(if (pager.currentPage == i) tw.accent else tw.border))
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (pager.currentPage < 2) "Skip" else "Not now",
                    color = tw.dim, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                        if (pager.currentPage < 2) scope.launch { pager.animateScrollToPage(2) }
                        else { ctx.graph.settings.setOnboarded(true); onFinished() }
                    }.padding(12.dp),
                )
                Spacer(Modifier.weight(1f))
                BigButton(if (pager.currentPage < 2) "Next" else "Start watching") {
                    if (pager.currentPage < 2) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } else begin()
                }
            }
        }
    }
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, color: Color = LocalTw.current.accent, onClick: () -> Unit) {
    val tw = LocalTw.current
    Box(
        modifier.clip(CircleShape)
            .background(Brush.horizontalGradient(listOf(color, color.copy(alpha = 0.82f))))
            .clickable(onClick = onClick)
            .padding(horizontal = 26.dp, vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = tw.onAccent) }
}

@Composable
private fun Page(art: @Composable () -> Unit, title: String, body: String) {
    val tw = LocalTw.current
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) { art() }
        Spacer(Modifier.height(28.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, color = tw.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = tw.dim, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Need(icon: ImageVector, title: String, text: String) {
    val tw = LocalTw.current
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(tw.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tw.accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = tw.text)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = tw.dim)
        }
    }
}

/** A phone in the middle with connections pulsing out to servers around it. */
@Composable
private fun RadiateArt() {
    val tw = LocalTw.current
    val t = rememberInfiniteTransition(label = "rad")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "p")
    Canvas(Modifier.fillMaxSize()) {
        val c = Offset(size.width / 2, size.height / 2)
        val R = size.minDimension * 0.4f
        for (ring in 0..2) {
            val rp = (p + ring / 3f) % 1f
            drawCircle(tw.accent.copy(alpha = 0.25f * (1 - rp)), R * 0.25f + R * 0.9f * rp, c, style = Stroke(2f))
        }
        val n = 7
        for (i in 0 until n) {
            val a = (i * 2 * PI / n - PI / 2).toFloat()
            val o = Offset(c.x + R * cos(a), c.y + R * sin(a))
            val col = if (i % 3 == 1) tw.up else tw.accent
            drawLine(col.copy(alpha = 0.35f), c, o, 2.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), -p * 80f))
            drawCircle(col.copy(alpha = 0.18f), 16f, o)
            drawCircle(col, 7f, o)
            val q = (p * 1.7f + i * 0.13f) % 1f
            drawCircle(col.copy(alpha = 1 - q), 4f, Offset(c.x + (o.x - c.x) * q, c.y + (o.y - c.y) * q))
        }
        val pw = size.minDimension * 0.17f; val ph = pw * 1.75f
        drawRoundRect(tw.card, Offset(c.x - pw / 2, c.y - ph / 2), androidx.compose.ui.geometry.Size(pw, ph), androidx.compose.ui.geometry.CornerRadius(18f))
        drawRoundRect(tw.accent, Offset(c.x - pw / 2, c.y - ph / 2), androidx.compose.ui.geometry.Size(pw, ph), androidx.compose.ui.geometry.CornerRadius(18f), style = Stroke(4f))
        drawLine(tw.accent.copy(alpha = 0.6f), Offset(c.x - pw * 0.18f, c.y + ph * 0.38f), Offset(c.x + pw * 0.18f, c.y + ph * 0.38f), 4f, StrokeCap.Round)
    }
}

/** App → Tracewire (on the phone) → internet, with a dashed boundary round the phone. */
@Composable
private fun LocalArt() {
    val tw = LocalTw.current
    val t = rememberInfiniteTransition(label = "loc")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "p")
    val tm = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelMedium.copy(color = tw.dim)
    val small = MaterialTheme.typography.labelSmall.copy(color = tw.accent)
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        val y = h * 0.5f
        val k = w / 430f
        val a = Offset(w * 0.13f, y); val b = Offset(w * 0.42f, y); val c = Offset(w * 0.86f, y)
        val boxTL = Offset(w * 0.0f, h * 0.27f); val boxSz = androidx.compose.ui.geometry.Size(w * 0.58f, h * 0.48f)
        drawRoundRect(tw.accent.copy(alpha = 0.07f), boxTL, boxSz, androidx.compose.ui.geometry.CornerRadius(40f * k))
        drawRoundRect(tw.accent.copy(alpha = 0.6f), boxTL, boxSz, androidx.compose.ui.geometry.CornerRadius(40f * k),
            style = Stroke(3f * k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f * k, 10f * k))))
        drawText(tm, "YOUR PHONE", Offset(boxTL.x + 26f * k, boxTL.y + 20f * k), small)
        drawLine(tw.accent.copy(alpha = 0.5f), a, b, 4f * k)
        drawLine(tw.up.copy(alpha = 0.5f), b, c, 4f * k)
        val dot = if (p < 0.5f) Offset(a.x + (b.x - a.x) * p * 2, y) else Offset(b.x + (c.x - b.x) * (p - 0.5f) * 2, y)
        drawCircle(tw.up.copy(alpha = 0.25f), 12f * k, dot); drawCircle(Color.White, 6f * k, dot)
        drawRoundRect(tw.text.copy(alpha = 0.9f), Offset(a.x - 22f * k, y - 22f * k), androidx.compose.ui.geometry.Size(44f * k, 44f * k), androidx.compose.ui.geometry.CornerRadius(12f * k))
        drawCircle(tw.accent, 30f * k, b); drawCircle(tw.bg, 18f * k, b); drawCircle(tw.accent, 9f * k, b)
        drawCircle(tw.up.copy(alpha = 0.2f), 34f * k, c); drawCircle(tw.up, 22f * k, c, style = Stroke(4f * k))
        drawLine(tw.up, Offset(c.x - 22f * k, y), Offset(c.x + 22f * k, y), 3f * k); drawLine(tw.up, Offset(c.x, y - 22f * k), Offset(c.x, y + 22f * k), 3f * k)
        fun under(text: String, at: Offset) {
            val r = tm.measure(text, label)
            drawText(r, topLeft = Offset(at.x - r.size.width / 2f, at.y + 48f * k))
        }
        under("App", a); under("Tracewire", b); under("Internet", c)
    }
}
