// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.engine.Engine
import uk.jj.tracewire.engine.EngineConfig
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.engine.Ip
import uk.jj.tracewire.engine.NetHooks
import uk.jj.tracewire.engine.TunIO
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** A stopped engine whose flow lists the tests fill by hand. */
fun fakeEngine(): Engine = Engine(
    object : TunIO {
        override fun read(buf: ByteArray) = -1
        override fun write(buf: ByteArray, off: Int, len: Int) {}
        override fun close() {}
    },
    object : NetHooks {
        override fun protect(s: Socket) = true
        override fun protect(s: DatagramSocket) = true
        override fun uidFor(proto: Int, local: InetSocketAddress, remote: InetSocketAddress) = -1
        override fun upstreamDns(): InetAddress = InetAddress.getLoopbackAddress()
    },
    EngineConfig(Ip.parse("10.111.222.53"), null),
)

private var nextId = 1L
fun flow(uid: Int, domain: String?, up: Long, down: Long, port: Int = 443, start: Long = System.currentTimeMillis(), state: Int = FlowRecord.ST_OPEN, dst: String = "93.184.216.34") =
    FlowRecord(nextId++, 6, Ip.parse("10.111.222.1"), 40000 + (nextId % 20000).toInt(), Ip.parse(dst), port, start).apply {
        this.uid = uid; this.domain = domain; domainSource = FlowRecord.SRC_TLS; appProto = "HTTPS"
        bytesUp = up; bytesDown = down; this.state = state
    }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DataTest {
    private lateinit var g: Graph

    @Before fun setUp() { g = Graph(ApplicationProvider.getApplicationContext(), null) }

    @Test fun collectorCountsLiveAndFinishedOnce() {
        val e = fakeEngine()
        val c = g.monitor.Collector(e, flushEvery = 1)
        val a = flow(10100, "a.example.com", 100, 1000)
        val b = flow(10200, "b.example.com", 50, 500)
        e.active[a.id] = a; e.active[b.id] = b
        c.collect()
        assertEquals(2, g.monitor.live.value.size)
        assertEquals(1100L, g.monitor.today.value[10100]!!.total)

        // a grows, then finishes
        a.bytesDown = 3000
        c.collect()
        assertEquals(3100L, g.monitor.today.value[10100]!!.total)
        e.active.remove(a.id); a.state = FlowRecord.ST_CLOSED; a.endMs = System.currentTimeMillis(); e.finished.add(a)
        c.collect()
        assertEquals(1, g.monitor.live.value.size)
        assertEquals(1, g.monitor.recent.value.size)
        assertEquals(3100L, g.monitor.today.value[10100]!!.total)
        assertEquals(1, g.monitor.today.value[10100]!!.conns)

        // saved: history row and daily totals agree with what was shown
        val saved = g.db.flow(a.id)!!
        assertEquals("a.example.com", saved.domain); assertEquals(3000L, saved.down)
        val day = g.db.usageOn(Days.today()).associateBy { it.uid }
        assertEquals(3100L, day[10100]!!.total)
        assertEquals(550L, day[10200]!!.total)
        // a fresh Monitor reading the database sees the same totals
        g.monitor.loadToday()
        assertEquals(3100L, g.monitor.today.value[10100]!!.total)
    }

    @Test fun speedIsMeasuredPerSecond() {
        val e = fakeEngine()
        var now = 1_000_000L
        val c = g.monitor.Collector(e, clock = { now })
        now += 1000; e.totalDown.addAndGet(2_000_000); e.totalUp.addAndGet(100_000)
        c.collect()
        val s = g.monitor.speed.value.last()
        assertEquals(2_000_000L, s.down); assertEquals(100_000L, s.up)
    }

    @Test fun historyQueriesAndPurge() {
        val e = fakeEngine()
        val c = g.monitor.Collector(e, flushEvery = 1)
        val old = flow(10100, "old.example.com", 1, 1, start = System.currentTimeMillis() - 40L * 86_400_000L, state = FlowRecord.ST_CLOSED)
        val new1 = flow(10100, "cdn.example.com", 10, 10, state = FlowRecord.ST_CLOSED)
        val new2 = flow(10100, "cdn.example.com", 10, 30, state = FlowRecord.ST_CLOSED)
        listOf(old, new1, new2).forEach { e.finished.add(it) }
        c.collect()
        val doms = g.db.domainsFor(10100, System.currentTimeMillis() - 86_400_000L)
        assertEquals("cdn.example.com", doms.first().domain); assertEquals(2, doms.first().conns); assertEquals(60L, doms.first().bytes)
        assertEquals(3, g.db.recent(100, 10100).size)
        g.db.purgeBefore(System.currentTimeMillis() - 30L * 86_400_000L)
        assertEquals(2, g.db.recent(100, 10100).size)
        assertTrue(g.db.recent(100, 99999).isEmpty())
        g.monitor.clearAll()
        assertTrue(g.db.recent(100).isEmpty())
        assertTrue(g.monitor.today.value.isEmpty())
    }

    @Test fun appNamesForSpecialIds() {
        assertEquals("Android DNS", g.apps.get(1051).label)
        assertEquals("Unknown app", g.apps.get(-1).label)
        assertEquals("Android system", g.apps.get(1000).label)
    }
}
