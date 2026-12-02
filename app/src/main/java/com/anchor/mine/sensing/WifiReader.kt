// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.sensing

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import com.anchor.core.sensing.WifiNetworks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads the Wi-Fi network the phone is on, and says plainly why when it can't.
 *
 * Why the old "Use this Wi-Fi as Home" never worked: since Android 12 the network name is hidden
 * ("<unknown ssid>") unless the app holds precise location, the phone's Location switch is on,
 * AND the network callback asks for location info (FLAG_INCLUDE_LOCATION_INFO). The old code
 * never asked, so it always saw a hidden name, and the chat-side handler saved a made-up
 * "home_wifi" that could never match.
 */
object WifiReader {
    sealed interface Reading {
        data class Connected(val ssid: String?, val bssid: String?) : Reading {
            val label: String get() = ssid ?: "Hidden network"
        }
        data object NotOnWifi : Reading
        data object NoPermission : Reading
        data object LocationOff : Reading
        /** Connected, but Android still hid the name and address. */
        data object Hidden : Reading
    }

    fun problem(r: Reading): String? = when (r) {
        is Reading.Connected -> null
        Reading.NotOnWifi -> "You're not connected to Wi-Fi right now."
        Reading.NoPermission -> "Mine needs precise location permission to see the Wi-Fi name. It never stores where you are."
        Reading.LocationOff -> "Turn on Location in quick settings. Android hides Wi-Fi names while it's off."
        Reading.Hidden -> "Android hid this network's name. Turn Location on, then try again."
    }

    fun hasPermission(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun locationOn(context: Context): Boolean = try {
        (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.isLocationEnabled == true
    } catch (_: Throwable) { false }

    /** One fresh reading. Takes at most [timeoutMs]; never throws. */
    suspend fun read(context: Context, timeoutMs: Long = 1_500L): Reading {
        val app = context.applicationContext
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return Reading.NotOnWifi
        val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val onWifi = activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        if (!onWifi) return Reading.NotOnWifi
        if (!hasPermission(app)) return Reading.NoPermission
        if (!locationOn(app)) return Reading.LocationOff

        val got = CompletableDeferred<WifiInfo?>()
        val cb = object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                (caps.transportInfo as? WifiInfo)?.let { got.complete(it) }
            }
        }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val info = try {
            cm.registerNetworkCallback(request, cb)
            withTimeoutOrNull(timeoutMs) { got.await() }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        fromInfo(info)?.let { return it }

        // Older path: still works on many phones when permission and Location are on.
        @Suppress("DEPRECATION")
        val legacy = runCatching { (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.connectionInfo }.getOrNull()
        return fromInfo(legacy) ?: Reading.Hidden
    }

    fun fromInfo(info: WifiInfo?): Reading.Connected? {
        if (info == null) return null
        val ssid = cleanSsid(info.ssid)
        val bssid = WifiNetworks.normBssid(info.bssid)
        return if (ssid == null && bssid == null) null else Reading.Connected(ssid, bssid)
    }

    fun cleanSsid(raw: String?): String? {
        val c = raw?.removeSurrounding("\"")?.trim() ?: return null
        if (c.isEmpty() || c.equals(WifiManager.UNKNOWN_SSID, ignoreCase = true) || c.equals("<unknown ssid>", ignoreCase = true)) return null
        return c
    }
}
