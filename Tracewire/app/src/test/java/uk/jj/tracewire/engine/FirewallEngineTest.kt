// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The engine's side of the firewall: blocking at open, after the name is known, on recheck, and encrypted DNS. */
class FirewallEngineTest {
    private val toEngine = LinkedBlockingQueue<ByteArray>()
    private val fromEngine = LinkedBlockingQueue<ByteArray>()
    private lateinit var server: ServerSocket
    private lateinit var engine: Engine
    private val received = AtomicInteger(0)
    private val accepted = AtomicInteger(0)
    /** The rule the test sets: (record, named) -> reason or null. */
    @Volatile private var rule: (FlowRecord, Boolean) -> String? = { _, _ -> null }
    @Volatile private var dohAnswer: ((ByteArray) -> ByteArray?)? = null
    private val dohQueries = CopyOnWriteArrayList<ByteArray>()

    private val app = Ip.parse("10.111.222.1")
    private val far = Ip.parse("203.0.113.9")

    @Before fun setUp() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (_: Exception) { break }
                accepted.incrementAndGet()
                thread(isDaemon = true) { s.use { c -> val b = ByteArray(4096); while (true) { val n = c.getInputStream().read(b); if (n < 0) break; received.addAndGet(n) } } }
            }
        }
        val tun = object : TunIO {
            override fun read(buf: ByteArray): Int { val p = toEngine.take(); if (p.isEmpty()) return -1; p.copyInto(buf); return p.size }
            override fun write(buf: ByteArray, off: Int, len: Int) { fromEngine.add(buf.copyOfRange(off, off + len)) }
            override fun close() { toEngine.add(ByteArray(0)) }
        }
        val hooks = object : NetHooks {
            override fun protect(s: Socket) = true
            override fun protect(s: DatagramSocket) = true
            override fun uidFor(proto: Int, local: InetSocketAddress, remote: InetSocketAddress) = 10200
            override fun upstreamDns(): InetAddress = InetAddress.getByName("127.0.0.1")
            override fun destination(ip: Ip, port: Int) = InetSocketAddress("127.0.0.1", server.localPort)
            override fun verdict(flow: FlowRecord, named: Boolean) = rule(flow, named)
            override fun resolve(query: ByteArray, done: (ByteArray?) -> Unit): Boolean {
                val f = dohAnswer ?: return false
                dohQueries += query
                thread { Thread.sleep(30); done(f(query)) }
                return true
            }
        }
        engine = Engine(tun, hooks, EngineConfig(Ip.parse("10.111.222.53"), Ip.parse("fd74:7277:6972::53")))
        engine.start()
    }

    @After fun tearDown() { engine.stop(); server.close() }

    private fun next(timeout: Long = 4000, pred: (Parsed) -> Boolean): Parsed? {
        val end = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < end) {
            val b = fromEngine.poll(100, TimeUnit.MILLISECONDS) ?: continue
            val p = Parsed.parse(b, b.size) ?: continue
            if (pred(p)) return p
        }
        return null
    }

    private fun finished(port: Int): FlowRecord? {
        val end = System.currentTimeMillis() + 3000
        while (System.currentTimeMillis() < end) { engine.finished.firstOrNull { it.srcPort == port }?.let { return it }; Thread.sleep(30) }
        return null
    }

    private fun hello(): ByteArray {
        val hex = javaClass.getResourceAsStream("/clienthello.hex")!!.bufferedReader().readText().trim()
        return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** Opens a connection and returns the server's next sequence number. */
    private fun handshake(sport: Int): Int {
        toEngine.add(Build.tcp(app, sport, far, 443, 1000, 0, TcpFlag.SYN, 65535, null, 0, 0, 1400))
        val sa = next { it.flags and TcpFlag.SYN != 0 && it.dport == sport }!!
        toEngine.add(Build.tcp(app, sport, far, 443, 1001, sa.seq + 1, TcpFlag.ACK, 65535))
        return sa.seq + 1
    }

    @Test fun blockedAppIsRefusedBeforeAnythingIsSent() {
        rule = { _, _ -> "Lockdown is on" }
        toEngine.add(Build.tcp(app, 45001, far, 443, 50, 0, TcpFlag.SYN, 65535))
        val rst = next { it.flags and TcpFlag.RST != 0 }
        assertNotNull(rst); assertEquals(51, rst!!.ack)
        val r = finished(45001)!!
        assertEquals(FlowRecord.ST_BLOCKED, r.state); assertEquals("Lockdown is on", r.error)
        Thread.sleep(150)
        assertEquals("nothing reached the server", 0, accepted.get())
        // A quick retry on the same port is refused quietly, without another record.
        toEngine.add(Build.tcp(app, 45001, far, 443, 50, 0, TcpFlag.SYN, 65535))
        assertNotNull(next { it.flags and TcpFlag.RST != 0 })
        assertEquals(1, engine.finished.count { it.srcPort == 45001 })
    }

    @Test fun siteRuleWaitsForTheNameThenHoldsBackTheData() {
        rule = { r, named -> if (named && r.domain == "api.example.co.uk") "You blocked example.co.uk" else null }
        val their = handshake(45002)
        val h = hello()
        toEngine.add(Build.tcp(app, 45002, far, 443, 1001, their, TcpFlag.ACK or TcpFlag.PSH, 65535, h, 0, h.size))
        assertNotNull(next { it.flags and TcpFlag.RST != 0 && it.dport == 45002 })
        val r = finished(45002)!!
        assertEquals(FlowRecord.ST_BLOCKED, r.state)
        assertEquals("api.example.co.uk", r.domain)
        Thread.sleep(200)
        assertEquals("the ClientHello never left the phone", 0, received.get())
    }

    @Test fun allowedNameFlowsNormally() {
        rule = { r, named -> if (named && r.domain == "other.example") "blocked" else null }
        val their = handshake(45003)
        val h = hello()
        toEngine.add(Build.tcp(app, 45003, far, 443, 1001, their, TcpFlag.ACK or TcpFlag.PSH, 65535, h, 0, h.size))
        val end = System.currentTimeMillis() + 3000
        while (received.get() < h.size && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(h.size, received.get())
        assertNull(engine.finished.firstOrNull { it.srcPort == 45003 })
    }

    @Test fun recheckClosesConnectionsANewRuleNowCovers() {
        val their = handshake(45004)
        val h = hello()
        toEngine.add(Build.tcp(app, 45004, far, 443, 1001, their, TcpFlag.ACK or TcpFlag.PSH, 65535, h, 0, h.size))
        val end = System.currentTimeMillis() + 3000
        while (received.get() < h.size && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue(engine.active.values.any { it.srcPort == 45004 })
        rule = { _, _ -> "Mobile data is off for this app" }
        engine.recheck()
        assertNotNull(next { it.flags and TcpFlag.RST != 0 && it.dport == 45004 })
        val r = finished(45004)!!
        assertEquals(FlowRecord.ST_BLOCKED, r.state); assertEquals("Mobile data is off for this app", r.error)
    }

    @Test fun lookupsGoToTheEncryptedResolver() {
        // A real query for example.com, A record.
        val q = byteArrayOf(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 7, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(),
            'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(), 3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0, 0, 1, 0, 1)
        dohAnswer = { query ->
            // Answer: same id, one A record 93.184.216.34
            val a = query.copyOf()
            a[2] = 0x81.toByte(); a[3] = 0x80.toByte(); a[7] = 1
            a + byteArrayOf(0xC0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 93, (184).toByte(), (216).toByte(), 34)
        }
        val dns = Ip.parse("10.111.222.53")
        toEngine.add(Build.udp(app, 5353 + 1, dns, 53, q, 0, q.size))
        val ans = next { it.proto == Proto.UDP && it.dport == 5354 }
        assertNotNull(ans)
        assertEquals(dns, ans!!.src); assertEquals(53, ans.sport)
        assertEquals(0x12, ans.buf[ans.dataOff].toInt()); assertEquals(0x34, ans.buf[ans.dataOff + 1].toInt())
        assertEquals(1, dohQueries.size)
        // The answer taught the engine the name, so a connection to that address is named.
        assertEquals("example.com", engine.dns.get(Ip.parse("93.184.216.34"))?.name)
        val r = finished(5354)!!
        assertEquals(FlowRecord.ST_CLOSED, r.state); assertEquals("example.com", r.domain); assertEquals("DNS", r.appProto)
    }

    @Test fun failedEncryptedLookupIsRecorded() {
        dohAnswer = { null }
        val q = byteArrayOf(0, 9, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 1, 'a'.code.toByte(), 2, 'i'.code.toByte(), 'o'.code.toByte(), 0, 0, 1, 0, 1)
        toEngine.add(Build.udp(app, 6001, Ip.parse("10.111.222.53"), 53, q, 0, q.size))
        val r = finished(6001)!!
        assertEquals(FlowRecord.ST_FAILED, r.state)
    }
}
