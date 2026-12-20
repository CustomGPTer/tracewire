// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.jj.tracewire.data.AppInfo
import uk.jj.tracewire.graph
import uk.jj.tracewire.service.Monitor
import uk.jj.tracewire.ui.theme.LocalTw
import uk.jj.tracewire.ui.theme.Mono
import kotlin.math.max

/** The app-wide background: deep colour with a soft glow at the top. */
@Composable
fun Backdrop(content: @Composable BoxScope.() -> Unit) {
    val tw = LocalTw.current
    Box(
        Modifier.fillMaxSize().background(tw.bg).drawBehind {
            drawRect(Brush.radialGradient(listOf(tw.bgGlow.copy(alpha = if (tw.dark) 0.55f else 0.8f), Color.Transparent),
                center = Offset(size.width * 0.5f, -size.width * 0.15f), radius = size.width * 1.05f))
        },
        content = content,
    )
}

/** A rounded card with a fine border and a faint top highlight. */
@Composable
fun Glass(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tw = LocalTw.current
    val shape = RoundedCornerShape(24.dp)
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.985f else 1f, tween(140), label = "press")
    Column(
        modifier
            .scale(s)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(tw.cardHi, tw.card)))
            .border(1.dp, tw.border, shape)
            .then(if (onClick != null) Modifier.clickable(src, null, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    val tw = LocalTw.current
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = tw.faint, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** A pulsing dot for things that are live. */
@Composable
fun PulseDot(color: Color, size: Dp = 8.dp, live: Boolean = true) {
    val t = rememberInfiniteTransition(label = "pulse")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "p")
    Canvas(Modifier.size(size * 2.4f)) {
        val base = size.toPx() / 2f
        if (live) drawCircle(color.copy(alpha = (1f - p) * 0.45f), radius = base + base * 1.4f * p)
        drawCircle(if (live) color else color.copy(alpha = 0.5f), radius = base)
    }
}

/** App icon from the phone, or a neat fallback badge. */
@Composable
fun AppIcon(uid: Int, size: Dp = 40.dp) {
    val ctx = LocalContext.current
    val tw = LocalTw.current
    val g = ctx.graph
    val info = remember(uid) { g.apps.get(uid) }
    val bmp = remember(uid) { g.apps.icon(uid) }
    if (bmp != null) {
        Image(bmp, null, Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)))
    } else {
        val icon: ImageVector = when (info.kind) {
            AppInfo.Kind.DNS -> Icons.Rounded.Dns
            AppInfo.Kind.SYSTEM -> Icons.Rounded.Android
            AppInfo.Kind.UNKNOWN -> Icons.Rounded.HelpOutline
            else -> Icons.Rounded.Memory
        }
        Box(
            Modifier.size(size).clip(RoundedCornerShape(size * 0.28f))
                .background(Brush.linearGradient(listOf(tw.accent.copy(alpha = 0.28f), tw.up.copy(alpha = 0.22f)))),
            contentAlignment = Alignment.Center,
        ) {
            if (info.kind == AppInfo.Kind.APP || info.kind == AppInfo.Kind.REMOVED)
                Text(info.label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = tw.text,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = (size.value * 0.42f).sp))
            else Icon(icon, null, tint = tw.text, modifier = Modifier.size(size * 0.55f))
        }
    }
}

/** A size that counts smoothly to its new value. */
@Composable
fun TickingBytes(value: Long, style: androidx.compose.ui.text.TextStyle, color: Color, unitColor: Color, rate: Boolean = false, modifier: Modifier = Modifier) {
    val a = remember { Animatable(value.toFloat()) }
    LaunchedEffect(value) { a.animateTo(value.toFloat(), tween(650, easing = FastOutSlowInEasing)) }
    val (n, u) = if (rate) Fmt.rateParts(a.value.toLong()) else Fmt.bytesParts(a.value.toLong())
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(n, style = style.copy(fontFamily = style.fontFamily), color = color)
        Spacer(Modifier.width(4.dp))
        Text(u, style = MaterialTheme.typography.labelMedium, color = unitColor, modifier = Modifier.padding(bottom = 4.dp))
    }
}

