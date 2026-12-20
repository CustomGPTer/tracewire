// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.engine

import java.io.IOException
import java.net.InetSocketAddress
import java.net.StandardSocketOptions
import java.nio.ByteBuffer
import java.nio.channels.CancelledKeyException
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracewire's packet engine. Apps' packets arrive from the tunnel; each TCP and UDP
 * connection is re-made from the phone itself with a protected socket, and the replies are
 * wrapped back into packets for the app. Nothing is sent anywhere except where the app was
 * already sending it. Every connection is recorded as a [FlowRecord].
 *
 * All flow state is owned by one engine thread; a second thread only reads the tunnel.
 */
class Engine(
    private val tun: TunIO,
    private val hooks: NetHooks,
    private val cfg: EngineConfig,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Key(val proto: Int, val src: Ip, val sport: Int, val dst: Ip, val dport: Int)

    private val selector: Selector = Selector.open()
    private val inbox = ConcurrentLinkedQueue<ByteArray>()
    private val wakePending = AtomicBoolean(false)
    private val running = AtomicBoolean(false)
    private val tcp = HashMap<Key, TcpConn>()
    private val udp = HashMap<Key, UdpConn>()
    private val ids = AtomicLong(System.currentTimeMillis() * 1000)
    private val rnd = SecureRandom()
    private var loopThread: Thread? = null
    private var readThread: Thread? = null
    private val udpBuf = ByteBuffer.allocate(65535)
    private val recheckWanted = AtomicBoolean(false)
    /** Recently blocked connections, so an app's retries are refused quietly without new records. */
    private val blockedKeys = HashMap<Key, Long>()
    private class DnsAnswer(val key: Key, val rec: FlowRecord, val answer: ByteArray?)
    private val dnsAnswers = ConcurrentLinkedQueue<DnsAnswer>()

    /** Sees every packet in both directions (for packet capture). Must be quick. */
    @Volatile var tap: ((ByteArray, Int, Int) -> Unit)? = null

    /** Re-applies the firewall to every open connection (call after the rules or the situation change). */
    fun recheck() { recheckWanted.set(true); selector.wakeup() }

    /** Connections that are open or opening. */
    val active = ConcurrentHashMap<Long, FlowRecord>()
    /** Connections that have finished, waiting to be collected by storage. */
    val finished = ConcurrentLinkedQueue<FlowRecord>()
    val dns = DnsCache()
    val totalUp = AtomicLong()
    val totalDown = AtomicLong()
    @Volatile var stoppedReason: String? = null; private set

    fun start() {
        if (!running.compareAndSet(false, true)) return
        readThread = Thread({ readLoop() }, "tw-tun-read").apply { isDaemon = true; start() }
        loopThread = Thread({ mainLoop() }, "tw-engine").apply { isDaemon = true; priority = Thread.MAX_PRIORITY - 1; start() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try { tun.close() } catch (_: Exception) {}
        selector.wakeup()
        loopThread?.join(2000)
        readThread?.join(500)
    }

    val isRunning get() = running.get()

    // ---------------------------------------------------------------- threads

    private fun readLoop() {
        val buf = ByteArray(65536)
        try {
            while (running.get()) {
                val n = tun.read(buf)
                if (n < 0) break
                if (n == 0) continue
                tap?.let { t -> try { t(buf, 0, n) } catch (_: Exception) {} }
                inbox.add(buf.copyOf(n))
                if (wakePending.compareAndSet(false, true)) selector.wakeup()
            }
        } catch (e: Exception) {
            if (running.get()) stoppedReason = "Tunnel read failed: ${e.message}"
        }
        if (running.get()) { running.set(false); selector.wakeup() }
    }

    private fun mainLoop() {
        var lastTick = 0L
        try {
            while (running.get()) {
                // Wake often only while connections are open; sleep longer when idle to save battery.
                selector.select(if (tcp.isEmpty() && udp.isEmpty()) 2000L else 250L)
                wakePending.set(false)
                while (true) {
                    val pkt = inbox.poll() ?: break
                    try { handle(pkt) } catch (e: Exception) { /* a malformed packet must never stop the engine */ }
                }
                while (true) {
                    val a = dnsAnswers.poll() ?: break
                    try { dnsAnswered(a) } catch (_: Exception) {}
                }
                if (recheckWanted.getAndSet(false)) try { recheckAll() } catch (_: Exception) {}
                val it = selector.selectedKeys().iterator()
                while (it.hasNext()) {
                    val k = it.next(); it.remove()
                    try {
                        when (val a = k.attachment()) {
                            is TcpConn -> a.ready(k)
                            is UdpConn -> a.ready()
                        }
                    } catch (_: CancelledKeyException) {}
                }
                val now = clock()
                if (now - lastTick >= 200) { lastTick = now; tick(now) }
            }
        } catch (e: Exception) {
            stoppedReason = "Engine stopped: ${e.message}"
        } finally {
            for (c in tcp.values.toList()) c.close(FlowRecord.ST_CLOSED, null, sendReset = false)
            for (u in udp.values.toList()) u.close()
            try { selector.close() } catch (_: Exception) {}
            running.set(false)
        }
    }

    private fun handle(pkt: ByteArray) {
        val p = Parsed.parse(pkt, pkt.size) ?: return
        when (p.proto) {
            Proto.TCP -> handleTcp(p)
            Proto.UDP -> handleUdp(p)
        }
    }

    private fun tick(now: Long) {
        for (c in tcp.values.toList()) c.tick(now)
        for (u in udp.values.toList()) u.tick(now)
        if (blockedKeys.isNotEmpty()) blockedKeys.values.removeAll { it < now }
    }

    private fun recheckAll() {
        blockedKeys.clear()   // a rule may have been lifted: let retries through to be judged afresh
        for (c in tcp.values.toList()) {
            val why = hooks.verdict(c.rec, c.named) ?: continue
            c.close(FlowRecord.ST_BLOCKED, why, sendReset = true)
        }
        for (u in udp.values.toList()) {
            val why = hooks.verdict(u.rec, true) ?: continue
            u.close(FlowRecord.ST_BLOCKED, why)
        }
    }

    private fun rememberBlocked(key: Key) { blockedKeys[key] = clock() + 30_000L }

    private fun send(pkt: ByteArray) {
        tap?.let { t -> try { t(pkt, 0, pkt.size) } catch (_: Exception) {} }
        try { tun.write(pkt, 0, pkt.size) } catch (e: IOException) {
            stoppedReason = "Tunnel write failed: ${e.message}"; running.set(false)
        }
    }

    private fun isOwnDns(ip: Ip) = ip == cfg.dns4 || (cfg.dns6 != null && ip == cfg.dns6)

    private fun newRecord(proto: Int, p: Parsed): FlowRecord {
        val r = FlowRecord(ids.incrementAndGet(), proto, p.src, p.sport, p.dst, p.dport, clock())
        r.uid = try {
            hooks.uidFor(proto, InetSocketAddress(p.src.toInet(), p.sport), InetSocketAddress(p.dst.toInet(), p.dport))
        } catch (_: Exception) { FlowRecord.UID_UNKNOWN }
        dns.get(p.dst)?.let { r.domain = it.name; r.cname = it.cname; r.domainSource = FlowRecord.SRC_DNS }
        return r
    }

    private fun finish(r: FlowRecord, state: Int, error: String?) {
        if (!r.active && r.endMs != 0L) return
        r.state = state; r.error = error; r.endMs = clock()
        active.remove(r.id)
        finished.add(r)
    }

    // ---------------------------------------------------------------- TCP

    private fun handleTcp(p: Parsed) {
        val key = Key(Proto.TCP, p.src, p.sport, p.dst, p.dport)
        val c = tcp[key]
        val syn = p.flags and TcpFlag.SYN != 0
        val ackf = p.flags and TcpFlag.ACK != 0
        if (p.flags and TcpFlag.RST != 0) { c?.close(FlowRecord.ST_CLOSED, null, sendReset = false); return }
        if (c == null) {
            if (syn && !ackf && blockedKeys.containsKey(key)) { send(Build.tcp(p.dst, p.dport, p.src, p.sport, 0, p.seq + 1, TcpFlag.RST or TcpFlag.ACK, 0)); return }
            if (syn && !ackf) openTcp(p, key)
            else if (p.flags and TcpFlag.FIN == 0 || p.payloadLen > 0) resetUnknown(p)
            return
        }
        if (syn && !ackf) { c.dupSyn(); return }
        c.onPacket(p)
    }

    private fun resetUnknown(p: Parsed) {
        val ackf = p.flags and TcpFlag.ACK != 0
        val pkt = if (ackf) Build.tcp(p.dst, p.dport, p.src, p.sport, p.ack, 0, TcpFlag.RST, 0)
        else Build.tcp(p.dst, p.dport, p.src, p.sport, 0, p.seq + p.payloadLen, TcpFlag.RST or TcpFlag.ACK, 0)
        send(pkt)
    }

    private fun openTcp(p: Parsed, key: Key) {
        val rst = { send(Build.tcp(p.dst, p.dport, p.src, p.sport, 0, p.seq + 1, TcpFlag.RST or TcpFlag.ACK, 0)) }
        // Android tries encrypted DNS (port 853) on the tunnel's DNS address; refuse at once so it falls back.
        if (isOwnDns(p.dst) && p.dport != 53) { rst(); return }
        val rec = newRecord(Proto.TCP, p)
        if (isOwnDns(p.dst)) { rec.appProto = "DNS"; rec.domainSource = FlowRecord.SRC_QUERY }
        hooks.verdict(rec, false)?.let { why -> rst(); rememberBlocked(key); finish(rec, FlowRecord.ST_BLOCKED, why); return }
        val dest = if (isOwnDns(p.dst)) InetSocketAddress(hooks.upstreamDns(), 53) else hooks.destination(p.dst, p.dport)
        val ch: SocketChannel
        try {
            ch = SocketChannel.open()
            ch.configureBlocking(false)
            if (!hooks.protect(ch.socket())) { ch.close(); rst(); finish(rec, FlowRecord.ST_FAILED, "Could not protect socket"); return }
            try { ch.setOption(StandardSocketOptions.TCP_NODELAY, true) } catch (_: Exception) {}
        } catch (e: IOException) { rst(); finish(rec, FlowRecord.ST_FAILED, e.message); return }
        val c = TcpConn(key, rec, ch, p)
        tcp[key] = c
        active[rec.id] = rec
        try {
            val done = ch.connect(dest)
            c.sk = ch.register(selector, if (done) 0 else SelectionKey.OP_CONNECT, c)
            if (done) c.connected()
        } catch (e: Exception) {
            c.fail(e.message ?: "Could not connect")
        }
    }

    private inner class TcpConn(val key: Key, val rec: FlowRecord, val ch: SocketChannel, syn: Parsed) {
        var sk: SelectionKey? = null
        val app = key.src; val appPort = key.sport
        val far = key.dst; val farPort = key.dport
        var state = CONNECTING
        val iss = rnd.nextInt()
        var rcvNxt = syn.seq + 1
        var sndUna = iss + 1
        var sndNxt = iss + 1
        var clientWnd = syn.window
        val ourMss = cfg.mtu - if (far.isV6) 60 else 40
        val segMss = minOf(if (syn.mssOption > 0) syn.mssOption else if (far.isV6) 1220 else 536, ourMss)
        val up = ByteQueue(WINDOW)          // app -> server, waiting for the socket
        val down = ByteQueue(WINDOW)        // server -> app, unacknowledged + unsent
        var appFin = false
        var outShut = false
        var farEof = false
        var finSent = false
        var finSeq = 0
        var finAcked = false
        var lastProgress = clock()
        var rto = RTO_MIN
        var retries = 0
        var synAckAt = 0L
        var advertised = WINDOW
        var sniff: ByteArray? = ByteArray(0)
        /** True once the name is settled and the firewall has had its say; until then the app's first bytes are held back. */
        var named = false
        var closed = false

        fun ourWindow() = minOf(WINDOW, up.free)

        fun packet(flags: Int, seq: Int = sndNxt, data: ByteArray? = null, off: Int = 0, len: Int = 0, mss: Int = 0): ByteArray {
            val w = ourWindow(); advertised = w
            return Build.tcp(far, farPort, app, appPort, seq, rcvNxt, flags, w, data, off, len, mss)
        }

        fun connected() {
            if (!ch.finishConnect()) return
            state = SYNACK_SENT
            sendSynAck()
            interest()
        }

        fun sendSynAck() {
            synAckAt = clock()
            send(packet(TcpFlag.SYN or TcpFlag.ACK, seq = iss, mss = ourMss))
        }

        fun dupSyn() { if (state == SYNACK_SENT) sendSynAck() }

        fun ready(k: SelectionKey) {
            if (closed) return
            try {
                if (k.isConnectable) { connected(); return }
                if (k.isWritable) flushUp()
                if (k.isReadable) readFar()
                interest()
                maybeDone()
            } catch (e: IOException) {
                if (state == CONNECTING) fail(e.message ?: "Could not connect")
                else close(if (rec.bytesDown + rec.bytesUp > 0) FlowRecord.ST_CLOSED else FlowRecord.ST_FAILED, e.message, sendReset = true)
            }
        }

        fun onPacket(p: Parsed) {
            if (closed) return
            val now = clock()
            if (p.flags and TcpFlag.ACK != 0) {
                if (state == SYNACK_SENT && p.ack == iss + 1) {
                    state = ESTABLISHED; rec.state = FlowRecord.ST_OPEN; lastProgress = now
                }
                if (state >= ESTABLISHED) {
                    val inflight = sndNxt - sndUna
                    var acked = p.ack - sndUna
                    if (finSent && !finAcked && p.ack == finSeq + 1) { finAcked = true; acked = finSeq - sndUna }
                    if (acked in 1..inflight) {
                        down.consume(acked); sndUna += acked
                        lastProgress = now; retries = 0; rto = RTO_MIN
                    }
                    clientWnd = p.window
                }
            }
            if (state < ESTABLISHED) return
            val len = p.payloadLen
            if (len > 0) {
                val already = rcvNxt - p.seq
                if (already in 0 until len) {
                    val take = up.write(p.buf, p.dataOff + already, len - already)
                    if (take > 0) {
                        if (sniff != null) sniffUp(p.buf, p.dataOff + already, take)
                        if (closed) return
                        rcvNxt += take
                        rec.bytesUp += take; rec.pktsUp++; rec.lastMs = now
                        totalUp.addAndGet(take.toLong())
                    }
                }
                // ACK what we have (also answers duplicates and out-of-order segments).
                try { flushUp() } catch (e: IOException) { close(FlowRecord.ST_CLOSED, e.message, sendReset = true); return }
                send(packet(TcpFlag.ACK))
            }
            if (p.flags and TcpFlag.FIN != 0 && !appFin && p.seq + len == rcvNxt) {
                appFin = true; rcvNxt += 1
                send(packet(TcpFlag.ACK))
                try { if (up.isEmpty()) shutOut() } catch (_: IOException) {}
            }
            pushDown()
            interest()
            maybeDone()
        }

        private fun sniffUp(b: ByteArray, off: Int, len: Int) {
            val prev = sniff ?: return
            val all = if (prev.isEmpty()) b.copyOfRange(off, off + len) else prev + b.copyOfRange(off, off + len)
            val h = Sniff.firstBytes(all, 0, all.size)
            when (h.kind) {
                Sniff.Kind.NEED_MORE -> {
                    if (all.size <= 16384) { sniff = all; return }
                    sniff = null; named = true   // never found a name; decide on what we have
                    hooks.verdict(rec, true)?.let { why -> rememberBlocked(key); close(FlowRecord.ST_BLOCKED, why, sendReset = true) }
                    return
                }
                Sniff.Kind.TLS -> rec.appProto = if (h.alpn?.startsWith("h2") == true) "HTTPS/2" else "HTTPS"
                Sniff.Kind.HTTP -> rec.appProto = "HTTP"
                Sniff.Kind.OTHER -> {}
            }
            h.host?.let {
                rec.domain = it
                rec.domainSource = if (h.kind == Sniff.Kind.HTTP) FlowRecord.SRC_HTTP else FlowRecord.SRC_TLS
            }
            sniff = null
            named = true
            hooks.verdict(rec, true)?.let { why -> rememberBlocked(key); close(FlowRecord.ST_BLOCKED, why, sendReset = true) }
        }

        private fun shutOut() {
            if (!outShut) { outShut = true; ch.shutdownOutput() }
        }

        fun flushUp() {
            if (sniff != null) return   // hold the first bytes until the firewall has seen the name
            while (!up.isEmpty()) {
                val n = ch.write(up.readBuffer())
                if (n <= 0) break
                up.consume(n)
            }
            if (up.isEmpty() && appFin) shutOut()
            // Tell the app the window has re-opened if we had squeezed it.
            if (state >= ESTABLISHED && advertised < segMss && ourWindow() >= segMss) send(packet(TcpFlag.ACK))
        }

        fun readFar() {
            if (farEof) return
            val space = down.free
            if (space <= 0) return
            val bb = down.writeBuffer(space)
            val start = bb.position()
            val n = ch.read(bb)
            if (n < 0) { farEof = true }
            else if (n > 0) {
                down.commit(bb.position() - start)
                rec.bytesDown += n; rec.lastMs = clock()
                totalDown.addAndGet(n.toLong())
            }
            pushDown()
        }

        fun pushDown() {
            if (state < ESTABLISHED) return
            while (true) {
                val inflight = sndNxt - sndUna
                val unsent = down.size - inflight
                if (unsent <= 0) break
                val wnd = clientWnd - inflight
                if (wnd <= 0) break
                val seg = minOf(segMss, unsent, wnd)
                send(packet(TcpFlag.ACK or TcpFlag.PSH, data = down.arr, off = down.head + inflight, len = seg))
                sndNxt += seg
                rec.pktsDown++
            }
            if (farEof && !finSent && down.size == sndNxt - sndUna) {
                finSeq = sndNxt; finSent = true
                send(packet(TcpFlag.FIN or TcpFlag.ACK, seq = finSeq))
                if (sndNxt == sndUna) lastProgress = clock()
            }
        }

        fun interest() {
            val k = sk ?: return
            if (!k.isValid) return
            var ops = 0
            if (state == CONNECTING) ops = SelectionKey.OP_CONNECT
            else {
                if (state >= ESTABLISHED && !farEof && down.free > 0) ops = ops or SelectionKey.OP_READ
                if (!up.isEmpty()) ops = ops or SelectionKey.OP_WRITE
            }
            if (k.interestOps() != ops) k.interestOps(ops)
        }

        fun maybeDone() {
            if (appFin && outShut && finSent && finAcked && up.isEmpty()) close(FlowRecord.ST_CLOSED, null, sendReset = false)
        }

        fun tick(now: Long) {
            if (closed) return
            when (state) {
                CONNECTING -> if (now - rec.startMs > CONNECT_TIMEOUT) fail("Timed out")
                SYNACK_SENT -> if (now - synAckAt > 1000) {
                    if (now - rec.startMs > CONNECT_TIMEOUT) close(FlowRecord.ST_FAILED, "App never answered", sendReset = true) else sendSynAck()
                }
                else -> {
                    val outstanding = sndNxt != sndUna || (finSent && !finAcked)
                    if (outstanding && now - lastProgress > rto) {
                        if (++retries > MAX_RETRIES) { close(FlowRecord.ST_CLOSED, "App stopped answering", sendReset = true); return }
                        sndNxt = sndUna          // go back and resend everything unacknowledged
                        if (finSent && !finAcked) finSent = false
                        pushDown()
                        rto = minOf(rto * 2, RTO_MAX); lastProgress = now
                    } else if (clientWnd == 0 && down.size > sndNxt - sndUna && now - lastProgress > rto) {
                        // Window probe: one byte beyond the window makes the app re-announce its window.
                        send(packet(TcpFlag.ACK, data = down.arr, off = down.head + (sndNxt - sndUna), len = 1))
                        rto = minOf(rto * 2, RTO_MAX); lastProgress = now
                    }
                    val idle = now - rec.lastMs
                    if ((appFin || farEof) && idle > HALF_CLOSE_TIMEOUT) close(FlowRecord.ST_CLOSED, null, sendReset = true)
                    else if (idle > IDLE_TIMEOUT) close(FlowRecord.ST_CLOSED, "Idle", sendReset = true)
                    interest()
                }
            }
        }

        fun fail(msg: String) {
            send(Build.tcp(far, farPort, app, appPort, 0, rcvNxt, TcpFlag.RST or TcpFlag.ACK, 0))
            closeQuiet(); rec.error = msg
            finish(rec, FlowRecord.ST_FAILED, msg)
        }

        fun close(st: Int, err: String?, sendReset: Boolean) {
            if (closed) return
            if (sendReset && state >= SYNACK_SENT) send(Build.tcp(far, farPort, app, appPort, sndNxt, rcvNxt, TcpFlag.RST or TcpFlag.ACK, 0))
            closeQuiet()
            finish(rec, st, err)
        }

        private fun closeQuiet() {
            closed = true
            tcp.remove(key)
            try { sk?.cancel() } catch (_: Exception) {}
            try { ch.close() } catch (_: Exception) {}
            up.clear(); down.clear()
        }
    }

    // ---------------------------------------------------------------- UDP

    private fun handleUdp(p: Parsed) {
        val key = Key(Proto.UDP, p.src, p.sport, p.dst, p.dport)
        var u = udp[key]
        if (u == null) {
            if (isOwnDns(p.dst) && p.dport != 53) return
            if (blockedKeys.containsKey(key)) return
            val rec = newRecord(Proto.UDP, p)
            rec.appProto = when (p.dport) { 53 -> "DNS"; 443 -> "QUIC"; 123 -> "NTP"; 5353 -> "mDNS"; 3478, 19302 -> "STUN"; else -> null }
            hooks.verdict(rec, true)?.let { why -> rememberBlocked(key); finish(rec, FlowRecord.ST_BLOCKED, why); return }
            if (isOwnDns(p.dst) && tryEncryptedDns(p, key, rec)) return
            val dest = if (isOwnDns(p.dst)) InetSocketAddress(hooks.upstreamDns(), 53) else hooks.destination(p.dst, p.dport)
            try {
                val ch = DatagramChannel.open()
                ch.configureBlocking(false)
                if (!hooks.protect(ch.socket())) { ch.close(); finish(rec, FlowRecord.ST_FAILED, "Could not protect socket"); return }
                ch.connect(dest)
                u = UdpConn(key, rec, ch, p.dport == 53)
                u.sk = ch.register(selector, SelectionKey.OP_READ, u)
                rec.state = FlowRecord.ST_OPEN
                udp[key] = u
                active[rec.id] = rec
            } catch (e: Exception) {
                finish(rec, FlowRecord.ST_FAILED, e.message); return
            }
        }
        u.fromApp(p)
    }

    private inner class UdpConn(val key: Key, val rec: FlowRecord, val ch: DatagramChannel, val isDns: Boolean) {
        var sk: SelectionKey? = null
        var closed = false
        var answered = false

        fun fromApp(p: Parsed) {
            val len = p.payloadLen
            if (isDns && rec.domain == null) {
                Sniff.dnsQueryName(p.buf, p.dataOff, len)?.let { rec.domain = it; rec.domainSource = FlowRecord.SRC_QUERY }
            }
            try { ch.write(ByteBuffer.wrap(p.buf, p.dataOff, len)) } catch (e: IOException) { close(); return }
            rec.bytesUp += len; rec.pktsUp++; rec.lastMs = clock()
            totalUp.addAndGet(len.toLong())
        }

        fun ready() {
            if (closed) return
            while (true) {
                udpBuf.clear()
                val n = try { ch.read(udpBuf) } catch (e: IOException) { close(); return }
                if (n <= 0) break
                val data = udpBuf.array()
                if (isDns) {
                    Sniff.dnsResponse(data, 0, n)?.let { a ->
                        val now = clock()
                        val cn = a.cnames.lastOrNull()
                        for (ip in a.ips) dns.put(ip, a.qname, cn, now)
                        answered = true
                    }
                }
                send(Build.udp(key.dst, key.dport, key.src, key.sport, data, 0, n))
                rec.bytesDown += n; rec.pktsDown++; rec.lastMs = clock()
                totalDown.addAndGet(n.toLong())
            }
        }

        fun tick(now: Long) {
            val idle = now - rec.lastMs
            if ((isDns && (answered && idle > 2000 || idle > 15000)) || idle > UDP_IDLE) close()
        }

        fun close(st: Int = FlowRecord.ST_CLOSED, why: String? = null) {
            if (closed) return
            closed = true
            udp.remove(key)
            try { sk?.cancel() } catch (_: Exception) {}
            try { ch.close() } catch (_: Exception) {}
            if (st == FlowRecord.ST_BLOCKED) rememberBlocked(key)
            finish(rec, st, why)
        }
    }

    // ---------------------------------------------------------------- encrypted DNS

    /** Hands a lookup sent to Tracewire's DNS address to the encrypted resolver, if there is one. */
    private fun tryEncryptedDns(p: Parsed, key: Key, rec: FlowRecord): Boolean {
        val len = p.payloadLen
        val query = p.buf.copyOfRange(p.dataOff, p.dataOff + len)
        Sniff.dnsQueryName(query, 0, len)?.let { rec.domain = it; rec.domainSource = FlowRecord.SRC_QUERY }
        rec.appProto = "DNS"
        val taken = hooks.resolve(query) { answer ->
            dnsAnswers.add(DnsAnswer(key, rec, answer))
            if (wakePending.compareAndSet(false, true)) selector.wakeup()
        }
        if (!taken) return false
        rec.state = FlowRecord.ST_OPEN
        rec.bytesUp += len; rec.pktsUp++; rec.lastMs = clock()
        totalUp.addAndGet(len.toLong())
        active[rec.id] = rec
        return true
    }

    private fun dnsAnswered(a: DnsAnswer) {
        val ans = a.answer
        if (ans == null) { finish(a.rec, FlowRecord.ST_FAILED, "Encrypted DNS didn't answer"); return }
        Sniff.dnsResponse(ans, 0, ans.size)?.let { r ->
            val now = clock(); val cn = r.cnames.lastOrNull()
            for (ip in r.ips) dns.put(ip, r.qname, cn, now)
        }
        send(Build.udp(a.key.dst, a.key.dport, a.key.src, a.key.sport, ans, 0, ans.size))
        a.rec.bytesDown += ans.size; a.rec.pktsDown++; a.rec.lastMs = clock()
        a.rec.appProto = "DNS"
        totalDown.addAndGet(ans.size.toLong())
        finish(a.rec, FlowRecord.ST_CLOSED, null)
    }

    companion object {
        const val WINDOW = 65535
        private const val CONNECTING = 0
        private const val SYNACK_SENT = 1
        private const val ESTABLISHED = 2
        private const val RTO_MIN = 400L
        private const val RTO_MAX = 6000L
        private const val MAX_RETRIES = 10
        private const val CONNECT_TIMEOUT = 25_000L
        private const val HALF_CLOSE_TIMEOUT = 60_000L
        private const val IDLE_TIMEOUT = 30 * 60_000L
        private const val UDP_IDLE = 120_000L
    }
}
