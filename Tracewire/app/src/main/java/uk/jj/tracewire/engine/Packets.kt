// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.engine

import java.net.InetAddress

/** An IP address held as raw bytes (4 for IPv4, 16 for IPv6), usable as a map key. */
class Ip(val bytes: ByteArray) {
    val isV6: Boolean get() = bytes.size == 16
    override fun equals(other: Any?): Boolean = other is Ip && other.bytes.contentEquals(bytes)
    override fun hashCode(): Int = bytes.contentHashCode()
    fun toInet(): InetAddress = InetAddress.getByAddress(bytes)
    override fun toString(): String = text(bytes)

    companion object {
        fun of(a: InetAddress) = Ip(a.address)
        fun parse(s: String) = Ip(InetAddress.getByName(s).address)

        fun text(b: ByteArray): String {
            if (b.size == 4) return "${b[0].toInt() and 255}.${b[1].toInt() and 255}.${b[2].toInt() and 255}.${b[3].toInt() and 255}"
            // RFC 5952 style: lower case, longest zero run collapsed.
            val g = IntArray(8) { ((b[it * 2].toInt() and 255) shl 8) or (b[it * 2 + 1].toInt() and 255) }
            var bestS = -1; var bestL = 0; var i = 0
            while (i < 8) {
                if (g[i] == 0) { var j = i; while (j < 8 && g[j] == 0) j++; if (j - i > bestL && j - i > 1) { bestS = i; bestL = j - i }; i = j } else i++
            }
            val sb = StringBuilder()
            i = 0
            while (i < 8) {
                if (i == bestS) { sb.append("::"); i += bestL; continue }
                if (sb.isNotEmpty() && !sb.endsWith(":")) sb.append(':')
                sb.append(Integer.toHexString(g[i])); i++
            }
            return sb.toString()
        }
    }
}

object Proto { const val TCP = 6; const val UDP = 17; const val ICMP = 1; const val ICMP6 = 58 }

object TcpFlag { const val FIN = 1; const val SYN = 2; const val RST = 4; const val PSH = 8; const val ACK = 16 }

/** A parsed view over one IP packet read from the tunnel. No copies of the payload are made. */
class Parsed(val buf: ByteArray, val len: Int) {
    var v6 = false
    var proto = 0
    var src: Ip = EMPTY
    var dst: Ip = EMPTY
    var l4 = 0            // offset of TCP/UDP header
    var l4End = 0         // end of the IP payload
    var sport = 0
    var dport = 0
    // TCP
    var seq = 0
    var ack = 0
    var flags = 0
    var window = 0
    var dataOff = 0       // offset of TCP/UDP payload
    var mssOption = 0
    val payloadLen get() = l4End - dataOff

    companion object {
        private val EMPTY = Ip(ByteArray(4))

        /** Returns null for packets we do not handle (fragments, unknown protocols, malformed). */
        fun parse(buf: ByteArray, len: Int): Parsed? {
            if (len < 20) return null
            val p = Parsed(buf, len)
            val ver = (buf[0].toInt() ushr 4) and 15
            if (ver == 4) {
                val ihl = (buf[0].toInt() and 15) * 4
                val total = u16(buf, 2)
                if (ihl < 20 || total > len || total < ihl) return null
                val frag = u16(buf, 6)
                if ((frag and 0x1FFF) != 0 || (frag and 0x2000) != 0) return null // fragments not supported
                p.proto = buf[9].toInt() and 255
                p.src = Ip(buf.copyOfRange(12, 16)); p.dst = Ip(buf.copyOfRange(16, 20))
                p.l4 = ihl; p.l4End = total
            } else if (ver == 6) {
                if (len < 40) return null
                val payload = u16(buf, 4)
                if (40 + payload > len) return null
                p.v6 = true
                p.src = Ip(buf.copyOfRange(8, 24)); p.dst = Ip(buf.copyOfRange(24, 40))
                var next = buf[6].toInt() and 255
                var off = 40
                val end = 40 + payload
                // Walk extension headers we may see from apps.
                while (next == 0 || next == 43 || next == 60) {
                    if (off + 8 > end) return null
                    val n = buf[off].toInt() and 255
                    off += ((buf[off + 1].toInt() and 255) + 1) * 8
                    next = n
                }
                if (next == 44) return null // fragment
                p.proto = next; p.l4 = off; p.l4End = end
            } else return null

            when (p.proto) {
                Proto.TCP -> {
                    if (p.l4 + 20 > p.l4End) return null
                    val b = p.l4
                    p.sport = u16(buf, b); p.dport = u16(buf, b + 2)
                    p.seq = i32(buf, b + 4); p.ack = i32(buf, b + 8)
                    val doff = ((buf[b + 12].toInt() ushr 4) and 15) * 4
                    if (doff < 20 || b + doff > p.l4End) return null
                    p.flags = buf[b + 13].toInt() and 0x3F
                    p.window = u16(buf, b + 14)
                    p.dataOff = b + doff
                    if (p.flags and TcpFlag.SYN != 0) {
                        var o = b + 20
                        while (o < b + doff) {
                            val kind = buf[o].toInt() and 255
                            if (kind == 0) break
                            if (kind == 1) { o++; continue }
                            if (o + 1 >= b + doff) break
                            val l = buf[o + 1].toInt() and 255
                            if (l < 2) break
                            if (kind == 2 && l == 4) p.mssOption = u16(buf, o + 2)
                            o += l
                        }
                    }
                }
                Proto.UDP -> {
                    if (p.l4 + 8 > p.l4End) return null
                    p.sport = u16(buf, p.l4); p.dport = u16(buf, p.l4 + 2)
                    p.dataOff = p.l4 + 8
                }
                else -> { p.dataOff = p.l4 }
            }
            return p
        }

        fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 255) shl 8) or (b[o + 1].toInt() and 255)
        fun i32(b: ByteArray, o: Int) = ((b[o].toInt() and 255) shl 24) or ((b[o + 1].toInt() and 255) shl 16) or
            ((b[o + 2].toInt() and 255) shl 8) or (b[o + 3].toInt() and 255)
    }
}

