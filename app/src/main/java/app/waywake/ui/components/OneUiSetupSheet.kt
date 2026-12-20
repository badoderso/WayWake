// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.waywake.ui.theme.GeoColors

private data class SetupAction(
    val label: String,
    val onClick: () -> Unit
)

@Composable
fun OneUiSetupDialog(
    status: PermissionStatus,
    onRequestLocation: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenFullScreenSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val locationComplete = status.fineLocation && status.backgroundLocation
    val alarmComplete = status.notifications && status.fullScreenIntent
    val batteryComplete = status.batteryUnrestricted
    val allComplete = locationComplete && alarmComplete && batteryComplete
    val completedSteps = listOf(locationComplete, alarmComplete, batteryComplete).count { it }

    val nextAction = when {
        !status.fineLocation -> SetupAction("Standort erlauben", onRequestLocation)
        !status.backgroundLocation -> SetupAction("Hintergrund-GPS erlauben", onRequestBackgroundLocation)
        !status.notifications -> SetupAction("Benachrichtigungen erlauben", onRequestNotifications)
        !status.fullScreenIntent -> SetupAction("Sperrbildschirm erlauben", onOpenFullScreenSettings)
        !status.batteryUnrestricted -> SetupAction("Akku-Schutz öffnen", onOpenBatterySettings)
        else -> SetupAction("Fertig", onDismiss)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            shape = RoundedCornerShape(28.dp),
            color = GeoColors.Surface,
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "WayWake einrichten",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = GeoColors.TextPrimary
                        )
                        Text(
                            text = "Drei kurze Schritte für zuverlässige Alarme.",
                            fontSize = 14.sp,
                            color = GeoColors.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (allComplete) GeoColors.MintDim else GeoColors.CyanDim
                    ) {
                        Text(
                            text = "$completedSteps/3",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (allComplete) GeoColors.Mint else GeoColors.Cyan,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }

                Spacer(Modifier.height(22.dp))

                SetupStepRow(
                    number = 1,
                    title = "Standort & Hintergrund-GPS",
                    description = "Damit WayWake deine Haltestelle auch bei gesperrtem Bildschirm erkennt. Bei Hintergrund bitte ‚Immer zulassen‘ wählen.",
                    complete = locationComplete
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                    color = GeoColors.Outline
                )
                SetupStepRow(
                    number = 2,
                    title = "Weck-Alarm & Sperrbildschirm",
                    description = "Damit der Alarm laut klingelt und über dem Sperrbildschirm erscheint.",
                    complete = alarmComplete
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                    color = GeoColors.Outline
                )
                SetupStepRow(
                    number = 3,
                    title = "Samsung / Akku-Schutz",
                    description = "Wähle ‚Nicht eingeschränkt‘, damit One UI / Android den Wecker im Bus nicht pausiert.",
                    complete = batteryComplete
                )

                Spacer(Modifier.height(24.dp))

                Button(
                    onClick = nextAction.onClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GeoColors.Cyan,
                        contentColor = GeoColors.OnPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    Text(
                        text = nextAction.label,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text(
                        text = "Später",
                        color = GeoColors.TextSecondary,
                        fontSize = 14.sp
                    )
                }
                Text(
                    text = "Du kannst die Einrichtung später in den Einstellungen wiederholen.",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                    color = GeoColors.TextMuted,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SetupStepRow(
    number: Int,
    title: String,
    description: String,
    complete: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = CircleShape,
            color = if (complete) GeoColors.MintDim else GeoColors.CyanDim,
            modifier = Modifier.size(34.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (complete) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Erledigt",
                        tint = GeoColors.Mint,
                        modifier = Modifier.size(21.dp)
                    )
                } else {
                    Text(
                        text = number.toString(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = GeoColors.Cyan
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = GeoColors.TextPrimary
            )
            Text(
                text = description,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = GeoColors.TextSecondary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
