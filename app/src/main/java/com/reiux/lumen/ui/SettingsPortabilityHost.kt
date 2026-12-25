package com.reiux.lumen.ui

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reiux.lumen.R
import com.reiux.lumen.data.repository.ConfigImportPreview
import com.reiux.lumen.data.repository.ConfigPortabilityManager
import com.reiux.lumen.data.repository.FreeUpSpaceUiState
import com.reiux.lumen.data.repository.ReclaimCandidate
import com.reiux.lumen.data.repository.ReclaimScanResult
import com.reiux.lumen.ui.components.ExpressiveAlertDialog
import com.reiux.lumen.ui.components.ExpressiveFilterChip
import com.reiux.lumen.ui.components.FreeUpSpaceBottomSheet
import com.reiux.lumen.ui.screens.BackupPolicyCallbacks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun rememberSettingsPolicyCallbacks(
    activity: Activity,
    viewModel: MainViewModel,
    selectedAccountEmail: String?,
    onOpenYearInLumen: () -> Unit = {},
    onOpenTripAlbum: () -> Unit = {}
): BackupPolicyCallbacks {
    val scope = rememberCoroutineScope()
    var showFreeUpSheet by remember { mutableStateOf(false) }
    var isScanningReclaim by remember { mutableStateOf(false) }
    var reclaimResult by remember { mutableStateOf<ReclaimScanResult?>(null) }
    var pendingImportPreview by remember { mutableStateOf<ConfigImportPreview?>(null) }

    LaunchedEffect(showFreeUpSheet, selectedAccountEmail) {
        if (!showFreeUpSheet) return@LaunchedEffect
        if (selectedAccountEmail == null) {
            reclaimResult = null
            isScanningReclaim = false
            return@LaunchedEffect
        }
        isScanningReclaim = true
        reclaimResult = null
        reclaimResult = viewModel.scanReclaimableSpace()
        isScanningReclaim = false
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) writeExportedConfig(scope, activity, viewModel, uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) parseImportForConfirmation(scope, activity, viewModel, uri) { pendingImportPreview = it }
    }

    SettingsPortabilityOverlays(
        showFreeUpSheet = showFreeUpSheet,
        isScanningReclaim = isScanningReclaim,
        hasAccount = selectedAccountEmail != null,
        reclaimResult = reclaimResult,
        pendingImportPreview = pendingImportPreview,
        onDismissFreeUp = { showFreeUpSheet = false },
        onUpdateReclaimResult = { reclaimResult = it },
        onReverifyBatch = { batch -> viewModel.reverifyReclaimBatch(batch) },
        onDismissImport = { pendingImportPreview = null },
        onConfirmImport = { preview, replaceFolders, allowDeleteAfterBackup ->
            pendingImportPreview = null
            val safeAllowDelete = allowDeleteAfterBackup && !viewModel.settings.value.hardenedMode
            applyConfirmedImport(activity, viewModel, preview, replaceFolders, safeAllowDelete)
        }
    )

    return remember(viewModel, onOpenYearInLumen, onOpenTripAlbum) {
        buildPolicyCallbacks(
            activity = activity,
            viewModel = viewModel,
            onOpenFreeUp = { showFreeUpSheet = true },
            onLaunchExport = { exportLauncher.launch(it) },
            onLaunchImport = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
            onOpenYearInLumen = onOpenYearInLumen,
            onOpenTripAlbum = onOpenTripAlbum
        )
    }
}

@Suppress("LongParameterList")
private fun buildPolicyCallbacks(
    activity: Activity,
    viewModel: MainViewModel,
    onOpenFreeUp: () -> Unit,
    onLaunchExport: (String) -> Unit,
    onLaunchImport: () -> Unit,
    onOpenYearInLumen: () -> Unit,
    onOpenTripAlbum: () -> Unit
): BackupPolicyCallbacks = BackupPolicyCallbacks(
    onUpdateSkipMeteredNetworks = { viewModel.updateSkipMeteredNetworks(it) },
    onUpdateMinBatteryPercent = { viewModel.updateMinBatteryPercent(it) },
    onUpdateQuietHours = { enabled, start, end -> viewModel.updateQuietHours(enabled, start, end) },
    onUpdateHardenedMode = { next ->
        if (next) {
            viewModel.updateHardenedMode(true)
        } else {
            com.reiux.lumen.util.HardenedAuthGate.authenticate(
                activity = activity,
                title = activity.getString(R.string.hardened_auth_disable_title),
                subtitle = activity.getString(R.string.hardened_auth_disable_subtitle),
                onAuthenticated = { viewModel.updateHardenedMode(false) }
            )
        }
    },
    onOpenFreeUpSpace = {
        if (viewModel.settings.value.hardenedMode) {
            Toast.makeText(activity, activity.getString(R.string.hardened_mode_cleanup_locked), Toast.LENGTH_SHORT).show()
        } else {
            onOpenFreeUp()
        }
    },
    onExportConfig = {
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val fileName = "lumen-config-$stamp.json"
        if (viewModel.settings.value.hardenedMode) {
            com.reiux.lumen.util.HardenedAuthGate.authenticate(
                activity = activity,
                title = activity.getString(R.string.hardened_auth_export_title),
                subtitle = activity.getString(R.string.hardened_auth_export_subtitle),
                onAuthenticated = { onLaunchExport(fileName) }
            )
        } else {
            onLaunchExport(fileName)
        }
    },
    onImportConfig = {
        if (viewModel.settings.value.hardenedMode) {
            Toast.makeText(activity, activity.getString(R.string.hardened_mode_import_locked), Toast.LENGTH_SHORT).show()
        } else {
            onLaunchImport()
        }
    },
    onOpenYearInLumen = onOpenYearInLumen,
    onOpenTripAlbum = onOpenTripAlbum
)