/**
 * The live speed graph: downloads as a glowing filled curve, uploads as a line.
 * New samples slide in from the right rather than jumping.
 */
@Composable
fun SpeedChart(samples: List<Monitor.Speed>, modifier: Modifier = Modifier, slots: Int = 60) {
    val tw = LocalTw.current
    val shift = remember { Animatable(0f) }
    val last = samples.lastOrNull()?.at
    LaunchedEffect(last) { shift.snapTo(1f); shift.animateTo(0f, tween(950, easing = LinearEasing)) }
    val data = samples.takeLast(slots + 1)
    val peakTarget = max(data.maxOfOrNull { max(it.down, it.up) } ?: 0L, 64_000L).toFloat() * 1.15f
    val peak by animateFloatAsState(peakTarget, tween(700), label = "peak")
    Canvas(modifier) {
        val w = size.width; val h = size.height
        // grid
        for (i in 1..3) drawLine(tw.border, Offset(0f, h * i / 4f), Offset(w, h * i / 4f), 1f)
        if (data.size < 2) return@Canvas
        val step = w / slots
        fun x(i: Int) = w - (data.size - 1 - i) * step + shift.value * step
        fun y(v: Long) = h - (v / peak).coerceIn(0f, 1f) * h * 0.92f
        fun curve(sel: (Monitor.Speed) -> Long): Path {
            val p = Path()
            p.moveTo(x(0), y(sel(data[0])))
            for (i in 1 until data.size) {
                val x0 = x(i - 1); val y0 = y(sel(data[i - 1])); val x1 = x(i); val y1 = y(sel(data[i]))
                val mx = (x0 + x1) / 2
                p.cubicTo(mx, y0, mx, y1, x1, y1)
            }
            return p
        }
        val down = curve { it.down }
        val fill = Path().apply { addPath(down); lineTo(x(data.size - 1), h); lineTo(x(0), h); close() }
        drawPath(fill, Brush.verticalGradient(listOf(tw.accent.copy(alpha = 0.38f), tw.accent.copy(alpha = 0f))))
        drawPath(down, tw.accent.copy(alpha = 0.35f), style = Stroke(7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(down, tw.accent, style = Stroke(3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(curve { it.up }, tw.up, style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val lx = x(data.size - 1); val ly = y(data.last().down)
        drawCircle(tw.accent.copy(alpha = 0.3f), 11f, Offset(lx, ly))
        drawCircle(tw.accent, 5.5f, Offset(lx, ly))
    }
}

/** A thin bar that grows into place. */
@Composable
fun Bar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val tw = LocalTw.current
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing), label = "bar")
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(tw.border)) {
        Box(Modifier.fillMaxWidth(f).height(height).clip(CircleShape).background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.7f), color))))
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, live: Boolean = false) {
    Row(
        modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (live) { PulseDot(color, 3.dp); Spacer(Modifier.width(4.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val tw = LocalTw.current
    val haptic = LocalHapticFeedback.current
    val bg by animateColorAsState(if (selected) tw.accent else tw.card, tween(220), label = "chipbg")
    val fg by animateColorAsState(if (selected) tw.onAccent else tw.dim, tween(220), label = "chipfg")
    Box(
        Modifier.clip(CircleShape).background(bg).border(1.dp, if (selected) Color.Transparent else tw.border, CircleShape)
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = fg) }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    val tw = LocalTw.current
    Row(Modifier.fillMaxWidth().padding(start = if (onBack != null) 4.dp else 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = tw.text) }
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, color = tw.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

/** One label/value line in a details list. */
@Composable
fun InfoLine(label: String, value: String, sub: String? = null, mono: Boolean = false, onClick: (() -> Unit)? = null) {
    val tw = LocalTw.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = tw.faint)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = if (mono) Mono else null, fontWeight = FontWeight.Medium), color = if (onClick != null) tw.accent else tw.text)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = tw.dim)
    }
}

/** A small stat: label over a big number. */
@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, color: Color = LocalTw.current.text) {
    val tw = LocalTw.current
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = tw.faint, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp), color = color, maxLines = 1)
    }
}

@Composable
fun Row2(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
