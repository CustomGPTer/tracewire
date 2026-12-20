// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class PacketTest {
    private val a4 = Ip.parse("10.0.0.2"); private val b4 = Ip.parse("142.250.180.14")
    private val a6 = Ip.parse("fd74:7277:6972::2"); private val b6 = Ip.parse("2a00:1450:4009:81f::200e")

    /** A correct checksum makes the one's-complement sum over pseudo-header + segment come to zero. */
    private fun l4Valid(pkt: ByteArray): Boolean {
        val p = Parsed.parse(pkt, pkt.size)!!
        val len = p.l4End - p.l4
        var s = Build.sum(p.src.bytes, 0, p.src.bytes.size, 0)
        s = Build.sum(p.dst.bytes, 0, p.dst.bytes.size, s) + p.proto + len
        s = Build.sum(pkt, p.l4, len, s)
        return Build.finish(s) == 0
    }

    @Test fun tcpRoundTripV4AndV6() {
        for ((a, b) in listOf(a4 to b4, a6 to b6)) {
            val data = "hello world".toByteArray()
            val pkt = Build.tcp(a, 40000, b, 443, 123456789, -5, TcpFlag.ACK or TcpFlag.PSH, 4000, data, 0, data.size)
            val p = Parsed.parse(pkt, pkt.size)!!
            assertEquals(a, p.src); assertEquals(b, p.dst)
            assertEquals(40000, p.sport); assertEquals(443, p.dport)
            assertEquals(123456789, p.seq); assertEquals(-5, p.ack)
            assertEquals(TcpFlag.ACK or TcpFlag.PSH, p.flags); assertEquals(4000, p.window)
            assertEquals("hello world", String(p.buf, p.dataOff, p.payloadLen))
            assertTrue(l4Valid(pkt))
            assertEquals(a.isV6, p.v6)
        }
        // IPv4 header checksum
        val pkt = Build.tcp(a4, 1, b4, 2, 0, 0, TcpFlag.SYN, 100, mss = 1460)
        assertEquals(0, Build.finish(Build.sum(pkt, 0, 20, 0)))
        assertEquals(1460, Parsed.parse(pkt, pkt.size)!!.mssOption)
    }

    @Test fun udpRoundTripV4AndV6() {
        for ((a, b) in listOf(a4 to b4, a6 to b6)) {
            val data = ByteArray(1200) { it.toByte() }
            val pkt = Build.udp(a, 5353, b, 443, data, 0, data.size)
            val p = Parsed.parse(pkt, pkt.size)!!
            assertEquals(Proto.UDP, p.proto); assertEquals(1200, p.payloadLen)
            assertTrue(l4Valid(pkt))
        }
    }

    @Test fun ipv6ExtensionHeaderSkipped() {
        val inner = Build.udp(a6, 1000, b6, 53, ByteArray(10), 0, 10)
        // insert an 8-byte hop-by-hop header after the fixed header
        val pkt = ByteArray(inner.size + 8)
        System.arraycopy(inner, 0, pkt, 0, 40)
        pkt[6] = 0 // next header = hop-by-hop
        pkt[40] = Proto.UDP.toByte(); pkt[41] = 0
        System.arraycopy(inner, 40, pkt, 48, inner.size - 40)
        val len = inner.size - 40 + 8
        pkt[4] = (len shr 8).toByte(); pkt[5] = len.toByte()
        val p = Parsed.parse(pkt, pkt.size)!!
        assertEquals(Proto.UDP, p.proto); assertEquals(53, p.dport)
    }

    @Test fun rejectsFragmentsAndJunk() {
        val pkt = Build.udp(a4, 1, b4, 2, ByteArray(4), 0, 4)
        pkt[6] = 0x20 // more fragments
        assertNull(Parsed.parse(pkt, pkt.size))
        assertNull(Parsed.parse(ByteArray(10), 10))
        assertNull(Parsed.parse(ByteArray(60) { 0x55 }, 60))
    }

    @Test fun ipv6Text() {
        assertEquals("2a00:1450:4009:81f::200e", b6.toString())
        assertEquals("::1", Ip.parse("::1").toString())
        assertEquals("fd74:7277:6972::2", a6.toString())
        assertEquals("142.250.180.14", b4.toString())
    }

    private fun dnsResponse(): ByteArray {
        val bb = ByteBuffer.allocate(512)
        bb.putShort(0x1234).putShort(0x8180.toShort()).putShort(1).putShort(3).putShort(0).putShort(0)
        for (l in listOf("www", "example", "com")) { bb.put(l.length.toByte()); bb.put(l.toByteArray()) }
        bb.put(0).putShort(1).putShort(1)
        // CNAME www.example.com -> edge.cdn.net
        bb.putShort(0xC00C.toShort()).putShort(5).putShort(1).putInt(60)
        val cname = byteArrayOf(4) + "edge".toByteArray() + byteArrayOf(3) + "cdn".toByteArray() + byteArrayOf(3) + "net".toByteArray() + byteArrayOf(0)
        bb.putShort(cname.size.toShort()).put(cname)
        val cnamePos = 12 + 17 + 4 + 12
        // two A records for the CNAME target (compressed pointer to it)
        for (ip in listOf(byteArrayOf(93, -72, -40, 34), byteArrayOf(93, -72, -40, 35))) {
            bb.putShort((0xC000 or cnamePos).toShort()).putShort(1).putShort(1).putInt(60).putShort(4).put(ip)
        }
        return bb.array().copyOf(bb.position())
    }

    @Test fun dnsAnswerWithCnameAndCompression() {
        val m = dnsResponse()
        val a = Sniff.dnsResponse(m, 0, m.size)!!
        assertEquals("www.example.com", a.qname)
        assertEquals(listOf("edge.cdn.net"), a.cnames)
        assertEquals(listOf("93.184.216.34", "93.184.216.35"), a.ips.map { it.toString() })
        assertNull(Sniff.dnsQueryName(m, 0, m.size)) // a response is not a query
        val q = m.copyOf(33); q[2] = 1; q[3] = 0; q[6] = 0; q[7] = 0
        assertEquals("www.example.com", Sniff.dnsQueryName(q, 0, q.size))
    }

    @Test fun dnsPointerLoopIsRejected() {
        val m = byteArrayOf(0, 1, -127, -128, 0, 1, 0, 0, 0, 0, 0, 0, -64, 12, 0, 1, 0, 1)
        assertNull(Sniff.dnsResponse(m, 0, m.size))
    }

    @Test fun tlsServerNameFromRealClientHello() {
        // A ClientHello captured from the JDK's own TLS (SNI api.example.co.uk, ALPN h2 + http/1.1).
        // Kept as bytes so the test never depends on which TLS provider the test JVM has loaded.
        val hex = javaClass.getResourceAsStream("/clienthello.hex")!!.bufferedReader().readText().trim()
        val hello = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val h = Sniff.firstBytes(hello, 0, hello.size)
        assertEquals(Sniff.Kind.TLS, h.kind)
        assertEquals("api.example.co.uk", h.host)
        assertEquals("h2", h.alpn)
        // Split across segments: the first part asks for more.
        assertEquals(Sniff.Kind.NEED_MORE, Sniff.firstBytes(hello, 0, 100).kind)
    }

    @Test fun httpHost() {
        val req = "GET /x HTTP/1.1\r\nUser-Agent: t\r\nHost: Images.Example.com:8080\r\n\r\n".toByteArray()
        val h = Sniff.firstBytes(req, 0, req.size)
        assertEquals(Sniff.Kind.HTTP, h.kind); assertEquals("images.example.com", h.host)
        assertEquals(Sniff.Kind.NEED_MORE, Sniff.firstBytes(req, 0, 20).kind)
        val other = byteArrayOf(0, 5, 1, 2, 3)
        assertEquals(Sniff.Kind.OTHER, Sniff.firstBytes(other, 0, other.size).kind)
    }

    @Test fun byteQueueKeepsBytesInOrderWhileGrowingAndCompacting() {
        val q = ByteQueue(10_000, initial = 16)
        var next = 0; var expect = 0
        val rnd = java.util.Random(1)
        repeat(2000) {
            val n = rnd.nextInt(300)
            val src = ByteArray(n) { (next + it).toByte() }
            next += q.write(src, 0, n)
            val take = rnd.nextInt(q.size + 1)
            val rb = q.readBuffer()
            for (i in 0 until take) assertEquals((expect + i).toByte(), rb.get(rb.position() + i))
            q.consume(take); expect += take
            assertTrue(q.size <= 10_000)
        }
        assertNotNull(q)
    }
}
