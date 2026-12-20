// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.waywake.WayWakeApp
import app.waywake.engine.AlarmScheduleController
import app.waywake.model.ActiveRingingInfo
import app.waywake.model.AudioRoutingMode
import app.waywake.service.AlarmAudioEngine
import app.waywake.service.LocationAlarmService

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> AlarmScheduleController.sync(context)
            else -> return
        }
    }
}

class ScheduledWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AlarmScheduleController.ACTION_SNOOZE_FIRE -> {
                val info = ActiveRingingInfo(
                    presetId = intent.getStringExtra(AlarmScheduleController.EXTRA_PRESET_ID) ?: "snooze",
                    presetName = intent.getStringExtra(AlarmScheduleController.EXTRA_PRESET_NAME) ?: "WayWake",
                    zoneLabel = intent.getStringExtra(AlarmScheduleController.EXTRA_ZONE_LABEL) ?: "Schlummer-Alarm",
                    radiusMeters = intent.getDoubleExtra(AlarmScheduleController.EXTRA_RADIUS_METERS, 500.0),
                    distanceMeters = intent.getDoubleExtra(AlarmScheduleController.EXTRA_DISTANCE_METERS, 0.0),
                    ringtoneUri = intent.getStringExtra(AlarmScheduleController.EXTRA_RINGTONE_URI),
                    soundEnabled = intent.getBooleanExtra(AlarmScheduleController.EXTRA_SOUND_ENABLED, true),
                    vibrateEnabled = intent.getBooleanExtra(AlarmScheduleController.EXTRA_VIBRATE_ENABLED, true),
                    crescendoEnabled = intent.getBooleanExtra(AlarmScheduleController.EXTRA_CRESCENDO_ENABLED, true),
                    audioRouting = intent.getStringExtra(AlarmScheduleController.EXTRA_AUDIO_ROUTING)
                        ?.let { name -> runCatching { AudioRoutingMode.valueOf(name) }.getOrNull() }
                        ?: AudioRoutingMode.SPEAKER_AND_HEADPHONES,
                    isSimulated = intent.getBooleanExtra(AlarmScheduleController.EXTRA_IS_SIMULATED, false),
                    speakAnnouncement = intent.getBooleanExtra(AlarmScheduleController.EXTRA_SPEAK_ANNOUNCEMENT, false),
                    overrideAlarmVolumePercent = intent
                        .getIntExtra(AlarmScheduleController.EXTRA_OVERRIDE_VOLUME, 0)
                        .takeIf { it > 0 },
                    isFallbackTrigger = intent.getBooleanExtra(AlarmScheduleController.EXTRA_IS_FALLBACK, false)
                )
                LocationAlarmService.triggerFullWakeAlarm(context, info)
            }

            AlarmScheduleController.ACTION_FALLBACK_TIMER_FIRE -> {
                val repo = WayWakeApp.from(context).repository
                val presetId = intent.getStringExtra(AlarmScheduleController.EXTRA_PRESET_ID)
                val preset = presetId?.let { repo.getPresetById(it) }
                if (preset != null && preset.isEnabled) {
                    val zone = preset.zones.minByOrNull { it.radiusMeters }
                    val minutes = preset.fallbackTimerMinutes ?: 0
                    val info = ActiveRingingInfo(
                        presetId = preset.id,
                        presetName = preset.name.ifBlank { "WayWake" },
                        zoneLabel = "Sicherheits-Timer ($minutes Min)",
                        radiusMeters = zone?.radiusMeters ?: 500.0,
                        distanceMeters = 0.0,
                        ringtoneUri = preset.ringtoneUri,
                        soundEnabled = preset.soundEnabled,
                        vibrateEnabled = preset.vibrateEnabled,
                        crescendoEnabled = preset.crescendoEnabled,
                        audioRouting = preset.audioRouting,
                        isSimulated = false,
                        speakAnnouncement = preset.speakAnnouncement,
                        overrideAlarmVolumePercent = repo.settings.value.overrideAlarmVolumePercent,
                        isFallbackTrigger = true
                    )
                    LocationAlarmService.triggerFullWakeAlarm(context, info)
                }
            }

            else -> AlarmScheduleController.sync(context)
        }
    }
}

class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_STOP_ALARM -> {
                AlarmAudioEngine.stopAlarm(context)
            }

            ACTION_SNOOZE_ALARM -> {
                val active = AlarmAudioEngine.activeAlarmState.value
                val minutes = intent.getIntExtra(
                    AlarmScheduleController.EXTRA_SNOOZE_MINUTES,
                    WayWakeApp.from(context).repository.settings.value.defaultSnoozeMinutes
                )
                AlarmAudioEngine.stopAlarm(context)
                if (active != null) {
                    AlarmScheduleController.scheduleSnooze(context, active, minutes)
                }
            }

            ACTION_PAUSE_ALL -> {
                val app = WayWakeApp.from(context)
                app.repository.disableAllPresets()
                app.skiRepository.updateConfig { it.copy(isEnabled = false) }
                AlarmScheduleController.sync(context)
            }
        }
    }

    companion object {
        const val ACTION_STOP_ALARM = "app.waywake.receiver.STOP_ALARM"
        const val ACTION_SNOOZE_ALARM = "app.waywake.receiver.SNOOZE_ALARM"
        const val ACTION_PAUSE_ALL = "app.waywake.receiver.PAUSE_ALL"
    }
}
