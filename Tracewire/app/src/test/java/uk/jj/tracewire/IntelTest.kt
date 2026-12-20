// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.engine.Ip
import uk.jj.tracewire.intel.Cat
import uk.jj.tracewire.intel.Flags
import uk.jj.tracewire.intel.Grade
import uk.jj.tracewire.intel.IntelStore
import uk.jj.tracewire.intel.Names
import uk.jj.tracewire.intel.World
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class IntelTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private fun store(name: String = "lists-" + System.nanoTime()) = IntelStore(ctx, File(ctx.filesDir, name)).also { it.open() }

    @Test fun addressLookups() {
        val s = store()
        assertEquals("US", s.geo(Ip.parse("8.8.8.8")).country)
        assertEquals(15169, s.geo(Ip.parse("8.8.8.8")).asn)
        assertEquals("Google LLC", s.geo(Ip.parse("8.8.8.8")).org)
        assertEquals("GB", s.geo(Ip.parse("212.58.244.22")).country)
        assertEquals("IE", s.geo(Ip.parse("2a00:1450:4009:81f::200e")).country)  // IPv6
        assertEquals(32934, s.geo(Ip.parse("2a03:2880:f12f:83:face:b00c::25de")).asn)
        val priv = s.geo(Ip.parse("192.168.1.10"))
        assertNull(priv.country); assertEquals(0, priv.asn)
        assertTrue(s.versions.value.geo >= 20261123)
    }

    @Test fun companyLabels() {
        val s = store()
        assertEquals(Cat.ANALYTICS, s.label("graph.facebook.com")!!.cat)
        assertEquals("Meta", s.label("graph.facebook.com")!!.company)
        assertEquals(Cat.SOCIAL, s.label("www.facebook.com")!!.cat)            // falls back to facebook.com
        assertEquals(Cat.ADS, s.label("securepubads.g.doubleclick.net")!!.cat)
        assertEquals(Cat.ANALYTICS, s.label("firebaselogging-pa.googleapis.com")!!.cat) // more specific wins
        assertEquals(Cat.SERVICE, s.label("android.googleapis.com")!!.cat)
        assertNull(s.label("my-own-site.example"))
        assertNull(s.label("com"))
        assertTrue(s.versions.value.trackers >= 20261123)
    }

    @Test fun enrichesConnections() {
        val s = store()
        val r = FlowRecord(1, 6, Ip.parse("10.111.222.1"), 4000, Ip.parse("157.240.221.35"), 443, 0).apply { domain = "graph.facebook.com" }
        s.enrich(r)
        assertEquals("US", r.country); assertEquals(32934, r.asn); assertEquals("Meta", r.company); assertEquals("N", r.cat)
        // a name learned later (TLS after DNS) is relabelled
        r.domain = "scontent.xx.fbcdn.net"; s.enrich(r)
        assertEquals("C", r.cat)
        // no list entry: company comes from the network owner
        val r2 = FlowRecord(2, 6, Ip.parse("10.111.222.1"), 4001, Ip.parse("52.29.10.4"), 443, 0).apply { domain = "api.someapp.example" }
        s.enrich(r2)
        assertEquals("Amazon", r2.company); assertNull(r2.cat); assertEquals("DE", r2.country)
    }

    @Test fun names() {
        assertEquals("Amazon", Names.company("Amazon.com, Inc."))
        assertEquals("Cloudflare", Names.company("Cloudflare, Inc."))
        assertEquals("Meta", Names.company("Facebook, Inc."))
        assertEquals("BBC", Names.company("BBC"))
        assertEquals("Hurricane Electric", Names.company("Hurricane Electric LLC"))
        assertEquals("Telia Company", Names.company("Telia Company AB"))
        assertEquals("🇬🇧", Flags.emoji("GB"))
        assertEquals("United Kingdom", Flags.name("GB"))
        assertEquals("🌐", Flags.emoji(null))
    }

    @Test fun worldMap() {
        val w = store().world()
        assertTrue(w.countries.size > 200)
        assertNotNull(w["GB"]); assertNotNull(w["US"]); assertNotNull(w["XK"])
        val o = FloatArray(2)
        World.project(0f, 0f, o); assertEquals(0f, o[0], 1e-4f); assertEquals(0f, o[1], 1e-4f)
        World.project(180f, 0f, o); assertEquals(World.HALF_W, o[0], 0.01f)
        World.project(-2f, 53.5f, o); assertTrue("north is up", o[1] < 0)
    }

    @Test fun reportCard() {
        val clean = Grade.of(Db.Facts(40, 0, listOf("GB"), 0, 1000), emptyList(), "GB")
        assertEquals("A", clean.grade); assertEquals(100, clean.score)
        assertTrue(clean.reasons.all { it.good })
        val busy = Grade.of(Db.Facts(100, 40, listOf("US", "IE", "DE", "FR", "GB", "JP"), 3, 1000), listOf("Google", "Meta", "AppLovin", "Unity", "AppsFlyer"), "GB")
        // 100 - 60 (5 companies) - 10 (40% to them) - 9 (6 countries) - 10 (plain web) = 11
        assertEquals(11, busy.score); assertEquals("F", busy.grade)
        assertTrue(busy.reasons.first().text.contains("Google, Meta, AppLovin, Unity and 1 more"))
        val one = Grade.of(Db.Facts(20, 2, listOf("US"), 0, 10), listOf("Google"), "GB")
        assertEquals("B", one.grade) // 100 - 12 - 2.5
        assertEquals("–", Grade.of(Db.Facts(3, 0, emptyList(), 0, 0), emptyList(), "GB").grade)
    }

    @Test fun databaseUpgradeKeepsHistoryAndFillsItIn() {
        val name = "upgrade-" + System.nanoTime() + ".db"
        // A version 1 database, exactly as 0.1.0 created it, with one saved connection.
        val path = ctx.getDatabasePath(name).also { it.parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("""CREATE TABLE flows(id INTEGER PRIMARY KEY, uid INTEGER, proto INTEGER, src TEXT, sport INTEGER, dst TEXT, dport INTEGER,
                domain TEXT, dsrc INTEGER, cname TEXT, aproto TEXT, up INTEGER, down INTEGER, pup INTEGER, pdown INTEGER,
                start INTEGER, ended INTEGER, state INTEGER, error TEXT)""")
            db.execSQL("CREATE INDEX flows_start ON flows(start)")
            db.execSQL("CREATE INDEX flows_uid ON flows(uid, start)")
            db.execSQL("CREATE TABLE app_day(day INTEGER, uid INTEGER, up INTEGER, down INTEGER, conns INTEGER, PRIMARY KEY(day, uid))")
            db.execSQL("CREATE TABLE apps(uid INTEGER PRIMARY KEY, pkg TEXT, label TEXT, seen INTEGER)")
            db.insert("flows", null, ContentValues().apply {
                put("id", 7); put("uid", 10100); put("proto", 6); put("src", "10.111.222.1"); put("sport", 4000); put("dst", "157.240.221.35")
                put("dport", 443); put("domain", "graph.facebook.com"); put("dsrc", 2); put("up", 10); put("down", 20); put("pup", 1); put("pdown", 1)
                put("start", System.currentTimeMillis()); put("ended", System.currentTimeMillis()); put("state", 2)
            })
            db.version = 1
        }
        val db = Db(ctx, name)
        val old = db.flow(7)!!
        assertEquals("graph.facebook.com", old.domain); assertNull(old.country)
        assertEquals(1, db.unlabelled(10).size)
        val s = store()
        db.saveLabels(db.unlabelled(10).map { s.enrich(it) })
        val now = db.flow(7)!!
        assertEquals("US", now.country); assertEquals("Meta", now.company); assertEquals("N", now.cat)
        assertTrue(db.unlabelled(10).isEmpty())
        assertEquals("Meta", db.trackers(10100, 0).single().key)
        db.close()
    }

    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun listUpdatesAreCheckedBeforeUse() = runBlocking {
        val s = store()
        val oldGeo = s.versions.value.geo
        // A "newer" trackers list adding one domain; served from a local test server.
        val newer = ctx.assets.open("trackers.tsv").readBytes().toString(Charsets.UTF_8)
            .replace(Regex("list \\d{8}"), "list 29991231") + "brand-new-tracker.example\tNewco\tA\n"
        val good = gz(newer.toByteArray())
        val files = HashMap<String, ByteArray>()
        // A tiny web server: just enough HTTP/1.0 for the updater.
        val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val c = try { server.accept() } catch (_: Exception) { break }
                c.use {
                    val line = c.getInputStream().bufferedReader().readLine() ?: return@use
                    val b = files[line.split(' ')[1].removePrefix("/")]
                    val out = c.getOutputStream()
                    if (b == null) out.write("HTTP/1.0 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    else { out.write("HTTP/1.0 200 OK\r\nContent-Length: ${b.size}\r\n\r\n".toByteArray()); out.write(b) }
                    out.flush()
                }
            }
        }
        val base = "http://127.0.0.1:${server.localPort}/"
        try {
            // 1. checksum wrong: nothing changes
            files["manifest.json"] = """{"trackers":{"version":29991231,"file":"t.gz","sha256":"${"0".repeat(64)}"}}""".toByteArray()
            files["t.gz"] = good
            assertTrue(s.update(base) is IntelStore.UpdateResult.Failed)
            assertNull(s.label("brand-new-tracker.example"))
            // 2. correct: the new list is used straight away
            files["manifest.json"] = """{"trackers":{"version":29991231,"file":"t.gz","sha256":"${sha(good)}"}}""".toByteArray()
            val r = s.update(base)
            assertTrue(r is IntelStore.UpdateResult.Updated)
            assertEquals("Newco", s.label("x.brand-new-tracker.example")!!.company)
            assertEquals(29991231, s.versions.value.trackers)
            assertEquals(oldGeo, s.versions.value.geo)
            // 3. asking again: already up to date
            assertTrue(s.update(base) is IntelStore.UpdateResult.UpToDate)
            // 4. no server there: a polite failure, nothing changed
            assertTrue(s.update("http://127.0.0.1:1/") is IntelStore.UpdateResult.Failed)
            assertEquals(29991231, s.versions.value.trackers)
        } finally { server.close() }
    }
}
