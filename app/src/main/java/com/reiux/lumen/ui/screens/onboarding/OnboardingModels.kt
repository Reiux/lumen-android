package com.reiux.lumen.ui.screens.onboarding

import androidx.compose.runtime.Immutable
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.repository.SettingsRepository
import com.reiux.lumen.ui.theme.ColorPreset
import com.reiux.lumen.util.HardenedAuthGate
import com.reiux.lumen.util.MediaPermissionState
import java.io.File

enum class OnboardingStep {
    WELCOME,
    PERMISSIONS,
    ACCOUNT_AND_FOLDERS,
    READY
}

enum class OnboardingPrimaryAction {
    NEXT,
    GRANT_PERMISSIONS,
    SET_ACCOUNT_LATER,
    FINISH
}

@Immutable
data class OnboardingFolderList(
    val items: List<BackupFolder> = emptyList()
)

@Immutable
data class OnboardingPresetList(
    val items: List<ColorPreset> = emptyList()
)

@Immutable
data class OnboardingUiState(
    val currentStep: OnboardingStep,
    val hardenedMode: Boolean,
    val mediaPermissionState: MediaPermissionState,
    val hasNotifications: Boolean,
    val hasBackground: Boolean,
    val selectedAccount: GoogleAccount?,
    val hasExistingAccounts: Boolean,
    val hasAcknowledgedAccountRisk: Boolean,
    val isAddingAccount: Boolean,
    val folders: OnboardingFolderList,
    val wifiOnly: Boolean,
    val storageSaverQuality: Boolean,
    val selectedPreset: String,
    val availablePresets: OnboardingPresetList
)

@Immutable
data class OnboardingCallbacks(
    val onBack: () -> Unit,
    val onToggleHardenedMode: (Boolean) -> Unit,
    val onPrimaryAction: () -> Unit,
    val onRequestPermissions: () -> Unit,
    val onOpenAppSettings: () -> Unit,
    val onRequestBackground: () -> Unit,
    val onOpenOemGuide: () -> Unit,
    val onAcknowledgeAccountRisk: () -> Unit,
    val onOpenWebSignIn: () -> Unit,
    val onOpenManualToken: () -> Unit,
    val onOpenSwitchOrAddAccount: () -> Unit,
    val onToggleFolder: (BackupFolder, Boolean) -> Unit,
    val onUpdateWifiOnly: (Boolean) -> Unit,
    val onUpdateStorageSaver: (Boolean) -> Unit,
    val onUpdateColorPreset: (String) -> Unit
)

fun resolveOnboardingPrimaryAction(
    step: OnboardingStep,
    mediaState: MediaPermissionState,
    selectedAccount: GoogleAccount?
): OnboardingPrimaryAction = when (step) {
    OnboardingStep.WELCOME -> OnboardingPrimaryAction.NEXT
    OnboardingStep.PERMISSIONS -> if (mediaState == MediaPermissionState.None) {
        OnboardingPrimaryAction.GRANT_PERMISSIONS
    } else {
        OnboardingPrimaryAction.NEXT
    }
    OnboardingStep.ACCOUNT_AND_FOLDERS -> if (selectedAccount == null) {
        OnboardingPrimaryAction.SET_ACCOUNT_LATER
    } else {
        OnboardingPrimaryAction.NEXT
    }
    OnboardingStep.READY -> OnboardingPrimaryAction.FINISH
}

fun resolveOnboardingFolders(
    folders: List<BackupFolder>,
    selectedAccountEmail: String?,
    starterDefaults: List<BackupFolder> = SettingsRepository.defaultStarterFolders()
): List<BackupFolder> {
    val scopedEmail = selectedAccountEmail?.takeIf { it.isNotBlank() }
    val matching = if (scopedEmail != null) {
        folders.filter {
            it.accountEmail.isNullOrBlank() || it.accountEmail.equals(scopedEmail, ignoreCase = true)
        }
    } else {
        folders
    }
    val scoped = matching
        .sortedWith(
            compareByDescending<BackupFolder> { !it.accountEmail.isNullOrBlank() }
                .thenByDescending { it.enabled }
        )
        .distinctBy { SettingsRepository.normalizeFolderPath(it.path) }

    val existingPaths = scoped
        .map { SettingsRepository.normalizeFolderPath(it.path) }
        .toSet()

    val missingStarters = starterDefaults
        .filterNot { SettingsRepository.normalizeFolderPath(it.path) in existingPaths }
        .map { it.copy(accountEmail = scopedEmail) }

    return scoped + missingStarters
}

fun countEnabledOnboardingFolders(folders: List<BackupFolder>): Int =
    folders.count { it.enabled }

fun previousOnboardingStep(step: OnboardingStep): OnboardingStep? = when (step) {
    OnboardingStep.WELCOME -> null
    OnboardingStep.PERMISSIONS -> OnboardingStep.WELCOME
    OnboardingStep.ACCOUNT_AND_FOLDERS -> OnboardingStep.PERMISSIONS
    OnboardingStep.READY -> OnboardingStep.ACCOUNT_AND_FOLDERS
}

fun nextOnboardingStep(step: OnboardingStep): OnboardingStep? = when (step) {
    OnboardingStep.WELCOME -> OnboardingStep.PERMISSIONS
    OnboardingStep.PERMISSIONS -> OnboardingStep.ACCOUNT_AND_FOLDERS
    OnboardingStep.ACCOUNT_AND_FOLDERS -> OnboardingStep.READY
    OnboardingStep.READY -> null
}

fun formatOnboardingAccountLabel(
    account: GoogleAccount?,
    hardenedMode: Boolean
): String? {
    val email = account?.email ?: return null
    return if (hardenedMode) HardenedAuthGate.maskEmailForDisplay(email) else email
}

fun resolveOnboardingAccountDisplayName(
    account: GoogleAccount,
    hardenedMode: Boolean
): String = account.displayName
    ?.takeIf { it.isNotBlank() }
    ?: formatOnboardingAccountLabel(account, hardenedMode).orEmpty()

internal fun encodePendingOnboardingFolder(
    folder: BackupFolder,
    effectiveEmail: String?
): String = "${folder.path}\u0000${effectiveEmail.orEmpty()}\u0000${folder.displayName}"

internal data class DecodedPendingFolder(
    val path: String,
    val email: String?,
    val displayName: String
)

internal fun decodePendingOnboardingFolder(raw: String): DecodedPendingFolder? {
    val parts = raw.split('\u0000', limit = 3)
    val path = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
    val email = parts.getOrNull(1)?.ifEmpty { null }
    val displayName = parts.getOrNull(2)?.ifEmpty { null } ?: File(path).name
    return DecodedPendingFolder(path = path, email = email, displayName = displayName)
}
