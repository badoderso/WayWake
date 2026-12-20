// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.ui

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.waywake.WayWakeApp
import app.waywake.engine.AlarmScheduleController
import app.waywake.model.ActiveRingingInfo
import app.waywake.model.AudioRoutingMode
import app.waywake.model.formatDistance
import app.waywake.service.AlarmAudioEngine
import app.waywake.ui.theme.GeoColors
import app.waywake.ui.theme.WayWakeTheme
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

class AlarmRingingActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableLockscreenWake()

        val fallbackName = intent.getStringExtra(AlarmScheduleController.EXTRA_PRESET_NAME) ?: "Ziel erreicht"
        val fallbackZone = intent.getStringExtra(AlarmScheduleController.EXTRA_ZONE_LABEL) ?: "Weck-Alarm"
        val fallbackRadius = intent.getDoubleExtra(AlarmScheduleController.EXTRA_RADIUS_METERS, 500.0)
        val fallbackDist = intent.getDoubleExtra(AlarmScheduleController.EXTRA_DISTANCE_METERS, 0.0)
        val fallbackSimulated = intent.getBooleanExtra(AlarmScheduleController.EXTRA_IS_SIMULATED, false)
        val fallbackIsFallback = intent.getBooleanExtra(AlarmScheduleController.EXTRA_IS_FALLBACK, false)

        setContent {
            WayWakeTheme {
                BackHandler(enabled = true) { /* Alarm screen: back is locked */ }

                val active by AlarmAudioEngine.activeAlarmState.collectAsState()
                val isSimulated = active?.isSimulated ?: fallbackSimulated
                val isFallbackTrigger = active?.isFallbackTrigger ?: fallbackIsFallback

                AlarmRingingScreen(
                    presetName = active?.presetName ?: fallbackName,
                    zoneLabel = active?.zoneLabel ?: fallbackZone,
                    radiusMeters = active?.radiusMeters ?: fallbackRadius,
                    distanceMeters = active?.distanceMeters ?: fallbackDist,
                    isSimulated = isSimulated,
                    isFallbackTrigger = isFallbackTrigger,
                    onStop = {
                        AlarmAudioEngine.stopAlarm(this)
                        finish()
                    },
                    onSnooze = { minutes -> performSnooze(minutes) }
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val settings = WayWakeApp.from(this).repository.settings.value
        val isVolumeKey = keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (settings.volumeButtonSnooze && isVolumeKey) {
            // Ignore auto-repeat so holding the key schedules only one snooze.
            if ((event?.repeatCount ?: 0) == 0) {
                performSnooze(settings.defaultSnoozeMinutes)
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val settings = WayWakeApp.from(this).repository.settings.value
        val isVolumeKey = keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (settings.volumeButtonSnooze && isVolumeKey) {
            // Consume the key-up as well so no system volume dialog appears.
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun performSnooze(minutes: Int) {
        val info = AlarmAudioEngine.activeAlarmState.value ?: ActiveRingingInfo(
            presetId = intent.getStringExtra(AlarmScheduleController.EXTRA_PRESET_ID) ?: "snooze",
            presetName = intent.getStringExtra(AlarmScheduleController.EXTRA_PRESET_NAME) ?: "Ziel erreicht",
            zoneLabel = intent.getStringExtra(AlarmScheduleController.EXTRA_ZONE_LABEL) ?: "Weck-Alarm",
            radiusMeters = intent.getDoubleExtra(AlarmScheduleController.EXTRA_RADIUS_METERS, 500.0),
            distanceMeters = intent.getDoubleExtra(AlarmScheduleController.EXTRA_DISTANCE_METERS, 0.0),
            ringtoneUri = null,
            soundEnabled = true,
            vibrateEnabled = true,
            crescendoEnabled = true,
            audioRouting = parseAudioRouting(
                intent.getStringExtra(AlarmScheduleController.EXTRA_AUDIO_ROUTING)
            ),
            isSimulated = intent.getBooleanExtra(AlarmScheduleController.EXTRA_IS_SIMULATED, false),
            speakAnnouncement = intent.getBooleanExtra(AlarmScheduleController.EXTRA_SPEAK_ANNOUNCEMENT, false),
            overrideAlarmVolumePercent = intent
                .getIntExtra(AlarmScheduleController.EXTRA_OVERRIDE_VOLUME, 0)
                .takeIf { it > 0 },
            isFallbackTrigger = intent.getBooleanExtra(AlarmScheduleController.EXTRA_IS_FALLBACK, false)
        )
        AlarmAudioEngine.stopAlarm(this)
        AlarmScheduleController.scheduleSnooze(this, info, minutes)
        finish()
    }

    private fun parseAudioRouting(raw: String?): AudioRoutingMode {
        if (raw.isNullOrBlank()) return AudioRoutingMode.SPEAKER_AND_HEADPHONES
        return AudioRoutingMode.entries.firstOrNull { it.name == raw }
            ?: AudioRoutingMode.SPEAKER_AND_HEADPHONES
    }

    private fun enableLockscreenWake() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            km.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

@Composable
private fun AlarmRingingScreen(
    presetName: String,
    zoneLabel: String,
    radiusMeters: Double,
    distanceMeters: Double,
    isSimulated: Boolean,
    isFallbackTrigger: Boolean,
    onStop: () -> Unit,
    onSnooze: (Int) -> Unit
) {
    val transition = rememberInfiniteTransition(label = "ring_pulse")
    val pulse1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Restart),
        label = "p1"
    )
    val pulse2 by transition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Restart),
        label = "p2"
    )

    val timeText = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))

    // GeoColors.* are @Composable getters. Capture them HERE, before the
    // Canvas/draw lambdas below, so zero @Composable calls happen inside
    // non-composable draw scopes.
    val coral = GeoColors.Coral
    val amber = GeoColors.Amber
    val cyan = GeoColors.Cyan
    val mint = GeoColors.Mint
    val bg = GeoColors.Background
    val textPrimary = GeoColors.TextPrimary
    val textSecondary = GeoColors.TextSecondary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        lerp(bg, coral, 0.16f),
                        bg,
                        lerp(bg, cyan, 0.10f)
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = timeText,
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ZIELBEREICH ERREICHT",
                        fontSize = 13.sp,
                        letterSpacing = 2.sp,
                        fontWeight = FontWeight.Bold,
                        color = coral
                    )
                    if (isSimulated) {
                        SimulationBadge()
                    }
                    if (isFallbackTrigger) {
                        SafetyTimerBadge()
                    }
                }
            }

            Box(
                modifier = Modifier.size(220.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val maxR = size.minDimension / 2f
                    drawCircle(
                        color = coral.copy(alpha = (1f - pulse1) * 0.6f),
                        radius = maxR * pulse1,
                        style = Stroke(width = 6f)
                    )
                    drawCircle(
                        color = amber.copy(alpha = (1f - pulse2) * 0.45f),
                        radius = maxR * pulse2 * 0.85f,
                        style = Stroke(width = 4f)
                    )
                    drawCircle(
                        color = coral.copy(alpha = 0.22f),
                        radius = maxR * 0.42f
                    )
                }
                Icon(
                    imageVector = Icons.Default.NotificationsActive,
                    contentDescription = null,
                    tint = coral,
                    modifier = Modifier.size(56.dp)
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = presetName,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = textPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "$zoneLabel • Radius ${formatDistance(radiusMeters)}",
                    fontSize = 15.sp,
                    color = textSecondary,
                    textAlign = TextAlign.Center
                )
                if (distanceMeters > 0.0) {
                    Text(
                        text = "Aktuelle Entfernung: ${formatDistance(distanceMeters)}",
                        fontSize = 14.sp,
                        color = cyan,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SlideToStopButton(onStop = onStop)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSnooze(1) },
                        shape = RoundedCornerShape(percent = 50),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) {
                        Icon(Icons.Default.Snooze, null, tint = mint, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("+1 Min", color = mint, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onSnooze(2) },
                        shape = RoundedCornerShape(percent = 50),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) {
                        Icon(Icons.Default.Snooze, null, tint = amber, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("+2 Min", color = amber, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { onSnooze(5) },
                        shape = RoundedCornerShape(percent = 50),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.weight(1f).height(50.dp)
                    ) {
                        Icon(Icons.Default.Snooze, null, tint = cyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("+5 Min", color = cyan, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SimulationBadge() {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(GeoColors.AmberDim)
            .border(1.dp, GeoColors.Amber.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = "Simulation",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            color = GeoColors.Amber
        )
    }
}

@Composable
private fun SafetyTimerBadge() {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(GeoColors.AmberDim)
            .border(1.dp, GeoColors.Amber.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = "Sicherheits-Timer",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            color = GeoColors.Amber
        )
    }
}

@Composable
private fun SlideToStopButton(onStop: () -> Unit) {
    // Captured before offset/pointerInput/draw lambdas (GeoColors = @Composable getters)
    val coral = GeoColors.Coral
    val surfaceElevated = GeoColors.SurfaceElevated
    val textSecondary = GeoColors.TextSecondary
    val onPrimary = GeoColors.OnPrimary

    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val thumbSizeDp = 52.dp
    val thumbSizePx = with(density) { thumbSizeDp.toPx() }

    val triggerThreshold = 0.78f
    val progress = if (trackWidthPx > 0f) {
        (dragOffsetPx / (trackWidthPx - thumbSizePx)).coerceIn(0f, 1f)
    } else {
        0f
    }
    val triggered = progress >= triggerThreshold

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(surfaceElevated)
            .border(1.dp, coral.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
            .pointerInput(trackWidthPx) {
                detectHorizontalDragGestures(
                    onDragStart = { dragOffsetPx = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val maxOffset = (trackWidthPx - thumbSizePx).coerceAtLeast(0f)
                        dragOffsetPx = (dragOffsetPx + dragAmount).coerceIn(0f, maxOffset)
                    },
                    onDragEnd = {
                        val maxOffset = (trackWidthPx - thumbSizePx).coerceAtLeast(0f)
                        if (maxOffset > 0f && dragOffsetPx / maxOffset >= triggerThreshold) {
                            onStop()
                        }
                        dragOffsetPx = 0f
                    },
                    onDragCancel = { dragOffsetPx = 0f }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // Fill background that grows with drag progress
        if (progress > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .height(64.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                coral.copy(alpha = 0.15f),
                                coral.copy(alpha = 0.45f)
                            )
                        )
                    )
            )
        }

        // Hint text (fades as user drags)
        if (progress < 0.5f) {
            Text(
                text = "ZUM STOPPEN SCHIEBEN →",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp,
                color = textSecondary.copy(alpha = 1f - progress * 2f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = thumbSizeDp + 16.dp)
                    .align(Alignment.CenterStart)
            )
        }

        // Draggable thumb
        Box(
            modifier = Modifier
                .offset { IntOffset(dragOffsetPx.roundToInt(), 0) }
                .padding(4.dp)
                .size(thumbSizeDp)
                .clip(CircleShape)
                .background(
                    if (triggered) coral else coral.copy(alpha = 0.85f)
                )
                .border(2.dp, onPrimary.copy(alpha = 0.3f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = onPrimary,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}
