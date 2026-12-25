package com.reiux.lumen.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.reiux.lumen.R
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.repository.SettingsRepository
import com.reiux.lumen.ui.MainViewModel
import com.reiux.lumen.ui.components.AddAccountDialog
import com.reiux.lumen.ui.components.AllFilesPermissionDialog
import com.reiux.lumen.ui.components.ExpressiveAlertDialog
import com.reiux.lumen.ui.components.ExpressiveDialogCallout
import com.reiux.lumen.ui.components.ExpressiveDialogTone
import com.reiux.lumen.ui.components.GoogleSignInWebViewDialog
import com.reiux.lumen.ui.components.OemBackgroundGuideDialog
import com.reiux.lumen.ui.components.requiresAllFilesPermission
import com.reiux.lumen.ui.screens.onboarding.OnboardingAccountFoldersStep
import com.reiux.lumen.ui.screens.onboarding.OnboardingCallbacks
import com.reiux.lumen.ui.screens.onboarding.OnboardingEditorialScaffold
import com.reiux.lumen.ui.screens.onboarding.OnboardingFolderList
import com.reiux.lumen.ui.screens.onboarding.OnboardingPermissionsStep
import com.reiux.lumen.ui.screens.onboarding.OnboardingPresetList
import com.reiux.lumen.ui.screens.onboarding.OnboardingPrimaryAction
import com.reiux.lumen.ui.screens.onboarding.OnboardingReadyStep
import com.reiux.lumen.ui.screens.onboarding.OnboardingStep
import com.reiux.lumen.ui.screens.onboarding.OnboardingUiState
import com.reiux.lumen.ui.screens.onboarding.OnboardingWelcomeStep
import com.reiux.lumen.ui.screens.onboarding.decodePendingOnboardingFolder
import com.reiux.lumen.ui.screens.onboarding.encodePendingOnboardingFolder
import com.reiux.lumen.ui.screens.onboarding.nextOnboardingStep
import com.reiux.lumen.ui.screens.onboarding.previousOnboardingStep
import com.reiux.lumen.ui.screens.onboarding.resolveOnboardingFolders
import com.reiux.lumen.ui.screens.onboarding.resolveOnboardingPrimaryAction
import com.reiux.lumen.ui.theme.getAvailablePresets
import com.reiux.lumen.util.DeviceConditions
import com.reiux.lumen.util.HardenedAuthGate
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaPermissionState
import com.reiux.lumen.util.mediaPermissionState
import com.reiux.lumen.util.mediaReadPermissionsForSdk
import com.reiux.lumen.util.openAppPermissionsSettings

