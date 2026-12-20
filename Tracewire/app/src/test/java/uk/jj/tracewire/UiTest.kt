// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import uk.jj.tracewire.data.FlowRow

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasText
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import uk.jj.tracewire.data.Intro
import uk.jj.tracewire.data.ThemeMode
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.service.TracewireVpn
import uk.jj.tracewire.ui.Root

/** Installs pretend apps so names show up as they would on a phone. */
fun installFakeApps(app: TracewireApp) {
    val pm = shadowOf(app.packageManager)
    listOf(10100 to ("com.example.photos" to "Photo Share"), 10200 to ("com.example.weather" to "Weather Now"), 10300 to ("com.example.news" to "News Daily"))
        .forEach { (uid, p) ->
            val ai = ApplicationInfo().apply { packageName = p.first; this.uid = uid; nonLocalizedLabel = p.second; flags = 0 }
            pm.installPackage(PackageInfo().apply { packageName = p.first; applicationInfo = ai })
            pm.setPackagesForUid(uid, p.first)
        }
    app.graph.apps.forget()
}

/** Puts a realistic set of connections into the monitor. */
fun seedTraffic(app: TracewireApp) {
    val e = fakeEngine()
    val c = app.graph.monitor.Collector(e, flushEvery = 1)
    val now = System.currentTimeMillis()
    listOf(
        flow(10100, "cdn.photoshare.example", 42_000, 18_400_000, start = now - 4000, dst = "151.101.1.140"),
        flow(10100, "graph.facebook.com", 12_000, 260_000, start = now - 9000, dst = "157.240.221.35"),
        flow(10100, "app-measurement.com", 6_000, 9_000, start = now - 7000, dst = "2a00:1450:4009:81f::200e"),
        flow(10200, "forecast.weathernow.example", 3_000, 880_000, start = now - 15000, dst = "212.58.244.22"),
        flow(10200, "d.applovin.com", 4_000, 31_000, start = now - 5000, dst = "52.29.10.4"),
        flow(10300, "securepubads.g.doubleclick.net", 9_000, 41_000, start = now - 2000, dst = "142.250.200.2"),
    ).forEach { e.active[it.id] = it }
    listOf(
        flow(10300, "news.example.org", 30_000, 2_100_000, start = now - 120_000, state = FlowRecord.ST_CLOSED, dst = "51.15.0.1"),
        flow(10100, "api.photoshare.example", 22_000, 340_000, start = now - 3_600_000, state = FlowRecord.ST_CLOSED, dst = "151.101.1.140"),
        flow(10100, "api.photoshare.example", 18_000, 120_000, start = now - 3_000_000, state = FlowRecord.ST_CLOSED, dst = "151.101.1.140"),
        flow(10100, "graph.facebook.com", 9_000, 30_000, start = now - 2_400_000, state = FlowRecord.ST_CLOSED, dst = "31.13.64.35"),
        flow(10100, "cdn.photoshare.example", 4_000, 6_100_000, start = now - 1_800_000, state = FlowRecord.ST_CLOSED, dst = "151.101.1.140"),
        flow(10300, "images.example.org", 8_000, 900_000, start = now - 110_000, state = FlowRecord.ST_CLOSED, dst = "1.0.16.5"),
        flow(1051, "time.example.net", 120, 240, port = 53, start = now - 60_000, state = FlowRecord.ST_CLOSED).apply { appProto = "DNS" },
        flow(10200, null, 0, 0, port = 8443, start = now - 30_000, state = FlowRecord.ST_FAILED, dst = "103.21.244.9").apply { error = "Connection refused" },
    ).forEach { it.endMs = now - 1000; e.finished.add(it) }
    c.collect()
    // Stage 3: last night's activity, some mobile data, and a couple of alerts.
    val w = uk.jj.tracewire.service.Night.lastNight(java.time.LocalDateTime.now(), 23, 7)
    val night = listOf(
        flow(10300, "news.example.org", 40_000, 38_000_000, start = w.from + 3_600_000L * 2, state = FlowRecord.ST_CLOSED, dst = "51.15.0.1"),
        flow(10100, "graph.facebook.com", 9_000, 120_000, start = w.from + 3_600_000L * 4, state = FlowRecord.ST_CLOSED, dst = "157.240.221.35"),
        flow(10100, "cdn.photoshare.example", 12_000, 14_000_000, start = w.from + 3_600_000L * 5, state = FlowRecord.ST_CLOSED, dst = "151.101.1.140"),
        flow(10200, "d.applovin.com", 2_000, 18_000, start = w.from + 3_600_000L * 6, state = FlowRecord.ST_CLOSED, dst = "52.29.10.4"),
    )
    night.forEach { it.endMs = it.startMs + 60_000; app.graph.intel.enrich(it) }
    app.graph.db.saveFlows(night.map { uk.jj.tracewire.data.FlowRow.of(it) })
    app.graph.db.addUsage(mapOf((uk.jj.tracewire.data.Days.today() to 10100) to longArrayOf(0, 0, 0, 16_200_000L)))
    app.graph.monitor.loadToday()
    val t = System.currentTimeMillis()
    app.graph.db.addAlert(t - 3_600_000L, uk.jj.tracewire.service.Watchdog.NEW_COUNTRY, 10300, "News Daily reached Japan", "The first time this app has used a server in 🇯🇵 Japan: images.example.org (Arteria).", "JP")
    app.graph.db.addAlert(t - 600_000L, uk.jj.tracewire.service.Watchdog.BACKGROUND, 10100, "Photo Share used 24.6 MB with the screen off", "While the phone wasn't being used. Tap to see where it went.")
    app.graph.alertsVersion.value++
    e.totalDown.addAndGet(1_400_000); e.totalUp.addAndGet(60_000)
    Thread.sleep(5); c.collect()
}

