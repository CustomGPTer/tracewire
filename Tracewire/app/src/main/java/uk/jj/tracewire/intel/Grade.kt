// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.intel

import uk.jj.tracewire.data.Db

/** An app's privacy report card: a grade from A to F and the plain reasons behind it. */
data class Report(val grade: String, val score: Int, val reasons: List<Reason>, val enough: Boolean) {
    data class Reason(val good: Boolean, val text: String)
}

object Grade {
    /**
     * Starts at 100 and takes off points for:
     *  - each advertising or analytics company the app talks to (12 each, up to 60)
     *  - the share of its connections that go to those companies (up to 25)
     *  - servers spread over many countries (3 for each beyond 3, up to 15)
     *  - any unencrypted web traffic (10)
     * A 90+, B 75+, C 60+, D 45+, E 30+, F below.
     */
    fun of(f: Db.Facts, trackerCompanies: List<String>, home: String?): Report {
        if (f.conns < 5) return Report("–", 0, listOf(Report.Reason(true, "Not enough activity yet to grade this app. It needs at least 5 connections.")), false)
        val reasons = ArrayList<Report.Reason>()
        var score = 100.0
        val n = trackerCompanies.size
        score -= minOf(60, n * 12)
        val share = f.trackerConns.toDouble() / f.conns
        score -= 25 * share
        val foreign = f.countries.filter { it != home }
        if (f.countries.size > 3) score -= minOf(15, (f.countries.size - 3) * 3)
        if (f.plainHttp > 0) score -= 10
        val s = score.toInt().coerceIn(0, 100)
        val grade = when { s >= 90 -> "A"; s >= 75 -> "B"; s >= 60 -> "C"; s >= 45 -> "D"; s >= 30 -> "E"; else -> "F" }

        if (n == 0) reasons += Report.Reason(true, "Talks to no advertising or analytics companies")
        else reasons += Report.Reason(false, "Talks to $n advertising or analytics ${if (n == 1) "company" else "companies"}: ${trackerCompanies.take(4).joinToString(", ")}${if (n > 4) " and ${n - 4} more" else ""}")
        if (n > 0) reasons += Report.Reason(share < 0.1, "${pct(share)} of its connections go to them")
        reasons += if (foreign.isEmpty()) Report.Reason(true, "All its servers are in your own country")
        else Report.Reason(f.countries.size <= 3, "Servers in ${f.countries.size} ${if (f.countries.size == 1) "country" else "countries"}")
        reasons += if (f.plainHttp > 0) Report.Reason(false, "Sent ${f.plainHttp} unencrypted web ${if (f.plainHttp == 1) "request" else "requests"} that others on the network could read")
        else Report.Reason(true, "Every web connection was encrypted")
        return Report(grade, s, reasons, true)
    }

    private fun pct(d: Double) = if (d > 0 && d < 0.01) "Under 1%" else "${(d * 100).toInt()}%"
}
