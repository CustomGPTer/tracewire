// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.engine

import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** One connection seen by the engine. Updated by the engine thread, read by the UI and storage. */
class FlowRecord(
    val id: Long,
    val proto: Int,
    val srcIp: Ip,
    val srcPort: Int,
    val dstIp: Ip,
    val dstPort: Int,
    val startMs: Long,
) {
    @Volatile var uid: Int = UID_UNKNOWN
    @Volatile var domain: String? = null
    @Volatile var domainSource: Int = SRC_NONE
    @Volatile var cname: String? = null
    @Volatile var appProto: String? = null
    @Volatile var bytesUp: Long = 0
    @Volatile var bytesDown: Long = 0
    @Volatile var pktsUp: Long = 0
    @Volatile var pktsDown: Long = 0
    @Volatile var lastMs: Long = startMs
    @Volatile var endMs: Long = 0
    @Volatile var state: Int = ST_CONNECTING
    @Volatile var error: String? = null
    // Filled in by the lists (country, network owner, company, category).
    @Volatile var country: String? = null
    @Volatile var asn: Int = 0
    @Volatile var org: String? = null
    @Volatile var company: String? = null
    @Volatile var cat: String? = null
    @Volatile var labelledFor: String? = null

    val isV6 get() = dstIp.isV6
    val active get() = state == ST_CONNECTING || state == ST_OPEN

    companion object {
        const val UID_UNKNOWN = -1
        const val SRC_NONE = 0; const val SRC_DNS = 1; const val SRC_TLS = 2; const val SRC_HTTP = 3; const val SRC_QUERY = 4
        const val ST_CONNECTING = 0; const val ST_OPEN = 1; const val ST_CLOSED = 2; const val ST_FAILED = 3; const val ST_BLOCKED = 4
    }
}

/** The tunnel: one IP packet per read/write. */
interface TunIO {
    /** Blocks until a packet arrives. Returns its length, or -1 when the tunnel has closed. */
    fun read(buf: ByteArray): Int
    fun write(buf: ByteArray, off: Int, len: Int)
    fun close()
}

/** What the engine needs from the platform. */
interface NetHooks {
    /** Keeps a socket out of the tunnel (Android VpnService.protect). */
    fun protect(s: Socket): Boolean
    fun protect(s: DatagramSocket): Boolean
    /** Which app owns a connection (Android 10+ ConnectivityManager.getConnectionOwnerUid). */
    fun uidFor(proto: Int, local: InetSocketAddress, remote: InetSocketAddress): Int
    /** Real DNS server to send lookups to when apps ask Tracewire's own DNS address. */
    fun upstreamDns(): InetAddress
    /** Where to really connect. Normally the address the app asked for; tests remap it. */
    fun destination(ip: Ip, port: Int): InetSocketAddress = InetSocketAddress(ip.toInet(), port)
    /**
     * The firewall. Returns null to allow, or the reason a connection is blocked. [named] is true
     * once the server's name is as certain as it will get (after a secure connection says which
     * site it wants, or straight away for UDP).
     */
    fun verdict(flow: FlowRecord, named: Boolean): String? = null
    /**
     * Encrypted DNS: if this returns true it has taken the lookup and will call [done] with the
     * answer (or null if it couldn't get one). Called off the engine's own thread's critical path.
     */
    fun resolve(query: ByteArray, done: (ByteArray?) -> Unit): Boolean = false
}

class EngineConfig(
    /** The DNS address handed to Android for the tunnel; lookups sent there are answered via [NetHooks.upstreamDns]. */
    val dns4: Ip,
    val dns6: Ip?,
    val mtu: Int = 1500,
)

/** Maps server addresses back to the names apps looked up. Thread safe. */
class DnsCache(private val max: Int = 8192) {
    class Entry(val name: String, val cname: String?, val at: Long)
    private val map = object : LinkedHashMap<Ip, Entry>(1024, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Ip, Entry>?) = size > max
    }
    @Synchronized fun put(ip: Ip, name: String, cname: String?, now: Long) { map[ip] = Entry(name, cname, now) }
    @Synchronized fun get(ip: Ip): Entry? = map[ip]
    @Synchronized fun size() = map.size
}
