// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.intel

import uk.jj.tracewire.engine.Ip
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What is known about a server address. */
data class Geo(val country: String?, val asn: Int, val org: String?)

/** Category of a company or service. */
enum class Cat(val code: Char, val label: String, val tracker: Boolean) {
    ADS('A', "Advertising", true),
    ANALYTICS('N', "Analytics", true),
    SOCIAL('S', "Social", false),
    MEDIA('M', "Media", false),
    CDN('C', "Delivery network", false),
    SERVICE('V', "App service", false);

    companion object {
        fun of(c: Char?) = entries.firstOrNull { it.code == c }
        fun of(s: String?) = s?.firstOrNull()?.let { of(it) }
    }
}

data class Label(val company: String, val cat: Cat)

/**
 * The offline address database (geo.bin): sorted range-start tables searched by binary search
 * directly in the (memory-mapped) buffer, so nothing large is loaded into memory.
 */
class GeoDb(buf: ByteBuffer) {
    private val b: ByteBuffer = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    val version: Int
    private class Table(val n: Int, val keys: Int, val vals: Int, val wide: Boolean, val byteVals: Boolean)
    private val c4: Table; private val c6: Table; private val a4: Table; private val a6: Table
    private val countries: Array<String>
    private val asTable: Int
    private val asCount: Int
    private val orgBase: Int

    init {
        require(b.getInt(0) == 0x31475754) { "Not a Tracewire geo file" } // "TWG1"
        version = b.getInt(4)
        var p = 8
        fun table(wide: Boolean, byteVals: Boolean): Table {
            val n = b.getInt(p); p += 4
            val keys = p; p += n * (if (wide) 8 else 4)
            val vals = p; p += n * (if (byteVals) 1 else 4)
            return Table(n, keys, vals, wide, byteVals)
        }
        c4 = table(false, true); c6 = table(true, true); a4 = table(false, false); a6 = table(true, false)
        val nc = b.getShort(p).toInt() and 0xFFFF; p += 2
        countries = Array(nc) { i -> String(byteArrayOf(b.get(p + i * 2), b.get(p + i * 2 + 1)), Charsets.US_ASCII) }
        p += nc * 2
        asCount = b.getInt(p); p += 4
        asTable = p; p += asCount * 8
        p += 4
        orgBase = p
    }

    /** Index of the last range starting at or before [key] (unsigned compare), or -1. */
    private fun find(t: Table, key: Long): Int {
        var lo = 0; var hi = t.n - 1; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val k = if (t.wide) b.getLong(t.keys + mid * 8) else b.getInt(t.keys + mid * 4).toLong() and 0xFFFFFFFFL
            if (java.lang.Long.compareUnsigned(k, key) <= 0) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    private fun value(t: Table, i: Int) = if (t.byteVals) b.get(t.vals + i).toInt() and 0xFF else b.getInt(t.vals + i * 4)

    fun lookup(ip: Ip): Geo {
        val bytes = ip.bytes
        val key: Long
        val ct: Table; val at: Table
        if (bytes.size == 4) {
            key = ((bytes[0].toLong() and 255) shl 24) or ((bytes[1].toLong() and 255) shl 16) or ((bytes[2].toLong() and 255) shl 8) or (bytes[3].toLong() and 255)
            ct = c4; at = a4
        } else {
            var k = 0L
            for (i in 0 until 8) k = (k shl 8) or (bytes[i].toLong() and 255)
            key = k; ct = c6; at = a6
        }
        val ci = find(ct, key)
        val cc = if (ci >= 0) countries.getOrNull(value(ct, ci))?.takeIf { it != "--" } else null
        val ai = find(at, key)
        var asn = 0; var org: String? = null
        if (ai >= 0) {
            val idx = value(at, ai)
            if (idx in 1 until asCount) {
                asn = b.getInt(asTable + idx * 8)
                val off = orgBase + b.getInt(asTable + idx * 8 + 4)
                val len = b.get(off).toInt() and 255
                val arr = ByteArray(len)
                for (j in 0 until len) arr[j] = b.get(off + 1 + j)
                org = String(arr, Charsets.UTF_8).ifBlank { null }
            }
        }
        return Geo(cc, asn, org)
    }
}

/** Domain to company/category, matched on the most specific known part of the name. */
class Trackers(text: String) {
    private val map = HashMap<String, Label>(8192)
    val version: Int

