// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uk.jj.tracewire.data.AppDay
import uk.jj.tracewire.data.Days
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.engine.Engine
import uk.jj.tracewire.engine.FlowRecord

/** Live state shared by the monitoring service and the screens. */
class Monitor(private val db: Db, private val enricher: uk.jj.tracewire.intel.Enricher? = null) {

    enum class Phase { STOPPED, STARTING, RUNNING }
    data class Status(val phase: Phase, val since: Long = 0, val message: String? = null)
    data class Speed(val at: Long, val down: Long, val up: Long)

    private val _status = MutableStateFlow(Status(Phase.STOPPED))
    val status: StateFlow<Status> = _status

    private val _speed = MutableStateFlow<List<Speed>>(emptyList())
    /** Bytes per second, one sample a second, newest last (up to [HISTORY] samples). */
    val speed: StateFlow<List<Speed>> = _speed

    private val _live = MutableStateFlow<List<FlowRow>>(emptyList())
    /** Connections open right now, most recently active first. */
    val live: StateFlow<List<FlowRow>> = _live

    private val _recent = MutableStateFlow<List<FlowRow>>(emptyList())
    /** Connections that finished while the app was open, newest first (also saved to history). */
    val recent: StateFlow<List<FlowRow>> = _recent

    private val _today = MutableStateFlow<Map<Int, AppDay>>(emptyMap())
    /** Today's data per app (including connections still open). */
    val today: StateFlow<Map<Int, AppDay>> = _today

    private val _historyVersion = MutableStateFlow(0L)
    /** Bumps whenever history is written, so screens reading the database can refresh. */
    val historyVersion: StateFlow<Long> = _historyVersion
    internal fun pushSpeedForTest(s: Speed) { _speed.value = (_speed.value + s).takeLast(HISTORY) }

    /** Tells the screens saved history has changed. */
    fun historyChanged() { _historyVersion.value++ }

    fun setStatus(s: Status) { _status.value = s }

    /** What one collection saw, for the alert rules. */
    class Batch(val active: List<FlowRecord>, val done: List<FlowRecord>, val at: Long)

    private var day = Days.today()

    fun loadToday() {
        day = Days.today()
        _today.value = db.usageOn(day).associateBy { it.uid }
    }

    fun clearAll() {
        db.clearAll()
        _recent.value = emptyList(); loadToday(); _historyVersion.value++
    }

    /**
     * Collects from the engine once a second: speeds, live list, per-app totals, and
     * finished connections into history. Usage is written to the database every
     * [flushEvery] calls and when [flush] is called.
     */
    inner class Collector(
        private val engine: Engine,
        private val flushEvery: Int = 10,
        private val clock: () -> Long = System::currentTimeMillis,
        /** True while the phone's real connection is mobile data (so the data plan can be counted). */
        private val onMobile: () -> Boolean = { false },
    ) {
        private val seen = HashMap<Long, LongArray>()       // flow id -> [up, down] already counted
        private val pending = HashMap<Pair<Int, Int>, LongArray>()
        private var lastDown = engine.totalDown.get()
        private var lastUp = engine.totalUp.get()
        private var lastAt = clock()
        private var calls = 0

        private fun count(r: FlowRecord, today: MutableMap<Int, AppDay>, d: Int) {
            try { enricher?.enrich(r) } catch (_: Exception) {}
            val prev = seen[r.id]
            val up = r.bytesUp; val down = r.bytesDown
            val dUp = up - (prev?.get(0) ?: 0); val dDown = down - (prev?.get(1) ?: 0)
            val newConn = if (prev == null) 1 else 0
            if (prev == null) seen[r.id] = longArrayOf(up, down) else { prev[0] = up; prev[1] = down }
            if (dUp == 0L && dDown == 0L && newConn == 0) return
            val k = d to r.uid
            val p = pending.getOrPut(k) { LongArray(4) }
            val mob = if (mobileNow) dUp + dDown else 0L
            p[0] += dUp; p[1] += dDown; p[2] += newConn; p[3] += mob
            val t = today[r.uid] ?: AppDay(r.uid, d, 0, 0, 0)
            today[r.uid] = t.copy(up = t.up + dUp, down = t.down + dDown, conns = t.conns + newConn, mobile = t.mobile + mob)
        }

        private var mobileNow = false

        fun collect(): Batch {
            val now = clock()
            mobileNow = try { onMobile() } catch (_: Exception) { false }
            val d = Days.of(now)
            if (d != day) { flush(); loadToday() }
            val today = HashMap(_today.value)

            val done = ArrayList<FlowRecord>()
            while (true) done += engine.finished.poll() ?: break
            for (r in done) { count(r, today, d); seen.remove(r.id) }
            val act = engine.active.values.toList()
            for (r in act) count(r, today, d)
            _today.value = today

            if (done.isNotEmpty()) {
                val rows = done.map { FlowRow.of(it) }
                db.saveFlows(rows)
                _recent.value = (rows.sortedByDescending { it.start } + _recent.value).take(RECENT)
                _historyVersion.value++
            }
            _live.value = act.sortedByDescending { it.lastMs }.take(LIVE_MAX).map { FlowRow.of(it) }

            val down = engine.totalDown.get(); val up = engine.totalUp.get()
            val dt = (now - lastAt).coerceAtLeast(1)
            val s = Speed(now, (down - lastDown) * 1000 / dt, (up - lastUp) * 1000 / dt)
            lastDown = down; lastUp = up; lastAt = now
            _speed.value = (_speed.value + s).takeLast(HISTORY)

            if (++calls % flushEvery == 0) flush()
            return Batch(act, done, now)
        }

        fun flush() {
            if (pending.isEmpty()) return
            db.addUsage(HashMap(pending))
            pending.clear()
        }

        /** Saves still-open connections as they stand (used when monitoring stops). */
        fun finishAll() {
            collect()
            val rows = engine.active.values.map { try { enricher?.enrich(it) } catch (_: Exception) {}; FlowRow.of(it).copy(state = FlowRecord.ST_CLOSED, end = clock()) }
            db.saveFlows(rows)
            flush()
            _live.value = emptyList()
            _historyVersion.value++
        }
    }

    companion object {
        const val HISTORY = 90
        const val RECENT = 400
        const val LIVE_MAX = 500
    }
}
