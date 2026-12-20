// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.firewall

import uk.jj.tracewire.intel.Cat
import uk.jj.tracewire.intel.Flags

/** What one app is allowed to do. Everything is allowed unless switched off. */
data class AppRule(
    val uid: Int,
    val wifi: Boolean = true,
    val mobile: Boolean = true,
    val roaming: Boolean = true,
    val screenOff: Boolean = true,
    val background: Boolean = true,
    /** Let this app reach ad and analytics companies even when the blocker is on (fixes apps that break). */
    val trackersOk: Boolean = false,
    /** Keep this app working in Lockdown mode. */
    val lockdownOk: Boolean = false,
    /** Everything allowed until this time (the "allow for 15 minutes" button). */
    val until: Long = 0,
    /** Set once the person has said yes to a new app (for "block new apps until I allow"). */
    val approved: Boolean = false,
) {
    val blocksAll get() = !wifi && !mobile
    val restricted get() = !wifi || !mobile || !roaming || !screenOff || !background
}

/** A site rule. [uid] -1 means every app. A rule for "example.com" covers its sub-domains. */
data class SiteRule(val domain: String, val uid: Int, val block: Boolean)

enum class NewApps { ALLOW_TELL, BLOCK_ASK, ALLOW_SILENT }

data class Rules(
    val apps: Map<Int, AppRule> = emptyMap(),
    val sites: List<SiteRule> = emptyList(),
    val countries: Set<String> = emptySet(),
    val blockTrackers: Boolean = false,
    val lockdown: Boolean = false,
    val newApps: NewApps = NewApps.ALLOW_TELL,
) {
    fun app(uid: Int) = apps[uid] ?: AppRule(uid)
}

enum class Net { WIFI, MOBILE, OTHER }

/** The phone's situation when a connection opens. */
data class Situation(
    val net: Net,
    val roaming: Boolean,
    val screenOn: Boolean,
    /** The app on screen, if known (needs Usage access); null when not known. */
    val foreground: Int?,
    val now: Long,
    /** True for apps installed after Tracewire started watching that haven't been approved. */
    val isNewApp: (Int) -> Boolean = { false },
)

/**
 * Decides whether a connection may go ahead. Returns null to allow, or the plain-English reason
 * it was blocked. [named] is false when the server's name isn't known yet (a secure connection
 * before it says which site it wants); site and tracker rules wait for the name so that one
 * shared server address never blocks the wrong site.
 */
object Decide {
    const val WAITING = "New app, waiting for your OK"
    fun verdict(r: Rules, uid: Int, domain: String?, cat: Cat?, country: String?, named: Boolean, s: Situation): String? {
        val a = r.app(uid)
        if (a.until > s.now) return null
        // Lockdown cuts off apps; Android's own services (ids below 10000) keep the phone working.
        if (r.lockdown && !a.lockdownOk && uid >= 10_000) return "Lockdown is on"
        if (r.newApps == NewApps.BLOCK_ASK && !a.approved && r.apps[uid] == null && s.isNewApp(uid)) return WAITING
        when (s.net) {
            Net.WIFI -> if (!a.wifi) return "Wi-Fi is off for this app"
            Net.MOBILE -> {
                if (!a.mobile) return "Mobile data is off for this app"
                if (s.roaming && !a.roaming) return "Roaming is off for this app"
            }
            Net.OTHER -> {}
        }
        if (!s.screenOn && !a.screenOff) return "Off while the screen is off"
        if (s.screenOn && !a.background && s.foreground != null && s.foreground != uid) return "Off when not on screen"
        if (country != null && country in r.countries) return "Servers in ${Flags.name(country)} are blocked"
        if (!named || domain == null) return null
        site(r.sites, domain, uid)?.let { return if (it.block) "You blocked ${it.domain}" else null }
        if (r.blockTrackers && cat?.tracker == true && !a.trackersOk) return "${cat.label} blocked"
        return null
    }

    /** The rule that applies: the most specific name wins; for the same name, this app's rule beats the all-apps one. */
    fun site(sites: List<SiteRule>, domain: String, uid: Int): SiteRule? {
        var h = domain.lowercase().trimEnd('.')
        while (true) {
            sites.firstOrNull { it.domain == h && it.uid == uid }?.let { return it }
            sites.firstOrNull { it.domain == h && it.uid == -1 }?.let { return it }
            val dot = h.indexOf('.')
            if (dot < 0) return null
            h = h.substring(dot + 1)
        }
    }
}
