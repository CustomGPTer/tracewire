// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.data.Dns
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.firewall.AppRule
import uk.jj.tracewire.firewall.Decide
import uk.jj.tracewire.firewall.Net
import uk.jj.tracewire.firewall.NewApps
import uk.jj.tracewire.firewall.Rules
import uk.jj.tracewire.firewall.SiteRule
import uk.jj.tracewire.firewall.Situation
import uk.jj.tracewire.intel.Cat
import uk.jj.tracewire.service.Ask
import uk.jj.tracewire.service.Fired
import uk.jj.tracewire.service.Monitor
import uk.jj.tracewire.service.Watchdog
import uk.jj.tracewire.ui.cleanDomain
import uk.jj.tracewire.ui.siteOf

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class Stage4Test {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private lateinit var g: Graph
    private val now = 1_800_000_000_000L
    private val wifi = Situation(Net.WIFI, false, true, null, now)
    private val mobile = Situation(Net.MOBILE, false, true, null, now)

    @Before fun setUp() {
        ctx.getSharedPreferences("tracewire", 0).edit().clear().commit()
        g = Graph(ctx, null)
    }

    private fun v(r: Rules, uid: Int = 10300, domain: String? = "cdn.example.com", cat: Cat? = null, cc: String? = "US", named: Boolean = true, s: Situation = wifi) =
        Decide.verdict(r, uid, domain, cat, cc, named, s)

    @Test fun networkScreenAndBackgroundRules() {
        val r = Rules(apps = mapOf(10300 to AppRule(10300, mobile = false, screenOff = false, background = false)))
        assertNull(v(r))
        assertEquals("Mobile data is off for this app", v(r, s = mobile))
        assertEquals("Off while the screen is off", v(r, s = wifi.copy(screenOn = false)))
        assertEquals("Off when not on screen", v(r, s = wifi.copy(foreground = 10999)))
        assertNull("allowed while it's the app on screen", v(r, s = wifi.copy(foreground = 10300)))
        assertNull("not known which app is on screen: don't guess", v(r, s = wifi.copy(foreground = null)))
        val roam = Rules(apps = mapOf(10300 to AppRule(10300, roaming = false)))
        assertNull(v(roam, s = mobile))
        assertEquals("Roaming is off for this app", v(roam, s = mobile.copy(roaming = true)))
        assertNull("roaming only matters on mobile data", v(roam, s = wifi.copy(roaming = true)))
    }

    @Test fun allowForAWhileBeatsEverythingThenEnds() {
        val r = Rules(apps = mapOf(10300 to AppRule(10300, wifi = false, mobile = false, until = now + 60_000)), lockdown = true)
        assertNull(v(r))
        assertEquals("Lockdown is on", v(r, s = wifi.copy(now = now + 61_000)))
    }

    @Test fun lockdownLeavesAndroidAndChosenAppsOnline() {
        val r = Rules(apps = mapOf(10301 to AppRule(10301, lockdownOk = true)), lockdown = true)
        assertEquals("Lockdown is on", v(r, uid = 10300))
        assertNull(v(r, uid = 10301))
        assertNull("Android's own services keep working", v(r, uid = 1000))
    }

    @Test fun sitesMostSpecificWinsAndAppBeatsEveryApp() {
        val sites = listOf(
            SiteRule("example.com", -1, true),
            SiteRule("cdn.example.com", -1, false),
            SiteRule("cdn.example.com", 10300, true),
        )
        val r = Rules(sites = sites)
        assertEquals("You blocked example.com", v(r, uid = 10301, domain = "www.example.com"))
        assertNull("a more specific allow wins", v(r, uid = 10301, domain = "img.cdn.example.com"))
        assertEquals("You blocked cdn.example.com", v(r, uid = 10300, domain = "img.cdn.example.com"))
        assertNull("not a sub-domain", v(r, domain = "notexample.com"))
        assertNull("waits for the name before applying site rules", v(r, domain = "www.example.com", named = false))
        assertEquals("You blocked example.com", v(r, uid = 10301, domain = "WWW.Example.COM."))
    }

    @Test fun trackerBlockerWithExceptionsAndAllowRules() {
        val r = Rules(blockTrackers = true, apps = mapOf(10301 to AppRule(10301, trackersOk = true)))
        assertEquals("Advertising blocked", v(r, domain = "ads.x.com", cat = Cat.ADS))
        assertEquals("Analytics blocked", v(r, domain = "t.x.com", cat = Cat.ANALYTICS))
        assertNull("CDNs aren't trackers", v(r, cat = Cat.CDN))
        assertNull("exception for this app", v(r, uid = 10301, domain = "ads.x.com", cat = Cat.ADS))
        assertNull(v(r.copy(sites = listOf(SiteRule("x.com", -1, false))), domain = "ads.x.com", cat = Cat.ADS))
        assertNull(v(r.copy(blockTrackers = false), domain = "ads.x.com", cat = Cat.ADS))
    }

    @Test fun countriesAndNewApps() {
        val r = Rules(countries = setOf("RU"))
        assertEquals("Servers in Russia are blocked", v(r, cc = "RU", named = false))
        assertNull(v(r, cc = "GB"))
        val n = Rules(newApps = NewApps.BLOCK_ASK)
        val s = wifi.copy(isNewApp = { it == 10300 })
        assertEquals(Decide.WAITING, v(n, s = s))
        assertNull("apps from before stay online", v(n, uid = 10301, s = s))
        assertNull("once allowed it's online", v(n.copy(apps = mapOf(10300 to AppRule(10300, approved = true))), s = s))
        assertNull("other policies don't hold new apps back", v(Rules(), s = s))
    }

    @Test fun rulesAreSavedAndRestored() {
        val fw = g.firewall
        var changes = 0
        fw.onChange { changes++ }
        fw.update(10300) { it.copy(mobile = false, trackersOk = true) }
        fw.setSite("Ads.Example.com.", -1, true)
        fw.setCountry("CN", true)
        fw.setBlockTrackers(true); fw.setLockdown(true); fw.setNewApps(NewApps.BLOCK_ASK)
        assertEquals(6, changes)
        val again = uk.jj.tracewire.firewall.Firewall(g.db, g.settings, null).rules.value
        assertEquals(AppRule(10300, mobile = false, trackersOk = true), again.app(10300))
        assertEquals(listOf(SiteRule("ads.example.com", -1, true)), again.sites)
        assertEquals(setOf("CN"), again.countries)
        assertTrue(again.blockTrackers && again.lockdown); assertEquals(NewApps.BLOCK_ASK, again.newApps)
        // Back to default: the row goes, so the app counts as untouched.
        fw.update(10300) { AppRule(10300) }
        assertTrue(g.db.loadRules().first.isEmpty())
        fw.removeSite("ads.example.com", -1); fw.setCountry("CN", false)
        assertTrue(fw.rules.value.sites.isEmpty() && fw.rules.value.countries.isEmpty())
        // Clearing history never removes rules.
        fw.blockAll(10305)
        g.db.clearAll()
        assertTrue(fw.app(10305).blocksAll)
        g.firewall.reload(); assertTrue(g.firewall.app(10305).blocksAll)
    }

    @Test fun firewallAsksForTheOwnerWhenItNeedsIt() {
        g.firewall.setBlockTrackers(true)
        // Not yet labelled: the firewall looks the owner up itself from the offline list.
        val fresh = flow(10300, "stats.g.doubleclick.net", 0, 0)
        assertEquals("Advertising blocked", g.firewall.verdict(fresh, true))
        assertEquals("Google", fresh.company)
        assertEquals("Analytics blocked", g.firewall.verdict(flow(10300, "www.google-analytics.com", 0, 0), true))
        assertNull(g.firewall.verdict(flow(10300, "en.wikipedia.org", 0, 0), true))
        assertNull("name not known yet: wait", g.firewall.verdict(flow(10300, "stats.g.doubleclick.net", 0, 0), false))
        val dns = flow(10300, "ads.example.net", 0, 0).apply { cat = "A"; appProto = "DNS" }
        assertNull("lookups are never blocked", g.firewall.verdict(dns, true))
    }

    @Test fun allowFifteenMinutesAndApprove() {
        val fw = g.firewall
        fw.blockAll(10300)
        fw.allowFor(10300, 15, now = now)
        assertEquals(now + 15 * 60_000L, fw.app(10300).until)
        assertTrue(fw.app(10300).blocksAll)
        fw.approve(10300)
        val a = fw.app(10300)
        assertTrue(a.approved && a.wifi && a.mobile)
    }

    @Test fun waitingNewAppAlwaysAsksEvenWhileLearning() {
        val posted = ArrayList<Fired>()
        g.settings.markWatched(now)
        val dog = Watchdog(g.db, g.settings, g.apps, g.monitor, null, { "GB" }, { posted += it }, { now })
        val r = flow(10400, "api.new.app", 0, 0, state = FlowRecord.ST_BLOCKED).apply { error = Decide.WAITING }
        dog.onBatch(Monitor.Batch(emptyList(), listOf(r), now), true)
        assertEquals(1, posted.size)
        assertEquals(Ask.WAITING, posted[0].ask); assertEquals(10400, posted[0].uid)
        // Only once, however many times it retries.
        dog.onBatch(Monitor.Batch(emptyList(), listOf(r, r), now + 1000), true)
        assertEquals(1, posted.size)
    }

    @Test fun newAppNotificationCarriesBlockButtonOnlyWhenTelling() {
        val posted = ArrayList<Fired>()
        g.settings.markWatched(now - 2 * 86_400_000L)
        val dog = Watchdog(g.db, g.settings, g.apps, g.monitor, null, { "GB" }, { posted += it }, { now })
        dog.onBatch(Monitor.Batch(listOf(flow(10500, "a.b", 1, 1)), emptyList(), now), true)
        assertEquals(Ask.ALLOW_BLOCK, posted.single().ask)
        g.firewall.setNewApps(NewApps.ALLOW_SILENT)
        dog.onBatch(Monitor.Batch(listOf(flow(10501, "a.b", 1, 1)), emptyList(), now), true)
        assertEquals(1, posted.size)
    }

    @Test fun dnsChoiceDefaultsToQuad9() {
        assertEquals(Dns.QUAD9, g.settings.v.dns)
        assertEquals("https://dns.quad9.net/dns-query", Dns.QUAD9.url)
        g.settings.setDns(Dns.MULLVAD); assertEquals(Dns.MULLVAD, g.settings.v.dns)
        assertNull(Dns.OFF.url)
    }

    @Test fun typedSitesAreTidied() {
        assertEquals("example.com", cleanDomain(" https://Example.com/path?x=1 "))
        assertEquals("ads.example.com", cleanDomain("*.ads.example.com"))
        assertEquals("example.com", cleanDomain("example.com:8443"))
        assertNull(cleanDomain("not a site")); assertNull(cleanDomain("localhost"))
        assertEquals("example.co.uk", siteOf("ads.api.example.co.uk"))
        assertEquals("example.com", siteOf("a.b.example.com"))
        assertEquals("example.com", siteOf("example.com"))
    }

    @Test fun upgradeFrom3To4KeepsHistoryAndAddsRules() {
        val name = "v3-" + System.nanoTime() + ".db"
        Db(ctx, name).use { db -> db.saveFlows(listOf(uk.jj.tracewire.data.FlowRow.of(flow(10300, "x.example", 5, 5, state = FlowRecord.ST_CLOSED)))) }
        // Roll it back to a version-3 file without the rule tables.
        val path = ctx.getDatabasePath(name)
        SQLiteDatabase.openDatabase(path.path, null, SQLiteDatabase.OPEN_READWRITE).use { d ->
            d.execSQL("DROP TABLE rules_app"); d.execSQL("DROP TABLE rules_site"); d.execSQL("DROP TABLE rules_country"); d.version = 3
        }
        Db(ctx, name).use { db ->
            assertEquals(1, db.recent(10).size)
            db.saveAppRule(AppRule(10300, wifi = false))
            assertFalse(db.loadRules().first.single().wifi)
            db.saveFlows(listOf(uk.jj.tracewire.data.FlowRow.of(flow(10300, "y.example", 0, 0, state = FlowRecord.ST_BLOCKED).apply { error = "Wi-Fi is off for this app" })))
            assertEquals(1, db.blockedSince(0)); assertEquals(1, db.blocked(0).size)
        }
    }
}
