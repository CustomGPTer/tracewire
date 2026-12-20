// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The person's mobile data plan. [allowance] 0 means unlimited. */
data class Plan(val enabled: Boolean, val allowance: Long, val billingDay: Int) {
    val unlimited get() = allowance <= 0
}

/** Billing-cycle maths and the forecast. Pure, so it is easy to test. */
object PlanMath {
    data class Cycle(val start: LocalDate, val end: LocalDate) {   // end is exclusive: the next billing day
        val days get() = ChronoUnit.DAYS.between(start, end).toInt()
        fun startMs(z: ZoneId = ZoneId.systemDefault()) = start.atStartOfDay(z).toInstant().toEpochMilli()
        fun endMs(z: ZoneId = ZoneId.systemDefault()) = end.atStartOfDay(z).toInstant().toEpochMilli()
    }

    /** The cycle containing [today]. Billing days past the end of a short month fall on its last day. */
    fun cycle(today: LocalDate, billingDay: Int): Cycle {
        fun dayIn(month: LocalDate) = month.withDayOfMonth(minOf(billingDay, month.lengthOfMonth()))
        val thisMonth = dayIn(today.withDayOfMonth(1))
        val start = if (!today.isBefore(thisMonth)) thisMonth else dayIn(today.withDayOfMonth(1).minusMonths(1))
        val end = dayIn(start.withDayOfMonth(1).plusMonths(1))
        return Cycle(start, end)
    }

    enum class Status { FINE, WATCH, OVER_PACE, USED_UP }

    data class Forecast(
        val used: Long,
        val allowance: Long,
        val projected: Long,          // at the current pace, by the end of the cycle
        val runOut: LocalDate?,       // when it would run out at this pace (null if it won't this cycle)
        val daysLeft: Int,
        val perDayLeft: Long,         // what can be used per day from now and still last
        val status: Status,
    ) {
        val fraction get() = if (allowance > 0) used.toDouble() / allowance else 0.0
    }

    fun forecast(used: Long, plan: Plan, now: Instant, z: ZoneId = ZoneId.systemDefault()): Forecast {
        val today = now.atZone(z).toLocalDate()
        val c = cycle(today, plan.billingDay)
        val startMs = c.startMs(z); val endMs = c.endMs(z)
        // How far through the cycle we are, in days (at least half a day so the first morning isn't wild).
        val elapsedDays = ((now.toEpochMilli() - startMs) / 86_400_000.0).coerceAtLeast(0.5)
        val totalDays = (endMs - startMs) / 86_400_000.0
        val perDay = used / elapsedDays
        val projected = (perDay * totalDays).toLong()
        val daysLeft = ChronoUnit.DAYS.between(today, c.end).toInt()
        if (plan.unlimited) return Forecast(used, 0, projected, null, daysLeft, 0, Status.FINE)
        val runOut = if (perDay > 0 && projected > plan.allowance) {
            val d = startMs + (plan.allowance / perDay * 86_400_000L).toLong()
            Instant.ofEpochMilli(d).atZone(z).toLocalDate()
        } else null
        val left = (plan.allowance - used).coerceAtLeast(0)
        val status = when {
            used >= plan.allowance -> Status.USED_UP
            projected > plan.allowance -> Status.OVER_PACE
            projected > plan.allowance * 0.85 -> Status.WATCH
            else -> Status.FINE
        }
        return Forecast(used, plan.allowance, projected, runOut, daysLeft, if (daysLeft > 0) left / daysLeft else left, status)
    }
}
