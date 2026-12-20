// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import uk.jj.tracewire.engine.FlowRecord
import java.time.LocalDate
import java.time.ZoneId

/** A connection as shown on screen, whether it is still live or read back from history. */
data class FlowRow(
    val id: Long,
    val uid: Int,
    val proto: Int,
    val srcIp: String,
    val srcPort: Int,
    val dstIp: String,
    val dstPort: Int,
    val domain: String?,
    val domainSource: Int,
    val cname: String?,
    val appProto: String?,
    val up: Long,
    val down: Long,
    val pktsUp: Long,
    val pktsDown: Long,
    val start: Long,
    val end: Long,
    val state: Int,
    val error: String?,
    val country: String? = null,
    val asn: Int = 0,
    val org: String? = null,
    val company: String? = null,
    val cat: String? = null,
) {
    val live get() = state == FlowRecord.ST_CONNECTING || state == FlowRecord.ST_OPEN
    val total get() = up + down
    val host get() = domain ?: dstIp
    /** A name lookup the app sent straight to a DNS server on the internet (not through Tracewire's own DNS). */
    val isDirectLookup get() = appProto == "DNS" && asn != 0
    /** Country code, or null when not known. */
    val cc get() = country?.takeIf { it.length == 2 && it != "--" }
    val category get() = uk.jj.tracewire.intel.Cat.of(cat)
    val isTracker get() = category?.tracker == true

    companion object {
        fun of(r: FlowRecord) = FlowRow(
            r.id, r.uid, r.proto, r.srcIp.toString(), r.srcPort, r.dstIp.toString(), r.dstPort, r.domain, r.domainSource,
            r.cname, r.appProto, r.bytesUp, r.bytesDown, r.pktsUp, r.pktsDown, r.startMs, r.endMs, r.state, r.error,
            r.country, r.asn, r.org, r.company, r.cat,
        )
    }
}

/** One app's data for one day. [mobile] is the part sent over mobile data (counted while Tracewire watched). */
data class AppDay(val uid: Int, val day: Int, val up: Long, val down: Long, val conns: Int, val mobile: Long = 0) { val total get() = up + down }
data class DomainCount(val domain: String, val conns: Int, val bytes: Long, val last: Long)