    init {
        var v = 0
        text.lineSequence().forEach { line ->
            if (line.startsWith("#")) { Regex("list (\\d{8})").find(line)?.let { v = it.groupValues[1].toInt() }; return@forEach }
            val p = line.split('\t')
            if (p.size >= 3) Cat.of(p[2].firstOrNull())?.let { map[p[0]] = Label(p[1], it) }
        }
        version = v
    }

    val size get() = map.size

    fun match(host: String?): Label? {
        if (host.isNullOrEmpty()) return null
        var h = host.lowercase().trimEnd('.')
        while (true) {
            map[h]?.let { return it }
            val dot = h.indexOf('.')
            if (dot < 0 || dot == h.length - 1) return null
            h = h.substring(dot + 1)
            if (!h.contains('.')) return null // never match a bare top-level domain
        }
    }
}

/** Tidies a network owner's registered name for display: "Amazon.com, Inc." becomes "Amazon". */
object Names {
    private val tails = listOf(
        ", inc.", ", inc", " inc.", " inc", " llc", ", llc", " l.l.c.", " ltd.", " ltd", " limited", " corporation", " corp.", " corp",
        " gmbh", " b.v.", " bv", " s.a.", " sa", " s.r.l.", " srl", " ag", " plc", " co.", " pte", " pty", " oy", " ab", " as", " a/s", " kk", " k.k.",
        " technologies", " communications", " networks", " network", " holdings",
    )
    private val known = mapOf(
        "amazon" to "Amazon", "google" to "Google", "facebook" to "Meta",
        "meta platforms" to "Meta", "microsoft" to "Microsoft", "akamai" to "Akamai", "cloudflare" to "Cloudflare",
        "fastly" to "Fastly", "apple" to "Apple", "bytedance" to "ByteDance", "tiktok" to "ByteDance", "netflix" to "Netflix",
        "twitter" to "X", "oracle" to "Oracle", "digitalocean" to "DigitalOcean", "ovh" to "OVHcloud", "hetzner" to "Hetzner",
        "alibaba" to "Alibaba", "tencent" to "Tencent", "samsung" to "Samsung", "british telecommunications" to "BT",
        "sky uk" to "Sky", "virgin media" to "Virgin Media", "vodafone" to "Vodafone", "ee limited" to "EE",
        "hutchison 3g" to "Three", "telefonica" to "O2 / Telefónica", "edgecast" to "Edgio", "limelight" to "Edgio",
    )

    fun company(org: String?): String? {
        if (org.isNullOrBlank()) return null
        val l = org.lowercase()
        known.entries.firstOrNull { l.startsWith(it.key) }?.let { return it.value }
        var s = org.trim()
        // "Layer3 Limited - Layer3": registries often repeat the name after a dash; keep the fuller part
        val parts = s.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size == 2) {
            val (x, y) = parts[0].lowercase() to parts[1].lowercase()
            if (x.contains(y) || y.contains(x)) s = if (parts[0].length >= parts[1].length) parts[0] else parts[1]
        }
        var changed = true
        while (changed) {
            changed = false
            for (t in tails) if (s.lowercase().endsWith(t) && s.length > t.length + 1) { s = s.dropLast(t.length).trimEnd(',', ' '); changed = true }
        }
        // ALL-CAPS registry names read better in title case
        if (s.length > 4 && s == s.uppercase()) s = s.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        return s
    }

    /** Big networks that serve each user from a nearby copy; their registered country is only a rough guide. */
    fun isGlobalNetwork(asn: Int) = asn in setOf(13335, 15169, 396982, 16509, 14618, 20940, 16625, 54113, 8075, 8068, 32934, 714, 6185, 2906, 13414, 46489, 36459)
}

object Flags {
    fun emoji(cc: String?): String {
        if (cc == null || cc.length != 2 || !cc.all { it in 'A'..'Z' }) return "🌐"
        val a = Character.toChars(0x1F1E6 + (cc[0] - 'A')); val b = Character.toChars(0x1F1E6 + (cc[1] - 'A'))
        return String(a) + String(b)
    }

    fun name(cc: String?): String = if (cc == null) "Unknown" else when (cc) {
        "XK" -> "Kosovo"
        else -> java.util.Locale("", cc).getDisplayCountry(java.util.Locale.UK).ifBlank { cc }
    }
}
