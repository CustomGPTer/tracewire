// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.data.Plan
import uk.jj.tracewire.data.PlanMath
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.service.Fired
import uk.jj.tracewire.service.Monitor
import uk.jj.tracewire.service.Night
import uk.jj.tracewire.service.Watchdog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class Stage3Test {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private lateinit var g: Graph
    private val utc = ZoneOffset.UTC

    @Before fun setUp() {
        ctx.getSharedPreferences("tracewire", 0).edit().clear().commit()
        g = Graph(ctx, null)
    }

    // ------------------------------------------------------------ plan

    @Test fun billingCycles() {
        val c = PlanMath.cycle(LocalDate.of(2026, 11, 23), 14)
        assertEquals(LocalDate.of(2026, 11, 14), c.start); assertEquals(LocalDate.of(2026, 12, 14), c.end); assertEquals(30, c.days)
        val before = PlanMath.cycle(LocalDate.of(2026, 11, 10), 14)
        assertEquals(LocalDate.of(2026, 10, 14), before.start); assertEquals(LocalDate.of(2026, 11, 14), before.end)
        // day 31 in a short month falls on its last day
        val feb = PlanMath.cycle(LocalDate.of(2027, 2, 28), 31)
        assertEquals(LocalDate.of(2027, 2, 28), feb.start); assertEquals(LocalDate.of(2027, 3, 31), feb.end)
        val jan = PlanMath.cycle(LocalDate.of(2027, 2, 27), 31)
        assertEquals(LocalDate.of(2027, 1, 31), jan.start); assertEquals(LocalDate.of(2027, 2, 28), jan.end)
        // billing day 1
        val first = PlanMath.cycle(LocalDate.of(2026, 12, 1), 1)
        assertEquals(LocalDate.of(2026, 12, 1), first.start); assertEquals(LocalDate.of(2027, 1, 1), first.end)
    }

    @Test fun forecast() {
        val plan = Plan(true, 10_000_000_000L, 1)  // 10 GB from the 1st
        // 11 days into a 30-day November with 5 GB used: pace 0.4545 GB/day -> 13.6 GB, runs out on day 22
        val now = LocalDateTime.of(2026, 11, 12, 0, 0).toInstant(utc)
        val f = PlanMath.forecast(5_000_000_000L, plan, now, utc)
        assertEquals(PlanMath.Status.OVER_PACE, f.status)
        assertTrue(kotlin.math.abs(f.projected - 13_636_363_636L) < 1_000_000L)
        assertEquals(LocalDate.of(2026, 11, 23), f.runOut)
        assertEquals(19, f.daysLeft)
        assertEquals((5_000_000_000L) / 19, f.perDayLeft)
        // light use: on track
        val ok = PlanMath.forecast(2_000_000_000L, plan, now, utc)
        assertEquals(PlanMath.Status.FINE, ok.status); assertNull(ok.runOut)
        // all used
        assertEquals(PlanMath.Status.USED_UP, PlanMath.forecast(10_500_000_000L, plan, now, utc).status)
        // unlimited never warns
        assertEquals(PlanMath.Status.FINE, PlanMath.forecast(99_000_000_000L, plan.copy(allowance = 0), now, utc).status)
    }

    // ------------------------------------------------------------ night

    @Test fun nightWindows() {
        val z = ZoneId.of("Europe/London")
        val morning = Night.lastNight(LocalDateTime.of(2026, 11, 24, 8, 15), 23, 7, z)
        assertEquals(LocalDateTime.of(2026, 11, 23, 23, 0).atZone(z).toInstant().toEpochMilli(), morning.from)
        assertEquals(LocalDateTime.of(2026, 11, 24, 7, 0).atZone(z).toInstant().toEpochMilli(), morning.to)
        // at 3am the last finished night is the one before
        val early = Night.lastNight(LocalDateTime.of(2026, 11, 24, 3, 0), 23, 7, z)
        assertEquals(LocalDate.of(2026, 11, 23), early.morning)
        // a night starting after midnight
        val late = Night.lastNight(LocalDateTime.of(2026, 11, 24, 9, 0), 0, 6, z)
        assertEquals(LocalDateTime.of(2026, 11, 24, 0, 0).atZone(z).toInstant().toEpochMilli(), late.from)
    }

    private fun row(id: Long, uid: Int, start: Long, bytes: Long, cat: String? = null, cc: String? = "US", company: String? = null) =
        FlowRow(id, uid, 6, "10.0.0.1", 1, "1.1.1.1", 443, "x.example", 2, null, "HTTPS", bytes / 4, bytes - bytes / 4, 1, 1, start, start + 1000, 2, null,
            cc, 1, null, company, cat)

    @Test fun nightReport() {
        val w = Night.Window(1_000_000_000L, 1_000_000_000L + 8 * 3_600_000L, LocalDate.of(2026, 11, 24))
        val flows = listOf(
            row(1, 10100, w.from + 10 * 60_000L, 5_000_000),
            row(2, 10100, w.from + 3 * 3_600_000L, 20_000_000, "A", "IE", "Google"),
            row(3, 10200, w.from + 3 * 3_600_000L + 5000, 1_000_000, "N", "US", "Meta"),
            row(4, 10300, w.from - 3_600_000L * 5, 9_000_000),           // well before the night: left out
            row(5, 10300, w.to + 60_000L, 9_000_000),                     // after: left out
        )
        val r = Night.report(w, flows)
        assertEquals(3, r.conns); assertEquals(26_000_000L, r.bytes)
        assertEquals(10100, r.apps.first().uid); assertEquals(2, r.apps.first().conns)
        assertEquals(2, r.trackerConns); assertEquals(listOf("Google", "Meta"), r.trackerCompanies.sorted())
        assertEquals(setOf("US", "IE"), r.countries.toSet())
        assertEquals(21_000_000L, r.hours[3])
        assertFalse(r.quiet)
        assertTrue(Night.report(w, emptyList()).quiet)
    }

    // ------------------------------------------------------------ alerts

    private val posted = ArrayList<Fired>()
    private var now = System.currentTimeMillis()

    private fun dog() = Watchdog(g.db, g.settings, g.apps, g.monitor, null, { "GB" }, { posted += it }, { now })

    private fun rec(uid: Int, cc: String, bytes: Long = 1000, company: String? = null, cat: String? = null) =
        flow(uid, "s$uid.example", 0, bytes).apply { country = cc; this.company = company; this.cat = cat }

    @Test fun nothingFirstTimeDuringTheFirstDay() {
        g.settings.markWatched(now)
        val d = dog()
        d.onBatch(Monitor.Batch(listOf(rec(10500, "US")), emptyList(), now), true)
        assertTrue(posted.isEmpty())
        // ...but it was remembered, so it won't count as new tomorrow either
        assertTrue(g.db.alerts().isEmpty())
    }

    @Test fun newAppsAndNewCountries() {
        g.settings.markWatched(now - 3 * 86_400_000L)
        // app 10600 known for days; app 10700 brand new
        g.db.addUsage(mapOf((Days.of(now - 3 * 86_400_000L) to 10600) to longArrayOf(1, 1, 1, 0)))
        val d = dog()
        d.onBatch(Monitor.Batch(listOf(rec(10700, "US"), rec(10600, "RU", company = "Yandex")), emptyList(), now), true)
        assertEquals(listOf(Watchdog.NEW_APP, Watchdog.NEW_COUNTRY), posted.map { it.kind })
        assertEquals(10700, posted[0].uid)
        assertTrue(posted[1].title.contains("Russia"))
        // home country never alerts; a country already seen doesn't alert again
        posted.clear()
        d.onBatch(Monitor.Batch(listOf(rec(10600, "GB"), rec(10600, "RU")), emptyList(), now + 1000), true)
        assertTrue(posted.isEmpty())
        // new country for the brand-new app waits until the app is settled (a day)
        d.onBatch(Monitor.Batch(listOf(rec(10700, "DE")), emptyList(), now + 2000), true)
        assertTrue(posted.isEmpty())
        assertEquals(2, g.db.alerts().size)
    }

    @Test fun screenOffDataAndRateLimit() {
        g.settings.markWatched(now - 3 * 86_400_000L)
        g.db.addUsage(mapOf((Days.of(now - 3 * 86_400_000L) to 10800) to longArrayOf(1, 1, 1, 0)))
        val d = dog()
        val r = rec(10800, "GB", bytes = 0)
        d.onBatch(Monitor.Batch(listOf(r), emptyList(), now), false)
        r.bytesDown = 15_000_000
        d.onBatch(Monitor.Batch(listOf(r), emptyList(), now + 1000), false)
        assertTrue(posted.isEmpty())                       // under 20 MB
        r.bytesDown = 26_000_000
        d.onBatch(Monitor.Batch(listOf(r), emptyList(), now + 2000), false)
        assertEquals(Watchdog.BACKGROUND, posted.single().kind)
        assertTrue(posted.single().title.contains("26.0 MB"))
        // screen on resets; screen off again within the hour: rate limit holds
        d.onBatch(Monitor.Batch(listOf(r), emptyList(), now + 3000), true)
        r.bytesDown = 60_000_000
        d.onBatch(Monitor.Batch(listOf(r), emptyList(), now + 4000), false)
        assertEquals(1, posted.size)
    }

    @Test fun planWarningsOncePerLevel() {
        g.settings.markWatched(now - 3 * 86_400_000L)
        g.settings.setPlan(Plan(true, 1_000_000_000L, 1))
        // Tracewire's own mobile count: 850 MB today
        g.db.addUsage(mapOf((Days.today() to 10900) to longArrayOf(400_000_000, 450_000_000, 10, 850_000_000)))
        g.monitor.loadToday()
        val d = dog()
        assertEquals(850_000_000L, d.mobileUsed(now))
        d.onBatch(Monitor.Batch(emptyList(), emptyList(), now), true)
        assertEquals(Watchdog.PLAN, posted.single().kind)
        assertEquals("You've used 80% of your mobile data", posted.single().title)
        // the same level never repeats
        val d2 = dog()
        d2.onBatch(Monitor.Batch(emptyList(), emptyList(), now + 11 * 60_000L), true)
        assertEquals(1, posted.size)
    }

    @Test fun collectorCountsMobileData() {
        val e = fakeEngine()
        var mobile = true
        val c = g.monitor.Collector(e, flushEvery = 1, onMobile = { mobile })
        val a = flow(11000, "a.example", 1000, 9000)
        e.active[a.id] = a
        c.collect()
        assertEquals(10_000L, g.monitor.today.value[11000]!!.mobile)
        mobile = false
        a.bytesDown = 19_000
        c.collect()
        assertEquals(10_000L, g.monitor.today.value[11000]!!.mobile)
        assertEquals(20_000L, g.monitor.today.value[11000]!!.total)
        assertEquals(10_000L, g.db.usageOn(Days.today()).first { it.uid == 11000 }.mobile)
    }

    @Test fun upgradeFrom2To3() {
        val name = "v2-" + System.nanoTime() + ".db"
        val path = ctx.getDatabasePath(name).also { it.parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("""CREATE TABLE flows(id INTEGER PRIMARY KEY, uid INTEGER, proto INTEGER, src TEXT, sport INTEGER, dst TEXT, dport INTEGER,
                domain TEXT, dsrc INTEGER, cname TEXT, aproto TEXT, up INTEGER, down INTEGER, pup INTEGER, pdown INTEGER,
                start INTEGER, ended INTEGER, state INTEGER, error TEXT, country TEXT, asn INTEGER DEFAULT 0, org TEXT, company TEXT, cat TEXT)""")
            db.execSQL("CREATE INDEX flows_start ON flows(start)"); db.execSQL("CREATE INDEX flows_uid ON flows(uid, start)")
            db.execSQL("CREATE INDEX flows_country ON flows(country, start)")
            db.execSQL("CREATE TABLE app_day(day INTEGER, uid INTEGER, up INTEGER, down INTEGER, conns INTEGER, PRIMARY KEY(day, uid))")
            db.execSQL("CREATE TABLE apps(uid INTEGER PRIMARY KEY, pkg TEXT, label TEXT, seen INTEGER)")
            db.insert("flows", null, ContentValues().apply {
                put("id", 1); put("uid", 10100); put("dst", "1.1.1.1"); put("start", 5L); put("ended", 6L); put("country", "IE"); put("company", "Google"); put("cat", "A")
                put("up", 1); put("down", 2)
            })
            db.insert("app_day", null, ContentValues().apply { put("day", 20261120); put("uid", 10100); put("up", 7); put("down", 8); put("conns", 1) })
            db.version = 2
        }
        val db = Db(ctx, name)
        val day = db.usageOn(20261120).single()
        assertEquals(15L, day.total); assertEquals(0L, day.mobile)
        // what the app had already done counts as "seen before"
        assertFalse(db.firstCountry(10100, "IE", 9))
        assertTrue(db.firstCountry(10100, "FR", 9))
        assertFalse(db.firstTracker(10100, "Google", 9))
        assertNotNull(db.addAlert(10, Watchdog.NEW_APP, 10100, "t", "b"))
        assertEquals(1, db.unseenAlerts()); db.markAlertsSeen(); assertEquals(0, db.unseenAlerts())
        db.close()
    }
}
