// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import android.os.Process
import uk.jj.tracewire.data.AndroidUsage
import uk.jj.tracewire.data.Apps
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.data.PlanMath
import uk.jj.tracewire.data.Settings
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.intel.Cat
import uk.jj.tracewire.intel.Flags
import uk.jj.tracewire.ui.Fmt
import java.time.Instant

/** One alert, ready to show. */
data class Fired(val kind: String, val uid: Int, val title: String, val body: String, val ref: String? = null, val ask: Ask? = null)

/** Buttons on a new-app notification. ALLOW_BLOCK: the app is online, offer Block. WAITING: it's held back, offer Allow. */
enum class Ask { ALLOW_BLOCK, WAITING }

/**
 * The smart alert rules. Each collection of connections is passed in; anything noteworthy is
 * saved to the alerts list and handed to [post] to show as a notification.
 *
 * To stay useful rather than noisy:
 *  - nothing "first time" fires during the first day of watching (everything is new then),
 *    nor for an app until it has been seen for a day
 *  - the same kind of alert for the same app fires at most once an hour
 *  - no more than 8 alerts in any hour
 */
class Watchdog(
    private val db: Db,
    private val settings: Settings,
    private val apps: Apps,
    private val monitor: Monitor,
    private val usage: AndroidUsage?,
    private val home: () -> String,
    private val post: (Fired) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    companion object {
        const val NEW_APP = "new_app"; const val NEW_COUNTRY = "new_country"; const val BACKGROUND = "background"
        const val TRACKER = "tracker"; const val SPIKE = "spike"; const val PLAN = "plan"; const val NIGHT = "night"
        private const val DAY = 86_400_000L
        private const val HOUR = 3_600_000L
    }

    private val known: MutableMap<Int, Int> by lazy { db.knownApps().toMutableMap() }
    private val firstSeen = HashMap<Int, Long>()
    private val checkedCountry = HashSet<String>()
    private val checkedTracker = HashSet<String>()
    private val lastBytes = HashMap<Long, Long>()
    private val offBytes = HashMap<Int, Long>()
    private val offAlerted = HashSet<Int>()
    private var lastSlow = 0L
    private val askedWaiting = HashSet<Int>()

    private fun learning(now: Long): Boolean {
        val s = settings.v
        if (s.firstWatched == 0L) { settings.markWatched(now); return true }
        return now - s.firstWatched < DAY
    }

    /** An app counts as settled once Tracewire has known it for a day. */
    private fun settled(uid: Int, now: Long): Boolean {
        val day = known[uid] ?: return false
        return now - Days.startOfDay(day) >= DAY
    }

    private fun fire(f: Fired, now: Long) {
        if (db.alertsSince(f.kind, now - HOUR, f.uid.takeIf { f.kind != PLAN && f.kind != NIGHT }) > 0) return
        if (db.alerts(8).count { it.at > now - HOUR } >= 8) return
        db.addAlert(now, f.kind, f.uid, f.title, f.body, f.ref)
        post(f)
    }

    /** For questions the person must answer: skips the hourly limits. */
    private fun fireNow(f: Fired, now: Long) { db.addAlert(now, f.kind, f.uid, f.title, f.body, f.ref); post(f) }

    fun onBatch(b: Monitor.Batch, screenOn: Boolean) {
        val now = b.at
        val s = settings.v
        val learning = learning(now)
        val homeCc = home()
        val all = b.active + b.done

        for (r in all) {
            val uid = r.uid
            val name = apps.get(uid).label
            // A new app held back by "block new apps until I say": always ask, even while learning.
            if (r.state == FlowRecord.ST_BLOCKED && r.error == uk.jj.tracewire.firewall.Decide.WAITING && askedWaiting.add(uid)) {
                known.putIfAbsent(uid, Days.of(now))
                fireNow(Fired(NEW_APP, uid, "$name wants to go online", "It's a new app, so it's blocked until you say. First tried ${r.domain ?: r.dstIp}.", r.domain, Ask.WAITING), now)
            }
            // New app online
            if (uid >= Process.FIRST_APPLICATION_UID && uid !in known) {
                known[uid] = Days.of(now)
                if (s.alertNewApp && !learning && s.newApps == uk.jj.tracewire.firewall.NewApps.ALLOW_TELL)
                    fire(Fired(NEW_APP, uid, "$name went online", "First connection from this app: ${r.domain ?: r.dstIp}" +
                    (r.country?.takeIf { it != "--" }?.let { " in ${Flags.name(it)}" } ?: "") + ". Block it here, or tap to see everything it does.", r.domain, Ask.ALLOW_BLOCK), now)
            }
            // New country for this app
            val cc = r.country?.takeIf { it.length == 2 && it != "--" }
            if (cc != null && r.appProto != "DNS" && checkedCountry.add("$uid|$cc")) {
                if (db.firstCountry(uid, cc, now) && s.alertNewCountry && !learning && cc != homeCc && settled(uid, now)) {
                    fire(Fired(NEW_COUNTRY, uid, "$name reached ${Flags.name(cc)}", "The first time this app has used a server in ${Flags.emoji(cc)} ${Flags.name(cc)}: " +
                        "${r.domain ?: r.dstIp}${r.company?.let { " ($it)" } ?: ""}.", cc), now)
                }
            }
            // New tracker company for this app
            val cat = Cat.of(r.cat)
            val company = r.company
            if (cat?.tracker == true && company != null && checkedTracker.add("$uid|$company")) {
                if (db.firstTracker(uid, company, now) && s.alertTrackers && !learning && settled(uid, now)) {
                    fire(Fired(TRACKER, uid, "$name started talking to $company", "A new ${cat.label.lowercase()} company for this app: ${r.domain ?: r.dstIp}.", company), now)
                }
            }
            // Data with the screen off
            val prev = lastBytes[r.id] ?: 0L
            val cur = r.bytesUp + r.bytesDown
            lastBytes[r.id] = cur
            if (!screenOn && cur > prev && r.appProto != "DNS") offBytes[uid] = (offBytes[uid] ?: 0L) + (cur - prev)
        }
        for (r in b.done) lastBytes.remove(r.id)

        if (screenOn) { offBytes.clear(); offAlerted.clear() }
        else if (s.alertBackground) {
            val limit = s.backgroundMb * 1_000_000L
            for ((uid, bytes) in offBytes) if (bytes >= limit && offAlerted.add(uid)) {
                fire(Fired(BACKGROUND, uid, "${apps.get(uid).label} used ${Fmt.bytes(bytes)} with the screen off",
                    "While the phone wasn't being used. Tap to see where it went."), now)
            }
        }

        // Slower checks, every 10 minutes.
        if (now - lastSlow >= 10 * 60_000L) { lastSlow = now; slowChecks(now) }
    }

    private fun slowChecks(now: Long) {
        val s = settings.v
        val today = monitor.today.value
        if (s.alertSpike) {
            val to = Days.today(); val from = Days.ofDate(Days.toDate(to).minusDays(7))
            for (t in today.values) {
                if (t.total < 100_000_000L) continue
                val past = db.usageFor(t.uid, from, Days.ofDate(Days.toDate(to).minusDays(1)))
                val avg = if (past.isEmpty()) 0L else past.sumOf { it.total } / 7
                val key = "spike_${t.uid}"
                if (t.total > 3 * avg && settings.getMark(key) != to.toLong()) {
                    settings.setMark(key, to.toLong())
                    fire(Fired(SPIKE, t.uid, "${apps.get(t.uid).label} is using far more data than usual",
                        "${Fmt.bytes(t.total)} today, against about ${Fmt.bytes(avg)} on a normal day."), now)
                }
            }
        }
        val plan = s.plan
        if (s.alertPlan && plan.enabled && !plan.unlimited) {
            val f = PlanMath.forecast(mobileUsed(now), plan, Instant.ofEpochMilli(now))
            val c = PlanMath.cycle(Days.toDate(Days.of(now)), plan.billingDay)
            val level = listOf(100, 80, 50).firstOrNull { f.fraction * 100 >= it } ?: 0
            val key = "plan_${c.start}"
            if (level > settings.getMark(key)) {
                settings.setMark(key, level.toLong())
                val title = if (level >= 100) "You've used all your mobile data" else "You've used $level% of your mobile data"
                val body = "${Fmt.bytes(f.used)} of ${Fmt.bytes(plan.allowance)}, with ${f.daysLeft} ${if (f.daysLeft == 1) "day" else "days"} to go." +
                    (f.runOut?.let { if (level < 100) " At this rate it runs out on ${it.dayOfMonth} ${it.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.UK)}." else "" } ?: "")
                fire(Fired(PLAN, -1, title, body), now)
            }
        }
    }

    /** Mobile data used this billing cycle: Android's own count if allowed, otherwise what Tracewire counted. */
    fun mobileUsed(now: Long = clock()): Long {
        val plan = settings.v.plan
        val c = PlanMath.cycle(Days.toDate(Days.of(now)), plan.billingDay)
        if (usage?.granted() == true) return usage.device(c.startMs(), now).mobile
        val today = Days.of(now)
        val fromDay = Days.ofDate(c.start)
        val saved = db.totalsBetween(fromDay, Days.ofDate(Days.toDate(today).minusDays(1))).sumOf { it.mobile }
        return saved + monitor.today.value.values.sumOf { it.mobile }
    }
}
