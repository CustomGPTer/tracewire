// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode { SYSTEM, DARK, LIGHT }
/** Where name lookups go. Encrypted (DNS over HTTPS) to one of three privacy-respecting services, or the phone's normal DNS. */
enum class Dns(val label: String, val url: String?, val about: String) {
    QUAD9("Quad9", "https://dns.quad9.net/dns-query", "Swiss non-profit. Doesn't log your address, and blocks known harmful sites."),
    CLOUDFLARE("Cloudflare", "https://cloudflare-dns.com/dns-query", "The fastest. Deletes logs within 25 hours."),
    MULLVAD("Mullvad", "https://dns.mullvad.net/dns-query", "Swedish privacy company. Keeps no logs at all."),
    OFF("Phone's normal DNS", null, "Not encrypted: your mobile network or Wi-Fi provider can see the sites you look up."),
}

/** SMART = full the first time, short after that. */
enum class Intro { SMART, FULL, SHORT, OFF }

/** Every setting and its default, in one place. Changes are visible immediately via [state]. */
class Settings(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("tracewire", Context.MODE_PRIVATE)

    data class Values(
        val onboarded: Boolean,
        val theme: ThemeMode,
        val intro: Intro,
        val introSeen: Boolean,
        val autoStart: Boolean,
        val wantRunning: Boolean,
        val notifSpeed: Boolean,
        val retentionDays: Int,   // 0 = keep forever
        val listsAuto: Boolean,   // check for newer tracker/location lists once a month
        // 0.3.0
        val plan: Plan,
        val alertNewApp: Boolean,
        val alertNewCountry: Boolean,
        val alertBackground: Boolean,
        val backgroundMb: Int,
        val alertTrackers: Boolean,
        val alertSpike: Boolean,
        val alertPlan: Boolean,
        val night: Boolean,
        val nightStart: Int,      // hour, e.g. 23
        val nightEnd: Int,        // hour, e.g. 7
        val firstWatched: Long,   // when monitoring first ever ran (alerts wait a day so they don't flood)
        // 0.4.0
        val blockTrackers: Boolean,
        val lockdown: Boolean,
        val newApps: uk.jj.tracewire.firewall.NewApps,
        val dns: Dns,
        // 1.0.0
        val lock: Boolean,
        val lockAfter: Int,       // seconds away before it locks again: 0 = straight away
        val hideRecents: Boolean,
    )

    private fun read() = Values(
        onboarded = p.getBoolean("onboarded", false),
        theme = runCatching { ThemeMode.valueOf(p.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM),
        intro = runCatching { Intro.valueOf(p.getString("intro", "SMART")!!) }.getOrDefault(Intro.SMART),
        introSeen = p.getBoolean("introSeen", false),
        autoStart = p.getBoolean("autoStart", true),
        wantRunning = p.getBoolean("wantRunning", false),
        notifSpeed = p.getBoolean("notifSpeed", true),
        retentionDays = p.getInt("retentionDays", 30),
        listsAuto = p.getBoolean("listsAuto", true),
        plan = Plan(p.getBoolean("planOn", false), p.getLong("planBytes", 10L * 1_000_000_000), p.getInt("planDay", 1)),
        alertNewApp = p.getBoolean("aNewApp", true),
        alertNewCountry = p.getBoolean("aNewCountry", true),
        alertBackground = p.getBoolean("aBackground", true),
        backgroundMb = p.getInt("aBackgroundMb", 20),
        alertTrackers = p.getBoolean("aTrackers", false),
        alertSpike = p.getBoolean("aSpike", false),
        alertPlan = p.getBoolean("aPlan", true),
        night = p.getBoolean("night", true),
        nightStart = p.getInt("nightStart", 23),
        nightEnd = p.getInt("nightEnd", 7),
        firstWatched = p.getLong("firstWatched", 0),
        blockTrackers = p.getBoolean("blockTrackers", false),
        lockdown = p.getBoolean("lockdown", false),
        newApps = runCatching { uk.jj.tracewire.firewall.NewApps.valueOf(p.getString("newApps", "ALLOW_TELL")!!) }.getOrDefault(uk.jj.tracewire.firewall.NewApps.ALLOW_TELL),
        dns = runCatching { Dns.valueOf(p.getString("dns", "QUAD9")!!) }.getOrDefault(Dns.QUAD9),
        lock = p.getBoolean("lock", false),
        lockAfter = p.getInt("lockAfter", 60),
        hideRecents = p.getBoolean("hideRecents", false),
    )

    private val _state = MutableStateFlow(read())
    val state: StateFlow<Values> = _state
    val v get() = _state.value

    private fun edit(block: SharedPreferences.Editor.() -> Unit) {
        p.edit().apply(block).apply()
        _state.value = read()
    }

    fun setOnboarded(b: Boolean) = edit { putBoolean("onboarded", b) }
    fun setTheme(t: ThemeMode) = edit { putString("theme", t.name) }
    fun setIntro(i: Intro) = edit { putString("intro", i.name) }
    fun setIntroSeen() { if (!v.introSeen) edit { putBoolean("introSeen", true) } }
    fun setAutoStart(b: Boolean) = edit { putBoolean("autoStart", b) }
    fun setWantRunning(b: Boolean) = edit { putBoolean("wantRunning", b) }
    fun setNotifSpeed(b: Boolean) = edit { putBoolean("notifSpeed", b) }
    fun setRetentionDays(d: Int) = edit { putInt("retentionDays", d) }
    fun setListsAuto(b: Boolean) = edit { putBoolean("listsAuto", b) }
    fun setPlan(pl: Plan) = edit { putBoolean("planOn", pl.enabled); putLong("planBytes", pl.allowance); putInt("planDay", pl.billingDay.coerceIn(1, 31)) }
    fun setAlert(key: String, b: Boolean) = edit { putBoolean(key, b) }
    fun setBackgroundMb(mb: Int) = edit { putInt("aBackgroundMb", mb) }
    fun setNight(on: Boolean, start: Int = v.nightStart, end: Int = v.nightEnd) = edit { putBoolean("night", on); putInt("nightStart", start); putInt("nightEnd", end) }
    fun setLock(on: Boolean) = edit { putBoolean("lock", on) }
    fun setLockAfter(sec: Int) = edit { putInt("lockAfter", sec) }
    fun setHideRecents(on: Boolean) = edit { putBoolean("hideRecents", on) }
    fun setBlockTrackers(b: Boolean) = edit { putBoolean("blockTrackers", b) }
    fun setLockdown(b: Boolean) = edit { putBoolean("lockdown", b) }
    fun setNewApps(n: uk.jj.tracewire.firewall.NewApps) = edit { putString("newApps", n.name) }
    fun setDns(d: Dns) = edit { putString("dns", d.name) }
    fun markWatched(now: Long = System.currentTimeMillis()) { if (v.firstWatched == 0L) edit { putLong("firstWatched", now) } }

    // Small bits of state the alert rules keep between runs.
    fun getMark(key: String): Long = p.getLong("mark_$key", 0)
    fun setMark(key: String, value: Long) { p.edit().putLong("mark_$key", value).apply() }
}
