// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.engine.Proto
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Plain-English formatting used across the app. */
object Fmt {
    fun bytes(b: Long): String = when {
        b < 1000 -> "$b B"
        b < 1_000_000 -> one(b / 1000.0) + " KB"
        b < 1_000_000_000 -> one(b / 1_000_000.0) + " MB"
        else -> two(b / 1_000_000_000.0) + " GB"
    }

    fun rate(bps: Long): String = when {
        bps < 1000 -> "$bps B/s"
        bps < 1_000_000 -> one(bps / 1000.0) + " KB/s"
        else -> one(bps / 1_000_000.0) + " MB/s"
    }

    /** Splits a size into number and unit, for big headline figures. */
    fun bytesParts(b: Long): Pair<String, String> = bytes(b).split(' ').let { it[0] to it[1] }
    fun rateParts(b: Long): Pair<String, String> = rate(b).split(' ').let { it[0] to it[1] }

    private fun one(d: Double) = if (d >= 100) String.format(Locale.UK, "%.0f", d) else String.format(Locale.UK, "%.1f", d)
    private fun two(d: Double) = if (d >= 100) String.format(Locale.UK, "%.0f", d) else String.format(Locale.UK, "%.2f", d)

    fun duration(ms: Long): String {
        val s = ms / 1000
        return when {
            s < 1 -> "under a second"
            s < 60 -> "${s}s"
            s < 3600 -> "${s / 60}m ${s % 60}s"
            else -> "${s / 3600}h ${(s % 3600) / 60}m"
        }
    }

    fun ago(ms: Long, now: Long = System.currentTimeMillis()): String {
        val s = (now - ms) / 1000
        return when {
            s < 5 -> "now"
            s < 60 -> "${s}s ago"
            s < 3600 -> "${s / 60}m ago"
            s < 86400 -> "${s / 3600}h ago"
            else -> date(ms)
        }
    }

    private val timeF = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.UK)
    private val hmF = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
    private val dateF = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
    private val fullF = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm:ss", Locale.UK)
    private fun z(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    fun time(ms: Long): String = timeF.format(z(ms))
    fun hm(ms: Long): String = hmF.format(z(ms))
    fun date(ms: Long): String = dateF.format(z(ms))
    fun full(ms: Long): String = fullF.format(z(ms))

    fun proto(p: Int) = when (p) { Proto.TCP -> "TCP"; Proto.UDP -> "UDP"; else -> "IP $p" }

    /** What a port is usually used for, in plain words. */
    fun service(port: Int, proto: Int): String? = when (port) {
        443 -> if (proto == Proto.UDP) "Secure web (QUIC)" else "Secure web (HTTPS)"
        80 -> "Web (HTTP, not encrypted)"
        53 -> "Name lookup (DNS)"
        853 -> "Encrypted name lookup (DNS over TLS)"
        123 -> "Clock sync (NTP)"
        5228, 5229, 5230 -> "Google push messages"
        5222, 5223 -> "Chat / push messages"
        993 -> "Email (IMAP, encrypted)"
        995 -> "Email (POP3, encrypted)"
        465, 587 -> "Sending email (SMTP)"
        25 -> "Email server (SMTP)"
        3478, 19302, 19305 -> "Calls / video (STUN)"
        1935 -> "Live video (RTMP)"
        8080, 8443 -> "Web (alternate port)"
        22 -> "Secure shell (SSH)"
        21 -> "File transfer (FTP)"
        5353 -> "Local network discovery (mDNS)"
        1900 -> "Local devices (UPnP)"
        else -> null
    }

    fun howNamed(src: Int): String = when (src) {
        FlowRecord.SRC_TLS -> "Name sent by the app when opening the secure connection"
        FlowRecord.SRC_HTTP -> "Name in the app's web request"
        FlowRecord.SRC_DNS -> "Name the app looked up just before connecting"
        FlowRecord.SRC_QUERY -> "The name this lookup asked for"
        else -> "No name seen, so only the address is known"
    }

    fun state(f: FlowRow): String = when (f.state) {
        FlowRecord.ST_CONNECTING -> "Connecting"
        FlowRecord.ST_OPEN -> "Open"
        FlowRecord.ST_CLOSED -> "Closed"
        FlowRecord.ST_FAILED -> "Failed"
        FlowRecord.ST_BLOCKED -> "Blocked"
        else -> "Unknown"
    }

    fun error(e: String?): String? {
        if (e == null) return null
        val l = e.lowercase()
        return when {
            "refused" in l -> "The server refused the connection"
            "timed out" in l || "timeout" in l -> "The server didn't answer in time"
            "unreachable" in l -> "The server couldn't be reached"
            "reset" in l -> "The connection was cut by the server"
            "idle" in l -> "Closed after a long time with no traffic"
            "never answered" in l -> "The app gave up before connecting"
            "stopped answering" in l -> "The app stopped responding"
            else -> e
        }
    }
}
