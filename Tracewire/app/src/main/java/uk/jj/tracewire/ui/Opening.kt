// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

private val Navy = Color(0xFF060A14)
private val Glow = Color(0xFF0E2148)
private val Cyan = Color(0xFF22D3EE)
private val CyanLight = Color(0xFF67E8F9)
private val Violet = Color(0xFFA78BFA)
private val Ink = Color(0xFFEAF1FF)
private val Mist = Color(0xFF7F8DAA)

private val EaseOutBack = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f)
private val EaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

/** 0..1 progress of a sub-step running between [a] and [b] of the whole animation. */
private fun seg(p: Float, a: Float, b: Float) = ((p - a) / (b - a)).coerceIn(0f, 1f)

/**
 * The opening: circuit traces sweep across the dark, three nodes light up, wires draw
 * between them to form the Tracewire mark, a pulse rings out, and the name settles in.
 */
@Composable
fun Opening(short: Boolean, onDone: () -> Unit) {
    val total = if (short) 900 else 1900
    val prog = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        prog.animateTo(1f, tween(total, easing = LinearEasing))
        onDone()
    }
    val p = prog.value
    val traces = remember { circuitTraces() }

    Box(
        Modifier.fillMaxSize().background(Navy).semantics { contentDescription = "Tracewire" }.drawBehind {
            drawRect(Brush.radialGradient(listOf(Glow.copy(alpha = 0.75f * seg(p, 0f, 0.4f) + 0.25f), Color.Transparent),
                center = Offset(size.width / 2, size.height * 0.42f), radius = size.width * 0.95f))
            drawTraces(traces, seg(p, 0f, 0.7f))
        },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(170.dp)) { drawMark(p) }
            Spacer(Modifier.height(26.dp))
            Wordmark(seg(p, 0.48f, 0.86f))
            Spacer(Modifier.height(10.dp))
            val tp = seg(p, 0.66f, 0.95f)
            Text(
                "Every connection, in plain sight.",
                style = TextStyle(fontSize = 14.sp, letterSpacing = 0.4.sp, color = Mist),
                modifier = Modifier.alpha(EaseOut.transform(tp)).offset(y = (8 * (1 - EaseOut.transform(tp))).dp),
            )
        }
    }
}

@Composable
private fun Wordmark(p: Float) {
    val word = "TRACEWIRE"
    Row {
        word.forEachIndexed { i, c ->
            val lp = EaseOut.transform(seg(p, i * 0.06f, i * 0.06f + 0.5f))
            Text(
                c.toString(),
                style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (3 + 10 * (1 - lp)).sp,
                    brush = Brush.verticalGradient(listOf(Ink, CyanLight))),
                modifier = Modifier.alpha(lp).offset(y = (14 * (1 - lp)).dp),
            )
        }
    }
}

/** The mark: a T built from three nodes joined by wire, like the app icon. */
private const val K = 1.6f