@Composable
fun OnboardingScreen(
    viewModel: MainViewModel,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val accounts by viewModel.accounts.collectAsState()
    val selectedAccount by viewModel.selectedAccount.collectAsState()
    val isAddingAccount by viewModel.isAddingAccount.collectAsState()
    val addAccountError by viewModel.addAccountError.collectAsState()

    val initialHardenedModeOnEntry = rememberSaveable { settings.hardenedMode }
    var currentStep by rememberSaveable { mutableStateOf(OnboardingStep.WELCOME) }
    var dialogState by rememberSaveable(stateSaver = OnboardingDialogStateSaver) {
        mutableStateOf(OnboardingDialogState())
    }
    var mediaPermissionState by remember { mutableStateOf(context.mediaPermissionState()) }
    var hasNotifications by remember { mutableStateOf(checkNotificationPermission(context)) }
    var hasBackground by remember { mutableStateOf(DeviceConditions.isIgnoringBatteryOptimizations(context)) }

    val updateDialogState: ((OnboardingDialogState) -> OnboardingDialogState) -> Unit = { transform ->
        dialogState = transform(dialogState)
    }

    BackHandler(enabled = currentStep != OnboardingStep.WELCOME) {
        previousOnboardingStep(currentStep)?.let { currentStep = it }
    }

    val refreshPermissions: () -> Unit = {
        mediaPermissionState = context.mediaPermissionState()
        hasNotifications = checkNotificationPermission(context)
        hasBackground = DeviceConditions.isIgnoringBatteryOptimizations(context)
    }

    OnboardingLifecycleObserver(
        returningFromAllFiles = dialogState.returningFromAllFiles,
        pendingFolderEncoded = dialogState.pendingFolderEncoded,
        onRefreshPermissions = refreshPermissions,
        onApplyPendingFolder = { encoded ->
            applyPendingFolderAfterAllFilesReturn(context, viewModel, encoded)
        },
        onClearPendingAllFiles = {
            updateDialogState { it.copy(returningFromAllFiles = false, pendingFolderEncoded = null) }
        }
    )

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        LumenLogger.i("Onboarding", "Permission request results: $results")
        refreshPermissions()
    }

    LaunchedEffect(currentStep) {
        LumenLogger.i("Onboarding", "Active onboarding step: ${currentStep.name}")
    }

    LaunchedEffect(settings.hardenedMode) {
        if (settings.hardenedMode && dialogState.showSignInWebView) {
            updateDialogState { it.copy(showSignInWebView = false) }
        }
    }

    LaunchedEffect(isAddingAccount, addAccountError, dialogState.submitInFlight) {
        if (!dialogState.submitInFlight || isAddingAccount) return@LaunchedEffect
        updateDialogState { state ->
            if (addAccountError == null) {
                state.copy(
                    submitInFlight = false,
                    pendingWebViewSubmit = false,
                    showManualTokenDialog = false,
                    showAddAccountDialog = false
                )
            } else {
                state.copy(submitInFlight = false)
            }
        }
    }

    val folders = remember(settings.folders, selectedAccount) {
        OnboardingFolderList(resolveOnboardingFolders(settings.folders, selectedAccount?.email))
    }
    val presets = remember(settings.unlockedPrismTheme, settings.unlockedMatrixTheme) {
        OnboardingPresetList(getAvailablePresets(settings.unlockedPrismTheme, settings.unlockedMatrixTheme))
    }

    val uiState = OnboardingUiState(
        currentStep = currentStep,
        hardenedMode = settings.hardenedMode,
        mediaPermissionState = mediaPermissionState,
        hasNotifications = hasNotifications,
        hasBackground = hasBackground,
        selectedAccount = selectedAccount,
        hasExistingAccounts = accounts.isNotEmpty(),
        hasAcknowledgedAccountRisk = settings.hasAcknowledgedAccountRisk,
        isAddingAccount = isAddingAccount,
        folders = folders,
        wifiOnly = settings.wifiOnly,
        storageSaverQuality = settings.storageSaverQuality,
        selectedPreset = settings.colorPreset,
        availablePresets = presets
    )

    val requestPermissions: () -> Unit = {
        permissionLauncher.launch(buildOnboardingPermissionRequest())
    }

    val callbacks = OnboardingCallbacks(
        onBack = { previousOnboardingStep(currentStep)?.let { currentStep = it } },
        onToggleHardenedMode = { enabled ->
            handleHardenedModeToggle(
                context = context,
                enabled = enabled,
                canDisableWithoutAuth = accounts.isEmpty() && !initialHardenedModeOnEntry,
                onApplyHardenedMode = { next ->
                    viewModel.updateHardenedMode(next)
                    if (next) updateDialogState { it.copy(showSignInWebView = false) }
                }
            )
        },
        onPrimaryAction = {
            when (resolveOnboardingPrimaryAction(currentStep, mediaPermissionState, selectedAccount)) {
                OnboardingPrimaryAction.GRANT_PERMISSIONS -> requestPermissions()
                OnboardingPrimaryAction.FINISH -> onFinish()
                OnboardingPrimaryAction.NEXT, OnboardingPrimaryAction.SET_ACCOUNT_LATER ->
                    nextOnboardingStep(currentStep)?.let { currentStep = it }
            }
        },
        onRequestPermissions = requestPermissions,
        onOpenAppSettings = { context.openAppPermissionsSettings() },
        onRequestBackground = { launchBatteryOptimizationIntent(context) },
        onOpenOemGuide = { updateDialogState { it.copy(showOemGuide = true) } },
        onAcknowledgeAccountRisk = { viewModel.acknowledgeAccountRisk() },
        onOpenWebSignIn = {
            updateDialogState {
                if (settings.hardenedMode) it.copy(showManualTokenDialog = true)
                else it.copy(showSignInWebView = true)
            }
        },
        onOpenManualToken = { updateDialogState { it.copy(showManualTokenDialog = true) } },
        onOpenSwitchOrAddAccount = {
            updateDialogState {
                if (settings.hardenedMode) it.copy(showManualTokenDialog = true)
                else it.copy(showAddAccountDialog = true)
            }
        },
        onToggleFolder = { folder, enabled ->
            handleOnboardingFolderToggle(
                context = context,
                viewModel = viewModel,
                folder = folder,
                enabled = enabled,
                selectedEmail = selectedAccount?.email,
                onRequestAllFiles = { encoded ->
                    updateDialogState {
                        it.copy(showAllFilesDialog = true, allFilesLaunchFailed = false, pendingFolderEncoded = encoded)
                    }
                }
            )
        },
        onUpdateWifiOnly = { viewModel.updateWifiOnly(it) },
        onUpdateStorageSaver = { viewModel.updateStorageSaver(it) },
        onUpdateColorPreset = { viewModel.updateColorPreset(it) }
    )

    OnboardingDialogsHost(
        dialogState = dialogState,
        authState = OnboardingDialogAuthState(
            hardenedMode = settings.hardenedMode,
            hasAcknowledgedRisk = settings.hasAcknowledgedAccountRisk,
            isAddingAccount = isAddingAccount,
            addAccountError = addAccountError
        ),
        actions = OnboardingDialogActions(
            onUpdateDialogState = updateDialogState,
            onSubmitToken = { viewModel.addAccountWithToken(it) },
            onSubmitCredential = { viewModel.addAccountWithCredential(it) },
            onClearAddAccountError = { viewModel.clearAddAccountError() },
            onAcknowledgeAccountRisk = { viewModel.acknowledgeAccountRisk() }
        )
    )

    OnboardingEditorialScaffold(
        state = uiState,
        callbacks = callbacks,
        modifier = modifier
    ) { step ->
        when (step) {
            OnboardingStep.WELCOME -> OnboardingWelcomeStep(
                hardenedMode = uiState.hardenedMode,
                onToggleHardenedMode = callbacks.onToggleHardenedMode
            )
            OnboardingStep.PERMISSIONS -> OnboardingPermissionsStep(state = uiState, callbacks = callbacks)
            OnboardingStep.ACCOUNT_AND_FOLDERS -> OnboardingAccountFoldersStep(state = uiState, callbacks = callbacks)
            OnboardingStep.READY -> OnboardingReadyStep(state = uiState, callbacks = callbacks)
        }
    }
}

