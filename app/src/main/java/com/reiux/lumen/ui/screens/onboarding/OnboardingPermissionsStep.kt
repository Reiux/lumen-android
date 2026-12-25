package com.reiux.lumen.ui.screens.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.ui.components.ExpressiveTextButton
import com.reiux.lumen.ui.components.ExpressiveTonalButton
import com.reiux.lumen.ui.components.GroupPosition
import com.reiux.lumen.ui.components.PartialMediaAccessBanner
import com.reiux.lumen.ui.components.animatedGroupedCardShape
import com.reiux.lumen.ui.components.groupedCardShape
import com.reiux.lumen.ui.components.hardenedVaultBorder
import com.reiux.lumen.ui.components.rememberExpressivePressed
import com.reiux.lumen.util.MediaPermissionState
import com.reiux.lumen.util.OemIntentHelper

@Composable
internal fun OnboardingPermissionsStep(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            PermissionTileRow(
                spec = PermissionTileSpec(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = stringResource(R.string.onboarding_perm_media_title),
                    description = stringResource(R.string.device_folders_permission_desc),
                    isGranted = state.mediaPermissionState.isFull,
                    isPartial = state.mediaPermissionState.isPartialOnly,
                    position = GroupPosition.Top
                ),
                onAction = if (state.mediaPermissionState.isPartialOnly) callbacks.onOpenAppSettings else callbacks.onRequestPermissions
            )
            PermissionTileRow(
                spec = PermissionTileSpec(
                    icon = Icons.Rounded.Notifications,
                    title = stringResource(R.string.onboarding_perm_notifs_title),
                    description = stringResource(R.string.pref_upload_notifs_desc),
                    isGranted = state.hasNotifications,
                    position = GroupPosition.Middle
                ),
                onAction = callbacks.onRequestPermissions
            )
            PermissionTileRow(
                spec = PermissionTileSpec(
                    icon = Icons.Rounded.BatteryChargingFull,
                    title = stringResource(R.string.pref_background_activity_title),
                    description = stringResource(R.string.pref_background_activity_desc),
                    isGranted = state.hasBackground,
                    position = GroupPosition.Bottom
                ),
                onAction = callbacks.onRequestBackground
            )
        }

        if (state.mediaPermissionState == MediaPermissionState.PartialOnly) {
            PartialMediaAccessBanner(onOpenAppSettings = callbacks.onOpenAppSettings)
        }

        OemBackgroundCard(onOpenGuide = callbacks.onOpenOemGuide)
    }
}

@Immutable
private data class PermissionTileSpec(
    val icon: ImageVector,
    val title: String,
    val description: String,
    val isGranted: Boolean,
    val isPartial: Boolean = false,
    val position: GroupPosition = GroupPosition.Single
)

@Composable
private fun PermissionTileRow(
    spec: PermissionTileSpec,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by rememberExpressivePressed(interactionSource)
    val shape = animatedGroupedCardShape(position = spec.position, pressed = isPressed)
    val fontScale = LocalDensity.current.fontScale

    Surface(
        onClick = { if (!spec.isGranted) onAction() },
        enabled = !spec.isGranted,
        modifier = modifier
            .fillMaxWidth()
            .hardenedVaultBorder(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        interactionSource = interactionSource
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            val stackActionBelow = !spec.isGranted && (maxWidth < 290.dp || fontScale >= 1.35f)
            PermissionTileContent(
                spec = spec,
                stackActionBelow = stackActionBelow,
                onAction = onAction
            )
        }
    }
}

@Composable
private fun PermissionTileContent(
    spec: PermissionTileSpec,
    stackActionBelow: Boolean,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = if (stackActionBelow) Alignment.Top else Alignment.CenterVertically
    ) {
        PermissionIconBadge(icon = spec.icon, isGranted = spec.isGranted, isPartial = spec.isPartial)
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
            if (stackActionBelow) {
                Spacer(modifier = Modifier.height(10.dp))
                PermissionTrailingStatus(isGranted = spec.isGranted, isPartial = spec.isPartial, onAction = onAction)
            }
        }
        if (!stackActionBelow) {
            Spacer(modifier = Modifier.width(10.dp))
            PermissionTrailingStatus(isGranted = spec.isGranted, isPartial = spec.isPartial, onAction = onAction)
        }
    }
}

@Composable
private fun PermissionIconBadge(
    icon: ImageVector,
    isGranted: Boolean,
    isPartial: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = when {
        isGranted -> MaterialTheme.colorScheme.primaryContainer
        isPartial -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fg = when {
        isGranted -> MaterialTheme.colorScheme.onPrimaryContainer
        isPartial -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isPartial) Icons.Rounded.Warning else icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun PermissionTrailingStatus(
    isGranted: Boolean,
    isPartial: Boolean,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isGranted) {
        Surface(
            modifier = modifier,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(R.string.onboarding_status_ready),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(6.dp).size(18.dp)
            )
        }
    } else {
        ExpressiveTonalButton(
            onClick = onAction,
            modifier = modifier,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text(
                text = stringResource(if (isPartial) R.string.btn_fix else R.string.btn_allow),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OemBackgroundCard(
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val brand = remember { OemIntentHelper.detectCurrentBrand() }
    val brandName = remember { brand.displayName }
    val shape = groupedCardShape(GroupPosition.Single)

    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .hardenedVaultBorder(shape)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            OemBackgroundHeader(brandName = brandName)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(oemInstructionStringRes(brand)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OemBackgroundActions(
                brand = brand,
                brandName = brandName,
                onConfigureBrand = { OemIntentHelper.openAutoStartSettings(context) },
                onOpenGuide = onOpenGuide
            )
        }
    }
}

@Composable
private fun OemBackgroundHeader(
    brandName: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.PhoneAndroid,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.onboarding_brand_setup_title, brandName),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun OemBackgroundActions(
    brand: OemIntentHelper.Brand,
    brandName: String,
    onConfigureBrand: () -> Unit,
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (brand != OemIntentHelper.Brand.PIXEL_AOSP) {
            Spacer(modifier = Modifier.height(10.dp))
            ExpressiveTonalButton(
                onClick = onConfigureBrand,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.onboarding_btn_configure_brand, brandName),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        ExpressiveTextButton(
            onClick = onOpenGuide,
            modifier = Modifier.align(Alignment.End),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = stringResource(R.string.onboarding_btn_view_brand_guide),
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.End,
                maxLines = 2
            )
        }
    }
}

private fun oemInstructionStringRes(brand: OemIntentHelper.Brand): Int = when (brand) {
    OemIntentHelper.Brand.XIAOMI -> R.string.onboarding_oem_xiaomi
    OemIntentHelper.Brand.SAMSUNG -> R.string.onboarding_oem_samsung
    OemIntentHelper.Brand.OPPO_REALME -> R.string.onboarding_oem_coloros
    OemIntentHelper.Brand.HUAWEI_HONOR -> R.string.onboarding_oem_magicos
    OemIntentHelper.Brand.VIVO -> R.string.onboarding_oem_originos
    OemIntentHelper.Brand.ASUS -> R.string.oem_step_asus_1_desc
    OemIntentHelper.Brand.PIXEL_AOSP -> R.string.onboarding_oem_aosp
}
