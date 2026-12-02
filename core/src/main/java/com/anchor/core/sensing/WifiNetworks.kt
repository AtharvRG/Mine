// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.sensing

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * The Wi-Fi networks saved for one place, stored in `place_signal.wifi_json` (device-local,
 * never exported). A place can have any number of networks: a home with a mesh, a 2.4/5 GHz
 * pair, a hostel with three access points.
 *
 * Format (v2): `{"v":2,"networks":[{"ssid":"Airtel_5G","bssid":"aa:bb:.."}]}`.
 * The v1 format `{"ssid":"..","bssids":[..]}` is still read, so existing places keep working.
 */
object WifiNetworks {
    @Serializable
    data class Network(val ssid: String? = null, val bssid: String? = null) {
        val display: String get() = ssid?.takeIf { it.isNotBlank() } ?: bssid ?: "Unnamed network"
    }

    @Serializable
    private data class V2(val v: Int = 2, val networks: List<Network> = emptyList())

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Built-in place tags. Anything else is a custom tag the user named. */
    val TAGS = listOf("home", "work", "college", "gym", "family")

    fun tagLabel(kind: String): String = when (kind) {
        "home" -> "Home"; "work" -> "Work"; "college" -> "College"; "gym" -> "Gym"; "family" -> "Family"
        else -> kind.replaceFirstChar { it.uppercase() }
    }

    fun parse(wifiJson: String?): List<Network> {
        if (wifiJson.isNullOrBlank()) return emptyList()
        return try {
            val obj = json.parseToJsonElement(wifiJson) as? JsonObject ?: return emptyList()
            if (obj["networks"] != null) {
                json.decodeFromJsonElement(V2.serializer(), obj).networks
            } else {
                // v1: one SSID plus a BSSID list that, in the old enrolment, also held the
                // neighbours' access points. Keep only the first BSSID, which was the connected one.
                val ssid = obj["ssid"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != "home_wifi" }
                val first = (obj["bssids"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull
                if (ssid == null && first == null) emptyList() else listOf(Network(ssid, normBssid(first)))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun serialize(networks: List<Network>): String = json.encodeToString(V2.serializer(), V2(2, dedupe(networks)))

    fun add(wifiJson: String?, network: Network): String = serialize(parse(wifiJson) + network)

    fun remove(wifiJson: String?, network: Network): String =
        serialize(parse(wifiJson).filterNot { same(it, network) })

    /**
     * True when the phone's current connection is one of [saved]. The SSID decides; the BSSID
     * alone decides only for a hidden or unnamed network. [visibleBssids] (scan results, used
     * only when the connection dropped) match by BSSID, never by name, so a neighbour's network
     * that happens to share a name ("JioFiber") can't put you at home.
     */
    fun matches(saved: List<Network>, ssid: String?, connectedBssid: String?, visibleBssids: List<String> = emptyList()): Boolean {
        val s = ssid?.trim()?.takeIf { it.isNotEmpty() }
        val b = normBssid(connectedBssid)
        val visible = visibleBssids.mapNotNull { normBssid(it) }.toSet()
        return saved.any { n ->
            when {
                s != null && n.ssid != null -> n.ssid.equals(s, ignoreCase = false)
                b != null && n.bssid != null -> n.bssid == b
                visible.isNotEmpty() && n.bssid != null -> n.bssid in visible
                else -> false
            }
        }
    }

    fun normBssid(raw: String?): String? {
        val c = raw?.trim()?.lowercase() ?: return null
        if (c.isEmpty() || c == "02:00:00:00:00:00" || c == "00:00:00:00:00:00") return null
        return c
    }

    private fun same(a: Network, b: Network): Boolean =
        if (a.ssid != null && b.ssid != null) a.ssid == b.ssid else normBssid(a.bssid) == normBssid(b.bssid)

    private fun dedupe(list: List<Network>): List<Network> {
        val out = mutableListOf<Network>()
        for (n in list) {
            val clean = Network(n.ssid?.trim()?.takeIf { it.isNotEmpty() }, normBssid(n.bssid))
            if (clean.ssid == null && clean.bssid == null) continue
            if (out.none { same(it, clean) }) out += clean
        }
        return out
    }
}