private data class OnboardingDialogState(
    val showSignInWebView: Boolean = false,
    val showManualTokenDialog: Boolean = false,
    val showAddAccountDialog: Boolean = false,
    val pendingWebViewSubmit: Boolean = false,
    val submitInFlight: Boolean = false,
    val showAllFilesDialog: Boolean = false,
    val returningFromAllFiles: Boolean = false,
    val allFilesLaunchFailed: Boolean = false,
    val pendingFolderEncoded: String? = null,
    val showOemGuide: Boolean = false
)

private val OnboardingDialogStateSaver = listSaver<OnboardingDialogState, Any?>(
    save = { state ->
        listOf(
            state.showSignInWebView,
            state.showManualTokenDialog,
            state.showAddAccountDialog,
            state.pendingWebViewSubmit,
            state.submitInFlight,
            state.showAllFilesDialog,
            state.returningFromAllFiles,
            state.allFilesLaunchFailed,
            state.pendingFolderEncoded,
            state.showOemGuide
        )
    },
    restore = { list ->
        OnboardingDialogState(
            showSignInWebView = list[0] as Boolean,
            showManualTokenDialog = list[1] as Boolean,
            showAddAccountDialog = list[2] as Boolean,
            pendingWebViewSubmit = list[3] as Boolean,
            submitInFlight = list[4] as Boolean,
            showAllFilesDialog = list[5] as Boolean,
            returningFromAllFiles = list[6] as Boolean,
            allFilesLaunchFailed = list[7] as Boolean,
            pendingFolderEncoded = list[8] as String?,
            showOemGuide = list[9] as Boolean
        )
    }
)

@Immutable
private data class OnboardingDialogAuthState(
    val hardenedMode: Boolean,
    val hasAcknowledgedRisk: Boolean,
    val isAddingAccount: Boolean,
    val addAccountError: String?
)

@Immutable
private data class OnboardingDialogActions(
    val onUpdateDialogState: ((OnboardingDialogState) -> OnboardingDialogState) -> Unit,
    val onSubmitToken: (String) -> Unit,
    val onSubmitCredential: (String) -> Unit,
    val onClearAddAccountError: () -> Unit,
    val onAcknowledgeAccountRisk: () -> Unit
)

