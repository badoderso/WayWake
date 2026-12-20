// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.service

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import app.waywake.WayWakeApp
import app.waywake.model.ActiveRingingInfo
import app.waywake.model.AudioRoutingMode
import app.waywake.model.InputSanitizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil

object AlarmAudioEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var mediaPlayer: MediaPlayer? = null
    private var crescendoJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var originalAlarmVolume: Int? = null
    private var tts: TextToSpeech? = null

    private val _activeAlarmState = MutableStateFlow<ActiveRingingInfo?>(null)
    val activeAlarmState: StateFlow<ActiveRingingInfo?> = _activeAlarmState.asStateFlow()

    private val alarmPattern = longArrayOf(0, 650, 250, 650, 250, 900, 600)
    private val gentlePattern = longArrayOf(0, 250, 180, 250, 180, 350)

    private const val UTTERANCE_ID_ANNOUNCEMENT = "waywake_announcement"

    @Synchronized
    fun startAlarm(context: Context, info: ActiveRingingInfo) {
        val appContext = context.applicationContext
        stopInternal(appContext)

        _activeAlarmState.value = info
        WayWakeApp.from(appContext).repository.updateLiveState {
            it.copy(activeRingStatus = info)
        }

        requestAudioFocus(appContext)
        applyVolumeOverride(appContext, info.overrideAlarmVolumePercent)

        if (info.speakAnnouncement) {
            startAnnouncement(appContext, info)
        }

        // Acquire partial wake lock so CPU keeps ringing even with screen off
        try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WayWake:AlarmWakeLock").apply {
                setReferenceCounted(false)
                acquire(10 * 60 * 1000L) // 10 min safety timeout
            }
        } catch (_: Exception) {
        }

        if (info.soundEnabled) {
            startAlarmPlayer(appContext, info)
        }

        if (info.vibrateEnabled) {
            startVibrator(appContext, alarmPattern, repeatIndex = 0, isAlarm = true)
        }
    }

    /**
     * True when wired headphones or a Bluetooth audio output is currently connected.
     */
    private fun hasConnectedHeadphones(context: Context): Boolean {
        return try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.any { device ->
                when (device.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> true
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER ->
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    else -> false
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun requestAudioFocus(context: Context) {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
            audioManager.requestAudioFocus(request)
            audioFocusRequest = request
        } catch (_: Exception) {
        }
    }

    private fun abandonAudioFocus(context: Context) {
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        } catch (_: Exception) {
        }
    }

    /**
     * Temporarily raises/lowers the STREAM_ALARM volume to [percent] of max.
     * The original volume is saved first and restored in [stopInternal].
     */
    private fun applyVolumeOverride(context: Context, percent: Int?) {
        if (percent == null) return
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (maxVol <= 0) return
            originalAlarmVolume = runCatching {
                audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
            }.getOrNull()
            val target = ceil(maxVol * percent / 100f).toInt().coerceIn(1, maxVol)
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
        } catch (_: Exception) {
        }
    }

    private fun restoreOriginalVolume(context: Context) {
        val original = originalAlarmVolume ?: return
        originalAlarmVolume = null
        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, original, 0)
        } catch (_: Exception) {
        }
    }

    /**
     * Speaks "Achtung! Du erreichst gleich <preset>." once the TTS engine
     * is ready. Audio usage mirrors the alarm routing (USAGE_ALARM, or
     * USAGE_MEDIA when headphones-only routing is active and connected).
     */
    private fun startAnnouncement(context: Context, info: ActiveRingingInfo) {
        try {
            stopTts()
            val discreteHeadphones = info.audioRouting == AudioRoutingMode.HEADPHONES_ONLY_IF_CONNECTED &&
                hasConnectedHeadphones(context)
            val usage = if (discreteHeadphones) {
                AudioAttributes.USAGE_MEDIA
            } else {
                AudioAttributes.USAGE_ALARM
            }
            val attrs = AudioAttributes.Builder()
                .setUsage(usage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            tts = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.apply {
                        setLanguage(Locale.GERMAN)
                        setAudioAttributes(attrs)
                        speak(
                            "Achtung! Du erreichst gleich ${info.presetName}.",
                            TextToSpeech.QUEUE_FLUSH,
                            null,
                            UTTERANCE_ID_ANNOUNCEMENT
                        )
                    }
                }
            }
        } catch (_: Exception) {
            tts = null
        }
    }

    private fun stopTts() {
        tts?.let { engine ->
            try {
                engine.stop()
            } catch (_: Exception) {
            }
            try {
                engine.shutdown()
            } catch (_: Exception) {
            }
        }
        tts = null
    }

    private fun startAlarmPlayer(context: Context, info: ActiveRingingInfo) {
        val candidates = listOfNotNull(
            info.ringtoneUri
                ?.takeIf { it.isNotBlank() && InputSanitizer.isAllowedRingtoneUri(it) }
                ?.let { runCatching { Uri.parse(it) }.getOrNull() },
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        )

        // Discrete routing only when headphones are actually connected;
        // otherwise always fall back to USAGE_ALARM so the user never oversleeps.
        val discreteHeadphones = info.audioRouting == AudioRoutingMode.HEADPHONES_ONLY_IF_CONNECTED &&
            hasConnectedHeadphones(context)
        val usage = if (discreteHeadphones) {
            AudioAttributes.USAGE_MEDIA
        } else {
            AudioAttributes.USAGE_ALARM
        }

        val attrs = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        for (uri in candidates) {
            try {
                val player = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(context, uri)
                    isLooping = true
                    prepare()
                    val startVol = if (info.crescendoEnabled) 0.15f else 1.0f
                    setVolume(startVol, startVol)
                    start()
                }
                mediaPlayer = player

                if (info.crescendoEnabled) {
                    crescendoJob = scope.launch {
                        val steps = 24
                        val stepDelayMs = 500L // 12s ramp
                        for (i in 1..steps) {
                            if (!isActive) break
                            delay(stepDelayMs)
                            val vol = (0.15f + (0.85f * i / steps)).coerceAtMost(1.0f)
                            try {
                                synchronized(this@AlarmAudioEngine) {
                                    mediaPlayer?.setVolume(vol, vol)
                                }
                            } catch (_: Exception) {
                                break
                            }
                        }
                    }
                }
                return
            } catch (_: Exception) {
                // Try next fallback URI
            }
        }
    }

    fun playGentleAlert(context: Context, playSound: Boolean, vibrate: Boolean) {
        val appContext = context.applicationContext
        if (vibrate) {
            startVibrator(appContext, gentlePattern, repeatIndex = -1, isAlarm = false)
        }
        if (playSound) {
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val ringtone = RingtoneManager.getRingtone(appContext, uri)
                ringtone?.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                ringtone?.play()
            } catch (_: Exception) {
            }
        }
    }

    private fun startVibrator(context: Context, pattern: LongArray, repeatIndex: Int, isAlarm: Boolean) {
        try {
            val vibrator = getVibrator(context) ?: return
            if (!vibrator.hasVibrator()) return
            val effect = VibrationEffect.createWaveform(pattern, repeatIndex)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val usage = if (isAlarm) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION
                val attrs = VibrationAttributes.Builder().setUsage(usage).build()
                vibrator.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(if (isAlarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, audioAttrs)
            }
        } catch (_: Exception) {
        }
    }

    private fun getVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    @Synchronized
    fun stopAlarm(context: Context) {
        val appContext = context.applicationContext
        stopInternal(appContext)
        _activeAlarmState.value = null
        WayWakeApp.from(appContext).repository.updateLiveState {
            it.copy(activeRingStatus = null)
        }
        try {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(WayWakeApp.NOTIF_ID_ALARM)
        } catch (_: Exception) {
        }
    }

    private fun stopInternal(context: Context) {
        crescendoJob?.cancel()
        crescendoJob = null

        stopTts()
        restoreOriginalVolume(context)

        abandonAudioFocus(context)

        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (_: Exception) {
            }
            try {
                player.release()
            } catch (_: Exception) {
            }
        }
        mediaPlayer = null

        try {
            getVibrator(context)?.cancel()
        } catch (_: Exception) {
        }

        wakeLock?.let { wl ->
            try {
                if (wl.isHeld) wl.release()
            } catch (_: Exception) {
            }
        }
        wakeLock = null
    }
}
