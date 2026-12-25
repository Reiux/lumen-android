package com.reiux.lumen.ui.screens.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VerifiedUser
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.ui.components.GroupPosition
import com.reiux.lumen.ui.components.animatedGroupedCardShape
import com.reiux.lumen.ui.components.groupedCardShape
import com.reiux.lumen.ui.components.hardenedVaultBorder
import com.reiux.lumen.ui.components.rememberExpressivePressed
import com.reiux.lumen.ui.components.rememberHapticClick
import com.reiux.lumen.ui.components.rememberReducedMotion

@Composable
internal fun OnboardingWelcomeStep(
    hardenedMode: Boolean,
    onToggleHardenedMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        WelcomeModePicker(
            hardenedMode = hardenedMode,
            onToggleHardenedMode = onToggleHardenedMode
        )
        WelcomeDetailsHeroCard(hardenedMode = hardenedMode)
    }
}

@Immutable
private data class WelcomeModeOptionSpec(
    val icon: ImageVector,
    val title: String,
    val description: String,
    val isSelected: Boolean,
    val position: GroupPosition
)

@Composable
private fun WelcomeModePicker(
    hardenedMode: Boolean,
    onToggleHardenedMode: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectStandard = rememberHapticClick(HapticFeedbackType.TextHandleMove) {
        if (hardenedMode) onToggleHardenedMode(false)
    }
    val selectHardened = rememberHapticClick(HapticFeedbackType.TextHandleMove) {
        if (!hardenedMode) onToggleHardenedMode(true)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.onboarding_mode_section_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Column(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            WelcomeModeOptionCard(
                spec = WelcomeModeOptionSpec(
                    icon = Icons.Rounded.AutoAwesome,
                    title = stringResource(R.string.onboarding_mode_standard),
                    description = stringResource(R.string.onboarding_mode_standard_desc),
                    isSelected = !hardenedMode,
                    position = GroupPosition.Top
                ),
                onClick = selectStandard
            )
            WelcomeModeOptionCard(
                spec = WelcomeModeOptionSpec(
                    icon = if (hardenedMode) Icons.Rounded.VerifiedUser else Icons.Rounded.Shield,
                    title = stringResource(R.string.onboarding_mode_hardened),
                    description = stringResource(R.string.onboarding_mode_hardened_desc),
                    isSelected = hardenedMode,
                    position = GroupPosition.Bottom
                ),
                onClick = selectHardened
            )
        }
    }
}

@Composable
private fun WelcomeModeOptionCard(
    spec: WelcomeModeOptionSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by rememberExpressivePressed(interactionSource)
    val shape = animatedGroupedCardShape(position = spec.position, pressed = isPressed)
    val colorSpec = MaterialTheme.motionScheme.fastEffectsSpec<androidx.compose.ui.graphics.Color>()
    val bgColor by animateColorAsState(
        targetValue = if (spec.isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = colorSpec,
        label = "welcomeModeBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (spec.isSelected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        },
        animationSpec = colorSpec,
        label = "welcomeModeBorder"
    )

    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                role = Role.RadioButton
                selected = spec.isSelected
            },
        shape = shape,
        color = bgColor,
        border = BorderStroke(if (spec.isSelected) 1.5.dp else 1.dp, borderColor),
        interactionSource = interactionSource
    ) {
        WelcomeModeOptionRow(spec = spec)
    }
}

@Composable
private fun WelcomeModeOptionRow(spec: WelcomeModeOptionSpec) {
    val iconBg = if (spec.isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val iconFg = if (spec.isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    val checkIcon = if (spec.isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked
    val checkTint = if (spec.isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = spec.icon, contentDescription = null, tint = iconFg, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = spec.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = spec.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Icon(imageVector = checkIcon, contentDescription = null, tint = checkTint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun WelcomeDetailsHeroCard(
    hardenedMode: Boolean,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    val defaultEffects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val spatialScale = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val spatialSize = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    val shape = groupedCardShape(GroupPosition.Single)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .hardenedVaultBorder(shape, emphasized = true),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        AnimatedContent(
            targetState = hardenedMode,
            transitionSpec = {
                val transform = if (reducedMotion) {
                    fadeIn(fastEffects) togetherWith fadeOut(fastEffects)
                } else {
                    val enter = fadeIn(defaultEffects) + scaleIn(initialScale = 0.96f, animationSpec = spatialScale)
                    enter togetherWith fadeOut(fastEffects)
                }
                transform using SizeTransform(clip = false) { _, _ -> spatialSize }
            },
            label = "welcomeHeroMode"
        ) { isHardened ->
            if (isHardened) WelcomeHardenedHeroBody() else WelcomeStandardHeroBody()
        }
    }
}

@Composable
private fun WelcomeStandardHeroBody(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.onboarding_welcome_hero_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        WelcomeCapabilityRow(
            icon = Icons.Rounded.PhotoLibrary,
            title = stringResource(R.string.onboarding_feat_unlimited_title),
            description = stringResource(R.string.onboarding_feat_unlimited_desc)
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        WelcomeCapabilityRow(
            icon = Icons.Rounded.Security,
            title = stringResource(R.string.onboarding_feat_direct_title),
            description = stringResource(R.string.onboarding_feat_direct_desc)
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        WelcomeCapabilityRow(
            icon = Icons.Rounded.Sync,
            title = stringResource(R.string.onboarding_feat_background_title),
            description = stringResource(R.string.onboarding_feat_background_desc)
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.onboarding_privacy_desc_short),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(14.dp)
            )
        }
    }
}

@Composable
private fun WelcomeCapabilityRow(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WelcomeHardenedHeroBody(modifier: Modifier = Modifier) {
    val rules = listOf(
        R.string.hardened_rule_screen,
        R.string.hardened_rule_network,
        R.string.hardened_rule_readonly,
        R.string.hardened_rule_logs,
        R.string.hardened_rule_keystore
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = stringResource(R.string.onboarding_welcome_hero_hardened_note),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (ruleRes in rules) {
                WelcomeHardenedRuleRow(ruleRes = ruleRes)
            }
        }
    }
}

@Composable
private fun WelcomeHardenedRuleRow(
    ruleRes: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp).size(16.dp)
        )
        Text(
            text = stringResource(ruleRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}
