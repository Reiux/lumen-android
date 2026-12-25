package com.reiux.lumen.ui.screens.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.ui.components.ExpressiveSwitch
import com.reiux.lumen.ui.components.GroupPosition
import com.reiux.lumen.ui.components.animatedGroupedCardShape
import com.reiux.lumen.ui.components.groupedCardShape
import com.reiux.lumen.ui.components.hardenedVaultBorder
import com.reiux.lumen.ui.components.rememberExpressivePressed
import com.reiux.lumen.ui.components.rememberReducedMotion
import com.reiux.lumen.ui.screens.HardenedLockedRow
import com.reiux.lumen.ui.screens.PalettePresetCard

@Composable
internal fun OnboardingReadyStep(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ReadySummaryCard(state = state)
        ReadyDefaultsSection(state = state, callbacks = callbacks)
        ReadyPaletteSection(state = state, onUpdateColorPreset = callbacks.onUpdateColorPreset)
    }
}

@Composable
private fun ReadySummaryCard(
    state: OnboardingUiState,
    modifier: Modifier = Modifier
) {
    val shape = groupedCardShape(GroupPosition.Single)
    val accountText = formatOnboardingAccountLabel(state.selectedAccount, state.hardenedMode)
        ?: stringResource(R.string.onboarding_ready_summary_account_none)
    val enabledCount = countEnabledOnboardingFolders(state.folders.items)
    val foldersText = if (enabledCount > 0) {
        stringResource(R.string.onboarding_ready_summary_folders_count, enabledCount)
    } else {
        stringResource(R.string.onboarding_ready_summary_folders_none)
    }
    val modeText = stringResource(
        if (state.hardenedMode) R.string.onboarding_ready_summary_mode_hardened
        else R.string.onboarding_ready_summary_mode_standard
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .hardenedVaultBorder(shape, emphasized = true),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ReadySummaryRow(stringResource(R.string.onboarding_ready_summary_account), accountText)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ReadySummaryRow(stringResource(R.string.onboarding_ready_summary_folders), foldersText)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ReadySummaryRow(stringResource(R.string.onboarding_ready_summary_mode), modeText)
        }
    }
}

@Composable
private fun ReadySummaryRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val stackVertically = maxWidth < 290.dp || fontScale >= 1.35f
        if (stackVertically) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(max = 132.dp)
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ReadyDefaultsSection(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.onboarding_ready_defaults_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ReadyToggleRow(
                spec = ReadyToggleSpec(
                    icon = Icons.Rounded.Wifi,
                    title = stringResource(R.string.pref_wifi_only_title),
                    subtitle = stringResource(R.string.pref_wifi_only_desc),
                    checked = state.wifiOnly,
                    position = GroupPosition.Top
                ),
                onCheckedChange = callbacks.onUpdateWifiOnly
            )
            ReadyToggleRow(
                spec = ReadyToggleSpec(
                    icon = Icons.Rounded.HighQuality,
                    title = stringResource(R.string.pref_storage_saver_title),
                    subtitle = stringResource(
                        if (state.storageSaverQuality) R.string.pref_storage_saver_sub_compressed
                        else R.string.pref_storage_saver_sub_original
                    ),
                    checked = state.storageSaverQuality,
                    position = GroupPosition.Bottom
                ),
                onCheckedChange = callbacks.onUpdateStorageSaver
            )
        }
    }
}

@Immutable
private data class ReadyToggleSpec(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val checked: Boolean,
    val position: GroupPosition
)

@Composable
private fun ReadyToggleRow(
    spec: ReadyToggleSpec,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by rememberExpressivePressed(interactionSource)
    val shape = animatedGroupedCardShape(position = spec.position, pressed = isPressed)
    val toggle: (Boolean) -> Unit = { next ->
        try { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } catch (_: Exception) {}
        onCheckedChange(next)
    }

    Surface(
        onClick = { toggle(!spec.checked) },
        modifier = modifier
            .fillMaxWidth()
            .hardenedVaultBorder(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(spec.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = spec.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            ExpressiveSwitch(checked = spec.checked, onCheckedChange = toggle)
        }
    }
}

@Composable
private fun ReadyPaletteSection(
    state: OnboardingUiState,
    onUpdateColorPreset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val spatialSize = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    val shape = groupedCardShape(GroupPosition.Single)

    AnimatedContent(
        targetState = state.hardenedMode,
        modifier = modifier.fillMaxWidth(),
        transitionSpec = {
            val transform = fadeIn(fastEffects) togetherWith fadeOut(fastEffects)
            if (reducedMotion) {
                transform
            } else {
                transform using SizeTransform(clip = false) { _, _ -> spatialSize }
            }
        },
        label = "readyPaletteMode"
    ) { isHardened ->
        if (isHardened) {
            HardenedLockedRow(
                title = stringResource(R.string.hardened_palette_locked_title),
                subtitle = stringResource(R.string.hardened_palette_locked_desc),
                modifier = Modifier.hardenedVaultBorder(shape)
            )
        } else {
            ReadyPalettePickerCard(
                selectedPreset = state.selectedPreset,
                availablePresets = state.availablePresets,
                onUpdateColorPreset = onUpdateColorPreset,
                shape = shape
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadyPalettePickerCard(
    selectedPreset: String,
    availablePresets: OnboardingPresetList,
    onUpdateColorPreset: (String) -> Unit,
    shape: androidx.compose.ui.graphics.Shape,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.settings_accent_palette),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.settings_accent_palette_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                availablePresets.items.forEach { preset ->
                    PalettePresetCard(
                        preset = preset,
                        isSelected = selectedPreset.equals(preset.name, ignoreCase = true),
                        onClick = { onUpdateColorPreset(preset.name) }
                    )
                }
            }
        }
    }
}
