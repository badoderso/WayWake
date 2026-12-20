// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.engine

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import app.waywake.WayWakeApp
import app.waywake.model.ActiveRingingInfo
import app.waywake.model.GeoAlarmPreset
import app.waywake.receiver.ScheduledWakeReceiver
import app.waywake.service.LocationAlarmService
import java.time.ZonedDateTime

object AlarmScheduleController {

    const val ACTION_SCHEDULED_WAKE = "app.waywake.ACTION_SCHEDULED_WAKE"
    const val ACTION_SNOOZE_FIRE = "app.waywake.ACTION_SNOOZE_FIRE"
    const val ACTION_FALLBACK_TIMER_FIRE = "app.waywake.ACTION_FALLBACK_TIMER_FIRE"
    const val ACTION_WIDGET_REFRESH = "app.waywake.WIDGET_REFRESH"

    const val EXTRA_PRESET_ID = "extra_preset_id"
    const val EXTRA_PRESET_NAME = "extra_preset_name"
    const val EXTRA_ZONE_LABEL = "extra_zone_label"
    const val EXTRA_RADIUS_METERS = "extra_radius_meters"
    const val EXTRA_DISTANCE_METERS = "extra_distance_meters"
    const val EXTRA_RINGTONE_URI = "extra_ringtone_uri"
    const val EXTRA_SOUND_ENABLED = "extra_sound_enabled"
    const val EXTRA_VIBRATE_ENABLED = "extra_vibrate_enabled"
    const val EXTRA_CRESCENDO_ENABLED = "extra_crescendo_enabled"
    const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
    const val EXTRA_AUDIO_ROUTING = "extra_audio_routing"
    const val EXTRA_IS_SIMULATED = "extra_is_simulated"
    const val EXTRA_SPEAK_ANNOUNCEMENT = "extra_speak_announcement"
    const val EXTRA_OVERRIDE_VOLUME = "extra_override_volume"
    const val EXTRA_IS_FALLBACK = "extra_is_fallback"

    private const val REQ_SCHEDULED_WAKE = 3001
    private const val REQ_SNOOZE_FIRE = 3002
    private const val REQ_FALLBACK_WAKE = 3003

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun sync(context: Context) {
        val appContext = context.applicationContext
        val repo = WayWakeApp.from(appContext).repository
        val presets = repo.presets.value
        val settings = repo.settings.value
        val live = repo.liveState.value
        val now = ZonedDateTime.now()

        val plan = GeoAlarmEvaluator.computePollingPlan(
            presets = presets,
            location = live.lastLocation,
            now = now,
            powerMode = settings.gpsPowerMode
        )

        // Ski mode needs continuous high-accuracy tracking even when no
        // geo preset is currently armed.
        val skiActive = WayWakeApp.from(appContext).skiRepository.config.value.isEnabled
        val shouldTrackNow = plan.shouldTrackNow || skiActive

        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelScheduledWake(appContext, alarmManager)
        cancelFallbackTimer(appContext, alarmManager)
        scheduleFallbackTimer(appContext, alarmManager, presets)

        if (plan.nextWakeupEpochMs != null) {
            scheduleExactOrInexact(
                alarmManager = alarmManager,
                triggerAtMs = plan.nextWakeupEpochMs,
                pendingIntent = buildScheduledWakePendingIntent(appContext)
            )
        }

        if (shouldTrackNow) {
            if (!hasLocationPermission(appContext)) {
                repo.updateLiveState {
                    it.copy(
                        isServiceRunning = false,
                        missingPermissionWarning = true,
                        waitingForScheduledWindow = false,
                        nextScheduledEpochMs = plan.nextWakeupEpochMs
                    )
                }
                sendWidgetRefreshBroadcast(appContext)
                return
            }

            repo.updateLiveState {
                it.copy(
                    missingPermissionWarning = false,
                    waitingForScheduledWindow = false,
                    nextScheduledEpochMs = plan.nextWakeupEpochMs
                )
            }

            val intent = Intent(appContext, LocationAlarmService::class.java).apply {
                action = LocationAlarmService.ACTION_START_OR_REFRESH
            }
            try {
                ContextCompat.startForegroundService(appContext, intent)
            } catch (_: Exception) {
                repo.updateLiveState { it.copy(isServiceRunning = false) }
            }
        } else {
            try {
                appContext.stopService(Intent(appContext, LocationAlarmService::class.java))
            } catch (_: Exception) {
            }
            repo.updateLiveState {
                it.copy(
                    isServiceRunning = false,
                    waitingForScheduledWindow = plan.nextWakeupEpochMs != null,
                    nextScheduledEpochMs = plan.nextWakeupEpochMs,
                    missingPermissionWarning = false
                )
            }
        }

        sendWidgetRefreshBroadcast(appContext)
    }

