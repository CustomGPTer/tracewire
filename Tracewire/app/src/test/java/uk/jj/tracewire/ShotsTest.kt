// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import uk.jj.tracewire.engine.FlowRecord

import uk.jj.tracewire.data.FlowRow

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import uk.jj.tracewire.data.Intro
import uk.jj.tracewire.data.ThemeMode
import uk.jj.tracewire.service.Monitor
import uk.jj.tracewire.ui.Opening
import uk.jj.tracewire.ui.Root
import uk.jj.tracewire.ui.theme.TracewireTheme
import java.io.File

/** Draws the main screens to app/build/shots so they can be checked by eye. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi")
class ShotsTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<TracewireApp>()
    private val dir = File("build/shots").apply { mkdirs() }

    private fun shot(name: String) {
        // Draw the window straight to a bitmap (Robolectric never signals a redraw for captureToImage).
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Before fun setUp() {
        java.util.Locale.setDefault(java.util.Locale.UK)
        app.graph.settings.setIntro(Intro.OFF)
        app.graph.settings.setListsAuto(false)
        // Phones start without "Usage access", so the app shows its own record until it is allowed.
        shadowOf(app.getSystemService(android.app.AppOpsManager::class.java))
            .setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_IGNORED)
        installFakeApps(app)
    }

    @Test fun opening() {
        rule.mainClock.autoAdvance = false
        rule.setContent { TracewireTheme(ThemeMode.DARK) { Opening(short = false) {} } }
        for (ms in listOf(250L, 700L, 1100L, 1900L)) {
            rule.mainClock.advanceTimeBy(if (ms == 250L) 250 else ms - listOf(250L, 700L, 1100L, 1900L).let { it[it.indexOf(ms) - 1] })
            shot("01_opening_${ms}ms")
        }
    }

    @Test fun onboarding() {
        app.graph.settings.setOnboarded(false)
        rule.mainClock.autoAdvance = false
        rule.setContent { Root(skipIntro = true) }
        rule.mainClock.advanceTimeBy(900); shot("02_setup_1")
        rule.onNodeWithText("Next").performClick(); rule.mainClock.advanceTimeBy(1500); shot("02_setup_2")
        rule.onNodeWithText("Next").performClick(); rule.mainClock.advanceTimeBy(1500); shot("02_setup_3")
    }

    @Test fun homeStopped() {
        app.graph.settings.setOnboarded(true)
        rule.mainClock.autoAdvance = false
        rule.setContent { Root(skipIntro = true) }
        rule.mainClock.advanceTimeBy(1500); shot("03_home_empty")
    }

    /** 1.0.1: after watching stops, Home and Live still show the day's saved connections, with repeated lookups shown once. */
    @Test fun historyAfterStopping() {
        app.graph.settings.setTheme(ThemeMode.LIGHT)
        app.graph.settings.setOnboarded(true)
        val now = System.currentTimeMillis()
        val ev = 10100; val gps = 10200
        fun dns(uid: Int, host: String, at: Long, direct: Boolean) = flow(uid, host, 38, 120, port = 53, start = at, state = FlowRecord.ST_CLOSED,
            dst = if (direct) "41.217.204.10" else "10.111.222.53").apply { appProto = "DNS" }
        val rows = listOf(
            dns(gps, "mtalk.google.com", now - 4 * 3_600_000L, false), dns(gps, "mtalk.google.com", now - 4 * 3_600_000L - 8, false),
            dns(ev, "cp.expressapisv2.net", now - 4 * 3_600_000L - 60_000, true), dns(ev, "cp.expressapisv2.net", now - 4 * 3_600_000L - 60_010, true),
            dns(ev, "www.expressvpn.com", now - 4 * 3_600_000L - 120_000, true), dns(ev, "www.expressvpn.com", now - 4 * 3_600_000L - 120_010, true),
            flow(10300, "news.example.org", 30_000, 2_100_000, start = now - 5 * 3_600_000L, state = FlowRecord.ST_CLOSED, dst = "51.15.0.1"),
        ).map { f ->
            val r = FlowRow.of(f).copy(end = f.startMs + 40)
            if (f.dstIp.toString().startsWith("41.")) r.copy(country = "NG", asn = 37125, org = "Layer3 Limited - Layer3", company = "Layer3") else app.graph.intel.enrich(r)
        }
        app.graph.db.saveFlows(rows)
        rule.setContent { Root(skipIntro = true) }
        rule.waitForIdle()
        rule.onNodeWithTag("home_list").performScrollToNode(hasText("Latest connections"))
        rule.waitUntil(5_000) { rule.onAllNodesWithText("news.example.org").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("home_list").performScrollToNode(hasText("news.example.org")); rule.waitForIdle(); shot("90_home_latest_stopped")
        rule.onNodeWithTag("tab_LIVE").performClick(); rule.waitForIdle()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("cp.expressapisv2.net").fetchSemanticsNodes().isNotEmpty() }; shot("91_live_history")
        rule.onAllNodesWithText("cp.expressapisv2.net")[0].performClick(); rule.waitForIdle()
        rule.onNodeWithTag("conn_scroll").performScrollToNode(hasText("Who's behind it", substring = true, ignoreCase = true)); rule.waitForIdle(); shot("92_lookup_who")
    }

    private fun screens(prefix: String) {
        app.graph.settings.setOnboarded(true)
        seedTraffic(app)
        app.graph.monitor.setStatus(Monitor.Status(Monitor.Phase.RUNNING, System.currentTimeMillis() - 3_725_000))
        rule.mainClock.autoAdvance = false
        rule.setContent { Root(skipIntro = true) }
        rule.mainClock.advanceTimeBy(1800); shot("${prefix}_home")
        rule.onNodeWithTag("tab_MAP").performClick(); rule.mainClock.advanceTimeBy(1800); shot("${prefix}_map")
        rule.onNodeWithTag("tab_LIVE").performClick(); rule.mainClock.advanceTimeBy(1500); shot("${prefix}_live")
        rule.onAllNodesWithText("cdn.photoshare.example")[0].performClick(); rule.mainClock.advanceTimeBy(1500); shot("${prefix}_connection")
        rule.onNodeWithTag("conn_scroll").performScrollToNode(hasText("Who's behind it", substring = true, ignoreCase = true)); rule.mainClock.advanceTimeBy(600); shot("${prefix}_connection_who")
        app.graph.deepLink.value = "app:10100"; rule.mainClock.advanceTimeBy(1800); shot("${prefix}_app")
        repeat(2) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(800) }
        rule.onNodeWithTag("tab_APPS").performClick(); rule.mainClock.advanceTimeBy(1500); shot("${prefix}_apps")
        // Stage 3 screens
        app.graph.settings.setPlan(uk.jj.tracewire.data.Plan(true, 5_000_000_000L, 14))
        rule.onNodeWithTag("tab_HOME").performClick(); rule.mainClock.advanceTimeBy(1200)
        app.graph.deepLink.value = "plan"; rule.mainClock.advanceTimeBy(2000); shot("${prefix}_plan")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(800)
        app.graph.deepLink.value = "alerts"; rule.mainClock.advanceTimeBy(1500); shot("${prefix}_alerts")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(800)
        app.graph.deepLink.value = "night"; rule.mainClock.advanceTimeBy(2000); shot("${prefix}_night")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(800)
        rule.onNodeWithTag("tab_SETTINGS").performClick(); rule.mainClock.advanceTimeBy(1500)
        rule.mainClock.autoAdvance = true; rule.waitForIdle(); shot("${prefix}_settings")
        rule.mainClock.autoAdvance = false
        app.graph.deepLink.value = "usage"; rule.mainClock.advanceTimeBy(2000); shot("${prefix}_usage")
    }

    private fun protection(prefix: String) {
        app.graph.settings.setOnboarded(true)
        seedTraffic(app)
        seedProtection(app)
        app.graph.monitor.setStatus(Monitor.Status(Monitor.Phase.RUNNING, System.currentTimeMillis() - 3_725_000))
        rule.mainClock.autoAdvance = false
        rule.setContent { Root(skipIntro = true) }
        rule.mainClock.advanceTimeBy(2200); shot("${prefix}_home")
        app.graph.deepLink.value = "protection"; rule.mainClock.advanceTimeBy(2400); shot("${prefix}_protection")
        rule.onNodeWithTag("protection_list").performScrollToIndex(2); rule.mainClock.advanceTimeBy(800); shot("${prefix}_protection_2")
        rule.onNodeWithTag("protection_list").performScrollToIndex(4); rule.mainClock.advanceTimeBy(800); shot("${prefix}_protection_3")
        rule.onNodeWithTag("protection_list").performScrollToIndex(7); rule.mainClock.advanceTimeBy(800); shot("${prefix}_protection_4")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(800)
        app.graph.deepLink.value = "app:10200"; rule.mainClock.advanceTimeBy(1800)
        rule.onNodeWithTag("app_detail").performScrollToIndex(2); rule.mainClock.advanceTimeBy(900); shot("${prefix}_app_firewall")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(800)
        app.graph.deepLink.value = "app:10100"; rule.mainClock.advanceTimeBy(1500)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(800)
        app.graph.firewall.setLockdown(true)
        app.graph.deepLink.value = "protection"; rule.mainClock.advanceTimeBy(2400); shot("${prefix}_lockdown")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(800)
        app.graph.firewall.setLockdown(false)
        rule.onNodeWithTag("tab_LIVE").performClick(); rule.mainClock.advanceTimeBy(1200)
        rule.onAllNodesWithText("Blocked")[0].performClick(); rule.mainClock.advanceTimeBy(1500); shot("${prefix}_live_blocked")
        rule.onAllNodesWithText("forecast.weathernow.example")[0].performClick(); rule.mainClock.advanceTimeBy(1500)
        rule.onNodeWithTag("conn_scroll").performScrollToIndex(2); rule.mainClock.advanceTimeBy(600); shot("${prefix}_conn_blocked")
    }

    private fun finishing(prefix: String) {
        app.graph.settings.setOnboarded(true)
        seedTraffic(app)
        seedProtection(app)
        app.graph.monitor.setStatus(Monitor.Status(Monitor.Phase.RUNNING, System.currentTimeMillis() - 3_725_000))
        rule.mainClock.autoAdvance = false
        rule.setContent { Root(skipIntro = true) }
        rule.mainClock.advanceTimeBy(1500)
        app.graph.deepLink.value = "export"; rule.mainClock.advanceTimeBy(1500); shot("${prefix}_export")
        app.graph.pcap.start()
        repeat(40) { app.graph.pcap.write(ByteArray(1400), 0, 1400, System.currentTimeMillis() + it * 600L) }
        rule.onNodeWithTag("export_list").performScrollToIndex(3); rule.mainClock.advanceTimeBy(1200); shot("${prefix}_capture")
        app.graph.pcap.stop()
        rule.mainClock.advanceTimeBy(800); shot("${prefix}_capture_done")
        app.graph.pcap.delete()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.mainClock.advanceTimeBy(800)
        app.graph.settings.setLock(true)
        rule.onNodeWithTag("tab_SETTINGS").performClick(); rule.mainClock.advanceTimeBy(1200)
        rule.onNodeWithTag("settings_list").performScrollToIndex(6); rule.mainClock.advanceTimeBy(800); shot("${prefix}_settings_security")
        app.graph.locked.value = true; rule.mainClock.advanceTimeBy(1500); shot("${prefix}_locked")
        app.graph.locked.value = false; app.graph.settings.setLock(false)
    }

    @Test fun darkFinishing() { app.graph.settings.setTheme(ThemeMode.DARK); finishing("70_dark") }

    @Test fun lightFinishing() { app.graph.settings.setTheme(ThemeMode.LIGHT); finishing("80_light") }

    @Test fun darkProtection() { app.graph.settings.setTheme(ThemeMode.DARK); protection("30_dark") }

    @Test fun lightProtection() { app.graph.settings.setTheme(ThemeMode.LIGHT); protection("40_light") }

    @Test fun darkScreens() { app.graph.settings.setTheme(ThemeMode.DARK); screens("10_dark") }

    @Test fun lightScreens() { app.graph.settings.setTheme(ThemeMode.LIGHT); screens("20_light") }
}