/** Days are stored as yyyymmdd numbers in the phone's time zone. */
object Days {
    fun of(ms: Long): Int {
        val d = java.time.Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        return d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
    }
    fun today() = of(System.currentTimeMillis())
    fun toDate(day: Int): LocalDate = LocalDate.of(day / 10000, (day / 100) % 100, day % 100)
    fun ofDate(d: LocalDate) = d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
    fun startOfDay(day: Int): Long = toDate(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

class Db(ctx: Context, name: String? = "tracewire.db") : SQLiteOpenHelper(ctx, name, null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE flows(
                id INTEGER PRIMARY KEY, uid INTEGER, proto INTEGER, src TEXT, sport INTEGER, dst TEXT, dport INTEGER,
                domain TEXT, dsrc INTEGER, cname TEXT, aproto TEXT, up INTEGER, down INTEGER, pup INTEGER, pdown INTEGER,
                start INTEGER, ended INTEGER, state INTEGER, error TEXT,
                country TEXT, asn INTEGER DEFAULT 0, org TEXT, company TEXT, cat TEXT)""",
        )
        db.execSQL("CREATE INDEX flows_start ON flows(start)")
        db.execSQL("CREATE INDEX flows_uid ON flows(uid, start)")
        db.execSQL("CREATE INDEX flows_country ON flows(country, start)")
        db.execSQL("CREATE TABLE app_day(day INTEGER, uid INTEGER, up INTEGER, down INTEGER, conns INTEGER, mobile INTEGER DEFAULT 0, PRIMARY KEY(day, uid))")
        createV3(db)
        createV4(db)
        db.execSQL("CREATE TABLE apps(uid INTEGER PRIMARY KEY, pkg TEXT, label TEXT, seen INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Never drop the user's history: each step only adds.
        if (oldVersion < 2) {
            // 0.2.0: who's behind each connection. Older rows are filled in by IntelStore.backfill().
            for (c in listOf("country TEXT", "asn INTEGER DEFAULT 0", "org TEXT", "company TEXT", "cat TEXT")) db.execSQL("ALTER TABLE flows ADD COLUMN $c")
            db.execSQL("CREATE INDEX flows_country ON flows(country, start)")
        }
        if (oldVersion < 3) {
            // 0.3.0: mobile-data split, alerts, and what each app has done before (for "first time" alerts).
            db.execSQL("ALTER TABLE app_day ADD COLUMN mobile INTEGER DEFAULT 0")
            createV3(db)
            db.execSQL("INSERT OR IGNORE INTO app_country(uid, cc, first) SELECT uid, country, MIN(start) FROM flows WHERE country IS NOT NULL AND country <> '--' GROUP BY uid, country")
            db.execSQL("INSERT OR IGNORE INTO app_tracker(uid, company, first) SELECT uid, company, MIN(start) FROM flows WHERE cat IN ('A','N') AND company IS NOT NULL GROUP BY uid, company")
        }
        if (oldVersion < 4) {
            // 0.4.0: the firewall's rules.
            createV4(db)
        }
    }

    private fun createV4(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE rules_app(uid INTEGER PRIMARY KEY, wifi INTEGER, mobile INTEGER, roaming INTEGER, screenoff INTEGER,
            background INTEGER, trackers_ok INTEGER, lockdown_ok INTEGER, until INTEGER, approved INTEGER)""")
        db.execSQL("CREATE TABLE rules_site(domain TEXT, uid INTEGER, block INTEGER, PRIMARY KEY(domain, uid))")
        db.execSQL("CREATE TABLE rules_country(cc TEXT PRIMARY KEY)")
    }

    private fun createV3(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE alerts(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER, kind TEXT, uid INTEGER, title TEXT, body TEXT, seen INTEGER DEFAULT 0, ref TEXT)")
        db.execSQL("CREATE INDEX alerts_at ON alerts(at)")
        db.execSQL("CREATE TABLE app_country(uid INTEGER, cc TEXT, first INTEGER, PRIMARY KEY(uid, cc))")
        db.execSQL("CREATE TABLE app_tracker(uid INTEGER, company TEXT, first INTEGER, PRIMARY KEY(uid, company))")
    }