    fun scheduleSnooze(context: Context, info: ActiveRingingInfo, minutes: Int) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(appContext, ScheduledWakeReceiver::class.java).apply {
            action = ACTION_SNOOZE_FIRE
            putExtra(EXTRA_PRESET_ID, info.presetId)
            putExtra(EXTRA_PRESET_NAME, info.presetName)
            putExtra(EXTRA_ZONE_LABEL, "Schlummer-Alarm (${info.zoneLabel})")
            putExtra(EXTRA_RADIUS_METERS, info.radiusMeters)
            putExtra(EXTRA_DISTANCE_METERS, info.distanceMeters)
            putExtra(EXTRA_RINGTONE_URI, info.ringtoneUri)
            putExtra(EXTRA_SOUND_ENABLED, info.soundEnabled)
            putExtra(EXTRA_VIBRATE_ENABLED, info.vibrateEnabled)
            putExtra(EXTRA_CRESCENDO_ENABLED, info.crescendoEnabled)
            putExtra(EXTRA_AUDIO_ROUTING, info.audioRouting.name)
            putExtra(EXTRA_IS_SIMULATED, info.isSimulated)
            putExtra(EXTRA_SPEAK_ANNOUNCEMENT, info.speakAnnouncement)
            putExtra(EXTRA_OVERRIDE_VOLUME, info.overrideAlarmVolumePercent ?: 0)
            putExtra(EXTRA_IS_FALLBACK, info.isFallbackTrigger)
        }
        val pi = PendingIntent.getBroadcast(
            appContext,
            REQ_SNOOZE_FIRE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerMs = System.currentTimeMillis() + (minutes.coerceAtLeast(1) * 60_000L)
        scheduleExactOrInexact(alarmManager, triggerMs, pi)
    }

    private fun scheduleExactOrInexact(
        alarmManager: AlarmManager,
        triggerAtMs: Long,
        pendingIntent: PendingIntent
    ) {
        try {
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMs,
                    pendingIntent
                )
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMs,
                pendingIntent
            )
        }
    }

    private fun cancelScheduledWake(context: Context, alarmManager: AlarmManager) {
        alarmManager.cancel(buildScheduledWakePendingIntent(context))
    }

    /**
     * Schedules the exact fallback (safety) timer for the earliest enabled
     * preset that has both fallbackTimerMinutes and armedAtEpochMs set.
     * Fires ACTION_FALLBACK_TIMER_FIRE at armedAt + fallbackTimerMinutes.
     */
    private fun scheduleFallbackTimer(
        context: Context,
        alarmManager: AlarmManager,
        presets: List<GeoAlarmPreset>
    ) {
        val nowMs = System.currentTimeMillis()
        val upcoming = presets
            .filter { it.isEnabled }
            .mapNotNull { preset ->
                val armedAt = preset.armedAtEpochMs ?: return@mapNotNull null
                val minutes = preset.fallbackTimerMinutes ?: return@mapNotNull null
                val triggerAtMs = armedAt + minutes * 60_000L
                if (triggerAtMs > nowMs + 5_000L) triggerAtMs to preset else null
            }
            .minByOrNull { it.first }
        if (upcoming == null) return

        val intent = Intent(context, ScheduledWakeReceiver::class.java).apply {
            action = ACTION_FALLBACK_TIMER_FIRE
            putExtra(EXTRA_PRESET_ID, upcoming.second.id)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_FALLBACK_WAKE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleExactOrInexact(alarmManager, upcoming.first, pi)
    }

    private fun cancelFallbackTimer(context: Context, alarmManager: AlarmManager) {
        val intent = Intent(context, ScheduledWakeReceiver::class.java).apply {
            action = ACTION_FALLBACK_TIMER_FIRE
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_FALLBACK_WAKE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pi)
    }

    private fun sendWidgetRefreshBroadcast(context: Context) {
        try {
            context.sendBroadcast(
                Intent(ACTION_WIDGET_REFRESH).setPackage(context.packageName)
            )
        } catch (_: Exception) {
        }
    }

    private fun buildScheduledWakePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ScheduledWakeReceiver::class.java).apply {
            action = ACTION_SCHEDULED_WAKE
        }
        return PendingIntent.getBroadcast(
            context,
            REQ_SCHEDULED_WAKE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
