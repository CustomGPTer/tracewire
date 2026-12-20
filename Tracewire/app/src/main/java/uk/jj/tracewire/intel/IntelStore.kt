// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.intel

import android.content.Context
import android.telephony.TelephonyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uk.jj.tracewire.data.FlowRow
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.engine.Ip
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream

/** Fills in the "who" for each connection: country, network owner, company and category. */
fun interface Enricher { fun enrich(r: FlowRecord) }

/**
 * Keeps the offline lists in the app's private storage (copied from the app on first use,
 * replaced by one-tap updates), and answers lookups. Thread safe.
 */
class IntelStore(private val ctx: Context, private val dir: File = File(ctx.filesDir, "lists")) : Enricher {

    @Volatile private var geo: GeoDb? = null
    @Volatile private var trackers: Trackers? = null
    @Volatile private var world: World? = null
    private val geoCache = object : LinkedHashMap<Ip, Geo>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Ip, Geo>?) = size > 4096
    }

    data class Versions(val geo: Int, val trackers: Int, val lastCheck: Long)
    private val prefs = ctx.getSharedPreferences("lists", Context.MODE_PRIVATE)
    private val _versions = MutableStateFlow(Versions(0, 0, prefs.getLong("lastCheck", 0)))
    val versions: StateFlow<Versions> = _versions

    @Synchronized fun open() {
        if (geo != null && trackers != null) return
        dir.mkdirs()
        installFromAppIfNewer("geo.bin") { s ->
            val h = ByteArray(8); var n = 0
            while (n < 8) { val r = s.read(h, n, 8 - n); if (r < 0) break; n += r }
            if (n == 8) le32(h, 4) else 0
        }
        installFromAppIfNewer("trackers.tsv") { s -> Regex("list (\\d{8})").find(s.bufferedReader().readLine() ?: "")?.groupValues?.get(1)?.toInt() ?: 0 }
        load()
    }

    private fun le32(b: ByteArray, o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)

    /** Copies a list out of the app when there is none yet, or when the app carries a newer one. */
    private fun installFromAppIfNewer(name: String, version: (java.io.InputStream) -> Int) {
        val f = File(dir, name)
        val appV = try { ctx.assets.open(name).use(version) } catch (_: Exception) { return }
        val haveV = if (f.exists()) try { f.inputStream().use(version) } catch (_: Exception) { 0 } else 0
        if (haveV >= appV) return
        val tmp = File(dir, "$name.tmp")
        ctx.assets.open(name).use { i -> tmp.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
        tmp.renameTo(f)
    }

    private fun load() {
        val gf = File(dir, "geo.bin")
        val g = RandomAccessFile(gf, "r").use { raf -> GeoDb(raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())) }
        val t = Trackers(File(dir, "trackers.tsv").readText())
        synchronized(geoCache) { geoCache.clear() }
        geo = g; trackers = t
        _versions.value = Versions(g.version, t.version, prefs.getLong("lastCheck", 0))
    }

    fun world(): World = world ?: synchronized(this) {
        world ?: World(ctx.assets.open("world.bin").use { it.readBytes() }).also { world = it }
    }

    fun geo(ip: Ip): Geo {
        synchronized(geoCache) { geoCache[ip]?.let { return it } }
        val g = try { geo?.lookup(ip) } catch (_: Exception) { null } ?: Geo(null, 0, null)
        synchronized(geoCache) { geoCache[ip] = g }
        return g
    }

    fun label(host: String?): Label? = trackers?.match(host)

    override fun enrich(r: FlowRecord) {
        if (geo == null) try { open() } catch (_: Exception) { return }
        if (r.country == null && r.asn == 0) {
            val g = geo(r.dstIp)
            r.country = g.country; r.asn = g.asn; r.org = g.org
        }
        val host = r.domain
        if (host != null && r.labelledFor != host) {
            val l = label(host) ?: r.cname?.let { label(it) }
            r.company = l?.company ?: Names.company(r.org)
            r.cat = l?.cat?.code?.toString()
            r.labelledFor = host
        } else if (r.company == null) r.company = Names.company(r.org)
    }

    /** For history saved before lists existed. */
    fun enrich(f: FlowRow): FlowRow {
        if (f.country != null || f.asn != 0) return f
        if (geo == null) try { open() } catch (_: Exception) { return f }
        val g = geo(Ip.parse(f.dstIp))
        val l = label(f.domain) ?: label(f.cname)
        return f.copy(country = g.country, asn = g.asn, org = g.org, company = l?.company ?: Names.company(g.org), cat = l?.cat?.code?.toString())
    }

    /** The phone's own country, from the mobile network or SIM (no location permission needed). */
    fun homeCountry(): String {
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val c = listOfNotNull(tm?.networkCountryIso, tm?.simCountryIso, Locale.getDefault().country)
            .map { it.uppercase() }.firstOrNull { it.length == 2 }
        return c ?: "GB"
    }

    // ---------------------------------------------------------------- updates

    sealed interface UpdateResult {
        data class Updated(val geo: Int, val trackers: Int) : UpdateResult
        data object UpToDate : UpdateResult
        data class Failed(val why: String) : UpdateResult
    }

    /**
     * Fetches newer lists from Tracewire's own website. Each file is checked against its
     * SHA-256 before it replaces the old one, so a broken download can never break the app.
     */
    suspend fun update(base: String = BASE): UpdateResult = withContext(Dispatchers.IO) {
        try {
            open()
            val m = JSONObject(get(base + "manifest.json").toString(Charsets.UTF_8))
            val have = _versions.value
            var changed = false
            for ((key, name, current) in listOf(Triple("geo", "geo.bin", have.geo), Triple("trackers", "trackers.tsv", have.trackers))) {
                val e = m.optJSONObject(key) ?: continue
                if (e.getInt("version") <= current) continue
                val gz = get(base + e.getString("file"))
                val sha = MessageDigest.getInstance("SHA-256").digest(gz).joinToString("") { "%02x".format(it) }
                if (!sha.equals(e.getString("sha256"), ignoreCase = true)) return@withContext UpdateResult.Failed("A download didn't match its checksum, so nothing was changed.")
                val tmp = File(dir, "$name.new")
                GZIPInputStream(gz.inputStream()).use { i -> tmp.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
                if (name == "geo.bin") RandomAccessFile(tmp, "r").use { GeoDb(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())) } // must open cleanly
                else Trackers(tmp.readText()).also { require(it.size > 1000) }
                tmp.renameTo(File(dir, name))
                changed = true
            }
            prefs.edit().putLong("lastCheck", System.currentTimeMillis()).apply()
            synchronized(this@IntelStore) { geo = null; trackers = null; load() }
            val v = _versions.value
            if (changed) UpdateResult.Updated(v.geo, v.trackers) else UpdateResult.UpToDate
        } catch (e: Exception) {
            prefs.edit().putLong("lastAttempt", System.currentTimeMillis()).apply()
            UpdateResult.Failed("Couldn't reach the update server. Check your connection and try again.")
        }
    }

    private fun get(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "Tracewire")
        try {
            if (c.responseCode != 200) throw IllegalStateException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    /** A month since the last successful check, and a day since the last failed attempt. */
    fun dueForMonthlyCheck(now: Long = System.currentTimeMillis()) =
        now - prefs.getLong("lastCheck", 0) > 30L * 86_400_000L && now - prefs.getLong("lastAttempt", 0) > 86_400_000L

    companion object {
        const val BASE = "https://torusapps.com/tracewire/data/"
    }
}
