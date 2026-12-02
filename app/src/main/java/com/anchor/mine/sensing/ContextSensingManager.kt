// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.mine.sensing

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.anchor.core.sensing.ContextEngine
import com.anchor.core.sensing.ContextTrigger
import com.anchor.core.sensing.MotionAxis
import com.anchor.core.sensing.OpportunisticErrandsEvaluator
import com.anchor.core.sensing.WalkCompanionEvaluator
import com.anchor.core.storage.Storage
import com.anchor.core.time.SystemClock
import com.anchor.mine.alarms.AndroidAlarmScheduler
import com.anchor.mine.notifications.ChatReplyNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Android Context Sensing Manager bridging system Wi-Fi and motion sensor signals
 * to the pure-Kotlin [ContextEngine] state machine (Blueprint 43 §3).
 *
 * Zero coordinates or precise location data are ever queried or retained.
 */
class ContextSensingManager(
    private val context: Context,
    val contextEngine: ContextEngine,
    private val storageProvider: suspend () -> Storage?
) {
    private val scope = CoroutineScope(Dispatchers.IO)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var sensorListener: SensorEventListener? = null
    private var stepCounterListener: SensorEventListener? = null
    private var timeoutTickerJob: Job? = null
    private var cumulativeSteps: Long = 0L

    private val lifecycleMutex = Mutex()

    @Volatile
    private var isStarted = false

    @Volatile
    var lastStepTimeMs: Long = 0L

    fun start(force: Boolean = false) {
        scope.launch {
            lifecycleMutex.withLock {
                if (isStarted && !force) return@withLock
                if (!force) {
                    val storage = storageProvider()
                    if (storage != null) {
                        val flagSensing = storage.getSetting("flag.sensing") == "1"
                        val sensingEnabled = storage.getSetting("sensing.enabled") == "1"
                        if (!flagSensing || !sensingEnabled) {
                            Log.i(TAG, "Context sensing disabled in settings (flag.sensing=$flagSensing, sensing.enabled=$sensingEnabled); skipping sensor/network registration")
                            return@withLock
                        }
                    }
                }
                isStarted = true
                registerWifiObserver()
                registerMotionObserver()
                startTimeoutTicker()
                Log.i(TAG, "ContextSensingManager started")
            }
        }
    }

    fun checkAndApplySettings() {
        scope.launch {
            val storage = storageProvider()
            val flagSensing = storage?.getSetting("flag.sensing") == "1"
            val sensingEnabled = storage?.getSetting("sensing.enabled") == "1"
            if (flagSensing && sensingEnabled) {
                start(force = true)
            } else {
                stop()
            }
        }
    }

    fun stop() {
        scope.launch {
            lifecycleMutex.withLock {
                if (!isStarted) return@withLock
                isStarted = false

                unregisterWifiObserver()
                unregisterMotionObserver()
                timeoutTickerJob?.cancel()
                timeoutTickerJob = null
                Log.i(TAG, "ContextSensingManager stopped")
            }
        }
    }

    private fun registerWifiObserver() {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()

            // FLAG_INCLUDE_LOCATION_INFO: without it Android 12+ hands us "<unknown ssid>" forever.
            val callback = object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    processWifiState(capabilities)
                }

                override fun onLost(network: Network) {
                    scope.launch {
                        val storage = storageProvider()
                        val knownPlaces = storage?.getPlaceSignals() ?: emptyList()
                        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                        val scannedBssids = if (WifiReader.hasPermission(context)) {
                            try {
                                wm?.scanResults?.mapNotNull { com.anchor.core.sensing.WifiNetworks.normBssid(it.BSSID) } ?: emptyList()
                            } catch (_: SecurityException) {
                                emptyList()
                            } catch (_: Throwable) {
                                emptyList()
                            }
                        } else {
                            emptyList()
                        }
                        val now = System.currentTimeMillis()
                        lastReading = WifiReader.Reading.NotOnWifi
                        val triggers = contextEngine.onWifiSignal(
                            ssid = null,
                            bssids = scannedBssids,
                            knownPlaces = knownPlaces,
                            tsUtc = now,
                            connected = false,
                        )
                        handleTriggers(triggers, now)
                    }
                }
            }

            networkCallback = callback
            cm.registerNetworkCallback(request, callback)
        } catch (e: Throwable) {
            Log.w(TAG, "Could not register Wi-Fi network callback: ${e.message}")
        }
    }

    private fun unregisterWifiObserver() {
        try {
            val callback = networkCallback ?: return
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(callback)
            networkCallback = null
        } catch (e: Throwable) {
            Log.w(TAG, "Error unregistering Wi-Fi callback: ${e.message}")
        }
    }

    /** Last network seen by the live callback; the Places screen shows it. */
    @Volatile
    var lastReading: WifiReader.Reading? = null
        private set

    private fun processWifiState(capabilities: NetworkCapabilities) {
        scope.launch {
            try {
                val reading = WifiReader.fromInfo(capabilities.transportInfo as? WifiInfo)
                if (reading == null) {
                    // Name and address hidden (Location off or permission missing): keep the
                    // current place instead of calling it "away".
                    Log.d(TAG, "Wi-Fi connected but its name is hidden; retaining place state")
                    return@launch
                }
                lastReading = reading
                feed(reading)
            } catch (e: Throwable) {
                Log.w(TAG, "Error processing Wi-Fi state: ${e.message}")
            }
        }
    }

    private suspend fun feed(reading: WifiReader.Reading.Connected) {
        val storage = storageProvider() ?: return
        val now = System.currentTimeMillis()
        val triggers = contextEngine.onWifiSignal(
            ssid = reading.ssid,
            bssids = listOfNotNull(reading.bssid),
            knownPlaces = storage.getPlaceSignals(),
            tsUtc = now,
            connected = true,
        )
        handleTriggers(triggers, now)
    }

    private fun registerMotionObserver() {
        try {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return

            // Cumulative step counter
            val stepCounter = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            if (stepCounter != null) {
                val counterListener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent?) {
                        val totalSteps = event?.values?.getOrNull(0)?.toLong() ?: return
                        val now = System.currentTimeMillis()
                        lastStepTimeMs = now
                        scope.launch {
                            val triggers1 = contextEngine.onMotionSignal(MotionAxis.WALKING, confidence = 0.9f)
                            val triggers2 = contextEngine.onStepCountSignal(totalSteps, now)
                            handleTriggers(triggers1 + triggers2, now)
                        }
                    }
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                stepCounterListener = counterListener
                sm.registerListener(counterListener, stepCounter, SensorManager.SENSOR_DELAY_NORMAL)
            } else {
                // Fallback to step detector / significant motion only if step counter is absent
                val stepSensor = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
                    ?: sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)

                if (stepSensor != null) {
                    val listener = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent?) {
                            val now = System.currentTimeMillis()
                            lastStepTimeMs = now
                            cumulativeSteps++
                            scope.launch {
                                val triggers1 = contextEngine.onMotionSignal(MotionAxis.WALKING, confidence = 0.9f)
                                val triggers2 = contextEngine.onStepCountSignal(cumulativeSteps, now)
                                handleTriggers(triggers1 + triggers2, now)
                            }
                        }

                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    }
                    sensorListener = listener
                    sm.registerListener(listener, stepSensor, SensorManager.SENSOR_DELAY_NORMAL)
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Could not register motion sensor listener: ${e.message}")
        }
    }

    private fun unregisterMotionObserver() {
        try {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            sensorListener?.let { sm?.unregisterListener(it) }
            sensorListener = null
            stepCounterListener?.let { sm?.unregisterListener(it) }
            stepCounterListener = null
        } catch (e: Throwable) {
            Log.w(TAG, "Error unregistering sensor listener: ${e.message}")
        }
    }

    private fun startTimeoutTicker() {
        timeoutTickerJob?.cancel()
        timeoutTickerJob = scope.launch {
            while (isActive) {
                delay(30_000L) // Poll state machine debounce timeouts every 30s
                try {
                    val now = System.currentTimeMillis()
                    // Return to STILL if no steps have been detected for > 60 seconds
                    if (lastStepTimeMs > 0L && now - lastStepTimeMs > 60_000L && contextEngine.getState().motion == MotionAxis.WALKING) {
                        val motionTriggers = contextEngine.onMotionSignal(MotionAxis.STILL, confidence = 0.8f)
                        handleTriggers(motionTriggers, now)
                    }
                    val timeoutTriggers = contextEngine.checkTimeouts()
                    handleTriggers(timeoutTriggers, now)
                } catch (e: Throwable) {
                    Log.w(TAG, "Error running contextEngine.checkTimeouts: ${e.message}")
                }
            }
        }
    }

    private suspend fun handleTriggers(triggers: List<ContextTrigger>, now: Long) {
        if (triggers.isEmpty()) return
        val storage = storageProvider() ?: return

        val dayRule = storage.getEffectiveDayRule(now)
        if (!com.anchor.core.time.DayRollover.isInDayWindow(now, dayRule)) return
        if (contextEngine.getState().motion == MotionAxis.VEHICLE) return

        for (trigger in triggers) {
            when (trigger) {
                ContextTrigger.CONTEXT_LEFT_HOME -> {
                    try {
                        val clock = SystemClock()
                        val errands = OpportunisticErrandsEvaluator(storage, clock).evaluateLeaveHome(now)
                        // Silence on empty per D-087 / BP 43 §3.5: If no relevant errands, do NOT disturb user
                        if (errands.isEmpty()) continue

                        val errandChecklists = errands.joinToString("\n\n") { it.message }
                        val logicalDayStart = com.anchor.core.time.DayRollover.getLogicalDayStart(now, dayRule)
                        val windowLengthMs = ((dayRule.endMinute - dayRule.startMinute + 1440) % 1440) * 60_000L
                        val todayEnd = logicalDayStart + windowLengthMs
                        val upcomingTasks = storage.getNodesDueBetween(now, todayEnd, 5).filter { it.status == "active" }
                        val nextTask = upcomingTasks.minByOrNull { it.dueAt ?: Long.MAX_VALUE }
                        val due = nextTask?.dueAt
                        val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())

                        val finalMessage = if (nextTask != null && due != null) {
                            val nextTime = timeFormat.format(Date(due))
                            "You just left home. Don't forget ${errands.first().title}, and be back by $nextTime for '${nextTask.title}'.\n\n$errandChecklists"
                        } else {
                            "You just left home.\n\n$errandChecklists"
                        }

                        com.anchor.mine.notifications.ProactiveMessages.post(context, storage, finalMessage, source = "place", sub = com.anchor.core.ui.MessageOrigin.SUB_LEFT_HOME)

                        // Cancel fallback wakeups and clear context trigger so it doesn't fire again
                        val scheduler = AndroidAlarmScheduler(context)
                        for (errand in errands) {
                            val fallbackWakeupId = "aw_errand_${errand.nodeId}"
                            scheduler.cancelAgentWakeup(fallbackWakeupId)
                            storage.markAgentWakeupState(fallbackWakeupId, "cancelled")
                            val node = storage.getNode(errand.nodeId)
                            if (node != null && node.contextTrigger != null) {
                                val updated = node.copy(contextTrigger = null, updatedAt = now)
                                val uId = "u_${java.util.UUID.randomUUID()}"
                                val event = com.anchor.core.models.RawEvent(uId, "UPDATE", "node", node.id, beforeJson = null, afterJson = null, tsUtc = now)
                                storage.updateNodeAndCommit(updated, event, deleteReminderId = null)
                            }
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "Error handling CONTEXT_LEFT_HOME trigger: ${e.message}")
                    }
                }
                ContextTrigger.CONTEXT_WALKING_STARTED -> {
                    try {
                        val clock = SystemClock()
                        val walk = WalkCompanionEvaluator(storage, clock, AndroidAlarmScheduler(context)).evaluateWalkStarted(now)
                        val logicalDayStart = com.anchor.core.time.DayRollover.getLogicalDayStart(now, dayRule)
                        val windowLengthMs = ((dayRule.endMinute - dayRule.startMinute + 1440) % 1440) * 60_000L
                        val todayEnd = logicalDayStart + windowLengthMs
                        val upcomingTasks = storage.getNodesDueBetween(now, todayEnd, 5).filter { it.status == "active" }
                        val nextTask = upcomingTasks.minByOrNull { it.dueAt ?: Long.MAX_VALUE }
                        val due = nextTask?.dueAt
                        val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())

                        val finalMessage = if (nextTask != null && due != null) {
                            val nextTime = timeFormat.format(Date(due))
                            "Have a great walk! Be back by $nextTime for '${nextTask.title}'."
                        } else {
                            walk.message
                        }

                        com.anchor.mine.notifications.ProactiveMessages.post(context, storage, finalMessage, source = "place", sub = com.anchor.core.ui.MessageOrigin.SUB_WALK_START)
                    } catch (e: Throwable) {
                        Log.w(TAG, "Error handling CONTEXT_WALKING_STARTED trigger: ${e.message}")
                    }
                }
                ContextTrigger.CONTEXT_HOME_AGAIN -> {
                    try {
                        val pendingWakeups = storage.getPendingAgentWakeups(now + 2 * 3600_000L)
                            .filter { it.payloadJson?.contains("WALK_RETURN_CHECKIN") == true }
                        if (pendingWakeups.isNotEmpty()) {
                            val scheduler = AndroidAlarmScheduler(context)
                            pendingWakeups.forEach { w ->
                                scheduler.cancelAgentWakeup(w.id)
                                storage.markAgentWakeupState(w.id, "cancelled")
                            }
                            val welcomeMsg = "Welcome back home. Hope the walk was good."
                            com.anchor.mine.notifications.ProactiveMessages.post(context, storage, welcomeMsg, source = "place", sub = com.anchor.core.ui.MessageOrigin.SUB_WELCOME_HOME)
                        }
                    } catch (e: Throwable) {
                        Log.w(TAG, "Error handling CONTEXT_HOME_AGAIN trigger: ${e.message}")
                    }
                }
                else -> {}
            }
        }
    }

    // ------------------------------------------------------------------ places (Settings → Places)

    /** A fresh look at the current network, for the Places screen. */
    suspend fun readWifi(): WifiReader.Reading = WifiReader.read(context).also { lastReading = it }

    /**
     * Saves the network the phone is on to the place tagged [kind] (home, work, college, gym,
     * family, or a custom tag) and named [label]. A network belongs to one place only, so it is
     * moved if it was saved elsewhere. Returns null on success, or what to tell the user.
     */
    suspend fun addCurrentWifi(kind: String, label: String): String? {
        val reading = readWifi()
        val net = reading as? WifiReader.Reading.Connected ?: return WifiReader.problem(reading)
        val storage = storageProvider() ?: return "Mine is still starting up. Try again in a moment."
        val now = System.currentTimeMillis()
        val k = kind.trim().lowercase(Locale.ROOT).ifBlank { "custom" }
        val name = label.trim().take(40).ifBlank { com.anchor.core.sensing.WifiNetworks.tagLabel(k) }
        val network = com.anchor.core.sensing.WifiNetworks.Network(net.ssid, net.bssid)

        val existing = storage.getPlaceSignals()
        // Move, don't duplicate: take it off any other place first.
        for ((p, sig) in existing) {
            val saved = com.anchor.core.sensing.WifiNetworks.parse(sig.wifiJson)
            if (com.anchor.core.sensing.WifiNetworks.matches(saved, net.ssid, net.bssid)) {
                storage.savePlace(p.copy(updatedAt = now), sig.copy(wifiJson = com.anchor.core.sensing.WifiNetworks.remove(sig.wifiJson, network)))
            }
        }
        val fresh = storage.getPlaceSignals()
        val target = fresh.firstOrNull { (p, _) ->
            if (k in com.anchor.core.sensing.WifiNetworks.TAGS) p.kind == k else p.label.equals(name, ignoreCase = true)
        }
        val placeless = storage.getPlaces().firstOrNull { p ->
            target == null && (if (k in com.anchor.core.sensing.WifiNetworks.TAGS) p.kind == k else p.label.equals(name, ignoreCase = true))
        }
        val place = target?.first ?: placeless ?: com.anchor.core.sensing.Place(
            id = if (k in com.anchor.core.sensing.WifiNetworks.TAGS) "place_$k" else "place_c_${UUID.randomUUID().toString().take(8)}",
            kind = k,
            label = name,
            updatedAt = now,
        )
        val signal = (target?.second ?: com.anchor.core.sensing.PlaceSignal(place.id))
        storage.savePlace(
            place.copy(label = name, updatedAt = now, deletedAt = null),
            signal.copy(placeId = place.id, wifiJson = com.anchor.core.sensing.WifiNetworks.add(signal.wifiJson, network)),
        )
        feed(net)
        return null
    }

    suspend fun removeWifi(placeId: String, ssid: String?, bssid: String?) {
        val storage = storageProvider() ?: return
        val (p, sig) = storage.getPlaceSignals().firstOrNull { it.first.id == placeId } ?: return
        storage.savePlace(p.copy(updatedAt = System.currentTimeMillis()),
            sig.copy(wifiJson = com.anchor.core.sensing.WifiNetworks.remove(sig.wifiJson, com.anchor.core.sensing.WifiNetworks.Network(ssid, bssid))))
    }

    suspend fun renamePlace(placeId: String, label: String) {
        val storage = storageProvider() ?: return
        val name = label.trim().take(40).ifBlank { return }
        val pair = storage.getPlaceSignals().firstOrNull { it.first.id == placeId }
        if (pair != null) storage.savePlace(pair.first.copy(label = name, updatedAt = System.currentTimeMillis()), pair.second)
        else storage.getPlaces().firstOrNull { it.id == placeId }?.let { storage.savePlace(it.copy(label = name, updatedAt = System.currentTimeMillis()), null) }
    }

    suspend fun deletePlace(placeId: String) {
        val storage = storageProvider() ?: return
        val now = System.currentTimeMillis()
        storage.getPlaceSignals().firstOrNull { it.first.id == placeId }?.let { (p, sig) ->
            storage.savePlace(p.copy(updatedAt = now), sig.copy(wifiJson = com.anchor.core.sensing.WifiNetworks.serialize(emptyList())))
        }
        storage.deletePlace(placeId, now)
    }

    companion object {
        private const val TAG = "ContextSensingManager"
    }
}
