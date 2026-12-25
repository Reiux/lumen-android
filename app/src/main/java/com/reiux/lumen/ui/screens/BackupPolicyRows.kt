package com.reiux.lumen.ui.screens

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.ui.components.ExpressiveButton
import com.reiux.lumen.ui.components.ExpressiveIconButton
import com.reiux.lumen.ui.components.ExpressiveTextButton
import com.reiux.lumen.ui.components.GroupPosition
import com.reiux.lumen.ui.components.PredictiveAlertDialog
import com.reiux.lumen.ui.components.groupedCardShape
import com.reiux.lumen.util.BackupPolicyEvaluator
import kotlin.math.roundToInt

@Immutable
data class BackupPolicyUiState(
    val skipMeteredNetworks: Boolean = false,
    val minBatteryPercent: Int = 0,
    val quietHoursEnabled: Boolean = false,
    val quietHoursStartMinute: Int = 23 * 60,
    val quietHoursEndMinute: Int = 6 * 60
)

enum class QualityHighlightTarget {
    BOTH,
    STORAGE_SAVER,
    USE_QUOTA
}

@Immutable
data class QualityHighlightRequest(
    val target: QualityHighlightTarget,
    val nonce: Long = System.nanoTime()
)

internal fun resolveQualityHighlightTarget(
    storageSaverQuality: Boolean,
    useQuota: Boolean
): QualityHighlightTarget = when {
    useQuota -> QualityHighlightTarget.USE_QUOTA
    storageSaverQuality -> QualityHighlightTarget.STORAGE_SAVER
    else -> QualityHighlightTarget.BOTH
}

@Immutable
data class BackupPolicyCallbacks(
    val onUpdateSkipMeteredNetworks: (Boolean) -> Unit = {},
    val onUpdateMinBatteryPercent: (Int) -> Unit = {},
    val onUpdateQuietHours: (Boolean, Int, Int) -> Unit = { _, _, _ -> },
    val onUpdateHardenedMode: (Boolean) -> Unit = {},
    val onOpenFreeUpSpace: () -> Unit = {},
    val onExportConfig: () -> Unit = {},
    val onImportConfig: () -> Unit = {},
    val onOpenYearInLumen: () -> Unit = {},
    val onOpenTripAlbum: () -> Unit = {},
    val onOpenQualitySettings: (QualityHighlightTarget) -> Unit = {},
    val pendingQualityHighlight: QualityHighlightRequest? = null,
    val onConsumeQualityHighlight: () -> Unit = {},
    val isMockMode: Boolean = false
)

val LocalBackupPolicyCallbacks = staticCompositionLocalOf { BackupPolicyCallbacks() }

@Composable
internal fun BackupPolicyExtraRows(
    policy: BackupPolicyUiState,
    modifier: Modifier = Modifier,
    callbacks: BackupPolicyCallbacks = LocalBackupPolicyCallbacks.current
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        SettingSwitchRow(
            title = stringResource(R.string.pref_skip_metered_title),
            subtitle = stringResource(R.string.pref_skip_metered_desc),
            checked = policy.skipMeteredNetworks,
            onCheckedChange = callbacks.onUpdateSkipMeteredNetworks,
            position = GroupPosition.Middle
        )

        MinBatteryPolicyRow(
            minBatteryPercent = policy.minBatteryPercent,
            onSelectPercent = callbacks.onUpdateMinBatteryPercent
        )

        QuietHoursPolicyRow(
            enabled = policy.quietHoursEnabled,
            startMinute = policy.quietHoursStartMinute,
            endMinute = policy.quietHoursEndMinute,
            onUpdateQuietHours = callbacks.onUpdateQuietHours
        )
    }
}

private fun snapBatteryPercent(raw: Float): Int = ((raw / 5f).roundToInt() * 5).coerceIn(0, 50)

