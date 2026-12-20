// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * Android lets only one VPN run at a time, so starting Tracewire switches off any other VPN
 * (ExpressVPN, NordVPN, a work VPN...). This checks for one so Tracewire can say so first.
 */
object OtherVpn {
    const val EXTRA_ASK_START = "uk.jj.tracewire.ASK_START"

    /** True when a VPN is connected. Only called while Tracewire itself isn't watching, so it's someone else's. */
    fun isOn(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        cm != null && cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    } catch (_: Exception) { false }
}