@Suppress("LongParameterList")
@Composable
private fun SettingsPortabilityOverlays(
    showFreeUpSheet: Boolean,
    isScanningReclaim: Boolean,
    hasAccount: Boolean,
    reclaimResult: ReclaimScanResult?,
    pendingImportPreview: ConfigImportPreview?,
    onDismissFreeUp: () -> Unit,
    onUpdateReclaimResult: (ReclaimScanResult?) -> Unit,
    onReverifyBatch: suspend (List<ReclaimCandidate>) -> List<ReclaimCandidate>,
    onDismissImport: () -> Unit,
    onConfirmImport: (ConfigImportPreview, Boolean, Boolean) -> Unit
) {
    if (showFreeUpSheet) {
        FreeUpSpaceBottomSheet(
            state = FreeUpSpaceUiState(isScanningReclaim, hasAccount, reclaimResult),
            onDismiss = onDismissFreeUp,
            onTrashComplete = { trashedPaths, _ ->
                onUpdateReclaimResult(reclaimResult?.withoutTrashedPaths(trashedPaths))
            },
            onReverifyBatch = onReverifyBatch
        )
    }

    pendingImportPreview?.let { preview ->
        ConfigImportConfirmDialog(
            preview = preview,
            onDismiss = onDismissImport,
            onConfirm = { replaceFolders, allowDeleteAfterBackup ->
                onConfirmImport(preview, replaceFolders, allowDeleteAfterBackup)
            }
        )
    }
}

@Composable
private fun ConfigImportConfirmDialog(
    preview: ConfigImportPreview,
    onDismiss: () -> Unit,
    onConfirm: (replaceExistingFolders: Boolean, allowDeleteAfterBackup: Boolean) -> Unit
) {
    var replaceFolders by remember { mutableStateOf(false) }
    var allowAutoDelete by remember { mutableStateOf(false) }
    val asksAutoDelete = !com.reiux.lumen.util.HardenedModePolicy.isEnabled &&
        (preview.requestsGlobalDeleteAfterBackup || preview.foldersRequestingDeleteAfterBackup > 0)

    ExpressiveAlertDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Rounded.FileOpen,
        title = stringResource(R.string.config_import_confirm_title),
        confirmText = stringResource(R.string.config_import_action),
        onConfirm = { onConfirm(replaceFolders, allowAutoDelete) },
        dismissText = stringResource(R.string.btn_cancel)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = stringResource(
                    R.string.config_import_confirm_summary,
                    preview.folders.size,
                    preview.albums.size
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (preview.folders.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ExpressiveFilterChip(
                        selected = !replaceFolders,
                        onClick = { replaceFolders = false },
                        label = { Text(stringResource(R.string.config_import_merge_folders)) }
                    )
                    ExpressiveFilterChip(
                        selected = replaceFolders,
                        onClick = { replaceFolders = true },
                        label = { Text(stringResource(R.string.config_import_replace_folders)) }
                    )
                }
            }
            if (asksAutoDelete) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = allowAutoDelete, onCheckedChange = { allowAutoDelete = it })
                    Text(
                        text = stringResource(R.string.config_import_allow_auto_delete),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

private fun applyConfirmedImport(
    activity: Activity,
    viewModel: MainViewModel,
    preview: ConfigImportPreview,
    replaceFolders: Boolean,
    allowDeleteAfterBackup: Boolean
) {
    val summary = viewModel.applyImportedConfig(preview, replaceFolders, allowDeleteAfterBackup)
    Toast.makeText(
        activity,
        activity.getString(R.string.config_import_success, summary.foldersImported, summary.albumsImported),
        Toast.LENGTH_LONG
    ).show()
}

private fun writeExportedConfig(scope: CoroutineScope, activity: Activity, viewModel: MainViewModel, uri: Uri) {
    scope.launch {
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val json = viewModel.exportConfigJson()
                activity.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Unable to open output stream")
            }
        }
        val msg = res.fold(
            onSuccess = { activity.getString(R.string.config_export_success) },
            onFailure = { activity.getString(R.string.config_portability_failed, it.message ?: "error") }
        )
        Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
    }
}

private fun parseImportForConfirmation(
    scope: CoroutineScope,
    activity: Activity,
    viewModel: MainViewModel,
    uri: Uri,
    onPreviewReady: (ConfigImportPreview) -> Unit
) {
    scope.launch {
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val text = activity.contentResolver.openInputStream(uri)?.use { input ->
                    ConfigPortabilityManager.readBoundedUtf8Stream(input)
                } ?: error("Unable to read config file")
                viewModel.parseImportedConfigPreview(text).getOrThrow()
            }
        }
        res.onSuccess(onPreviewReady).onFailure { err ->
            Toast.makeText(
                activity,
                activity.getString(R.string.config_portability_failed, err.message ?: "error"),
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