private fun DrawScope.drawMark(p: Float) {
    val s = size.minDimension
    val u = s / 108f
    val cx = size.width / 2; val cy = size.height / 2
    fun pt(x: Float, y: Float) = Offset(cx + (x - 54) * u * K, cy + (y - 54) * u * K)
    val left = pt(35f, 39f); val right = pt(73f, 39f); val junction = pt(54f, 39f); val bottom = pt(54f, 70f)

    val settle = 0.9f + 0.1f * EaseOut.transform(seg(p, 0.35f, 0.75f))
    drawContext.transform.scale(settle, settle, Offset(cx, cy))

    // Wires draw outward from the junction.
    val wp = EaseOut.transform(seg(p, 0.14f, 0.55f))
    val stroke = 4.6f * u * K
    val wireBrush = Brush.linearGradient(listOf(CyanLight, Cyan), start = left, end = bottom)
    fun wire(a: Offset, b: Offset, t: Float) {
        if (t <= 0f) return
        val e = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        drawLine(Cyan.copy(alpha = 0.22f), a, e, stroke * 2.6f, StrokeCap.Round)
        drawLine(wireBrush, a, e, stroke, StrokeCap.Round)
    }
    wire(junction, left, wp); wire(junction, right, wp)
    wire(junction, bottom, EaseOut.transform(seg(p, 0.24f, 0.62f)))

    // A spark travels down the stem once the wires are in.
    val sp = seg(p, 0.5f, 0.78f)
    if (sp in 0.01f..0.99f) {
        val y = junction.y + (bottom.y - junction.y) * EaseOut.transform(sp)
        drawCircle(Color.White.copy(alpha = 0.9f * (1 - sp)), 3.2f * u, Offset(junction.x, y))
        drawCircle(CyanLight.copy(alpha = 0.35f * (1 - sp)), 9f * u, Offset(junction.x, y))
    }

    // Pulse ring from the bottom node.
    val rp = seg(p, 0.62f, 1f)
    if (rp > 0f) {
        drawCircle(Cyan.copy(alpha = 0.55f * (1 - rp)), (8f + 26f * EaseOut.transform(rp)) * u, bottom, style = Stroke(1.6f * u))
        drawCircle(Violet.copy(alpha = 0.3f * (1 - rp)), (8f + 40f * EaseOut.transform(rp)) * u, bottom, style = Stroke(1.1f * u))
    }

    // Nodes pop in with a slight overshoot.
    fun node(c: Offset, t: Float, filled: Boolean) {
        if (t <= 0f) return
        val k = EaseOutBack.transform(t)
        val r = 4.6f * u * K * k
        drawCircle(Cyan.copy(alpha = 0.18f * t), r * 2.4f, c)
        if (filled) drawCircle(Brush.radialGradient(listOf(CyanLight, Cyan), center = c, radius = r * 1.2f), r * 1.1f, c)
        else { drawCircle(Color(0xFF0B1630), r, c); drawCircle(CyanLight, r, c, style = Stroke(2.6f * u * k)) }
    }
    node(left, seg(p, 0.02f, 0.26f), false)
    node(right, seg(p, 0.08f, 0.32f), false)
    node(bottom, seg(p, 0.14f, 0.38f), true)
    val jp = seg(p, 0.12f, 0.3f)
    if (jp > 0) drawCircle(Color.White.copy(alpha = jp), 2.4f * u * K * EaseOutBack.transform(jp), junction)
}

/** Thin right-angled circuit traces across the background, seeded so they're the same every time. */
private fun circuitTraces(): List<List<Offset>> {
    val r = Random(7)
    return List(16) {
        var x = r.nextFloat(); var y = r.nextFloat()
        val pts = mutableListOf(Offset(x, y))
        repeat(3 + r.nextInt(3)) { i ->
            if (i % 2 == 0) x = (x + (r.nextFloat() - 0.5f) * 0.6f).coerceIn(0f, 1f) else y = (y + (r.nextFloat() - 0.5f) * 0.35f).coerceIn(0f, 1f)
            pts += Offset(x, y)
        }
        pts.toList()
    }
}

private fun DrawScope.drawTraces(traces: List<List<Offset>>, p: Float) {
    if (p <= 0f) return
    traces.forEachIndexed { i, pts ->
        val path = Path()
        pts.forEachIndexed { j, o -> val x = o.x * size.width; val y = o.y * size.height; if (j == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        val pm = PathMeasure().apply { setPath(path, false) }
        val delay = (i % 5) * 0.08f
        val t = EaseOut.transform(((p - delay) / (1f - delay)).coerceIn(0f, 1f))
        if (t <= 0f) return@forEachIndexed
        val seg = Path()
        pm.getSegment(0f, pm.length * t, seg, true)
        val c = if (i % 4 == 0) Violet else Cyan
        val a = 0.10f + 0.06f * (i % 3)
        drawPath(seg, c.copy(alpha = a), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
        // A bright head runs along each trace as it draws.
        if (t < 1f) {
            val head = pm.getPosition(pm.length * t)
            drawCircle(c.copy(alpha = min(1f, a * 5f)), 2.dp.toPx(), head)
        } else {
            val end = pm.getPosition(pm.length)
            drawCircle(c.copy(alpha = a * 2f), max(1.5f, 2.2.dp.toPx()), end)
        }
    }
}
