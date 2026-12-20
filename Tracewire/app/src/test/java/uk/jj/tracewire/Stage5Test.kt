// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.export.Exports
import uk.jj.tracewire.export.Pcap
import uk.jj.tracewire.export.Period
import uk.jj.tracewire.service.Monitor
import uk.jj.tracewire.service.SpeedWidget
import uk.jj.tracewire.service.StatusWidget
import uk.jj.tracewire.service.Widgets
import java.io.DataInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = TracewireApp::class)
class Stage5Test {
    private val app get() = ApplicationProvider.getApplicationContext<TracewireApp>()
    private val dir get() = File(app.cacheDir, "t5").apply { deleteRecursively(); mkdirs() }

    @Before fun setUp() { app.getSharedPreferences("tracewire", 0).edit().clear().commit() }

    private fun le32(b: ByteArray, at: Int) = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8) or
        ((b[at + 2].toInt() and 0xff) shl 16) or ((b[at + 3].toInt() and 0xff) shl 24)

    @Test fun pcapFileIsStandard() {
        val d = dir
        val p = Pcap(d)
        p.write(ByteArray(40), 0, 40)               // not recording: ignored
        val f = p.start(1_800_000_000_123L)
        assertTrue(p.recording)
        val pkt = ByteArray(60) { it.toByte() }.also { it[0] = 0x45 }
        p.write(pkt, 0, 60, now = 1_800_000_001_250L)
        p.write(pkt, 10, 20, now = 1_800_000_002_000L)
        p.stop()
        assertFalse(p.recording)
        val b = f.readBytes()
        assertEquals(24 + 16 + 60 + 16 + 20, b.size)
        assertEquals(0xa1b2c3d4.toInt(), le32(b, 0))
        assertEquals(2, b[4].toInt()); assertEquals(4, b[6].toInt())
        assertEquals(65535, le32(b, 16)); assertEquals(101, le32(b, 20))
        assertEquals(1_800_000_001, le32(b, 24)); assertEquals(250_000, le32(b, 28))
        assertEquals(60, le32(b, 32)); assertEquals(60, le32(b, 36))
        assertEquals(0x45, b[40].toInt())
        assertEquals(20, le32(b, 24 + 16 + 60 + 8))
        assertEquals(10, b[24 + 16 + 60 + 16].toInt())
        assertEquals(2L, p.state.value.packets)
        // A new capture replaces the last one; deleting clears it.
        val f2 = p.start(); p.stop()
        assertFalse(f.exists() && f != f2)
        p.delete(); assertFalse(f2.exists())
    }

    @Test fun csvIsSafeForSpreadsheets() {
        assertEquals("plain", Exports.cell("plain"))
        assertEquals("\"a,b\"", Exports.cell("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", Exports.cell("say \"hi\""))
        assertEquals("\"'=HYPERLINK(1)\"", Exports.cell("=HYPERLINK(1)"))
        assertEquals("-12", Exports.cell("-12"))
        val g = app.graph
        val now = System.currentTimeMillis()
        g.db.saveFlows(listOf(
            FlowRow.of(flow(10100, "cdn.photoshare.example", 1200, 34000, start = now - 60_000, state = FlowRecord.ST_CLOSED)),
            FlowRow.of(flow(10300, "ads, \"quoted\".example", 0, 0, start = now - 30_000, state = FlowRecord.ST_BLOCKED).apply { error = "Advertising blocked" }),
        ))
        val f = Exports.csv(g, Period.TODAY, dir, now)
        val lines = f.readText().removePrefix("﻿").trim().lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("Started,Ended,App,Package"))
        assertTrue(lines[1].contains("cdn.photoshare.example") && lines[1].contains(",1200,34000,Closed,"))
        assertTrue(lines[2].contains("\"ads, \"\"quoted\"\".example\"") && lines[2].endsWith(",Blocked,Advertising blocked"))
    }

    @Test fun reportSumsUpAndMakesAPdf() {
        val g = app.graph
        seedTraffic(app)
        seedProtection(app)
        val s = Exports.summarise(g, Period.TODAY)
        assertTrue(s.conns > 10); assertTrue(s.blocked >= 19); assertTrue(s.trackerConns > 0)
        assertTrue(s.appLines.isNotEmpty()); assertTrue(s.companies.any { it.first == "Google" })
        assertEquals(s.appLines.sortedByDescending { it.bytes }, s.appLines)
        // Robolectric can't write real PDFs, so draw the same pages as pictures to check them.
        val pages = Exports.reportPictures(s)
        assertTrue(pages.isNotEmpty())
        File("build/shots").mkdirs()
        pages.forEachIndexed { i, b -> File("build/shots", "60_report_${i + 1}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    @Test fun widgetsShowStatusAndSpeed() {
        val m = shadowOf(AppWidgetManager.getInstance(app))
        val big = m.createWidget(StatusWidget::class.java, R.layout.widget_status)
        val small = m.createWidget(SpeedWidget::class.java, R.layout.widget_small)
        Widgets.update(app)
        fun text(id: Int, v: Int) = m.getViewFor(id).findViewById<TextView>(v).text.toString()
        assertEquals("Paused", text(big, R.id.w_status)); assertEquals("Start", text(big, R.id.w_toggle)); assertEquals("Tap to start", text(small, R.id.w_down))
        app.graph.monitor.setStatus(Monitor.Status(Monitor.Phase.RUNNING, System.currentTimeMillis()))
        app.graph.monitor.pushSpeedForTest(Monitor.Speed(System.currentTimeMillis(), 13_200_000, 566_000))
        Widgets.update(app)
        assertEquals("Watching", text(big, R.id.w_status)); assertEquals("Stop", text(big, R.id.w_toggle))
        assertEquals("13.2 MB/s", text(big, R.id.w_down)); assertEquals("566 KB/s", text(big, R.id.w_up))
        assertEquals("↓ 13.2 MB/s", text(small, R.id.w_down))
        // Pictures for the website and the handover.
        File("build/shots").mkdirs()
        fun draw(id: Int, w: Int, h: Int, name: String) {
            val v: View = m.getViewFor(id)
            val d = app.resources.displayMetrics.density
            v.measure(View.MeasureSpec.makeMeasureSpec((w * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((h * d).toInt(), View.MeasureSpec.EXACTLY))
            v.layout(0, 0, v.measuredWidth, v.measuredHeight)
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(b))
            File("build/shots", "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        draw(big, 320, 160, "50_widget_status")
        draw(small, 180, 72, "50_widget_small")
    }

    @Test fun lockEngagesOnReturnAfterTheChosenTime() {
        val g = app.graph
        g.leftAt = 0; g.locked.value = false
        val c = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        assertFalse("off by default", g.locked.value)
        g.settings.setLock(true); g.settings.setLockAfter(60)
        c.pause().stop()
        c.start()
        assertFalse("back within a minute: still open", g.locked.value)
        c.pause().stop()
        g.leftAt -= 61_000
        c.start()
        assertTrue(g.locked.value)
        g.locked.value = false
        g.settings.setLockAfter(0)
        c.pause().stop(); c.start()
        assertTrue("straight away", g.locked.value)
    }
}
