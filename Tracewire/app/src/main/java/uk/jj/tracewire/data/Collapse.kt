// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.data

/** A row on screen: one connection, or the same name looked up several times at once. */
data class Shown(val row: FlowRow, val times: Int = 1)

object Collapse {
    /** Lookups of the same name by the same app this close together are one request (Android asks for IPv4 and IPv6 at once). */
    const val WINDOW_MS = 3_000L

    /** Merges repeated name lookups into one row. [rows] must be newest first; everything else is kept as it is. */
    fun lookups(rows: List<FlowRow>): List<Shown> {
        val out = ArrayList<Shown>(rows.size)
        var headStart = 0L
        for (r in rows) {
            val last = out.lastOrNull()
            if (last != null && same(last.row, r) && headStart - r.start <= WINDOW_MS) {
                val m = last.row
                out[out.size - 1] = Shown(m.copy(up = m.up + r.up, down = m.down + r.down, pktsUp = m.pktsUp + r.pktsUp, pktsDown = m.pktsDown + r.pktsDown), last.times + 1)
            } else {
                out += Shown(r)
                headStart = r.start
            }
        }
        return out
    }

    private fun same(a: FlowRow, b: FlowRow) =
        a.appProto == "DNS" && b.appProto == "DNS" && !a.live && !b.live &&
            a.uid == b.uid && a.domain != null && a.domain == b.domain && a.state == b.state && a.dstIp == b.dstIp
}
