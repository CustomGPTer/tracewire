// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.jj.tracewire.export.Exports
import uk.jj.tracewire.export.Pcap
import uk.jj.tracewire.export.Period
import uk.jj.tracewire.graph
import uk.jj.tracewire.service.Monitor
import uk.jj.tracewire.ui.theme.LocalTw
import java.io.File

@Composable
fun ExportScreen(onBack: () -> Unit) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val scope = rememberCoroutineScope()
    var period by remember { mutableStateOf(Period.WEEK) }
    var busy by remember { mutableStateOf<String?>(null) }

    fun make(kind: String, mime: String, build: suspend () -> File) {
        if (busy != null) return
        busy = kind
        scope.launch {
            val f = try { withContext(Dispatchers.IO) { build() } } catch (e: Exception) { null }
            busy = null
            if (f == null) Toast.makeText(ctx, "Couldn't make the file", Toast.LENGTH_SHORT).show()
            else try { Exports.share(ctx, f, mime) } catch (_: Exception) { Toast.makeText(ctx, "Saved as ${f.name}", Toast.LENGTH_SHORT).show() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Reports and exports", onBack = onBack)
        LazyColumn(Modifier.weight(1f).testTag("export_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                SectionLabel("Period")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Period.entries.forEach { p -> Chip(p.label, p == period) { period = p } }
                }
            }
            item {
                ExportCard(Icons.Rounded.PictureAsPdf, tw.bad, "Privacy report", "PDF",
                    "A tidy report to read, print or send: data used, every app's privacy grade, the ad and analytics companies they reached, countries and what was blocked.",
                    busy == "pdf", "export_pdf") { make("pdf", "application/pdf") { Exports.pdf(g, period, Exports.dir(ctx)) } }
            }
            item {
                ExportCard(Icons.Rounded.TableChart, tw.good, "Connection list", "CSV",
                    "Every connection in the period, one per row, for Excel or Google Sheets: time, app, site, address, country, owner, data and whether it was blocked.",
                    busy == "csv", "export_csv") { make("csv", "text/csv") { Exports.csv(g, period, Exports.dir(ctx)) } }
            }
            item { CaptureCard() }
            item {
                Text("Files are made on your phone and only leave it if you choose to share them.", style = MaterialTheme.typography.bodySmall,
                    color = tw.faint, modifier = Modifier.fillMaxWidth().padding(8.dp))
            }
        }
    }
}

@Composable
private fun ExportCard(icon: ImageVector, color: Color, title: String, kind: String, about: String, busy: Boolean, tag: String, onClick: () -> Unit) {
    val tw = LocalTw.current
    Glass(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = tw.text)
                Text(kind, style = MaterialTheme.typography.labelMedium, color = color)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(about, style = MaterialTheme.typography.bodySmall, color = tw.dim)
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tw.accent).clickable(enabled = !busy, onClick = onClick).padding(vertical = 13.dp).testTag(tag),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedContent(busy, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) }, label = "busy") { b ->
                if (b) CircularProgressIndicator(Modifier.size(18.dp), color = tw.onAccent, strokeWidth = 2.dp)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Share, null, tint = tw.onAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Make and share", style = MaterialTheme.typography.labelLarge, color = tw.onAccent)
                }
            }
        }
    }
}

/** Packet capture: a record button that pulses while recording, with the file's size ticking up. */
@Composable
private fun CaptureCard() {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val st by g.pcap.state.collectAsState()
    val status by g.monitor.status.collectAsState()
    val watching = status.phase == Monitor.Phase.RUNNING
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(st.recording) { while (st.recording) { now = System.currentTimeMillis(); delay(1000) } }
    val red by animateColorAsState(if (st.recording) tw.bad else tw.dim, tween(300), label = "red")
    Glass(Modifier.fillMaxWidth().testTag("capture_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(tw.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Description, null, tint = tw.accent, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Packet capture", style = MaterialTheme.typography.titleMedium, color = tw.text)
                Text("PCAP · for Wireshark", style = MaterialTheme.typography.labelMedium, color = tw.accent)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Records every packet going in and out, exactly as sent, for detailed study in Wireshark. Secure (HTTPS) contents stay encrypted. Files grow quickly, so record only while you need it.",
            style = MaterialTheme.typography.bodySmall, color = tw.dim)
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            RecordButton(st.recording, enabled = watching || st.recording) {
                if (st.recording) g.pcap.stop() else g.pcap.start()
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                when {
                    st.recording -> {
                        Text("Recording  ${Fmt.duration(now - st.startedAt)}", style = MaterialTheme.typography.titleSmall, color = red)
                        Text("${Exports.size(st.bytes)} · %,d packets".format(st.packets), style = MaterialTheme.typography.bodySmall, color = tw.dim)
                    }
                    !watching -> Text("Start watching on Home to record.", style = MaterialTheme.typography.bodySmall, color = tw.warn)
                    else -> Text("Tap to start recording", style = MaterialTheme.typography.titleSmall, color = tw.text)
                }
                st.stoppedBecause?.takeIf { !st.recording }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = tw.warn) }
            }
        }
        val f = st.file
        if (!st.recording && f != null && f.exists()) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tw.card).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.name, style = MaterialTheme.typography.bodyMedium, color = tw.text, maxLines = 1)
                    Text(Exports.size(f.length()), style = MaterialTheme.typography.bodySmall, color = tw.dim)
                }
                Icon(Icons.Rounded.Share, "Share", tint = tw.accent, modifier = Modifier.size(40.dp).clip(CircleShape)
                    .clickable { try { Exports.share(ctx, f, "application/vnd.tcpdump.pcap") } catch (_: Exception) {} }.padding(9.dp))
                Icon(Icons.Rounded.Delete, "Delete", tint = tw.faint, modifier = Modifier.size(40.dp).clip(CircleShape).clickable { g.pcap.delete() }.padding(9.dp))
            }
        }
    }
}

@Composable
private fun RecordButton(recording: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val tw = LocalTw.current
    val t = rememberInfiniteTransition(label = "rec")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "pulse")
    Box(Modifier.size(64.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick).testTag("record"), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(64.dp)) {
            val c = Offset(size.width / 2, size.height / 2)
            if (recording) drawCircle(tw.bad.copy(alpha = 0.35f * (1f - pulse)), size.minDimension / 2 * (0.7f + 0.3f * pulse), c)
            drawCircle(if (enabled) tw.bad else tw.faint, size.minDimension * 0.34f, c)
        }
        Icon(if (recording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord, if (recording) "Stop" else "Record",
            tint = Color.White, modifier = Modifier.size(if (recording) 24.dp else 14.dp))
    }
}
