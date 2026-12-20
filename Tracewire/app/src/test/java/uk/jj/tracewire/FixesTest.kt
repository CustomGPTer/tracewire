// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.jj.tracewire.data.Collapse
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.intel.Names

/** 1.0.1: repeated lookups shown once, lookup rows labelled by their DNS server, tidier network names. */
class FixesTest {
    private fun row(id: Long, uid: Int, host: String?, start: Long, proto: String? = "DNS", dst: String = "10.111.222.53", asn: Int = 0, state: Int = FlowRecord.ST_CLOSED) =
        FlowRow(id, uid, 17, "10.111.222.1", 40000 + id.toInt(), dst, 53, host, FlowRecord.SRC_QUERY, null, proto, 34, 80, 1, 1, start, start + 40, state, null,
            country = if (asn != 0) "NG" else null, asn = asn, org = if (asn != 0) "Layer3 Limited - Layer3" else null)

    @Test fun repeatedLookupsBecomeOneRow() {
        val rows = listOf(
            row(6, 10100, "cp.expressapisv2.net", 10_000),
            row(5, 10100, "cp.expressapisv2.net", 9_990),
            row(4, 10100, "www.expressvpn.com", 9_000),
            row(3, 10100, "www.expressvpn.com", 8_990),
            row(2, 10050, "mtalk.google.com", 8_000),
            row(1, 10050, "mtalk.google.com", 7_990),
        )
        val shown = Collapse.lookups(rows)
        assertEquals(3, shown.size)
        assertEquals(listOf(6L, 4L, 2L), shown.map { it.row.id })
        assertTrue(shown.all { it.times == 2 })
        assertEquals(68L, shown[0].row.up)
        assertEquals(160L, shown[0].row.down)
    }

    @Test fun differentAppsTimesOrKindsStaySeparate() {
        val rows = listOf(
            row(5, 10100, "a.example", 20_000),
            row(4, 10200, "a.example", 19_999),                  // another app
            row(3, 10100, "a.example", 10_000),                  // ten seconds earlier
            row(2, 10100, "a.example", 9_999, proto = "HTTPS"),  // not a lookup
            row(1, 10100, "a.example", 9_998, state = FlowRecord.ST_FAILED),
        )
        assertEquals(5, Collapse.lookups(rows).size)
        val live = listOf(row(2, 1, "x.example", 100, state = FlowRecord.ST_OPEN), row(1, 1, "x.example", 99, state = FlowRecord.ST_OPEN))
        assertEquals(2, Collapse.lookups(live).size)
        // three asks in one burst still collapse into one, but only within the window from the newest
        val burst = listOf(row(3, 1, "y.example", 5_000), row(2, 1, "y.example", 4_000), row(1, 1, "y.example", 1_000))
        assertEquals(listOf(2, 1), Collapse.lookups(burst).map { it.times })
    }

    @Test fun lookupsSentStraightToADnsServerAreMarked() {
        assertTrue(row(1, 1, "cp.expressapisv2.net", 0, dst = "41.217.204.10", asn = 37125).isDirectLookup)
        assertFalse(row(2, 1, "mtalk.google.com", 0).isDirectLookup)
        assertFalse(row(3, 1, "x.example", 0, proto = "HTTPS", dst = "41.217.204.10", asn = 37125).isDirectLookup)
    }

    @Test fun repeatedNetworkNamesAreTidied() {
        assertEquals("Layer3", Names.company("Layer3 Limited - Layer3"))
        assertEquals("Example Hosting", Names.company("EXAMPLE HOSTING"))
        assertEquals("Alpha - Beta", Names.company("Alpha - Beta"))
    }
}
