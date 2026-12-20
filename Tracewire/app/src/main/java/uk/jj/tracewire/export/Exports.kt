// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.export

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import androidx.core.content.FileProvider
import uk.jj.tracewire.Graph
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.engine.Proto
import uk.jj.tracewire.intel.Flags
import uk.jj.tracewire.intel.Grade
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Period(val label: String, val days: Int) {
    TODAY("Today", 1), WEEK("Last 7 days", 7), MONTH("Last 30 days", 30);

    fun from(now: Long = System.currentTimeMillis()): Long =
        if (this == TODAY) Days.startOfDay(Days.of(now)) else now - days * 86_400_000L
}

object Exports {
    private val stamp get() = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.UK).format(Date())

    fun dir(ctx: Context) = File(ctx.filesDir, "exports").apply { mkdirs() }

    /** Opens the share sheet for a file Tracewire made. */
    fun share(ctx: Context, f: File, mime: String) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, f.nameWithoutExtension).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Share ${f.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---------------------------------------------------------------------------- CSV

    val CSV_COLUMNS = listOf(
        "Started", "Ended", "App", "Package", "App id", "Protocol", "Type", "Server name", "Server address", "Port",
        "Country", "Network (ASN)", "Network name", "Company", "Category", "Sent (bytes)", "Received (bytes)", "Result", "Reason",
    )

    fun csv(g: Graph, period: Period, dir: File, now: Long = System.currentTimeMillis()): File {
        val rows = g.db.between(period.from(now), now)
        val f = File(dir, "Tracewire-connections-$stamp.csv")
        val t = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.UK)
        f.bufferedWriter().use { w ->
            w.write("﻿")   // so Excel reads names in any language correctly
            w.write(CSV_COLUMNS.joinToString(",") { cell(it) }); w.write("\r\n")
            for (r in rows) {
                val app = g.apps.get(r.uid)
                val cells = listOf(
                    t.format(Date(r.start)), if (r.end > 0) t.format(Date(r.end)) else "",
                    app.label, app.pkg ?: "", r.uid.toString(),
                    when (r.proto) { Proto.TCP -> "TCP"; Proto.UDP -> "UDP"; else -> r.proto.toString() },
                    r.appProto ?: "", r.domain ?: "", r.dstIp, r.dstPort.toString(),
                    r.cc?.let { Flags.name(it) } ?: "", if (r.asn > 0) "AS${r.asn}" else "", r.org ?: "",
                    r.company ?: "", r.category?.label ?: "", r.up.toString(), r.down.toString(),
                    state(r.state), r.error ?: "",
                )
                w.write(cells.joinToString(",") { cell(it) }); w.write("\r\n")
            }
        }
        return f
    }

    private fun state(s: Int) = when (s) {
        FlowRecord.ST_CONNECTING -> "Connecting"; FlowRecord.ST_OPEN -> "Open"; FlowRecord.ST_CLOSED -> "Closed"
        FlowRecord.ST_FAILED -> "Failed"; FlowRecord.ST_BLOCKED -> "Blocked"; else -> ""
    }

    /** One CSV cell: quoted when needed, and guarded so a spreadsheet never runs it as a formula. */
    fun cell(v: String): String {
        var s = v
        if (s.isNotEmpty() && s[0] in "=+-@\t\r" && s.toDoubleOrNull() == null) s = "'$s"
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || s != v) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    // ---------------------------------------------------------------------------- PDF report

    data class AppLine(val uid: Int, val name: String, val bytes: Long, val conns: Int, val trackerConns: Int, val grade: String, val countries: Int)
    data class Summary(
        val period: Period, val from: Long, val to: Long, val bytes: Long, val conns: Int, val apps: Int, val trackerConns: Int,
        val blocked: Int, val countries: List<Pair<String, Int>>, val companies: List<Triple<String, Int, String>>,
        val appLines: List<AppLine>, val blockedReasons: List<Pair<String, Int>>, val plainHttp: Int,
    )

    fun summarise(g: Graph, period: Period, now: Long = System.currentTimeMillis()): Summary {
        val from = period.from(now)
        val rows = g.db.between(from, now).filter { it.appProto != "DNS" }
        val home = try { g.intel.homeCountry() } catch (_: Exception) { null }
        val byApp = rows.groupBy { it.uid }
        val lines = byApp.map { (uid, list) ->
            val tc = list.count { it.isTracker }
            val facts = uk.jj.tracewire.data.Db.Facts(list.size, tc, list.mapNotNull { it.cc }.distinct(), list.count { it.appProto == "HTTP" }, list.sumOf { it.total })
            val rep = Grade.of(facts, list.filter { it.isTracker }.mapNotNull { it.company }.distinct(), home)
            AppLine(uid, g.apps.get(uid).label, facts.bytes, list.size, tc, if (rep.enough) rep.grade else "–", facts.countries.size)
        }.sortedByDescending { it.bytes }
        val companies = rows.filter { it.isTracker && it.company != null }.groupBy { it.company!! }
            .map { (c, l) -> Triple(c, l.size, l.map { g.apps.get(it.uid).label }.distinct().take(4).joinToString(", ")) }
            .sortedByDescending { it.second }
        val countries = rows.mapNotNull { it.cc }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value }
        val blocked = rows.filter { it.state == FlowRecord.ST_BLOCKED }
        return Summary(
            period, from, now, rows.sumOf { it.total }, rows.size, byApp.size, rows.count { it.isTracker }, blocked.size,
            countries, companies, lines, blocked.groupingBy { it.error ?: "By your rules" }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value },
            rows.count { it.appProto == "HTTP" },
        )
    }

    fun pdf(g: Graph, period: Period, dir: File, now: Long = System.currentTimeMillis()): File {
        val s = summarise(g, period, now)
        val f = File(dir, "Tracewire-report-$stamp.pdf")
        val doc = PdfDocument()
        var page: PdfDocument.Page? = null
        try {
            Report(s, object : Pages {
                override fun begin(n: Int): Canvas { val pg = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, n).create()); page = pg; return pg.canvas }
                override fun end() { page?.let { doc.finishPage(it) }; page = null }
            }).draw()
            f.outputStream().use { doc.writeTo(it) }
        } finally { doc.close() }
        return f
    }

    /** Where the report's A4 pages (595 x 842 points) are drawn: a PDF, or pictures for a preview. */
    interface Pages { fun begin(n: Int): Canvas; fun end() }

    /** Draws the same report as pictures (for previews and checks). */
    fun reportPictures(s: Summary, scale: Float = 1.5f): List<android.graphics.Bitmap> {
        val out = ArrayList<android.graphics.Bitmap>()
        Report(s, object : Pages {
            override fun begin(n: Int): Canvas {
                val b = android.graphics.Bitmap.createBitmap((595 * scale).toInt(), (842 * scale).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE); out += b
                return Canvas(b).apply { scale(scale, scale) }
            }
            override fun end() {}
        }).draw()
        return out
    }

    /** Draws the report on A4 pages. */
    private class Report(val s: Summary, val pages: Pages) {
        val W = 595f; val H = 842f; val M = 44f
        val navy = Color.rgb(10, 18, 36); val cyan = Color.rgb(34, 211, 238); val ink = Color.rgb(17, 24, 39)
        val dim = Color.rgb(100, 116, 139); val line = Color.rgb(226, 232, 240); val soft = Color.rgb(241, 245, 249)
        val red = Color.rgb(225, 29, 72); val green = Color.rgb(16, 185, 129); val amber = Color.rgb(245, 158, 11)
        lateinit var c: Canvas
        var y = 0f
        var n = 0
        val sans = Typeface.create("sans-serif", Typeface.NORMAL)
        val bold = Typeface.create("sans-serif", Typeface.BOLD)
        val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fun p(size: Float, color: Int = ink, face: Typeface = sans, align: Paint.Align = Paint.Align.LEFT) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = face; textAlign = align }
        val df = SimpleDateFormat("d MMM yyyy", Locale.UK)
        val tf = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.UK)

        fun newPage() {
            if (n > 0) { footer(); pages.end() }
            n++
            c = pages.begin(n)
            y = M
            if (n > 1) {
                c.drawText("Tracewire privacy report", M, y, p(9f, dim, medium))
                c.drawText(s.period.label, W - M, y, p(9f, dim, align = Paint.Align.RIGHT))
                y += 10f; c.drawLine(M, y, W - M, y, Paint().apply { color = line; strokeWidth = 0.8f }); y += 22f
            }
        }

        fun footer() {
            c.drawText("Made on this phone by Tracewire. Nothing was sent anywhere to make it.", M, H - 26f, p(8f, dim))
            c.drawText("Page $n", W - M, H - 26f, p(8f, dim, align = Paint.Align.RIGHT))
        }

        fun need(h: Float) { if (y + h > H - 60f) newPage() }

        fun cover() {
            // Navy band with the mark
            c.drawRect(0f, 0f, W, 210f, Paint().apply { color = navy })
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = android.graphics.RadialGradient(W - 90f, 60f, 220f, Color.argb(90, 34, 211, 238), Color.TRANSPARENT, android.graphics.Shader.TileMode.CLAMP) }
            c.drawRect(0f, 0f, W, 210f, glow)
            val net = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 34, 211, 238); strokeWidth = 1f }
            val pts = listOf(430f to 40f, 500f to 95f, 470f to 160f, 545f to 150f, 560f to 50f, 400f to 120f)
            for (i in pts.indices) for (j in i + 1 until pts.size) if ((i + j) % 2 == 1) c.drawLine(pts[i].first, pts[i].second, pts[j].first, pts[j].second, net)
            for ((x, yy) in pts) c.drawCircle(x, yy, 3.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cyan })
            // The T mark
            val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cyan; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND }
            c.drawLine(M, 62f, M + 34f, 62f, mark); c.drawLine(M + 17f, 62f, M + 17f, 96f, mark)
            c.drawCircle(M, 62f, 4.5f, Paint(mark)); c.drawCircle(M + 34f, 62f, 4.5f, Paint(mark)); c.drawCircle(M + 17f, 96f, 4.5f, Paint(mark))
            c.drawText("Tracewire", M + 50f, 76f, p(26f, Color.WHITE, bold))
            c.drawText("Privacy report", M, 140f, p(30f, Color.WHITE, bold))
            c.drawText("${s.period.label}  ·  ${df.format(Date(s.from))} to ${df.format(Date(s.to))}", M, 166f, p(11f, Color.argb(210, 255, 255, 255)))
            c.drawText("${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}  ·  made ${tf.format(Date(s.to))}", M, 184f, p(9.5f, Color.argb(160, 255, 255, 255)))
            y = 240f
            // Summary tiles
            val tiles = listOf(
                "Data used" to size(s.bytes), "Connections" to "%,d".format(s.conns), "Apps online" to "${s.apps}",
                "To ad & analytics firms" to "%,d".format(s.trackerConns), "Blocked" to "%,d".format(s.blocked), "Countries" to "${s.countries.size}",
            )
            val tw = (W - 2 * M - 2 * 12f) / 3f; val th = 64f
            tiles.forEachIndexed { i, (label, value) ->
                val x = M + (i % 3) * (tw + 12f); val yy = y + (i / 3) * (th + 12f)
                c.drawRoundRect(RectF(x, yy, x + tw, yy + th), 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = soft })
                c.drawText(value, x + 14f, yy + 32f, p(19f, ink, bold))
                c.drawText(label, x + 14f, yy + 50f, p(9.5f, dim))
            }
            y += 2 * th + 12f + 30f
            // A sentence that sums it up
            val pct = if (s.conns > 0) s.trackerConns * 100 / s.conns else 0
            val sentence = when {
                s.conns == 0 -> "Nothing was recorded in this period. Tracewire only sees connections while it's watching."
                pct >= 20 -> "About $pct% of connections went to advertising and analytics companies. That's high: see which apps below."
                pct >= 5 -> "About $pct% of connections went to advertising and analytics companies."
                else -> "Under 5% of connections went to advertising and analytics companies. That's low."
            }
            y = paragraph(sentence, 12f, ink, W - 2 * M) + 6f
            if (s.plainHttp > 0) y = paragraph("${s.plainHttp} connection${if (s.plainHttp == 1) " was" else "s were"} not encrypted (plain web), so anyone on the same network could read them.", 10.5f, amber, W - 2 * M)
            y += 18f
        }

        fun paragraph(text: String, size: Float, color: Int, width: Float, x: Float = M): Float {
            val paint = p(size, color)
            var lineStr = ""
            for (word in text.split(' ')) {
                val t = if (lineStr.isEmpty()) word else "$lineStr $word"
                if (paint.measureText(t) > width && lineStr.isNotEmpty()) { need(size * 1.5f); c.drawText(lineStr, x, y, paint); y += size * 1.45f; lineStr = word } else lineStr = t
            }
            if (lineStr.isNotEmpty()) { need(size * 1.5f); c.drawText(lineStr, x, y, paint); y += size * 1.45f }
            return y
        }

        fun heading(t: String, sub: String? = null) {
            need(70f)
            c.drawText(t, M, y, p(15f, ink, bold)); y += 8f
            c.drawRect(M, y, M + 28f, y + 3f, Paint().apply { color = cyan }); y += 18f
            if (sub != null) { paragraph(sub, 9.5f, dim, W - 2 * M); y += 4f }
        }

        /** A simple table; [cols] are (title, width share, right-aligned). */
        fun table(cols: List<Triple<String, Float, Boolean>>, rows: List<List<String>>, colour: (Int, Int) -> Int? = { _, _ -> null }) {
            val total = cols.sumOf { it.second.toDouble() }.toFloat()
            val widths = cols.map { (W - 2 * M) * it.second / total }
            fun xs(i: Int) = M + widths.take(i).sum()
            fun header() {
                need(40f)
                c.drawRect(M, y - 12f, W - M, y + 6f, Paint().apply { color = soft })
                cols.forEachIndexed { i, col ->
                    val right = col.third
                    c.drawText(col.first.uppercase(), if (right) xs(i) + widths[i] - 6f else xs(i) + 6f, y, p(7.8f, dim, medium, if (right) Paint.Align.RIGHT else Paint.Align.LEFT))
                }
                y += 20f
            }
            header()
            rows.forEachIndexed { r, row ->
                if (y + 18f > H - 60f) { newPage(); header() }
                row.forEachIndexed { i, v ->
                    val right = cols[i].third
                    val paint = p(9.5f, colour(r, i) ?: ink, if (i == 0) medium else sans, if (right) Paint.Align.RIGHT else Paint.Align.LEFT)
                    var text = v
                    val max = widths[i] - 12f
                    if (paint.measureText(text) > max) {
                        while (text.isNotEmpty() && paint.measureText("$text…") > max) text = text.dropLast(1)
                        text = text.trimEnd() + "…"
                    }
                    c.drawText(text, if (right) xs(i) + widths[i] - 6f else xs(i) + 6f, y, paint)
                }
                y += 7f; c.drawLine(M, y, W - M, y, Paint().apply { color = line; strokeWidth = 0.6f }); y += 12f
            }
            y += 14f
        }

        fun gradeColour(gr: String) = when (gr) { "A", "B" -> green; "C" -> amber; "D", "E", "F" -> red; else -> dim }

        fun draw() {
            newPage()
            cover()
            if (s.appLines.isNotEmpty()) {
                heading("Apps", "Sorted by data used. The grade is Tracewire's privacy grade for the period: A is best. A dash means there wasn't enough to go on.")
                table(
                    listOf(Triple("App", 3.2f, false), Triple("Data", 1.3f, true), Triple("Connections", 1.4f, true), Triple("To trackers", 1.4f, true), Triple("Countries", 1.2f, true), Triple("Grade", 0.9f, true)),
                    s.appLines.take(40).map { listOf(it.name, size(it.bytes), "%,d".format(it.conns), if (it.conns > 0) "${it.trackerConns * 100 / it.conns}%" else "0%", "${it.countries}", it.grade) },
                ) { r, col -> if (col == 5) gradeColour(s.appLines[r].grade) else null }
            }
            heading("Advertising and analytics companies", if (s.companies.isEmpty()) "None were contacted in this period." else "Companies on Tracewire's list that apps contacted, and which apps contacted them.")
            if (s.companies.isNotEmpty()) table(
                listOf(Triple("Company", 2.2f, false), Triple("Connections", 1.2f, true), Triple("Apps", 3.6f, false)),
                s.companies.take(30).map { listOf(it.first, "%,d".format(it.second), it.third) },
            )
            if (s.countries.isNotEmpty()) {
                heading("Countries", "Where the servers are registered. Worldwide networks can serve from closer than this.")
                table(listOf(Triple("Country", 4f, false), Triple("Connections", 1.4f, true)), s.countries.take(25).map { listOf("${Flags.name(it.first)} (${it.first})", "%,d".format(it.second)) })
            }
            if (s.blockedReasons.isNotEmpty()) {
                heading("Blocked by Tracewire", "Connections stopped by the blocker or your rules.")
                table(listOf(Triple("Why", 4f, false), Triple("Connections", 1.4f, true)), s.blockedReasons.take(15).map { listOf(it.first, "%,d".format(it.second)) })
            }
            footer(); pages.end()
        }
    }

    fun size(b: Long): String = when {
        b >= 1_000_000_000 -> "%.2f GB".format(b / 1e9)
        b >= 1_000_000 -> "%.1f MB".format(b / 1e6)
        b >= 1_000 -> "%.0f KB".format(b / 1e3)
        else -> "$b B"
    }
}