@Composable
private fun MinBatteryPolicyRow(
    minBatteryPercent: Int,
    onSelectPercent: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val sliderHaptic = LocalHapticFeedback.current
    var sliderValue by remember(minBatteryPercent) {
        mutableFloatStateOf(minBatteryPercent.coerceIn(0, 50).toFloat())
    }
    val snappedPercent = snapBatteryPercent(sliderValue)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = groupedCardShape(GroupPosition.Middle),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.pref_min_battery_slider_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Text(
                    text = if (snappedPercent == 0) stringResource(R.string.pref_min_battery_chip_off) else "$snappedPercent%",
                    style = MaterialTheme.typography.labelLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = stringResource(R.string.pref_min_battery_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Slider(
                value = sliderValue,
                onValueChange = { next ->
                    val prevStep = snapBatteryPercent(sliderValue)
                    val nextStep = snapBatteryPercent(next)
                    sliderValue = next
                    if (nextStep != prevStep) {
                        try { sliderHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } catch (_: Exception) {}
                    }
                },
                onValueChangeFinished = {
                    val finalPct = snapBatteryPercent(sliderValue)
                    sliderValue = finalPct.toFloat()
                    onSelectPercent(finalPct)
                },
                valueRange = 0f..50f,
                steps = 9
            )
        }
    }
}

@Composable
private fun QuietHoursPolicyRow(
    enabled: Boolean,
    startMinute: Int,
    endMinute: Int,
    onUpdateQuietHours: (Boolean, Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var editingStart by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val startText = BackupPolicyEvaluator.formatMinuteOfDay(context, startMinute)
    val endText = BackupPolicyEvaluator.formatMinuteOfDay(context, endMinute)

    val pickingStart = editingStart
    if (pickingStart != null) {
        QuietHoursTimePickerDialog(
            title = stringResource(
                if (pickingStart) R.string.pref_quiet_hours_pick_start else R.string.pref_quiet_hours_pick_end
            ),
            initialMinuteOfDay = if (pickingStart) startMinute else endMinute,
            onDismiss = { editingStart = null },
            onConfirm = { pickedMinute ->
                editingStart = null
                if (pickingStart) {
                    onUpdateQuietHours(true, pickedMinute, endMinute)
                } else {
                    onUpdateQuietHours(true, startMinute, pickedMinute)
                }
            }
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        SettingSwitchRow(
            title = stringResource(R.string.pref_quiet_hours_title),
            subtitle = stringResource(R.string.pref_quiet_hours_desc, startText, endText),
            checked = enabled,
            onCheckedChange = { onUpdateQuietHours(it, startMinute, endMinute) },
            position = GroupPosition.Middle
        )
        if (enabled) {
            QuietHoursRangeButtons(
                startText = startText,
                endText = endText,
                onPickStart = { editingStart = true },
                onPickEnd = { editingStart = false }
            )
        }
    }
}

@Composable
private fun QuietHoursRangeButtons(
    startText: String,
    endText: String,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = groupedCardShape(GroupPosition.Middle),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            QuietHoursTimeChip(
                label = stringResource(R.string.pref_quiet_hours_starts),
                timeText = startText,
                onClick = onPickStart,
                modifier = Modifier.weight(1f)
            )
            QuietHoursTimeChip(
                label = stringResource(R.string.pref_quiet_hours_ends),
                timeText = endText,
                onClick = onPickEnd,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QuietHoursTimeChip(
    label: String,
    timeText: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun QuietHoursTimePickerDialog(
    title: String,
    initialMinuteOfDay: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val clamped = initialMinuteOfDay.coerceIn(0, 1439)
    val pickerState = rememberTimePickerState(
        initialHour = clamped / 60,
        initialMinute = clamped % 60,
        is24Hour = is24Hour
    )
    var useKeyboardInput by rememberSaveable { mutableStateOf(false) }

    PredictiveAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                ExpressiveIconButton(onClick = { useKeyboardInput = !useKeyboardInput }) {
                    Icon(
                        imageVector = if (useKeyboardInput) Icons.Rounded.AccessTime else Icons.Rounded.Keyboard,
                        contentDescription = stringResource(R.string.pref_quiet_hours_toggle_input)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (useKeyboardInput) {
                    TimeInput(state = pickerState)
                } else {
                    TimePicker(state = pickerState)
                }
            }
        },
        confirmButton = {
            ExpressiveButton(
                onClick = { onConfirm(pickerState.hour * 60 + pickerState.minute) }
            ) {
                Text(stringResource(R.string.btn_save))
            }
        },
        dismissButton = {
            ExpressiveTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    )
}
