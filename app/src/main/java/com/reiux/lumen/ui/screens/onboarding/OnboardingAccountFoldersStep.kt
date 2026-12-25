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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.ui.components.AccountAvatar
import com.reiux.lumen.ui.components.AccountRiskCard
import com.reiux.lumen.ui.components.ExpressiveButton
import com.reiux.lumen.ui.components.ExpressiveLoadingIndicator
import com.reiux.lumen.ui.components.ExpressiveSwitch
import com.reiux.lumen.ui.components.ExpressiveTextButton
import com.reiux.lumen.ui.components.ExpressiveTonalButton
import com.reiux.lumen.ui.components.GroupPosition
import com.reiux.lumen.ui.components.HardenedTokenGuideCard
import com.reiux.lumen.ui.components.animatedGroupedCardShape
import com.reiux.lumen.ui.components.groupPositionOf
import com.reiux.lumen.ui.components.groupedCardShape
import com.reiux.lumen.ui.components.hardenedVaultBorder
import com.reiux.lumen.ui.components.rememberExpressivePressed
import com.reiux.lumen.ui.components.rememberReducedMotion

@Composable
internal fun OnboardingAccountFoldersStep(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        OnboardingAccountSection(state = state, callbacks = callbacks)
        OnboardingStarterFoldersSection(
            folders = state.folders,
            onToggleFolder = callbacks.onToggleFolder
        )
    }
}

@Composable
private fun OnboardingAccountSection(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AccountRiskCard(
            hasAcknowledged = state.hasAcknowledgedAccountRisk,
            onAcknowledge = callbacks.onAcknowledgeAccountRisk
        )
        val account = state.selectedAccount
        if (account != null) {
            ConnectedAccountCard(
                account = account,
                hardenedMode = state.hardenedMode,
                onSwitchOrAdd = callbacks.onOpenSwitchOrAddAccount
            )
        } else {
            SignInControlsBlock(state = state, callbacks = callbacks)
        }
    }
}

@Composable
private fun ConnectedAccountCard(
    account: GoogleAccount,
    hardenedMode: Boolean,
    onSwitchOrAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = groupedCardShape(GroupPosition.Single)
    val displayTitle = resolveOnboardingAccountDisplayName(account, hardenedMode)
    val displayEmail = formatOnboardingAccountLabel(account, hardenedMode).orEmpty()
    val fontScale = LocalDensity.current.fontScale

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .hardenedVaultBorder(shape, emphasized = true),
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                val stackBadge = maxWidth < 290.dp || fontScale >= 1.35f
                ConnectedAccountRow(
                    account = account,
                    displayTitle = displayTitle,
                    displayEmail = displayEmail,
                    stackBadge = stackBadge
                )
            }
        }
        ExpressiveTextButton(
            onClick = onSwitchOrAdd,
            modifier = Modifier.align(Alignment.End)
        ) {
            Text(
                text = stringResource(R.string.onboarding_switch_or_add_account),
                maxLines = 2
            )
        }
    }
}

@Composable
private fun ConnectedAccountRow(
    account: GoogleAccount,
    displayTitle: String,
    displayEmail: String,
    stackBadge: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = if (stackBadge) Alignment.Top else Alignment.CenterVertically
    ) {
        AccountAvatar(account = account, size = 44.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ConnectedAccountIdentity(
                displayTitle = displayTitle,
                displayEmail = displayEmail,
                emailMaxLines = if (stackBadge) 2 else 1
            )
            if (stackBadge) {
                ConnectedAccountReadyBadge(modifier = Modifier.padding(top = 4.dp))
            }
        }
        if (!stackBadge) {
            Spacer(modifier = Modifier.width(8.dp))
            ConnectedAccountReadyBadge()
        }
    }
}

@Composable
private fun ConnectedAccountIdentity(
    displayTitle: String,
    displayEmail: String,
    emailMaxLines: Int,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = displayTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (displayTitle != displayEmail && displayEmail.isNotEmpty()) {
            Text(
                text = displayEmail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = emailMaxLines,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ConnectedAccountReadyBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.onboarding_status_ready),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SignInControlsBlock(
    state: OnboardingUiState,
    callbacks: OnboardingCallbacks,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val spatialSize = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    val canSubmit = state.hasAcknowledgedAccountRisk && !state.isAddingAccount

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
        label = "accountSignInMode"
    ) { isHardened ->
        if (isHardened) {
            HardenedSignInControls(
                canSubmit = canSubmit,
                isAddingAccount = state.isAddingAccount,
                onOpenManualToken = callbacks.onOpenManualToken
            )
        } else {
            StandardSignInControls(
                canSubmit = canSubmit,
                isAddingAccount = state.isAddingAccount,
                onOpenWebSignIn = callbacks.onOpenWebSignIn,
                onOpenManualToken = callbacks.onOpenManualToken
            )
        }
    }
}

@Composable
private fun HardenedSignInControls(
    canSubmit: Boolean,
    isAddingAccount: Boolean,
    onOpenManualToken: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HardenedTokenGuideCard()
        ExpressiveButton(
            onClick = onOpenManualToken,
            enabled = canSubmit,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) {
            if (isAddingAccount) {
                ExpressiveLoadingIndicator(size = 20.dp, color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.btn_paste_token_manual),
                style = MaterialTheme.typography.titleMediumEmphasized,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StandardSignInControls(
    canSubmit: Boolean,
    isAddingAccount: Boolean,
    onOpenWebSignIn: () -> Unit,
    onOpenManualToken: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ExpressiveButton(
            onClick = onOpenWebSignIn,
            enabled = canSubmit,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) {
            if (isAddingAccount) {
                ExpressiveLoadingIndicator(size = 20.dp, color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.btn_sign_in_google),
                style = MaterialTheme.typography.titleMediumEmphasized,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        ExpressiveTonalButton(
            onClick = onOpenManualToken,
            enabled = canSubmit,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.btn_paste_token_manual),
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OnboardingStarterFoldersSection(
    folders: OnboardingFolderList,
    onToggleFolder: (BackupFolder, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(R.string.onboarding_folders_section_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            folders.items.forEachIndexed { index, folder ->
                OnboardingFolderRow(
                    folder = folder,
                    position = groupPositionOf(index, folders.items.size),
                    onToggle = { onToggleFolder(folder, it) }
                )
            }
        }
        Text(
            text = stringResource(R.string.onboarding_folders_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
private fun OnboardingFolderRow(
    folder: BackupFolder,
    position: GroupPosition,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by rememberExpressivePressed(interactionSource)
    val shape = animatedGroupedCardShape(position = position, pressed = isPressed)
    val toggleWithHaptic: (Boolean) -> Unit = { next ->
        try { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } catch (_: Exception) {}
        onToggle(next)
    }

    Surface(
        onClick = { toggleWithHaptic(!folder.enabled) },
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = if (folder.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = folder.path.removePrefix("/sdcard/").removePrefix("/storage/emulated/0/"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            ExpressiveSwitch(checked = folder.enabled, onCheckedChange = toggleWithHaptic)
        }
    }
}