    fun saveFlows(rows: List<FlowRow>) {
        if (rows.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues()
            for (r in rows) {
                cv.clear()
                cv.put("id", r.id); cv.put("uid", r.uid); cv.put("proto", r.proto)
                cv.put("src", r.srcIp); cv.put("sport", r.srcPort); cv.put("dst", r.dstIp); cv.put("dport", r.dstPort)
                cv.put("domain", r.domain); cv.put("dsrc", r.domainSource); cv.put("cname", r.cname); cv.put("aproto", r.appProto)
                cv.put("up", r.up); cv.put("down", r.down); cv.put("pup", r.pktsUp); cv.put("pdown", r.pktsDown)
                cv.put("start", r.start); cv.put("ended", r.end); cv.put("state", r.state); cv.put("error", r.error)
                cv.put("country", r.country ?: "--"); cv.put("asn", r.asn); cv.put("org", r.org); cv.put("company", r.company); cv.put("cat", r.cat)
                db.insertWithOnConflict("flows", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Adds usage to each app's daily totals. Key = day to uid. */
    fun addUsage(deltas: Map<Pair<Int, Int>, LongArray>) {
        if (deltas.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Plain UPDATE-then-INSERT: Android 10's SQLite is too old for ON CONFLICT ... DO UPDATE.
            val upd = db.compileStatement("UPDATE app_day SET up = up + ?, down = down + ?, conns = conns + ?, mobile = mobile + ? WHERE day = ? AND uid = ?")
            val ins = db.compileStatement("INSERT INTO app_day(day, uid, up, down, conns, mobile) VALUES(?,?,?,?,?,?)")
            for ((k, v) in deltas) {
                upd.clearBindings()
                val mob = if (v.size > 3) v[3] else 0L
                upd.bindLong(1, v[0]); upd.bindLong(2, v[1]); upd.bindLong(3, v[2]); upd.bindLong(4, mob); upd.bindLong(5, k.first.toLong()); upd.bindLong(6, k.second.toLong())
                if (upd.executeUpdateDelete() == 0) {
                    ins.clearBindings()
                    ins.bindLong(1, k.first.toLong()); ins.bindLong(2, k.second.toLong()); ins.bindLong(3, v[0]); ins.bindLong(4, v[1]); ins.bindLong(5, v[2]); ins.bindLong(6, mob)
                    ins.executeInsert()
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun rememberApp(uid: Int, pkg: String, label: String) {
        val cv = ContentValues().apply { put("uid", uid); put("pkg", pkg); put("label", label); put("seen", System.currentTimeMillis()) }
        writableDatabase.insertWithOnConflict("apps", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun knownApp(uid: Int): Pair<String, String>? =
        readableDatabase.rawQuery("SELECT pkg, label FROM apps WHERE uid = ?", arrayOf(uid.toString())).use { c ->
            if (c.moveToFirst()) c.getString(0) to c.getString(1) else null
        }

    fun recent(limit: Int = 300, uid: Int? = null, since: Long = 0): List<FlowRow> {
        val where = StringBuilder("start >= ?")
        val args = arrayListOf(since.toString())
        if (uid != null) { where.append(" AND uid = ?"); args += uid.toString() }
        return readableDatabase.rawQuery("SELECT * FROM flows WHERE $where ORDER BY start DESC LIMIT $limit", args.toTypedArray()).use { c ->
            val out = ArrayList<FlowRow>(c.count)
            while (c.moveToNext()) out += row(c)
            out
        }
    }

    fun flow(id: Long): FlowRow? = readableDatabase.rawQuery("SELECT * FROM flows WHERE id = ?", arrayOf(id.toString())).use { c ->
        if (c.moveToFirst()) row(c) else null
    }

    fun usageOn(day: Int): List<AppDay> = readableDatabase.rawQuery(
        "SELECT uid, day, up, down, conns, mobile FROM app_day WHERE day = ? ORDER BY (up + down) DESC", arrayOf(day.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(AppDay(c.getInt(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getInt(4), c.getLong(5))) } }

    fun usageFor(uid: Int, fromDay: Int, toDay: Int): List<AppDay> = readableDatabase.rawQuery(
        "SELECT uid, day, up, down, conns, mobile FROM app_day WHERE uid = ? AND day BETWEEN ? AND ? ORDER BY day",
        arrayOf(uid.toString(), fromDay.toString(), toDay.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(AppDay(c.getInt(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getInt(4), c.getLong(5))) } }

    fun usageByApp(fromDay: Int, toDay: Int): List<AppDay> = readableDatabase.rawQuery(
        "SELECT uid, MAX(day), SUM(up), SUM(down), SUM(conns), SUM(mobile) FROM app_day WHERE day BETWEEN ? AND ? GROUP BY uid ORDER BY SUM(up + down) DESC",
        arrayOf(fromDay.toString(), toDay.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(AppDay(c.getInt(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getInt(4), c.getLong(5))) } }

    fun totalsBetween(fromDay: Int, toDay: Int): List<AppDay> = readableDatabase.rawQuery(
        "SELECT 0, day, SUM(up), SUM(down), SUM(conns), SUM(mobile) FROM app_day WHERE day BETWEEN ? AND ? GROUP BY day ORDER BY day",
        arrayOf(fromDay.toString(), toDay.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(AppDay(0, c.getInt(1), c.getLong(2), c.getLong(3), c.getInt(4), c.getLong(5))) } }

    fun domainsFor(uid: Int?, since: Long, limit: Int = 50): List<DomainCount> {
        val w = if (uid != null) "AND uid = $uid" else ""
        return readableDatabase.rawQuery(
            "SELECT COALESCE(domain, dst) d, COUNT(*), SUM(up + down), MAX(start) FROM flows WHERE start >= ? $w AND aproto IS NOT 'DNS' " +
                "GROUP BY d ORDER BY COUNT(*) DESC LIMIT $limit",
            arrayOf(since.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(DomainCount(c.getString(0), c.getInt(1), c.getLong(2), c.getLong(3))) } }
    }

    // ---------------------------------------------------------------- 0.2.0: who's behind it

    /** History rows saved before lists existed (or before an update), for filling in. */
    fun unlabelled(limit: Int): List<FlowRow> = readableDatabase.rawQuery(
        "SELECT * FROM flows WHERE country IS NULL AND asn = 0 AND company IS NULL ORDER BY start DESC LIMIT $limit", null,
    ).use { c -> buildList { while (c.moveToNext()) add(row(c)) } }

    fun saveLabels(rows: List<FlowRow>) {
        if (rows.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val st = db.compileStatement("UPDATE flows SET country = ?, asn = ?, org = ?, company = ?, cat = ? WHERE id = ?")
            for (r in rows) {
                st.clearBindings()
                // "--" marks "looked up, nothing known" so the row is not looked up again.
                st.bindString(1, r.country ?: "--"); st.bindLong(2, r.asn.toLong())
                r.org?.let { st.bindString(3, it) } ?: st.bindNull(3)
                r.company?.let { st.bindString(4, it) } ?: st.bindNull(4)
                r.cat?.let { st.bindString(5, it) } ?: st.bindNull(5)
                st.bindLong(6, r.id)
                st.executeUpdateDelete()
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    data class CountryCount(val cc: String?, val conns: Int, val bytes: Long)
    fun countries(since: Long): List<CountryCount> = readableDatabase.rawQuery(
        "SELECT country, COUNT(*), SUM(up + down) FROM flows WHERE start >= ? AND (aproto IS NULL OR aproto <> 'DNS') GROUP BY country ORDER BY SUM(up + down) DESC",
        arrayOf(since.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(CountryCount(c.getString(0)?.takeIf { it != "--" }, c.getInt(1), c.getLong(2))) } }

    data class Named(val key: String, val conns: Int, val bytes: Long, val cat: String? = null)

    fun appsIn(cc: String, since: Long, limit: Int = 8): List<Pair<Int, Named>> = readableDatabase.rawQuery(
        "SELECT uid, COUNT(*), SUM(up + down) FROM flows WHERE country = ? AND start >= ? GROUP BY uid ORDER BY SUM(up + down) DESC LIMIT $limit",
        arrayOf(cc, since.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(c.getInt(0) to Named(c.getInt(0).toString(), c.getInt(1), c.getLong(2))) } }

    fun companiesIn(cc: String?, since: Long, limit: Int = 8): List<Named> {
        val w = if (cc != null) "country = ? AND" else ""
        val args = if (cc != null) arrayOf(cc, since.toString()) else arrayOf(since.toString())
        return readableDatabase.rawQuery(
            "SELECT COALESCE(company, org, dst), COUNT(*), SUM(up + down), MAX(cat) FROM flows WHERE $w start >= ? AND (aproto IS NULL OR aproto <> 'DNS') " +
                "GROUP BY COALESCE(company, org, dst) ORDER BY COUNT(*) DESC LIMIT $limit", args,
        ).use { c -> buildList { while (c.moveToNext()) add(Named(c.getString(0) ?: "Unknown", c.getInt(1), c.getLong(2), c.getString(3))) } }
    }

    /** Advertising and analytics companies contacted, most contacted first. */
    fun trackers(uid: Int?, since: Long, limit: Int = 30): List<Named> {
        val w = if (uid != null) "AND uid = $uid" else ""
        return readableDatabase.rawQuery(
            "SELECT company, COUNT(*), SUM(up + down), MAX(cat) FROM flows WHERE start >= ? AND cat IN ('A','N') $w GROUP BY company ORDER BY COUNT(*) DESC LIMIT $limit",
            arrayOf(since.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(Named(c.getString(0) ?: "Unknown", c.getInt(1), c.getLong(2), c.getString(3))) } }
    }

    data class Facts(val conns: Int, val trackerConns: Int, val countries: List<String>, val plainHttp: Int, val bytes: Long)

    fun facts(uid: Int, since: Long): Facts {
        val db = readableDatabase
        val a = arrayOf(uid.toString(), since.toString())
        var conns = 0; var tc = 0; var http = 0; var bytes = 0L
        db.rawQuery(
            "SELECT COUNT(*), SUM(CASE WHEN cat IN ('A','N') THEN 1 ELSE 0 END), SUM(CASE WHEN aproto = 'HTTP' THEN 1 ELSE 0 END), SUM(up + down) " +
                "FROM flows WHERE uid = ? AND start >= ? AND (aproto IS NULL OR aproto <> 'DNS')", a,
        ).use { if (it.moveToFirst()) { conns = it.getInt(0); tc = it.getInt(1); http = it.getInt(2); bytes = it.getLong(3) } }
        val cs = db.rawQuery("SELECT DISTINCT country FROM flows WHERE uid = ? AND start >= ? AND country IS NOT NULL AND country <> '--'", a)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        return Facts(conns, tc, cs, http, bytes)
    }

    /** Data and connections per hour of one day, for the activity strip. */
    fun hourly(uid: Int?, day: Int): Array<LongArray> {
        val start = Days.startOfDay(day)
        val w = if (uid != null) "AND uid = $uid" else ""
        val out = Array(24) { LongArray(2) }
        readableDatabase.rawQuery(
            "SELECT (start - ?) / 3600000, SUM(up + down), COUNT(*) FROM flows WHERE start >= ? AND start < ? $w GROUP BY 1",
            arrayOf(start.toString(), start.toString(), (start + 86_400_000L).toString()),
        ).use { c -> while (c.moveToNext()) { val h = c.getInt(0); if (h in 0..23) { out[h][0] = c.getLong(1); out[h][1] = c.getLong(2) } } }
        return out
    }

    // ---------------------------------------------------------------- 0.3.0: alerts and firsts

    data class Alert(val id: Long, val at: Long, val kind: String, val uid: Int, val title: String, val body: String, val seen: Boolean, val ref: String?)

    fun addAlert(at: Long, kind: String, uid: Int, title: String, body: String, ref: String? = null): Long =
        writableDatabase.insert("alerts", null, ContentValues().apply {
            put("at", at); put("kind", kind); put("uid", uid); put("title", title); put("body", body); put("ref", ref)
        })

    fun alerts(limit: Int = 200): List<Alert> = readableDatabase.rawQuery("SELECT id, at, kind, uid, title, body, seen, ref FROM alerts ORDER BY at DESC LIMIT $limit", null)
        .use { c -> buildList { while (c.moveToNext()) add(Alert(c.getLong(0), c.getLong(1), c.getString(2), c.getInt(3), c.getString(4), c.getString(5), c.getInt(6) != 0, c.getString(7))) } }

    fun unseenAlerts(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM alerts WHERE seen = 0", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    fun markAlertsSeen() { writableDatabase.execSQL("UPDATE alerts SET seen = 1 WHERE seen = 0") }
    fun clearAlerts() { writableDatabase.delete("alerts", null, null) }
    fun alertsSince(kind: String, since: Long, uid: Int? = null): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM alerts WHERE kind = ? AND at >= ?" + if (uid != null) " AND uid = $uid" else "", arrayOf(kind, since.toString()),
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** Records an app reaching a country; true the first time ever. */
    fun firstCountry(uid: Int, cc: String, at: Long): Boolean =
        writableDatabase.insertWithOnConflict("app_country", null, ContentValues().apply { put("uid", uid); put("cc", cc); put("first", at) }, SQLiteDatabase.CONFLICT_IGNORE) != -1L

    /** Records an app reaching a tracker company; true the first time ever. */
    fun firstTracker(uid: Int, company: String, at: Long): Boolean =
        writableDatabase.insertWithOnConflict("app_tracker", null, ContentValues().apply { put("uid", uid); put("company", company); put("first", at) }, SQLiteDatabase.CONFLICT_IGNORE) != -1L

    /** Apps that have ever used the network, with the first day each did. */
    fun knownApps(): Map<Int, Int> = readableDatabase.rawQuery("SELECT uid, MIN(day) FROM app_day GROUP BY uid", null)
        .use { c -> buildMap { while (c.moveToNext()) put(c.getInt(0), c.getInt(1)) } }

    fun connectionsFor(uid: Int): Int = readableDatabase.rawQuery("SELECT COALESCE(SUM(conns), 0) FROM app_day WHERE uid = ?", arrayOf(uid.toString()))
        .use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** Everything recorded between two times, for the overnight report. */
    fun between(from: Long, to: Long): List<FlowRow> = readableDatabase.rawQuery(
        "SELECT * FROM flows WHERE start < ? AND (ended >= ? OR ended = 0) ORDER BY start", arrayOf(to.toString(), from.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(row(c)) } }

    // ---------------------------------------------------------------- 0.4.0: firewall rules

    fun loadRules(): Triple<List<uk.jj.tracewire.firewall.AppRule>, List<uk.jj.tracewire.firewall.SiteRule>, Set<String>> {
        val db = readableDatabase
        val apps = db.rawQuery("SELECT uid, wifi, mobile, roaming, screenoff, background, trackers_ok, lockdown_ok, until, approved FROM rules_app", null).use { c ->
            buildList { while (c.moveToNext()) add(uk.jj.tracewire.firewall.AppRule(c.getInt(0), c.getInt(1) != 0, c.getInt(2) != 0, c.getInt(3) != 0, c.getInt(4) != 0,
                c.getInt(5) != 0, c.getInt(6) != 0, c.getInt(7) != 0, c.getLong(8), c.getInt(9) != 0)) }
        }
        val sites = db.rawQuery("SELECT domain, uid, block FROM rules_site ORDER BY domain", null).use { c ->
            buildList { while (c.moveToNext()) add(uk.jj.tracewire.firewall.SiteRule(c.getString(0), c.getInt(1), c.getInt(2) != 0)) }
        }
        val cs = db.rawQuery("SELECT cc FROM rules_country", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
        return Triple(apps, sites, cs)
    }

    fun saveAppRule(r: uk.jj.tracewire.firewall.AppRule) {
        val isDefault = r == uk.jj.tracewire.firewall.AppRule(r.uid)
        if (isDefault) { writableDatabase.delete("rules_app", "uid = ?", arrayOf(r.uid.toString())); return }
        writableDatabase.insertWithOnConflict("rules_app", null, ContentValues().apply {
            put("uid", r.uid); put("wifi", r.wifi); put("mobile", r.mobile); put("roaming", r.roaming); put("screenoff", r.screenOff)
            put("background", r.background); put("trackers_ok", r.trackersOk); put("lockdown_ok", r.lockdownOk); put("until", r.until); put("approved", r.approved)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun saveSite(r: uk.jj.tracewire.firewall.SiteRule) {
        writableDatabase.insertWithOnConflict("rules_site", null, ContentValues().apply { put("domain", r.domain); put("uid", r.uid); put("block", r.block) }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun deleteSite(domain: String, uid: Int) { writableDatabase.delete("rules_site", "domain = ? AND uid = ?", arrayOf(domain, uid.toString())) }
    fun setCountryBlocked(cc: String, blocked: Boolean) {
        if (blocked) writableDatabase.insertWithOnConflict("rules_country", null, ContentValues().apply { put("cc", cc) }, SQLiteDatabase.CONFLICT_IGNORE)
        else writableDatabase.delete("rules_country", "cc = ?", arrayOf(cc))
    }

    /** Connections blocked since a time: total, and per reason/app for the Protection page. */
    fun blockedSince(since: Long): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM flows WHERE state = 4 AND start >= ?", arrayOf(since.toString()))
        .use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun blocked(since: Long, limit: Int = 500): List<FlowRow> =
        readableDatabase.rawQuery("SELECT * FROM flows WHERE state = 4 AND start >= ? ORDER BY start DESC LIMIT $limit", arrayOf(since.toString())).use { c ->
            buildList { while (c.moveToNext()) add(row(c)) }
        }

    fun blockedByApp(since: Long, uid: Int? = null): List<Named> {
        val w = if (uid != null) "AND uid = $uid" else ""
        return readableDatabase.rawQuery(
            "SELECT ${if (uid != null) "COALESCE(domain, dst)" else "uid"}, COUNT(*), 0, MAX(cat) FROM flows WHERE state = 4 AND start >= ? $w GROUP BY 1 ORDER BY COUNT(*) DESC LIMIT 30",
            arrayOf(since.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(Named(c.getString(0), c.getInt(1), 0, c.getString(3))) } }
    }

    fun countSince(since: Long): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM flows WHERE start >= ?", arrayOf(since.toString())).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    fun purgeBefore(ms: Long) { writableDatabase.delete("flows", "start < ?", arrayOf(ms.toString())) }

    fun clearAll() {
        val db = writableDatabase
        db.delete("flows", null, null); db.delete("app_day", null, null)
        db.delete("alerts", null, null); db.delete("app_country", null, null); db.delete("app_tracker", null, null)
        // the firewall's rules are kept: clearing history must never open anything up
    }

    private fun row(c: Cursor) = FlowRow(
        id = c.getLong(c.getColumnIndexOrThrow("id")), uid = c.getInt(c.getColumnIndexOrThrow("uid")),
        proto = c.getInt(c.getColumnIndexOrThrow("proto")), srcIp = c.getString(c.getColumnIndexOrThrow("src")),
        srcPort = c.getInt(c.getColumnIndexOrThrow("sport")), dstIp = c.getString(c.getColumnIndexOrThrow("dst")),
        dstPort = c.getInt(c.getColumnIndexOrThrow("dport")), domain = c.getString(c.getColumnIndexOrThrow("domain")),
        domainSource = c.getInt(c.getColumnIndexOrThrow("dsrc")), cname = c.getString(c.getColumnIndexOrThrow("cname")),
        appProto = c.getString(c.getColumnIndexOrThrow("aproto")), up = c.getLong(c.getColumnIndexOrThrow("up")),
        down = c.getLong(c.getColumnIndexOrThrow("down")), pktsUp = c.getLong(c.getColumnIndexOrThrow("pup")),
        pktsDown = c.getLong(c.getColumnIndexOrThrow("pdown")), start = c.getLong(c.getColumnIndexOrThrow("start")),
        end = c.getLong(c.getColumnIndexOrThrow("ended")), state = c.getInt(c.getColumnIndexOrThrow("state")),
        error = c.getString(c.getColumnIndexOrThrow("error")),
        country = c.getString(c.getColumnIndexOrThrow("country")), asn = c.getInt(c.getColumnIndexOrThrow("asn")),
        org = c.getString(c.getColumnIndexOrThrow("org")), company = c.getString(c.getColumnIndexOrThrow("company")),
        cat = c.getString(c.getColumnIndexOrThrow("cat")),
    )

    companion object { const val VERSION = 4 }
}