/** Stage 4: some rules and the connections they blocked today. */
fun seedProtection(app: TracewireApp) {
    val fw = app.graph.firewall
    fw.setBlockTrackers(true)
    fw.update(10200) { it.copy(mobile = false, screenOff = false) }
    fw.update(10100) { it.copy(lockdownOk = true) }
    fw.update(10300) { it.copy(trackersOk = false, lockdownOk = true) }
    fw.setSite("tiktokv.example", -1, true)
    fw.setSite("ads.photoshare.example", 10100, true)
    fw.setCountry("RU", true)
    val now = System.currentTimeMillis()
    val blocked = buildList {
        repeat(9) { i -> add(flow(10300, "securepubads.g.doubleclick.net", 0, 0, start = now - 60_000L * (i + 1), state = FlowRecord.ST_BLOCKED, dst = "142.250.200.2").apply { error = "Advertising blocked" }) }
        repeat(5) { i -> add(flow(10100, "app-measurement.com", 0, 0, start = now - 90_000L * (i + 1), state = FlowRecord.ST_BLOCKED, dst = "142.250.180.14").apply { error = "Analytics blocked" }) }
        repeat(3) { i -> add(flow(10200, "d.applovin.com", 0, 0, start = now - 120_000L * (i + 1), state = FlowRecord.ST_BLOCKED, dst = "52.29.10.4").apply { error = "Advertising blocked" }) }
        add(flow(10200, "forecast.weathernow.example", 0, 0, start = now - 30_000L, state = FlowRecord.ST_BLOCKED, dst = "212.58.244.22").apply { error = "Mobile data is off for this app" })
        add(flow(10100, "ads.photoshare.example", 0, 0, start = now - 45_000L, state = FlowRecord.ST_BLOCKED, dst = "151.101.1.140").apply { error = "You blocked ads.photoshare.example" })
    }
    blocked.forEach { it.endMs = it.startMs; app.graph.intel.enrich(it) }
    app.graph.db.saveFlows(blocked.map { uk.jj.tracewire.data.FlowRow.of(it) })
    repeat(10) { app.graph.monitor.historyChanged() }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi")
class UiTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<TracewireApp>()

    @Before fun setUp() {
        java.util.Locale.setDefault(java.util.Locale.UK)
        app.graph.settings.setIntro(Intro.OFF)
        app.graph.settings.setListsAuto(false)
        // Phones start without "Usage access", so the app shows its own record until it is allowed.
        shadowOf(app.getSystemService(android.app.AppOpsManager::class.java))
            .setMode(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_IGNORED)
        installFakeApps(app)
    }

    @Test fun onboardingWalksThroughToHome() {
        app.graph.settings.setOnboarded(false)
        rule.setContent { Root(skipIntro = true) }
        rule.onNodeWithText("See every connection").assertIsDisplayed()
        rule.onNodeWithText("Next").performClick(); rule.waitForIdle()
        rule.onNodeWithText("It all stays on your phone").assertIsDisplayed()
        rule.onNodeWithText("Next").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Ready when you are").assertIsDisplayed()
        rule.onNodeWithText("Not now").performClick(); rule.waitForIdle()
        assertTrue(app.graph.settings.v.onboarded)
        rule.onNodeWithText("Not watching").assertIsDisplayed()
    }

    @Test fun startButtonStartsTheMonitor() {
        app.graph.settings.setOnboarded(true)
        org.robolectric.shadows.ShadowVpnService.setPrepareResult(null) // VPN already allowed
        rule.setContent { Root(skipIntro = true) }
        rule.onNodeWithText("Start watching").performClick(); rule.waitForIdle()
        val started = shadowOf(app).nextStartedService
        assertEquals(TracewireVpn.ACTION_START, started.action)
        assertEquals(TracewireVpn::class.java.name, started.component!!.className)
    }

    @Test fun everyScreenWithTraffic() {
        app.graph.settings.setOnboarded(true)
        seedTraffic(app)
        rule.setContent { Root(skipIntro = true) }
        // Home
        rule.onNodeWithTag("home_list").performScrollToNode(hasText("Top apps today"))
        rule.onNodeWithText("Top apps today").assertExists()
        rule.onAllNodesWithText("Photo Share").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        // Live
        rule.onNodeWithTag("tab_LIVE").performClick(); rule.waitForIdle()
        rule.onNodeWithText("OPEN NOW · 6").assertExists()
        rule.onAllNodesWithText("cdn.photoshare.example")[0].performClick(); rule.waitForIdle()
        rule.onNodeWithText("Connection").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("Fastly").fetchSemanticsNodes().isNotEmpty())  // who is behind it
        rule.onNodeWithText("🇺🇸  United States").assertExists()
        rule.onNodeWithTag("conn_scroll").performScrollToNode(hasText("Secure web (HTTPS)"))
        rule.onNodeWithText("Name sent by the app when opening the secure connection").assertExists()
        rule.onNodeWithText("Photo Share").performClick(); rule.waitForIdle()     // into the app
        rule.onNodeWithText("Privacy grade").assertExists()
        rule.onNodeWithText("Talks to 2 advertising or analytics companies", substring = true).assertExists()
        rule.onNodeWithText("Activity today").assertExists()
        // back twice to the tabs
        repeat(2) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        // search and filters on Live
        rule.onNodeWithTag("tab_LIVE").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Failed").performClick(); rule.waitForIdle()
        rule.onNodeWithText("The server refused the connection").assertDoesNotExist()
        rule.onAllNodesWithText("failed", substring = true).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        rule.onNodeWithText("All").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("search").performTextInput("weather"); rule.waitForIdle()
        rule.onNodeWithText("forecast.weathernow.example").assertExists()
        rule.onNodeWithText("cdn.photoshare.example").assertDoesNotExist()
        // Map
        rule.onNodeWithTag("tab_MAP").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Ireland", substring = true).assertExists()
        rule.onNodeWithText("Germany").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Apps talking to Germany", substring = true, ignoreCase = true).assertExists()
        rule.onNodeWithContentDescription("Close").performClick(); rule.waitForIdle()
        // Trackers filter
        rule.onNodeWithTag("tab_LIVE").performClick(); rule.waitForIdle()
        rule.onNodeWithTag("search").performTextClearance()
        rule.onNodeWithText("Trackers").performClick(); rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("graph.facebook.com").fetchSemanticsNodes().size >= 2)  // open one and earlier ones
        rule.onNodeWithText("forecast.weathernow.example").assertDoesNotExist()
        rule.onNodeWithText("All").performClick(); rule.waitForIdle()
        // Apps
        rule.onNodeWithTag("tab_APPS").performClick(); rule.waitForIdle()
        rule.onNodeWithText("News Daily").assertExists()
        // Settings
        rule.onNodeWithTag("tab_SETTINGS").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Live speed in the notification").performClick(); rule.waitForIdle()
        assertFalse(app.graph.settings.v.notifSpeed)
        rule.onNodeWithTag("settings_list").performScrollToNode(hasText("Light"))
        rule.onNodeWithText("Light").performClick(); rule.waitForIdle()
        assertEquals(ThemeMode.LIGHT, app.graph.settings.v.theme)
        rule.onNodeWithTag("settings_list").performScrollToNode(hasText("Clear all history"))
        rule.onNodeWithText("Clear all history").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Clear").performClick(); rule.waitForIdle()
        assertTrue(app.graph.db.recent(100).isEmpty())
    }

    @Test fun homeShowsSavedConnectionsWhenNotWatching() {
        app.graph.settings.setOnboarded(true)
        val now = System.currentTimeMillis()
        val saved = listOf(
            flow(10100, "cp.expressapisv2.net", 38, 90, port = 53, start = now - 4 * 3_600_000L, state = FlowRecord.ST_CLOSED).apply { appProto = "DNS" },
            flow(10100, "cp.expressapisv2.net", 38, 90, port = 53, start = now - 4 * 3_600_000L - 10, state = FlowRecord.ST_CLOSED).apply { appProto = "DNS" },
            flow(10300, "news.example.org", 30_000, 2_100_000, start = now - 5 * 3_600_000L, state = FlowRecord.ST_CLOSED, dst = "51.15.0.1"),
        ).map { FlowRow.of(it).copy(end = it.startMs + 40) }
        app.graph.db.saveFlows(saved)
        rule.setContent { Root(skipIntro = true) }
        rule.onNodeWithTag("home_list").performScrollToNode(hasText("Latest connections"))
        rule.onNodeWithTag("home_list").performScrollToNode(hasText("news.example.org"))
        rule.onNodeWithText("Not watching now. These are the last ones saved.").assertExists()
        assertEquals(1, rule.onAllNodesWithText("cp.expressapisv2.net").fetchSemanticsNodes().size)  // the IPv4 and IPv6 asks shown once
        rule.onNodeWithText("DNS ×2", substring = true).assertExists()
    }

    @Test fun stage3Screens() {
        app.graph.settings.setOnboarded(true)
        seedTraffic(app)
        rule.setContent { Root(skipIntro = true) }
        // Alerts from the bell
        rule.onNodeWithTag("bell").performClick(); rule.waitForIdle()
        rule.onNodeWithText("News Daily reached Japan").assertExists()
        rule.onNodeWithText("Photo Share used 24.6 MB with the screen off").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Privacy grade").assertExists()                       // straight to the app
        repeat(2) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        assertEquals(0, app.graph.db.unseenAlerts())
        // Data use, without usage access
        // The morning card shows before noon and can push the tile below the fold, so scroll to it first.
        rule.onNodeWithTag("home_list").performScrollToNode(hasTestTag("data_tile"))
        rule.onNodeWithTag("data_tile").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Allow usage access").assertExists()
        rule.onNodeWithText("Counted by Tracewire while watching").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        // Data plan: set 2 GB
        rule.onNodeWithTag("home_list").performScrollToNode(hasTestTag("plan_card")); rule.onNodeWithTag("plan_card").performClick(); rule.waitForIdle()
        rule.onNodeWithText("2 GB").performClick(); rule.waitForIdle()
        assertTrue(app.graph.settings.v.plan.enabled)
        assertEquals(2_000_000_000L, app.graph.settings.v.plan.allowance)
        rule.onNodeWithText("of 2.00 GB").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        // A notification asking for the night report
        app.graph.deepLink.value = "night"; rule.waitForIdle()
        rule.onNodeWithText("Apps awake overnight", substring = true, ignoreCase = true).assertExists()
        rule.onNodeWithText("News Daily").assertExists()
    }

    @Test fun protectionSwitchesAndAppFirewall() {
        app.graph.settings.setOnboarded(true)
        seedTraffic(app)
        rule.setContent { Root(skipIntro = true) }
        rule.onNodeWithTag("protection_card").performClick(); rule.waitForIdle()
        rule.onNodeWithText("connections blocked today").assertIsDisplayed()
        rule.onNodeWithTag("switch_trackers").performClick(); rule.waitForIdle()
        assertTrue(app.graph.firewall.rules.value.blockTrackers)
        rule.onNodeWithTag("protection_list").performScrollToNode(hasTestTag("sites_card"))
        rule.onNodeWithTag("site_input").performTextInput("https://Tracker.Example.net/pixel")
        rule.onNodeWithTag("site_add").performClick(); rule.waitForIdle()
        assertEquals(listOf("tracker.example.net"), app.graph.firewall.rules.value.sites.map { it.domain })
        rule.onNodeWithText("tracker.example.net").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        app.graph.deepLink.value = "app:10200"; rule.waitForIdle()
        rule.onNodeWithTag("app_detail").performScrollToNode(hasTestTag("app_firewall"))
        rule.onNodeWithTag("rule_Mobile").performClick(); rule.waitForIdle()
        assertFalse(app.graph.firewall.app(10200).mobile)
        rule.onNodeWithText("Some connections blocked").assertIsDisplayed()
        rule.onNodeWithTag("app_detail").performScrollToNode(hasTestTag("allow15"))
        rule.onNodeWithTag("allow15").performClick(); rule.waitForIdle()
        assertTrue(app.graph.firewall.app(10200).until > System.currentTimeMillis())
    }
}
