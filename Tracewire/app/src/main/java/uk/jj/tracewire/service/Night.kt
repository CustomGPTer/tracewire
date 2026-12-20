// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import uk.jj.tracewire.data.FlowRow
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** "While you slept": what the phone did overnight. Pure, so it is easy to test. */
object Night {
    data class Window(val from: Long, val to: Long, val morning: LocalDate)

    data class AppNight(val uid: Int, val bytes: Long, val conns: Int, val trackers: Int, val first: Long, val last: Long)

    data class Report(
        val window: Window,
        val bytes: Long,
        val conns: Int,
        val apps: List<AppNight>,          // most data first
        val trackerConns: Int,
        val trackerCompanies: List<String>,
        val countries: List<String>,
        val busiestHour: Int?,            // hour of day with most data
        val hours: LongArray,             // data per hour across the night
    ) {
        val quiet get() = conns == 0
    }

    /** The most recent night that has ended by [now], e.g. 23:00 yesterday to 07:00 today. */
    fun lastNight(now: LocalDateTime, startHour: Int, endHour: Int, z: ZoneId = ZoneId.systemDefault()): Window {
        val endDay = if (now.hour >= endHour) now.toLocalDate() else now.toLocalDate().minusDays(1)
        val end = endDay.atTime(endHour, 0)
        val start = if (startHour > endHour) endDay.minusDays(1).atTime(startHour, 0) else endDay.atTime(startHour, 0)
        return Window(start.atZone(z).toInstant().toEpochMilli(), end.atZone(z).toInstant().toEpochMilli(), endDay)
    }

    fun report(w: Window, flows: List<FlowRow>): Report {
        val inside = flows.filter { it.start < w.to && (it.end == 0L || it.end >= w.from) && it.appProto != "DNS" }
        val nightHours = (((w.to - w.from) / 3_600_000L).toInt()).coerceIn(1, 24)
        val hours = LongArray(nightHours)
        for (f in inside) {
            val h = ((f.start.coerceAtLeast(w.from) - w.from) / 3_600_000L).toInt().coerceIn(0, nightHours - 1)
            hours[h] += f.total
        }
        val apps = inside.groupBy { it.uid }.map { (u, l) ->
            AppNight(u, l.sumOf { it.total }, l.size, l.count { it.isTracker }, l.minOf { it.start }, l.maxOf { maxOf(it.start, it.end) })
        }.sortedByDescending { it.bytes }
        val busiest = hours.indices.maxByOrNull { hours[it] }?.takeIf { hours[it] > 0 }
        val startHour = java.time.Instant.ofEpochMilli(w.from).atZone(ZoneId.systemDefault()).hour
        return Report(
            w, inside.sumOf { it.total }, inside.size, apps,
            inside.count { it.isTracker },
            inside.filter { it.isTracker }.mapNotNull { it.company }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key },
            inside.mapNotNull { it.cc }.distinct(),
            busiest?.let { (startHour + it) % 24 },
            hours,
        )
    }
}
