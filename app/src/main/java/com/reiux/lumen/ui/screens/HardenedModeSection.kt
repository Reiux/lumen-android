package com.reiux.lumen.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.ui.components.ExpressiveAlertDialog
import com.reiux.lumen.ui.components.ExpressiveSwitch
import com.reiux.lumen.ui.components.GroupPosition
import com.reiux.lumen.ui.components.animatedGroupedCardShape
import com.reiux.lumen.ui.components.groupedCardShape
import com.reiux.lumen.ui.components.rememberExpressivePressed
import com.reiux.lumen.ui.components.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun HardenedModeGroup(
    hardenedMode: Boolean,
    modifier: Modifier = Modifier,
    onUpdateHardenedMode: (Boolean) -> Unit = LocalBackupPolicyCallbacks.current.onUpdateHardenedMode
) {
    var showEnableDialog by rememberSaveable { mutableStateOf(false) }

    if (showEnableDialog) {
        HardenedModeConfirmDialog(
            onConfirm = {
                showEnableDialog = false
                onUpdateHardenedMode(true)
            },
            onDismiss = { showEnableDialog = false }
        )
    }

    HardenedModeCard(
        hardenedMode = hardenedMode,
        onRequestToggle = { next ->
            if (next) showEnableDialog = true else onUpdateHardenedMode(false)
        },
        modifier = modifier
    )
}

@Composable
private fun HardenedModeCard(
    hardenedMode: Boolean,
    onRequestToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val isGesturePressed by rememberExpressivePressed(interactionSource)
    var clickPulse by remember { mutableStateOf(false) }
    val shape = animatedGroupedCardShape(position = GroupPosition.Single, pressed = isGesturePressed || clickPulse)
    val style = rememberHardenedCardStyle(hardenedMode)

    val toggle: (Boolean) -> Unit = { next ->
        try { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } catch (_: Exception) {}
        coroutineScope.launch {
            clickPulse = true
            delay(180L)
            clickPulse = false
        }
        onRequestToggle(next)
    }

    Surface(
        onClick = { toggle(!hardenedMode) },
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = style.first,
        border = style.second,
        interactionSource = interactionSource
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            HardenedModeHeaderRow(hardenedMode = hardenedMode, onToggle = toggle)
            HardenedProtectionsAnimatedHost(visible = hardenedMode, reducedMotion = reducedMotion)
        }
    }
}

@Composable
private fun rememberHardenedCardStyle(hardenedMode: Boolean): Pair<androidx.compose.ui.graphics.Color, BorderStroke?> {
    val container = if (hardenedMode) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.34f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val border = if (hardenedMode) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    } else null
    return container to border
}

@Composable
private fun HardenedProtectionsAnimatedHost(visible: Boolean, reducedMotion: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = if (reducedMotion) fadeIn() else fadeIn() + expandVertically(),
        exit = if (reducedMotion) fadeOut() else fadeOut() + shrinkVertically()
    ) {
        HardenedProtectionsChecklist()
    }
}

@Composable
private fun HardenedModeHeaderRow(
    hardenedMode: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    if (hardenedMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (hardenedMode) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                contentDescription = null,
                tint = if (hardenedMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.pref_hardened_mode_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.pref_hardened_mode_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        ExpressiveSwitch(checked = hardenedMode, onCheckedChange = onToggle)
    }
}

@Composable
private fun HardenedProtectionsChecklist() {
    val rules = listOf(
        R.string.hardened_rule_screen,
        R.string.hardened_rule_network,
        R.string.hardened_rule_readonly,
        R.string.hardened_rule_logs,
        R.string.hardened_rule_keystore
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (resId in rules) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = stringResource(resId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun HardenedModeConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    ExpressiveAlertDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Rounded.VerifiedUser,
        title = stringResource(R.string.hardened_dialog_title),
        confirmText = stringResource(R.string.hardened_dialog_confirm),
        onConfirm = onConfirm,
        dismissText = stringResource(R.string.btn_cancel)
    ) {
        Text(
            text = stringResource(R.string.hardened_dialog_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun HardenedLockedRow(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    position: GroupPosition = GroupPosition.Single
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = groupedCardShape(position),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.68f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
