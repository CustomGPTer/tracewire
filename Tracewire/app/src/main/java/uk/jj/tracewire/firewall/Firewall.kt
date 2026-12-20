// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.firewall

import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uk.jj.tracewire.data.Db
import uk.jj.tracewire.data.Settings
import uk.jj.tracewire.engine.FlowRecord
import uk.jj.tracewire.intel.Cat
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The firewall: holds the rules (saved in the database and settings), answers "may this
 * connection go ahead?", and tells the engine when rules change so open connections are rechecked.
 */
class Firewall(private val db: Db, private val settings: Settings, private val pm: PackageManager?, private val enricher: uk.jj.tracewire.intel.Enricher? = null) {
    private val _rules = MutableStateFlow(Rules())
    val rules: StateFlow<Rules> = _rules
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** The phone's current situation, supplied by the monitoring service. */
    @Volatile var situation: () -> Situation = { Situation(Net.OTHER, false, true, null, System.currentTimeMillis(), ::isNewApp) }

    init { reload() }

    fun reload() {
        val (apps, sites, countries) = try { db.loadRules() } catch (_: Exception) { Triple(emptyList(), emptyList(), emptySet()) }
        val s = settings.v
        _rules.value = Rules(apps.associateBy { it.uid }, sites, countries, s.blockTrackers, s.lockdown, s.newApps)
    }

    fun onChange(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() { reload(); listeners.forEach { try { it() } catch (_: Exception) {} } }

    fun verdict(r: FlowRecord, named: Boolean): String? {
        if (r.appProto == "DNS") return null           // lookups themselves are never blocked
        val rules = _rules.value
        // Country and tracker rules need the server's country and owner, worked out on the spot from the offline lists.
        if (enricher != null && (rules.countries.isNotEmpty() || (rules.blockTrackers && named))) try { enricher.enrich(r) } catch (_: Exception) {}
        return Decide.verdict(_rules.value, r.uid, r.domain, Cat.of(r.cat), r.country?.takeIf { it.length == 2 && it != "--" }, named, situation())
    }

    /** Apps installed after Tracewire first watched count as new until approved. */
    private val newCache = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()
    fun isNewApp(uid: Int): Boolean {
        val since = settings.v.firstWatched
        if (since == 0L || uid < android.os.Process.FIRST_APPLICATION_UID || pm == null) return false
        return newCache.getOrPut(uid) {
            val pkgs = try { pm.getPackagesForUid(uid) } catch (_: Exception) { null }
            pkgs != null && pkgs.isNotEmpty() && pkgs.all { p -> try { pm.getPackageInfo(p, 0).firstInstallTime > since } catch (_: Exception) { false } }
        }
    }

    fun app(uid: Int) = _rules.value.app(uid)
    fun setApp(rule: AppRule) { db.saveAppRule(rule); changed() }
    fun update(uid: Int, f: (AppRule) -> AppRule) = setApp(f(app(uid)))
    fun allowFor(uid: Int, minutes: Int, now: Long = System.currentTimeMillis()) = update(uid) { it.copy(until = now + minutes * 60_000L) }
    fun approve(uid: Int) = update(uid) { it.copy(approved = true, wifi = true, mobile = true) }
    fun blockAll(uid: Int) = update(uid) { it.copy(wifi = false, mobile = false, approved = true) }
    fun setSite(domain: String, uid: Int, block: Boolean) { db.saveSite(SiteRule(domain.lowercase().trim().trimEnd('.'), uid, block)); changed() }
    fun removeSite(domain: String, uid: Int) { db.deleteSite(domain, uid); changed() }
    fun setCountry(cc: String, blocked: Boolean) { db.setCountryBlocked(cc, blocked); changed() }
    fun setBlockTrackers(b: Boolean) { settings.setBlockTrackers(b); changed() }
    fun setLockdown(b: Boolean) { settings.setLockdown(b); changed() }
    fun setNewApps(n: NewApps) { settings.setNewApps(n); changed() }
    /** Called by the service when the network or screen changes, so rules that depend on them take effect at once. */
    fun situationChanged() = listeners.forEach { try { it() } catch (_: Exception) {} }
}
