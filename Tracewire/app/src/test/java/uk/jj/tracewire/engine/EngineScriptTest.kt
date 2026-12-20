// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Plays the part of an app, packet by packet, to check the TCP and UDP state machines —
 * over IPv6 (which this build machine can't route through a real TUN) and IPv4.
 */
class EngineScriptTest {
    private val toEngine = LinkedBlockingQueue<ByteArray>()
    private val fromEngine = LinkedBlockingQueue<ByteArray>()
    private lateinit var tcpServer: ServerSocket
    private lateinit var udpServer: DatagramSocket
    private lateinit var engine: Engine

    @Before fun setUp() {
        tcpServer = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!tcpServer.isClosed) {
                val s = try { tcpServer.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) { s.use { c -> c.getInputStream().copyTo(c.getOutputStream()) } }
            }
        }
        udpServer = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            val b = ByteArray(2048)
            while (!udpServer.isClosed) {
                val p = DatagramPacket(b, b.size)
                try { udpServer.receive(p); udpServer.send(DatagramPacket(b, p.length, p.socketAddress)) } catch (_: Exception) { break }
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
            override fun uidFor(proto: Int, local: InetSocketAddress, remote: InetSocketAddress) = 10123
            override fun upstreamDns(): InetAddress = InetAddress.getByName("127.0.0.1")
            override fun destination(ip: Ip, port: Int) =
                InetSocketAddress("127.0.0.1", if (port == 7777) tcpServer.localPort else if (port == 7778) udpServer.localPort else 1)
        }
        engine = Engine(tun, hooks, EngineConfig(Ip.parse("10.111.222.53"), Ip.parse("fd74:7277:6972::53")))
        engine.start()
    }

    @After fun tearDown() { engine.stop(); tcpServer.close(); udpServer.close() }

    private fun next(pred: (Parsed) -> Boolean): Parsed {
        val end = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < end) {
            val b = fromEngine.poll(200, TimeUnit.MILLISECONDS) ?: continue
            val p = Parsed.parse(b, b.size) ?: continue
            if (pred(p)) return p
        }
        throw AssertionError("expected packet never came")
    }

    private fun tcpConversation(app: Ip, far: Ip) {
        val sport = 41000 + (if (app.isV6) 6 else 4)
        fun send(seq: Int, ack: Int, flags: Int, data: ByteArray? = null, mss: Int = 0) =
            toEngine.add(Build.tcp(app, sport, far, 7777, seq, ack, flags, 65535, data, 0, data?.size ?: 0, mss))

        send(1000, 0, TcpFlag.SYN, mss = 1400)
        val synAck = next { it.flags and TcpFlag.SYN != 0 }
        assertEquals(TcpFlag.SYN or TcpFlag.ACK, synAck.flags)
        assertEquals(1001, synAck.ack)
        assertEquals(far, synAck.src); assertEquals(app, synAck.dst); assertEquals(sport, synAck.dport)
        val their = synAck.seq + 1
        send(1001, their, TcpFlag.ACK)
        val msg = "ping over ${if (app.isV6) "IPv6" else "IPv4"}".toByteArray()
        send(1001, their, TcpFlag.ACK or TcpFlag.PSH, msg)
        val echo = next { it.payloadLen > 0 }
        assertEquals(String(msg), String(echo.buf, echo.dataOff, echo.payloadLen))
        assertEquals(their, echo.seq)
        val myNext = 1001 + msg.size
        assertEquals(myNext, echo.ack)
        val theirNext = their + msg.size
        send(myNext, theirNext, TcpFlag.ACK)
        send(myNext, theirNext, TcpFlag.FIN or TcpFlag.ACK)
        val fin = next { it.flags and TcpFlag.FIN != 0 }
        assertEquals(theirNext, fin.seq)
        assertEquals(myNext + 1, fin.ack)
        send(myNext + 1, theirNext + 1, TcpFlag.ACK)

        val end = System.currentTimeMillis() + 3000
        var rec: FlowRecord? = null
        while (rec == null && System.currentTimeMillis() < end) { rec = engine.finished.firstOrNull { it.srcPort == sport }; Thread.sleep(50) }
        assertNotNull("connection finished cleanly", rec)
        assertEquals(FlowRecord.ST_CLOSED, rec!!.state)
        assertEquals(msg.size.toLong(), rec.bytesUp); assertEquals(msg.size.toLong(), rec.bytesDown)
        assertEquals(10123, rec.uid)
    }

    @Test fun tcpOverIpv6() = tcpConversation(Ip.parse("fd74:7277:6972::2"), Ip.parse("2001:db8::9"))

    @Test fun tcpOverIpv4() = tcpConversation(Ip.parse("10.111.222.1"), Ip.parse("203.0.113.9"))

    @Test fun udpOverIpv6() {
        val app = Ip.parse("fd74:7277:6972::2"); val far = Ip.parse("2001:db8::9")
        val data = "quic-ish".toByteArray()
        toEngine.add(Build.udp(app, 5000, far, 7778, data, 0, data.size))
        val r = next { it.proto == Proto.UDP }
        assertEquals(far, r.src); assertEquals(7778, r.sport); assertEquals(5000, r.dport)
        assertEquals("quic-ish", String(r.buf, r.dataOff, r.payloadLen))
    }

    @Test fun encryptedDnsToTunnelAddressIsRefusedAtOnce() {
        val app = Ip.parse("10.111.222.1")
        toEngine.add(Build.tcp(app, 42000, Ip.parse("10.111.222.53"), 853, 5, 0, TcpFlag.SYN, 65535))
        val rst = next { it.flags and TcpFlag.RST != 0 }
        assertEquals(6, rst.ack)
    }

    @Test fun refusedConnectionGetsReset() {
        val app = Ip.parse("10.111.222.1")
        toEngine.add(Build.tcp(app, 43000, Ip.parse("203.0.113.9"), 9, 77, 0, TcpFlag.SYN, 65535))
        val rst = next { it.flags and TcpFlag.RST != 0 }
        assertEquals(78, rst.ack)
        Thread.sleep(200)
        assertTrue(engine.finished.any { it.srcPort == 43000 && it.state == FlowRecord.ST_FAILED })
    }
}
