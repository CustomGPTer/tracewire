// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Runs the real engine against a Linux TUN device with genuine kernel TCP/UDP traffic:
 * 20 MB download, 10 MB upload, 40 parallel connections, TLS name, DNS, UDP, refusal, IPv6.
 * Only runs when TRACEWIRE_TUN_TEST=1 (needs Linux, root and python3).
 */
class TunEngineTest {

    private fun script(name: String): File {
        val f = File.createTempFile("tw-$name", ".py")
        f.writeBytes(javaClass.getResourceAsStream("/tun/$name.py")!!.readBytes())
        return f
    }

    @Test
    fun realTraffic() {
        assumeTrue(System.getenv("TRACEWIRE_TUN_TEST") == "1")
        val bridge = ProcessBuilder("python3", script("bridge").path, "tw0", "47011").redirectErrorStream(true).start()
        val ready = bridge.inputStream.bufferedReader().let { r -> generateSequence { r.readLine() }.first { it.startsWith("READY") } }
        val v6 = ready.endsWith("v6=1")
        val sock = Socket("127.0.0.1", 47011).apply { tcpNoDelay = true }
        val din = DataInputStream(sock.getInputStream().buffered(1 shl 16))
        val dout = DataOutputStream(sock.getOutputStream())
        val tun = object : TunIO {
            override fun read(buf: ByteArray): Int {
                val n = try { din.readUnsignedShort() } catch (e: Exception) { return -1 }
                din.readFully(buf, 0, n); return n
            }
            override fun write(buf: ByteArray, off: Int, len: Int) {
                synchronized(dout) { dout.writeShort(len); dout.write(buf, off, len); dout.flush() }
            }
            override fun close() { sock.close() }
        }
        val hooks = object : NetHooks {
            override fun protect(s: Socket) = true
            override fun protect(s: DatagramSocket) = true
            override fun uidFor(proto: Int, local: InetSocketAddress, remote: InetSocketAddress) = 10000 + remote.port
            override fun upstreamDns(): InetAddress = InetAddress.getByName("127.0.0.1")
            override fun destination(ip: Ip, port: Int) = InetSocketAddress("127.0.0.1", port)
        }
        val engine = Engine(tun, hooks, EngineConfig(Ip.parse("10.66.0.53"), Ip.parse("fd66::53")))
        engine.start()
        try {
            val drive = ProcessBuilder("python3", script("drive").path, if (v6) "1" else "0").redirectErrorStream(true).start()
            val out = drive.inputStream.bufferedReader().readText()
            drive.waitFor()
            println(out)
            val line = out.lines().first { it.startsWith("RESULT ") }
            val fails = Regex("\"(\\w+)\": \\{\"ok\": false[^}]*\\}").findAll(line).map { it.value }.toList()
            assertTrue("Failed: $fails", fails.isEmpty())

            Thread.sleep(2500)
            val all = engine.finished.toList() + engine.active.values
            fun named(n: String) = all.any { it.domain == n }
            assertTrue("TLS name seen", named("secure.example.org") && all.first { it.domain == "secure.example.org" }.domainSource == FlowRecord.SRC_TLS)
            assertTrue("HTTP host seen", named("download.example.com"))
            assertTrue("DNS query recorded", all.any { it.domain == "tracker.example.com" && it.appProto == "DNS" })
            val viaDns = all.first { it.dstPort == 18083 }
            assertEquals("tracker.example.com", viaDns.domain)
            assertEquals(FlowRecord.SRC_DNS, viaDns.domainSource)
            assertEquals(10000 + 18083, viaDns.uid)
            val dl = all.first { it.domain == "download.example.com" }
            assertTrue("download counted", dl.bytesDown >= 20L * 1024 * 1024)
            val ul = all.first { it.dstPort == 18081 }
            assertTrue("upload counted", ul.bytesUp == 10L * 1024 * 1024)
            assertTrue("refusal recorded", all.any { it.dstPort == 18099 && it.state == FlowRecord.ST_FAILED })
            println("Flows recorded: ${all.size}, total down ${engine.totalDown.get()}, up ${engine.totalUp.get()}, DNS cache ${engine.dns.size()}")
        } finally {
            engine.stop()
            bridge.destroy()
        }
    }
}