@Composable
private fun OnboardingLifecycleObserver(
    returningFromAllFiles: Boolean,
    pendingFolderEncoded: String?,
    onRefreshPermissions: () -> Unit,
    onApplyPendingFolder: (String?) -> Unit,
    onClearPendingAllFiles: () -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentReturning by rememberUpdatedState(returningFromAllFiles)
    val currentPendingEncoded by rememberUpdatedState(pendingFolderEncoded)
    val currentRefresh by rememberUpdatedState(onRefreshPermissions)
    val currentApplyPending by rememberUpdatedState(onApplyPendingFolder)
    val currentClearPending by rememberUpdatedState(onClearPendingAllFiles)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            currentRefresh()
            if (!currentReturning) return@LifecycleEventObserver
            currentApplyPending(currentPendingEncoded)
            currentClearPending()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun OnboardingDialogsHost(
    dialogState: OnboardingDialogState,
    authState: OnboardingDialogAuthState,
    actions: OnboardingDialogActions
) {
    val context = LocalContext.current
    OnboardingPermissionDialogs(
        context = context,
        dialogState = dialogState,
        onUpdateDialogState = actions.onUpdateDialogState
    )
    OnboardingAuthDialogs(
        dialogState = dialogState,
        authState = authState,
        actions = actions
    )
}

@Composable
private fun OnboardingPermissionDialogs(
    context: Context,
    dialogState: OnboardingDialogState,
    onUpdateDialogState: ((OnboardingDialogState) -> OnboardingDialogState) -> Unit
) {
    if (dialogState.showOemGuide) {
        OemBackgroundGuideDialog(
            onDismiss = { onUpdateDialogState { it.copy(showOemGuide = false) } }
        )
    }
    if (dialogState.showAllFilesDialog) {
        AllFilesPermissionDialog(
            onConfirm = {
                onUpdateDialogState { it.copy(returningFromAllFiles = true, allFilesLaunchFailed = false) }
            },
            onLaunchFailed = {
                Toast.makeText(context, R.string.toast_all_files_permission_denied, Toast.LENGTH_SHORT).show()
                onUpdateDialogState {
                    it.copy(returningFromAllFiles = false, allFilesLaunchFailed = true, pendingFolderEncoded = null)
                }
            },
            onDismiss = {
                onUpdateDialogState { state ->
                    val cancelled = !state.returningFromAllFiles && !state.allFilesLaunchFailed
                    if (cancelled) {
                        Toast.makeText(context, R.string.toast_all_files_permission_denied, Toast.LENGTH_SHORT).show()
                    }
                    state.copy(
                        showAllFilesDialog = false,
                        allFilesLaunchFailed = false,
                        pendingFolderEncoded = if (state.returningFromAllFiles) state.pendingFolderEncoded else null
                    )
                }
            }
        )
    }
}

@Composable
private fun OnboardingAuthDialogs(
    dialogState: OnboardingDialogState,
    authState: OnboardingDialogAuthState,
    actions: OnboardingDialogActions
) {
    if (dialogState.showSignInWebView && !authState.hardenedMode) {
        GoogleSignInWebViewDialog(
            onDismiss = { actions.onUpdateDialogState { it.copy(showSignInWebView = false) } },
            onTokenCaptured = { token ->
                actions.onUpdateDialogState {
                    it.copy(showSignInWebView = false, pendingWebViewSubmit = true, submitInFlight = true)
                }
                actions.onSubmitToken(token)
            }
        )
    }
    val showWebViewErr = dialogState.pendingWebViewSubmit &&
        !dialogState.showManualTokenDialog &&
        !dialogState.showAddAccountDialog
    if (showWebViewErr && authState.addAccountError != null) {
        OnboardingAuthErrorDialog(
            errorMessage = authState.addAccountError,
            hardenedMode = authState.hardenedMode,
            onRetry = {
                actions.onClearAddAccountError()
                actions.onUpdateDialogState {
                    if (authState.hardenedMode) it.copy(pendingWebViewSubmit = false, showManualTokenDialog = true)
                    else it.copy(showSignInWebView = true)
                }
            },
            onDismiss = {
                actions.onClearAddAccountError()
                actions.onUpdateDialogState { it.copy(pendingWebViewSubmit = false) }
            }
        )
    }
    if (dialogState.showManualTokenDialog || dialogState.showAddAccountDialog) {
        OnboardingAddAccountDialogHost(
            isManualOnly = dialogState.showManualTokenDialog || authState.hardenedMode,
            authState = authState,
            actions = actions
        )
    }
}

@Composable
private fun OnboardingAddAccountDialogHost(
    isManualOnly: Boolean,
    authState: OnboardingDialogAuthState,
    actions: OnboardingDialogActions
) {
    AddAccountDialog(
        onDismiss = {
            if (!authState.isAddingAccount) {
                actions.onClearAddAccountError()
                actions.onUpdateDialogState {
                    it.copy(showManualTokenDialog = false, showAddAccountDialog = false)
                }
            }
        },
        onSubmitToken = { token ->
            actions.onUpdateDialogState { it.copy(submitInFlight = true) }
            actions.onSubmitToken(token)
        },
        onSubmitCredential = { cred ->
            actions.onUpdateDialogState { it.copy(submitInFlight = true) }
            actions.onSubmitCredential(cred)
        },
        onClearError = actions.onClearAddAccountError,
        isLoading = authState.isAddingAccount,
        errorMessage = authState.addAccountError,
        hasAcknowledgedAccountRisk = authState.hasAcknowledgedRisk,
        onAcknowledgeRisk = actions.onAcknowledgeAccountRisk,
        isManualOnly = isManualOnly
    )
}

@Composable
private fun OnboardingAuthErrorDialog(
    errorMessage: String,
    hardenedMode: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    ExpressiveAlertDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Rounded.ErrorOutline,
        title = stringResource(R.string.dialog_auth_error_title),
        tone = ExpressiveDialogTone.ERROR,
        isDestructiveConfirm = false,
        confirmText = stringResource(if (hardenedMode) R.string.btn_paste_token_manual else R.string.btn_try_again),
        onConfirm = onRetry,
        dismissText = stringResource(R.string.btn_cancel),
        onDismissAction = onDismiss
    ) {
        ExpressiveDialogCallout(tone = ExpressiveDialogTone.ERROR) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

private fun handleHardenedModeToggle(
    context: Context,
    enabled: Boolean,
    canDisableWithoutAuth: Boolean,
    onApplyHardenedMode: (Boolean) -> Unit
) {
    if (enabled) {
        onApplyHardenedMode(true)
        return
    }
    if (canDisableWithoutAuth) {
        onApplyHardenedMode(false)
        return
    }
    val activity = context.findActivity() ?: return
    HardenedAuthGate.authenticate(
        activity = activity,
        title = context.getString(R.string.hardened_auth_disable_title),
        subtitle = context.getString(R.string.hardened_auth_disable_subtitle),
        onAuthenticated = { onApplyHardenedMode(false) }
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Suppress("LongParameterList")
private fun handleOnboardingFolderToggle(
    context: Context,
    viewModel: MainViewModel,
    folder: BackupFolder,
    enabled: Boolean,
    selectedEmail: String?,
    onRequestAllFiles: (String) -> Unit
) {
    val effectiveEmail = folder.accountEmail ?: selectedEmail
    val existingMatch = viewModel.settings.value.folders.firstOrNull {
        SettingsRepository.matchesFolderPath(it.path, folder.path) &&
            (it.accountEmail.isNullOrBlank() || it.accountEmail.equals(effectiveEmail, ignoreCase = true))
    }
    if (enabled && requiresAllFilesPermission(context, folder.path)) {
        onRequestAllFiles(encodePendingOnboardingFolder(folder, effectiveEmail))
    } else if (existingMatch != null) {
        viewModel.toggleFolder(existingMatch.path, existingMatch.accountEmail, enabled)
    } else if (enabled) {
        viewModel.addFolder(folder.copy(enabled = true, accountEmail = effectiveEmail))
    }
}

private fun applyPendingFolderAfterAllFilesReturn(
    context: Context,
    viewModel: MainViewModel,
    encoded: String?
) {
    val decoded = encoded?.let { decodePendingOnboardingFolder(it) } ?: return
    if (requiresAllFilesPermission(context, decoded.path)) {
        Toast.makeText(context, R.string.toast_all_files_permission_denied, Toast.LENGTH_SHORT).show()
        return
    }
    val existing = viewModel.settings.value.folders.firstOrNull {
        SettingsRepository.matchesFolderPath(it.path, decoded.path) &&
            (it.accountEmail.isNullOrBlank() || it.accountEmail.equals(decoded.email, ignoreCase = true))
    }
    if (existing != null) {
        viewModel.toggleFolder(existing.path, existing.accountEmail, true)
    } else {
        viewModel.addFolder(
            BackupFolder(path = decoded.path, displayName = decoded.displayName, enabled = true, accountEmail = decoded.email)
        )
    }
}

private fun buildOnboardingPermissionRequest(): Array<String> = buildList {
    addAll(mediaReadPermissionsForSdk())
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

private fun launchBatteryOptimizationIntent(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {}
    }
}

private fun checkNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
