// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import app.waywake.WayWakeApp
import app.waywake.R
import app.waywake.engine.AlarmScheduleController
import app.waywake.engine.AltitudeTracker
import app.waywake.engine.GeoAlarmEvaluator
import app.waywake.engine.SkiLiftEvaluator
import app.waywake.model.ActiveRingingInfo
import app.waywake.model.AltitudeSample
import app.waywake.model.ApproachTrend
import app.waywake.model.AudioRoutingMode
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.LocationSample
import app.waywake.model.RepeatMode
import app.waywake.model.SkiLiftRuntimeState
import app.waywake.model.SkiModeConfig
import app.waywake.model.SkiTriggerEvent
import app.waywake.model.TimeConditionMode
import app.waywake.model.TriggerDirection
import app.waywake.model.TriggerHistoryEntry
import app.waywake.model.ZoneAlertType
import app.waywake.model.ZoneRuntimeState
import app.waywake.model.formatDistance
import app.waywake.model.formatEta
import app.waywake.receiver.AlarmActionReceiver
import app.waywake.ui.AlarmRingingActivity
import app.waywake.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

class LocationAlarmService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tickJob: Job? = null
    private var simulationJob: Job? = null
    private var skiSimulationJob: Job? = null

    private var locationManager: LocationManager? = null
    private var locationListener: LocationListener? = null

    /** Barometric altitude tracker, only alive while ski mode is enabled. */
    private var altitudeTracker: AltitudeTracker? = null

    /** Per-lift arm/trigger runtime states for the ski mode. */
    private val skiRuntimeStates = mutableMapOf<String, SkiLiftRuntimeState>()

    private var currentIntervalMs: Long = -1L
    private var currentHighAccuracy: Boolean = false

    private var gentleNotificationSeq = 0

    /** Presets already alerted during the current GPS signal-loss outage. */
    private val alertedSignalLossIds = mutableSetOf<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                val app = WayWakeApp.from(this)
                app.repository.disableAllPresets()
                app.skiRepository.updateConfig { it.copy(isEnabled = false) }
                AlarmScheduleController.sync(this)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_TEST_ALARM -> {
                val repo = WayWakeApp.from(this).repository
                val presetId = intent.getStringExtra(AlarmScheduleController.EXTRA_PRESET_ID)
                val preset = presetId?.let { repo.getPresetById(it) }
                if (!startForegroundSafe()) {
                    triggerTestAlarmDirect(this, preset)
                    stopSelf()
                    return START_NOT_STICKY
                }
                triggerTestAlarmDirect(this, preset)
                return START_NOT_STICKY
            }

            ACTION_START_SIMULATION -> {
                val repo = WayWakeApp.from(this).repository
                val presetId = intent.getStringExtra(AlarmScheduleController.EXTRA_PRESET_ID)
                val preset = presetId?.let { repo.getPresetById(it) }
                    ?: repo.presets.value.firstOrNull()
                if (preset == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                // Foreground only when location permission allows it;
                // the simulation must run either way without crashing.
                if (AlarmScheduleController.hasLocationPermission(this)) {
                    startForegroundSafe()
                }
                startSimulation(preset)
                return START_STICKY
            }

            ACTION_STOP_SIMULATION -> {
                stopSimulation()
                stopSkiSimulation()
                val app = WayWakeApp.from(this)
                if (app.repository.presets.value.none { it.isEnabled } &&
                    !app.skiRepository.config.value.isEnabled
                ) {
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_START_SKI_SIMULATION_UP,
            ACTION_START_SKI_SIMULATION_DOWN -> {
                // Simulation runs without foreground when no location
                // permission is granted; the synthetic fixes need no GPS.
                if (AlarmScheduleController.hasLocationPermission(this)) {
                    startForegroundSafe()
                }
                startSkiSimulation(uphill = intent?.action == ACTION_START_SKI_SIMULATION_UP)
                return START_STICKY
            }
        }

        if (!startForegroundSafe()) {
            WayWakeApp.from(this).repository.updateLiveState {
                it.copy(isServiceRunning = false, missingPermissionWarning = true)
            }
            stopSelf()
            return START_NOT_STICKY
        }

        WayWakeApp.from(this).repository.updateLiveState {
            it.copy(isServiceRunning = true, missingPermissionWarning = false)
        }

        fetchImmediateLastLocation()
        applyLocationConfig()
        startPeriodicTick()
        return START_STICKY
    }

    private fun startForegroundSafe(): Boolean {
        return try {
            val notification = buildTrackingNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    WayWakeApp.NOTIF_ID_TRACKING,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(WayWakeApp.NOTIF_ID_TRACKING, notification)
            }
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchImmediateLastLocation() {
        if (!AlarmScheduleController.hasLocationPermission(this)) return
        val lm = locationManager ?: return
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        val best = providers.mapNotNull { provider ->
            try {
                lm.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: Exception) {
                null
            }
        }.maxByOrNull { it.time }
        if (best != null) onNewAndroidLocation(best)
    }

    private fun applyLocationConfig() {
        if (!AlarmScheduleController.hasLocationPermission(this)) {
            stopSelf()
            return
        }
        val app = WayWakeApp.from(this)
        val repo = app.repository
        val plan = GeoAlarmEvaluator.computePollingPlan(
            presets = repo.presets.value,
            location = repo.liveState.value.lastLocation,
            now = ZonedDateTime.now(),
            powerMode = repo.settings.value.gpsPowerMode
        )

        // Ski mode forces continuous high-accuracy 3 s polling.
        val skiActive = app.skiRepository.config.value.isEnabled
        val shouldTrackNow = plan.shouldTrackNow || skiActive

        if (!shouldTrackNow) {
            syncAltitudeTracker(skiActive = false)
            AlarmScheduleController.sync(this)
            stopSelf()
            return
        }

        val intervalMs = if (skiActive) SKI_POLL_INTERVAL_MS else plan.intervalMs
        val highAccuracy = skiActive || plan.highAccuracy

        syncAltitudeTracker(skiActive)

        if (intervalMs == currentIntervalMs && highAccuracy == currentHighAccuracy) {
            return
        }

        currentIntervalMs = intervalMs
        currentHighAccuracy = highAccuracy
        restartLocationUpdates(intervalMs, highAccuracy)
    }

    /** Starts/stops the barometric altitude tracker with the ski mode. */
    private fun syncAltitudeTracker(skiActive: Boolean) {
        if (skiActive && AlarmScheduleController.hasLocationPermission(this)) {
            if (altitudeTracker == null) {
                val tracker = AltitudeTracker(this)
                altitudeTracker = tracker
                tracker.start()
            }
        } else {
            altitudeTracker?.stop()
            altitudeTracker = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun restartLocationUpdates(intervalMs: Long, highAccuracy: Boolean) {
        stopLocationUpdates()
        val lm = locationManager ?: return

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                onNewAndroidLocation(location)
            }

            @Deprecated("Deprecated in API 29")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }

        val minDist = if (highAccuracy) 5f else 25f
        val allProviders = try { lm.allProviders } catch (_: Exception) { emptyList() }
        val hasFused = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            allProviders.contains(LocationManager.FUSED_PROVIDER)

        fun register(provider: String, distanceMeters: Float) {
            try {
                lm.requestLocationUpdates(
                    provider,
                    intervalMs,
                    distanceMeters,
                    listener,
                    Looper.getMainLooper()
                )
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            } catch (_: Exception) {
            }
        }

        if (hasFused) {
            register(LocationManager.FUSED_PROVIDER, minDist)
        }
        val gpsEnabled = try { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) } catch (_: Exception) { false }
        if (gpsEnabled && (highAccuracy || !hasFused)) {
            register(LocationManager.GPS_PROVIDER, minDist)
        }
        val netEnabled = try { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) } catch (_: Exception) { false }
        if (netEnabled && (!highAccuracy || !hasFused)) {
            register(LocationManager.NETWORK_PROVIDER, minDist * 2f)
        }

        locationListener = listener
    }

    private fun stopLocationUpdates() {
        locationListener?.let { listener ->
            try {
                locationManager?.removeUpdates(listener)
            } catch (_: Exception) {
            }
        }
        locationListener = null
    }

    /**
     * Runs a simulated approach (ENTER) or departure (EXIT) along 16 positions
     * over ~12 s. Evaluation happens against an isolated, temporary runtime
     * state map and an always-armed copy of the preset, so real saved presets
     * and their runtime states are never corrupted or disabled.
     */
    private fun startSimulation(preset: GeoAlarmPreset) {
        stopSimulation()
        val repo = WayWakeApp.from(this).repository
        val presetName = preset.name.ifBlank { "Simulation" }
        repo.updateLiveState {
            it.copy(isSimulating = true, simulatedPresetName = presetName)
        }

        simulationJob = serviceScope.launch {
            val maxRadius = preset.zones.maxOfOrNull { it.radiusMeters } ?: 500.0
            val minRadius = preset.zones.minOfOrNull { it.radiusMeters } ?: 500.0
            val isExit = preset.triggerDirection == TriggerDirection.EXIT

            // Isolated copy: always enabled/armed, never disables the real preset
            val simPreset = preset.copy(
                isEnabled = true,
                repeatMode = RepeatMode.ALWAYS,
                timeMode = TimeConditionMode.ANYTIME
            )
            val simStates = mutableMapOf<String, ZoneRuntimeState>()

            val startDistance = if (isExit) 0.0 else maxRadius + 1000.0
            val endDistance = if (isExit) maxRadius + 400.0 else minRadius * 0.4
            val steps = 16
            val stepDelayMs = 800L // 16 positions over ~12 s
            val simulatedSpeedMps = 14f

            var previousDistance: Double? = null

            for (step in 0 until steps) {
                if (!isActive) break
                val fraction = step / (steps - 1).toDouble()
                val distance = startDistance + (endDistance - startDistance) * fraction
                val sample = simulatedSample(preset, distance, simulatedSpeedMps)

                val result = GeoAlarmEvaluator.evaluate(
                    presets = listOf(simPreset),
                    runtimeStates = simStates,
                    location = sample,
                    now = ZonedDateTime.now()
                )
                simStates.clear()
                simStates.putAll(result.updatedStates)

                val eta = GeoAlarmEvaluator.computeEtaSeconds(distance, minRadius, simulatedSpeedMps)
                val trend = when {
                    previousDistance == null -> ApproachTrend.STATIONARY
                    distance < previousDistance - 10.0 -> ApproachTrend.APPROACHING
                    distance > previousDistance + 10.0 -> ApproachTrend.MOVING_AWAY
                    else -> ApproachTrend.STATIONARY
                }
                previousDistance = distance

                repo.updateLiveState {
                    it.copy(
                        isSimulating = true,
                        simulatedPresetName = presetName,
                        lastLocation = sample,
                        distancesByPresetId = mapOf(preset.id to distance),
                        etaSecondsByPresetId = if (eta != null) mapOf(preset.id to eta) else emptyMap(),
                        trendByPresetId = mapOf(preset.id to trend)
                    )
                }

                for (event in result.triggers) {
                    repo.appendHistory(
                        TriggerHistoryEntry(
                            presetName = event.preset.name.ifBlank { "WayWake" },
                            zoneLabel = event.zone.label,
                            radiusMeters = event.zone.radiusMeters,
                            distanceMeters = event.distanceMeters,
                            alertType = event.zone.alertType,
                            direction = event.preset.triggerDirection,
                            isSimulated = true
                        )
                    )
                    when (event.zone.alertType) {
                        ZoneAlertType.FULL_ALARM -> {
                            val info = ActiveRingingInfo(
                                presetId = event.preset.id,
                                presetName = event.preset.name.ifBlank { "Zielbereich erreicht" },
                                zoneLabel = event.zone.label,
                                radiusMeters = event.zone.radiusMeters,
                                distanceMeters = event.distanceMeters,
                                ringtoneUri = event.preset.ringtoneUri,
                                soundEnabled = event.preset.soundEnabled,
                                vibrateEnabled = event.preset.vibrateEnabled,
                                crescendoEnabled = event.preset.crescendoEnabled,
                                audioRouting = event.preset.audioRouting,
                                isSimulated = true,
                                speakAnnouncement = event.preset.speakAnnouncement,
                                overrideAlarmVolumePercent = repo.settings.value.overrideAlarmVolumePercent,
                                isFallbackTrigger = false
                            )
                            triggerFullWakeAlarm(this@LocationAlarmService, info)
                        }

                        ZoneAlertType.GENTLE_ALERT -> {
                            postGentleNotification(
                                title = "Vorwarnung: ${event.preset.name.ifBlank { "Ziel" }} (Simulation)",
                                text = "${event.zone.label} (${formatDistance(event.zone.radiusMeters)}) • Noch ${formatDistance(event.distanceMeters)}",
                                playSound = event.preset.soundEnabled,
                                vibrate = event.preset.vibrateEnabled
                            )
                        }

                        ZoneAlertType.VIBRATE_ONLY -> {
                            postGentleNotification(
                                title = "Hinweis: ${event.preset.name.ifBlank { "Ziel" }} (Simulation)",
                                text = "${event.zone.label} (${formatDistance(event.zone.radiusMeters)}) • Noch ${formatDistance(event.distanceMeters)}",
                                playSound = false,
                                vibrate = true
                            )
                        }
                    }
                }

                updateTrackingNotification()
                if (step < steps - 1) delay(stepDelayMs)
            }

            repo.updateLiveState {
                it.copy(isSimulating = false, simulatedPresetName = null)
            }
        }
    }

    private fun stopSimulation() {
        simulationJob?.cancel()
        simulationJob = null
        WayWakeApp.from(this).repository.updateLiveState {
            it.copy(isSimulating = false, simulatedPresetName = null)
        }
    }

    /**
     * Simulated ski run on the first matching lift of the selected resort.
     * Uphill (12 s bottom -> top) must trigger the wake alarm at the top
     * station; downhill (10 s past the same top station, fast + sinking
     * altitude) must produce zero false triggers. Evaluation runs against an
     * isolated runtime-state map so real lift states stay untouched.
     */
    private fun startSkiSimulation(uphill: Boolean) {
        stopSkiSimulation()
        val app = WayWakeApp.from(this)
        val skiRepo = app.skiRepository
        val repo = app.repository
        val config = skiRepo.config.value

        val resort = skiRepo.getSelectedResort()
            ?: skiRepo.allResorts().firstOrNull { it.lifts.isNotEmpty() }
        if (resort == null || resort.lifts.isEmpty()) {
            repo.updateLiveState {
                it.copy(skiStatus = it.skiStatus.copy(
                    isSimulating = false,
                    lastSimulationMessage = "Kein Skigebiet mit Liften gefunden – zuerst Gebiet wählen."
                ))
            }
            return
        }
        val lift = resort.lifts.firstOrNull { config.includeChairLifts || it.isEnclosed }
            ?: resort.lifts.first()

        // Always-armed copy: the simulation must work even while ski mode is off.
        val simConfig = config.copy(isEnabled = true)
        val simStates = mutableMapOf<String, SkiLiftRuntimeState>()
        val bottomEle = lift.bottomEleMeters ?: 1000.0
        val topEle = lift.topEleMeters ?: (bottomEle + 400.0)
        val steps = if (uphill) 12 else 10
        val stepDelayMs = 1000L
        val syntheticSamples = mutableListOf<AltitudeSample>()

        repo.updateLiveState {
            it.copy(skiStatus = it.skiStatus.copy(
                isSimulating = true,
                activeResortId = resort.id,
                activeResortName = resort.name,
                lastSimulationMessage = if (uphill) "Bergfahrt-Simulation läuft..." else "Abfahrt-Simulation läuft..."
            ))
        }

        skiSimulationJob = serviceScope.launch {
            var triggerCount = 0
            for (step in 0 until steps) {
                if (!isActive) break
                val fraction = step / (steps - 1).toDouble()
                val nowMs = System.currentTimeMillis()

                val (lat, lon, altitude, speedMps) = if (uphill) {
                    val f = fraction
                    Quad(
                        lift.bottomLat + (lift.topLat - lift.bottomLat) * f,
                        lift.bottomLon + (lift.topLon - lift.bottomLon) * f,
                        bottomEle + (topEle - bottomEle) * f,
                        5f
                    )
                } else {
                    // Downhill: start at the top station, move away downhill fast
                    val f = fraction
                    Quad(
                        lift.topLat + (lift.topLat - lift.bottomLat) * f * 0.3,
                        lift.topLon + (lift.topLon - lift.bottomLon) * f * 0.3,
                        topEle - 150.0 * f,
                        15f
                    )
                }

                val sample = LocationSample(
                    latitude = lat,
                    longitude = lon,
                    accuracyMeters = 5f,
                    speedMps = speedMps,
                    timestampMs = nowMs,
                    altitudeMeters = altitude
                )
                syntheticSamples.add(
                    AltitudeSample(timestampMs = nowMs, altitudeMeters = altitude, isBarometric = false)
                )

                val result = SkiLiftEvaluator.evaluate(
                    resort = resort,
                    config = simConfig,
                    location = sample,
                    altitudeSamples = syntheticSamples.toList(),
                    runtimeStates = simStates,
                    nowEpochMs = nowMs,
                    currentBarometerActive = false
                )
                simStates.clear()
                simStates.putAll(result.updatedStates)

                for (event in result.triggers) {
                    triggerCount++
                    repo.appendHistory(
                        TriggerHistoryEntry(
                            presetName = "Ski-Simulation",
                            zoneLabel = "Bergstation ${event.lift.name}",
                            radiusMeters = simConfig.alertRadiusMeters,
                            distanceMeters = event.distanceToTopMeters,
                            alertType = simConfig.alertType,
                            direction = TriggerDirection.ENTER,
                            isSimulated = true
                        )
                    )
                    dispatchSkiTrigger(
                        event,
                        simConfig,
                        repo.settings.value.overrideAlarmVolumePercent,
                        isSimulated = true
                    )
                }

                repo.updateLiveState {
                    it.copy(skiStatus = result.status.copy(isSimulating = true))
                }
                updateTrackingNotification()

                if (step < steps - 1) delay(stepDelayMs)
            }

            val message = if (uphill) {
                if (triggerCount > 0) {
                    "Bergfahrt-Simulation: $triggerCount Alarm(e) bei »${lift.name}« ausgelöst – Wecken funktioniert."
                } else {
                    "Bergfahrt-Simulation: kein Alarm ausgelöst (Bergstation »${lift.name}« nicht erreicht)."
                }
            } else {
                if (triggerCount == 0) {
                    "Abfahrt-Simulation: 0 Fehlauslösungen an »${lift.name}« – stumm geblieben."
                } else {
                    "Abfahrt-Simulation: FEHLER – $triggerCount Fehlauslösungen an »${lift.name}«!"
                }
            }
            repo.updateLiveState {
                it.copy(skiStatus = it.skiStatus.copy(isSimulating = false, lastSimulationMessage = message))
            }
            updateTrackingNotification()
        }
    }

    private fun stopSkiSimulation() {
        skiSimulationJob?.cancel()
        skiSimulationJob = null
        WayWakeApp.from(this).repository.updateLiveState {
            it.copy(skiStatus = it.skiStatus.copy(isSimulating = false))
        }
    }

    /** Small tuple helper for the simulated positions. */
    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    /**
     * Places a simulated fix exactly [distanceMeters] due north of the preset
     * center, so the evaluator's haversine distance matches the step distance.
     */
    private fun simulatedSample(
        preset: GeoAlarmPreset,
        distanceMeters: Double,
        speedMps: Float
    ): LocationSample {
        val angularRadians = distanceMeters / SIMULATION_EARTH_RADIUS_METERS
        return LocationSample(
            latitude = preset.latitude + Math.toDegrees(angularRadians),
            longitude = preset.longitude,
            accuracyMeters = 5f,
            speedMps = speedMps,
            timestampMs = System.currentTimeMillis()
        )
    }

    private fun startPeriodicTick() {
        tickJob?.cancel()
        tickJob = serviceScope.launch {
            while (isActive) {
                delay(15_000L)
                val repo = WayWakeApp.from(this@LocationAlarmService).repository
                val live = repo.liveState.value
                val lastLoc = live.lastLocation
                val nowMs = System.currentTimeMillis()
                if (lastLoc != null) {
                    val gpsSignalLostSeconds =
                        ((nowMs - lastLoc.timestampMs) / 1000L).coerceAtLeast(0L)
                    val settings = repo.settings.value

                    // Drop presets that are no longer enabled so the warning
                    // flag cannot stay stale after preset changes.
                    alertedSignalLossIds.retainAll(
                        repo.presets.value.filter { it.isEnabled }.mapTo(mutableSetOf()) { it.id }
                    )

                    if (settings.signalLossAlertEnabled) {
                        val alerts = GeoAlarmEvaluator.evaluateSignalLoss(
                            presets = repo.presets.value,
                            lastLocation = lastLoc,
                            etaSecondsByPresetId = live.etaSecondsByPresetId,
                            trendByPresetId = live.trendByPresetId,
                            nowEpochMs = nowMs,
                            alreadyAlertedPresetIds = alertedSignalLossIds
                        )
                        for (alert in alerts) {
                            // Gentle alert + heads-up notification once per outage
                            if (alertedSignalLossIds.add(alert.preset.id)) {
                                postSignalLossNotification(alert.preset, alert.silentSeconds)
                            }
                        }
                    }

                    repo.updateLiveState {
                        it.copy(
                            gpsSignalLostSeconds = gpsSignalLostSeconds,
                            signalLossWarningActive = settings.signalLossAlertEnabled &&
                                alertedSignalLossIds.isNotEmpty()
                        )
                    }

                    // Stationary tick: never trigger on a stale fix
                    evaluateAndDispatch(lastLoc, enforceFreshness = true)
                }
                applyLocationConfig()
                updateTrackingNotification()
            }
        }
    }

    private fun onNewAndroidLocation(location: Location) {
        val sample = LocationSample(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else 100f,
            speedMps = if (location.hasSpeed()) location.speed else 0f,
            timestampMs = if (location.time > 0L) location.time else System.currentTimeMillis(),
            altitudeMeters = if (location.hasAltitude()) location.altitude else null
        )
        // Fresh real GPS fix: any ongoing signal-loss outage is over
        alertedSignalLossIds.clear()
        WayWakeApp.from(this).repository.updateLiveState {
            it.copy(gpsSignalLostSeconds = 0L, signalLossWarningActive = false)
        }
        evaluateAndDispatch(sample)
        evaluateSkiFix(sample)
        applyLocationConfig()
        updateTrackingNotification()
    }

    /**
     * Ski mode evaluation on every fresh GPS fix: feeds the GPS altitude as
     * fallback into the barometric tracker, runs the lift evaluator and
     * dispatches alarms/notifications for top-station triggers.
     */
    private fun evaluateSkiFix(sample: LocationSample) {
        val app = WayWakeApp.from(this)
        val skiRepo = app.skiRepository
        val repo = app.repository
        val config = skiRepo.config.value
        if (!config.isEnabled) return

        val nowMs = System.currentTimeMillis()
        val tracker = altitudeTracker
        if (tracker != null) {
            sample.altitudeMeters?.let { tracker.recordGpsAltitude(it, nowMs) }
        }
        val altitudeSamples = tracker?.getSamples(nowMs) ?: emptyList()

        val result = SkiLiftEvaluator.evaluate(
            resort = skiRepo.getSelectedResort(),
            config = config,
            location = sample,
            altitudeSamples = altitudeSamples,
            runtimeStates = skiRuntimeStates,
            nowEpochMs = nowMs,
            currentBarometerActive = tracker?.hasBarometer == true
        )

        skiRuntimeStates.clear()
        skiRuntimeStates.putAll(result.updatedStates)

        repo.updateLiveState { it.copy(skiStatus = result.status) }

        for (event in result.triggers) {
            repo.appendHistory(
                TriggerHistoryEntry(
                    presetName = "Ski-Modus",
                    zoneLabel = "Bergstation ${event.lift.name}",
                    radiusMeters = config.alertRadiusMeters,
                    distanceMeters = event.distanceToTopMeters,
                    alertType = config.alertType,
                    direction = TriggerDirection.ENTER,
                    isSimulated = false
                )
            )
            dispatchSkiTrigger(event, config, repo.settings.value.overrideAlarmVolumePercent, isSimulated = false)
        }
    }

    /** Fires alarm / gentle notification / vibration for a ski lift trigger. */
    private fun dispatchSkiTrigger(
        event: SkiTriggerEvent,
        config: SkiModeConfig,
        overrideVolume: Int?,
        isSimulated: Boolean
    ) {
        val resortName = WayWakeApp.from(this).skiRepository.getSelectedResort()?.name
        when (config.alertType) {
            ZoneAlertType.FULL_ALARM -> {
                triggerFullWakeAlarm(
                    this,
                    ActiveRingingInfo(
                        presetId = "ski:${event.lift.id}",
                        presetName = "Bergstation ${event.lift.name} erreicht!",
                        zoneLabel = if (resortName != null) "Ski-Modus: $resortName" else "Ski-Modus",
                        radiusMeters = config.alertRadiusMeters,
                        distanceMeters = event.distanceToTopMeters,
                        ringtoneUri = null,
                        soundEnabled = config.soundEnabled,
                        vibrateEnabled = config.vibrateEnabled,
                        crescendoEnabled = config.crescendoEnabled,
                        audioRouting = config.audioRouting,
                        isSimulated = isSimulated,
                        speakAnnouncement = config.speakAnnouncement,
                        overrideAlarmVolumePercent = overrideVolume,
                        isFallbackTrigger = false
                    )
                )
            }

            ZoneAlertType.GENTLE_ALERT -> {
                postGentleNotification(
                    title = "Bergstation ${event.lift.name} erreicht!${if (isSimulated) " (Simulation)" else ""}"
                        .let { if (resortName != null) "$it • $resortName" else it },
                    text = "Noch ${formatDistance(event.distanceToTopMeters)} • ${event.verticalSpeedMps.toInt()} m/s Steig rate",
                    playSound = config.soundEnabled,
                    vibrate = config.vibrateEnabled
                )
            }

            ZoneAlertType.VIBRATE_ONLY -> {
                postGentleNotification(
                    title = "Bergstation ${event.lift.name} erreicht!${if (isSimulated) " (Simulation)" else ""}"
                        .let { if (resortName != null) "$it • $resortName" else it },
                    text = "Noch ${formatDistance(event.distanceToTopMeters)}",
                    playSound = false,
                    vibrate = true
                )
            }
        }
    }

    /**
     * High-priority heads-up notification shown once per GPS signal-loss
     * outage when an enabled ENTER preset is likely reached while no fresh
     * GPS fix arrives.
     */
    private fun postSignalLossNotification(preset: GeoAlarmPreset, silentSeconds: Long) {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, WayWakeApp.CHANNEL_GENTLE_ALERT)
            .setSmallIcon(R.drawable.ic_notification_radar)
            .setContentTitle("GPS-Signal verloren: ${preset.name.ifBlank { "Ziel" }}")
            .setContentText("Kein GPS seit $silentSeconds s – Ziel möglicherweise erreicht!")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        gentleNotificationSeq = (gentleNotificationSeq + 1) % 20
        nm.notify(WayWakeApp.NOTIF_ID_GENTLE_BASE + gentleNotificationSeq, notif)
        AlarmAudioEngine.playGentleAlert(
            this,
            playSound = preset.soundEnabled,
            vibrate = preset.vibrateEnabled
        )
    }

    private fun evaluateAndDispatch(sample: LocationSample, enforceFreshness: Boolean = false) {
        val repo = WayWakeApp.from(this).repository
        val presets = repo.presets.value
        val runtimeStates = repo.runtimeStates.value
        val now = ZonedDateTime.now()

        val result = GeoAlarmEvaluator.evaluate(
            presets = presets,
            runtimeStates = runtimeStates,
            location = sample,
            now = now,
            enforceFreshness = enforceFreshness
        )

        repo.updateRuntimeStates(result.updatedStates)

        // Live ETA + approach trend per preset (trend vs. previous fix, >10 m threshold)
        val previousDistances = repo.liveState.value.distancesByPresetId
        val etaByPresetId = mutableMapOf<String, Long>()
        val trendByPresetId = mutableMapOf<String, ApproachTrend>()
        for (preset in presets) {
            val distance = result.distancesByPresetId[preset.id] ?: continue
            val innermostRadius = preset.zones.minOfOrNull { it.radiusMeters } ?: 0.0
            val eta = GeoAlarmEvaluator.computeEtaSeconds(distance, innermostRadius, sample.speedMps)
            if (eta != null) {
                etaByPresetId[preset.id] = eta
            }
            val previous = previousDistances[preset.id]
            trendByPresetId[preset.id] = if (previous == null) {
                ApproachTrend.STATIONARY
            } else when {
                distance < previous - 10.0 -> ApproachTrend.APPROACHING
                distance > previous + 10.0 -> ApproachTrend.MOVING_AWAY
                else -> ApproachTrend.STATIONARY
            }
        }

        repo.updateLiveState {
            it.copy(
                isServiceRunning = true,
                lastLocation = sample,
                distancesByPresetId = result.distancesByPresetId,
                etaSecondsByPresetId = etaByPresetId,
                trendByPresetId = trendByPresetId
            )
        }

        if (result.presetsToDisable.isNotEmpty()) {
            repo.disablePresets(result.presetsToDisable)
        }

        for (event in result.triggers) {
            repo.appendHistory(
                TriggerHistoryEntry(
                    presetName = event.preset.name.ifBlank { "WayWake" },
                    zoneLabel = event.zone.label,
                    radiusMeters = event.zone.radiusMeters,
                    distanceMeters = event.distanceMeters,
                    alertType = event.zone.alertType,
                    direction = event.preset.triggerDirection,
                    isSimulated = false
                )
            )
            when (event.zone.alertType) {
                ZoneAlertType.FULL_ALARM -> {
                    val info = ActiveRingingInfo(
                        presetId = event.preset.id,
                        presetName = event.preset.name.ifBlank { "Zielbereich erreicht" },
                        zoneLabel = event.zone.label,
                        radiusMeters = event.zone.radiusMeters,
                        distanceMeters = event.distanceMeters,
                        ringtoneUri = event.preset.ringtoneUri,
                        soundEnabled = event.preset.soundEnabled,
                        vibrateEnabled = event.preset.vibrateEnabled,
                        crescendoEnabled = event.preset.crescendoEnabled,
                        audioRouting = event.preset.audioRouting,
                        isSimulated = false,
                        speakAnnouncement = event.preset.speakAnnouncement,
                        overrideAlarmVolumePercent = repo.settings.value.overrideAlarmVolumePercent,
                        isFallbackTrigger = false
                    )
                    triggerFullWakeAlarm(this, info)
                }

                ZoneAlertType.GENTLE_ALERT -> {
                    postGentleNotification(
                        title = "Vorwarnung: ${event.preset.name.ifBlank { "Ziel" }}",
                        text = "${event.zone.label} (${formatDistance(event.zone.radiusMeters)}) • Noch ${formatDistance(event.distanceMeters)}",
                        playSound = event.preset.soundEnabled,
                        vibrate = event.preset.vibrateEnabled
                    )
                }

                ZoneAlertType.VIBRATE_ONLY -> {
                    postGentleNotification(
                        title = "Hinweis: ${event.preset.name.ifBlank { "Ziel" }}",
                        text = "${event.zone.label} (${formatDistance(event.zone.radiusMeters)}) • Noch ${formatDistance(event.distanceMeters)}",
                        playSound = false,
                        vibrate = true
                    )
                }
            }
        }

        if (result.presetsToDisable.isNotEmpty()) {
            AlarmScheduleController.sync(this)
        }
    }

    private fun postGentleNotification(title: String, text: String, playSound: Boolean, vibrate: Boolean) {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, WayWakeApp.CHANNEL_GENTLE_ALERT)
            .setSmallIcon(R.drawable.ic_notification_radar)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        gentleNotificationSeq = (gentleNotificationSeq + 1) % 20
        nm.notify(WayWakeApp.NOTIF_ID_GENTLE_BASE + gentleNotificationSeq, notif)
        AlarmAudioEngine.playGentleAlert(this, playSound = playSound, vibrate = vibrate)
    }

    private fun updateTrackingNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(WayWakeApp.NOTIF_ID_TRACKING, buildTrackingNotification())
    }

    private fun buildTrackingNotification(): Notification {
        val app = WayWakeApp.from(this)
        val repo = app.repository
        val skiRepo = app.skiRepository
        val skiConfig = skiRepo.config.value
        val skiActive = skiConfig.isEnabled
        val skiResortName = skiRepo.getSelectedResort()?.name
        val activePresets = repo.presets.value.filter { it.isEnabled }
        val distances = repo.liveState.value.distancesByPresetId
        val nearest = activePresets.minByOrNull { distances[it.id] ?: Double.MAX_VALUE }
        val nearestDist = nearest?.let { distances[it.id] }

        val liveState = repo.liveState.value
        val etaSeconds = nearest?.let { liveState.etaSecondsByPresetId[it.id] }
        val skiStatus = liveState.skiStatus

        val title = when {
            skiActive -> "WayWake Ski-Modus: ${skiResortName ?: "aktiv"}"
            liveState.isSimulating -> {
                "WayWake Simulation: ${liveState.simulatedPresetName ?: "laufend"}"
            }
            activePresets.size == 1 -> {
                "WayWake aktiv: ${nearest?.name?.ifBlank { "1 Alarm" } ?: "1 Alarm"}"
            }
            else -> {
                "WayWake aktiv (${activePresets.size} Alarme)"
            }
        }
        val text = when {
            skiActive -> buildString {
                if (skiStatus.isSimulating) {
                    append(skiStatus.lastSimulationMessage ?: "Ski-Simulation läuft...")
                } else {
                    append("Ski-Tracking aktiv")
                    skiStatus.currentAltitudeMeters?.let { append(" • ${it.toInt()} m") }
                    append(" • ${skiStatus.motionState.label}")
                    if (skiStatus.nearestLiftName != null && skiStatus.nearestTopDistanceMeters != null) {
                        append(" • ${skiStatus.nearestLiftName}: ${formatDistance(skiStatus.nearestTopDistanceMeters)}")
                    }
                }
            }
            nearest != null && nearestDist != null -> {
                val base = "Nächstes Ziel: ${nearest.name.ifBlank { "Ziel" }} • ${formatDistance(nearestDist)}"
                if (etaSeconds != null) "$base • ETA ${formatEta(etaSeconds)}" else base
            }
            liveState.isSimulating -> "Simulierte Annäherung läuft..."
            else -> "Suche GPS-Signal..."
        }

        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getBroadcast(
            this,
            11,
            Intent(this, AlarmActionReceiver::class.java).apply {
                action = AlarmActionReceiver.ACTION_PAUSE_ALL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, WayWakeApp.CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_notification_radar)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Alle aus", pauseIntent)
            .build()
    }

    override fun onDestroy() {
        tickJob?.cancel()
        simulationJob?.cancel()
        skiSimulationJob?.cancel()
        altitudeTracker?.stop()
        altitudeTracker = null
        stopLocationUpdates()
        serviceScope.cancel()
        WayWakeApp.from(this).repository.updateLiveState {
            it.copy(isServiceRunning = false)
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_OR_REFRESH = "app.waywake.service.START_OR_REFRESH"
        const val ACTION_PAUSE_ALL = "app.waywake.service.PAUSE_ALL"
        const val ACTION_TEST_ALARM = "app.waywake.service.TEST_ALARM"
        const val ACTION_START_SIMULATION = "app.waywake.service.START_SIMULATION"
        const val ACTION_STOP_SIMULATION = "app.waywake.service.STOP_SIMULATION"
        const val ACTION_START_SKI_SIMULATION_UP = "app.waywake.service.START_SKI_SIMULATION_UP"
        const val ACTION_START_SKI_SIMULATION_DOWN = "app.waywake.service.START_SKI_SIMULATION_DOWN"

        private const val SIMULATION_EARTH_RADIUS_METERS = 6_371_000.0

        /** High-accuracy polling interval while ski mode is enabled. */
        private const val SKI_POLL_INTERVAL_MS = 3000L

        /**
         * Fires a test wake alarm directly, without requiring location
         * permission or a saved preset. Falls back to default test values
         * when [preset] is null.
         */
        fun triggerTestAlarmDirect(context: Context, preset: GeoAlarmPreset?) {
            val appContext = context.applicationContext
            val zone = preset?.zones?.minByOrNull { it.radiusMeters }
            val info = ActiveRingingInfo(
                presetId = preset?.id ?: "test",
                presetName = preset?.name?.ifBlank { "Test-Alarm" } ?: "Test-Alarm",
                zoneLabel = zone?.label ?: "Test-Weck-Alarm",
                radiusMeters = zone?.radiusMeters ?: 500.0,
                distanceMeters = 0.0,
                ringtoneUri = preset?.ringtoneUri,
                soundEnabled = preset?.soundEnabled ?: true,
                vibrateEnabled = preset?.vibrateEnabled ?: true,
                crescendoEnabled = preset?.crescendoEnabled ?: true,
                audioRouting = preset?.audioRouting ?: AudioRoutingMode.SPEAKER_AND_HEADPHONES,
                isSimulated = true,
                speakAnnouncement = preset?.speakAnnouncement ?: false,
                overrideAlarmVolumePercent = WayWakeApp.from(appContext).repository.settings.value.overrideAlarmVolumePercent,
                isFallbackTrigger = false
            )
            triggerFullWakeAlarm(appContext, info)
        }

        fun triggerFullWakeAlarm(context: Context, info: ActiveRingingInfo) {
            val appContext = context.applicationContext
            AlarmAudioEngine.startAlarm(appContext, info)

            val fullScreenIntent = Intent(appContext, AlarmRingingActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AlarmScheduleController.EXTRA_PRESET_ID, info.presetId)
                putExtra(AlarmScheduleController.EXTRA_PRESET_NAME, info.presetName)
                putExtra(AlarmScheduleController.EXTRA_ZONE_LABEL, info.zoneLabel)
                putExtra(AlarmScheduleController.EXTRA_RADIUS_METERS, info.radiusMeters)
                putExtra(AlarmScheduleController.EXTRA_DISTANCE_METERS, info.distanceMeters)
                putExtra(AlarmScheduleController.EXTRA_AUDIO_ROUTING, info.audioRouting.name)
                putExtra(AlarmScheduleController.EXTRA_IS_SIMULATED, info.isSimulated)
                putExtra(AlarmScheduleController.EXTRA_SPEAK_ANNOUNCEMENT, info.speakAnnouncement)
                putExtra(AlarmScheduleController.EXTRA_OVERRIDE_VOLUME, info.overrideAlarmVolumePercent ?: 0)
                putExtra(AlarmScheduleController.EXTRA_IS_FALLBACK, info.isFallbackTrigger)
            }

            val fullScreenPendingIntent = PendingIntent.getActivity(
                appContext,
                200,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val stopPendingIntent = PendingIntent.getBroadcast(
                appContext,
                201,
                Intent(appContext, AlarmActionReceiver::class.java).apply {
                    action = AlarmActionReceiver.ACTION_STOP_ALARM
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val snoozeMinutes = WayWakeApp.from(appContext).repository.settings.value.defaultSnoozeMinutes
            val snoozePendingIntent = PendingIntent.getBroadcast(
                appContext,
                202,
                Intent(appContext, AlarmActionReceiver::class.java).apply {
                    action = AlarmActionReceiver.ACTION_SNOOZE_ALARM
                    putExtra(AlarmScheduleController.EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(appContext, WayWakeApp.CHANNEL_WAKE_ALARM)
                .setSmallIcon(R.drawable.ic_notification_radar)
                .setContentTitle("WECK-ALARM: ${info.presetName}")
                .setContentText("${info.zoneLabel} (${formatDistance(info.radiusMeters)}) erreicht!")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setFullScreenIntent(fullScreenPendingIntent, true)
                .setContentIntent(fullScreenPendingIntent)
                .addAction(0, "Stoppen", stopPendingIntent)
                .addAction(0, "Schlummern (+$snoozeMinutes Min)", snoozePendingIntent)
                .build()

            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(WayWakeApp.NOTIF_ID_ALARM, notification)

            // Also attempt direct launch so the wake screen pops up reliably when unlocked
            try {
                appContext.startActivity(fullScreenIntent)
            } catch (_: Exception) {
            }
        }
    }
}
