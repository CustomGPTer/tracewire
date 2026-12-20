// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.engine

/** Reads names out of traffic: DNS answers, TLS ClientHello (SNI) and plain HTTP Host headers. */
object Sniff {

    class DnsAnswer(val qname: String, val qtype: Int, val ips: List<Ip>, val cnames: List<String>, val rcode: Int)

    /** Parses a DNS message (UDP payload). Returns null for anything that isn't a response. */
    fun dnsResponse(b: ByteArray, off: Int, len: Int): DnsAnswer? {
        if (len < 12) return null
        val end = off + len
        val flags = Parsed.u16(b, off + 2)
        if (flags and 0x8000 == 0) return null // a query, not a response
        val rcode = flags and 15
        val qd = Parsed.u16(b, off + 4)
        val an = Parsed.u16(b, off + 6)
        if (qd != 1) return null
        var p = off + 12
        val (qname, afterQ) = readName(b, off, p, end) ?: return null
        p = afterQ
        if (p + 4 > end) return null
        val qtype = Parsed.u16(b, p); p += 4
        val ips = ArrayList<Ip>(4)
        val cnames = ArrayList<String>(2)
        for (i in 0 until an) {
            val (_, afterN) = readName(b, off, p, end) ?: break
            p = afterN
            if (p + 10 > end) break
            val type = Parsed.u16(b, p)
            val rdlen = Parsed.u16(b, p + 8)
            p += 10
            if (p + rdlen > end) break
            when {
                type == 1 && rdlen == 4 -> ips += Ip(b.copyOfRange(p, p + 4))
                type == 28 && rdlen == 16 -> ips += Ip(b.copyOfRange(p, p + 16))
                type == 5 -> readName(b, off, p, end)?.let { cnames += it.first }
            }
            p += rdlen
        }
        return DnsAnswer(qname.lowercase(), qtype, ips, cnames.map { it.lowercase() }, rcode)
    }

    /** Reads the question name of a DNS query (for counting lookups). */
    fun dnsQueryName(b: ByteArray, off: Int, len: Int): String? {
        if (len < 12) return null
        if (Parsed.u16(b, off + 2) and 0x8000 != 0) return null
        if (Parsed.u16(b, off + 4) != 1) return null
        return readName(b, off, off + 12, off + len)?.first?.lowercase()
    }

    /** Returns the name and the position just after it in the message (compression aware). */
    private fun readName(b: ByteArray, msg: Int, start: Int, end: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var p = start
        var after = -1
        var jumps = 0
        while (true) {
            if (p >= end) return null
            val l = b[p].toInt() and 255
            when {
                l == 0 -> { p++; break }
                l and 0xC0 == 0xC0 -> {
                    if (p + 1 >= end || ++jumps > 20) return null
                    val ptr = ((l and 0x3F) shl 8) or (b[p + 1].toInt() and 255)
                    if (after < 0) after = p + 2
                    p = msg + ptr
                }
                l and 0xC0 != 0 -> return null
                else -> {
                    if (p + 1 + l > end) return null
                    if (sb.isNotEmpty()) sb.append('.')
                    for (i in 1..l) {
                        val c = b[p + i].toInt() and 255
                        sb.append(if (c in 33..126) c.toChar() else '?')
                    }
                    p += 1 + l
                    if (sb.length > 255) return null
                }
            }
        }
        return sb.toString() to (if (after >= 0) after else p)
    }

    enum class Kind { TLS, HTTP, OTHER, NEED_MORE }
    class Hello(val kind: Kind, val host: String?, val alpn: String? = null)

    /** Looks at the first bytes an app sends on a TCP connection. */
    fun firstBytes(b: ByteArray, off: Int, len: Int): Hello {
        if (len <= 0) return Hello(Kind.NEED_MORE, null)
        val first = b[off].toInt() and 255
        if (first == 0x16) return tls(b, off, len)
        if (first in 'A'.code..'Z'.code) return http(b, off, len)
        return Hello(Kind.OTHER, null)
    }

    private fun tls(b: ByteArray, off: Int, len: Int): Hello {
        if (len < 5) return Hello(Kind.NEED_MORE, null)
        val recLen = Parsed.u16(b, off + 3)
        // The ClientHello can span several records/segments; we only need the first record.
        if (len < 5 + recLen) return if (len >= 16384) Hello(Kind.TLS, null) else Hello(Kind.NEED_MORE, null)
        var p = off + 5
        val end = p + recLen
        if (p + 4 > end || b[p].toInt() != 1) return Hello(Kind.TLS, null)
        p += 4          // handshake type + length
        p += 2 + 32     // version + random
        if (p >= end) return Hello(Kind.TLS, null)
        p += 1 + (b[p].toInt() and 255)                  // session id
        if (p + 2 > end) return Hello(Kind.TLS, null)
        p += 2 + Parsed.u16(b, p)                       // cipher suites
        if (p >= end) return Hello(Kind.TLS, null)
        p += 1 + (b[p].toInt() and 255)                  // compression
        if (p + 2 > end) return Hello(Kind.TLS, null)
        val extEnd = minOf(end, p + 2 + Parsed.u16(b, p))
        p += 2
        var sni: String? = null
        var alpn: String? = null
        while (p + 4 <= extEnd) {
            val type = Parsed.u16(b, p)
            val el = Parsed.u16(b, p + 2)
            val e = p + 4
            if (e + el > extEnd) break
            if (type == 0 && el >= 5) {
                val nl = Parsed.u16(b, e + 3)
                if (b[e + 2].toInt() == 0 && e + 5 + nl <= e + el) sni = String(b, e + 5, nl, Charsets.US_ASCII)
            } else if (type == 16 && el >= 3) {
                val pl = b[e + 2].toInt() and 255
                if (e + 3 + pl <= e + el) alpn = String(b, e + 3, pl, Charsets.US_ASCII)
            }
            p = e + el
        }
        return Hello(Kind.TLS, sni?.lowercase()?.takeIf { validHost(it) }, alpn)
    }

    private val METHODS = listOf("GET ", "POST ", "PUT ", "HEAD ", "DELETE ", "OPTIONS ", "PATCH ", "CONNECT ")

    private fun http(b: ByteArray, off: Int, len: Int): Hello {
        val n = minOf(len, 8192)
        val s = String(b, off, n, Charsets.ISO_8859_1)
        if (METHODS.none { s.startsWith(it) || it.startsWith(s) }) return Hello(Kind.OTHER, null)
        val headersEnd = s.indexOf("\r\n\r\n")
        val i = s.indexOf("\r\nHost:", ignoreCase = true)
        if (i < 0) return if (headersEnd < 0 && n < 8192) Hello(Kind.NEED_MORE, null) else Hello(Kind.HTTP, null)
        val e = s.indexOf("\r\n", i + 7)
        if (e < 0) return if (n < 8192) Hello(Kind.NEED_MORE, null) else Hello(Kind.HTTP, null)
        var host = s.substring(i + 7, e).trim().lowercase()
        if (host.startsWith("[")) host = host.substringBefore("]").removePrefix("[")
        else host = host.substringBefore(':')
        return Hello(Kind.HTTP, host.takeIf { validHost(it) })
    }

    private fun validHost(h: String) = h.isNotEmpty() && h.length <= 253 && h.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' || it == ':' }
}