/** Builds IPv4/IPv6 packets with correct checksums. */
object Build {
    private fun put16(b: ByteArray, o: Int, v: Int) { b[o] = (v ushr 8).toByte(); b[o + 1] = v.toByte() }
    private fun put32(b: ByteArray, o: Int, v: Int) { b[o] = (v ushr 24).toByte(); b[o + 1] = (v ushr 16).toByte(); b[o + 2] = (v ushr 8).toByte(); b[o + 3] = v.toByte() }

    private var ipId = 1

    private fun ipHeader(b: ByteArray, src: Ip, dst: Ip, proto: Int, l4Len: Int): Int {
        return if (!src.isV6) {
            val total = 20 + l4Len
            b[0] = 0x45; b[1] = 0
            put16(b, 2, total)
            put16(b, 4, (ipId++) and 0xFFFF)
            put16(b, 6, 0x4000) // don't fragment
            b[8] = 64; b[9] = proto.toByte()
            put16(b, 10, 0)
            System.arraycopy(src.bytes, 0, b, 12, 4); System.arraycopy(dst.bytes, 0, b, 16, 4)
            put16(b, 10, finish(sum(b, 0, 20, 0)))
            20
        } else {
            b[0] = 0x60; b[1] = 0; b[2] = 0; b[3] = 0
            put16(b, 4, l4Len)
            b[6] = proto.toByte(); b[7] = 64
            System.arraycopy(src.bytes, 0, b, 8, 16); System.arraycopy(dst.bytes, 0, b, 24, 16)
            40
        }
    }

    private fun pseudo(src: Ip, dst: Ip, proto: Int, l4Len: Int): Long {
        var s = sum(src.bytes, 0, src.bytes.size, 0)
        s = sum(dst.bytes, 0, dst.bytes.size, s)
        return s + proto + l4Len
    }

    fun tcp(
        src: Ip, sport: Int, dst: Ip, dport: Int, seq: Int, ack: Int, flags: Int, window: Int,
        data: ByteArray? = null, dataOff: Int = 0, dataLen: Int = 0, mss: Int = 0,
    ): ByteArray {
        val opt = if (mss > 0) 4 else 0
        val tcpLen = 20 + opt + dataLen
        val ipLen = if (src.isV6) 40 else 20
        val b = ByteArray(ipLen + tcpLen)
        val o = ipHeader(b, src, dst, Proto.TCP, tcpLen)
        put16(b, o, sport); put16(b, o + 2, dport)
        put32(b, o + 4, seq); put32(b, o + 8, ack)
        b[o + 12] = (((20 + opt) / 4) shl 4).toByte()
        b[o + 13] = flags.toByte()
        put16(b, o + 14, window.coerceIn(0, 65535))
        if (opt > 0) { b[o + 20] = 2; b[o + 21] = 4; put16(b, o + 22, mss) }
        if (dataLen > 0 && data != null) System.arraycopy(data, dataOff, b, o + 20 + opt, dataLen)
        put16(b, o + 16, finish(sum(b, o, tcpLen, pseudo(src, dst, Proto.TCP, tcpLen))))
        return b
    }

    fun udp(src: Ip, sport: Int, dst: Ip, dport: Int, data: ByteArray, dataOff: Int, dataLen: Int): ByteArray {
        val udpLen = 8 + dataLen
        val ipLen = if (src.isV6) 40 else 20
        val b = ByteArray(ipLen + udpLen)
        val o = ipHeader(b, src, dst, Proto.UDP, udpLen)
        put16(b, o, sport); put16(b, o + 2, dport); put16(b, o + 4, udpLen)
        System.arraycopy(data, dataOff, b, o + 8, dataLen)
        var c = finish(sum(b, o, udpLen, pseudo(src, dst, Proto.UDP, udpLen)))
        if (c == 0) c = 0xFFFF
        put16(b, o + 6, c)
        return b
    }

    fun sum(b: ByteArray, off: Int, len: Int, start: Long): Long {
        var s = start
        var i = off
        val end = off + len
        while (i + 1 < end) { s += ((b[i].toInt() and 255) shl 8) or (b[i + 1].toInt() and 255); i += 2 }
        if (i < end) s += (b[i].toInt() and 255) shl 8
        return s
    }

    fun finish(s0: Long): Int {
        var s = s0
        while (s ushr 16 != 0L) s = (s and 0xFFFF) + (s ushr 16)
        return (s.inv() and 0xFFFF).toInt()
    }
}
