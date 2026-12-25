package com.reiux.lumen.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.reiux.lumen.LumenApplication
import com.reiux.lumen.MainActivity
import com.reiux.lumen.R
import com.reiux.lumen.data.model.BackupSurfaceInput
import com.reiux.lumen.data.model.BackupSurfaceSnapshot
import com.reiux.lumen.data.model.BackupSurfaceState
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.model.computeBackupSurfaceSnapshot
import com.reiux.lumen.util.DeviceConditions
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.mediaPermissionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class LumenSyncTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var listenJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
        val app = applicationContext as? LumenApplication ?: return
        listenJob?.cancel()
        listenJob = scope.launch {
            combine(
                combine(
                    app.uploadRepository.isUploading,
                    app.uploadRepository.isPaused,
                    app.uploadRepository.conditionNotice,
                    app.uploadRepository.accountBlock,
                    app.uploadRepository.queue
                ) { _, _, _, _, _ -> Unit },
                combine(
                    app.accountRepository.selectedAccount,
                    app.accountRepository.accounts,
                    app.isHeadlessScanActive
                ) { _, _, _ -> Unit }
            ) { _, _ -> Unit }.collect {
                updateTileState()
            }
        }
    }

    override fun onStopListening() {
        listenJob?.cancel()
        listenJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext as? LumenApplication ?: return
        val snapshot = buildSnapshot(app)

        when (snapshot.state) {
            BackupSurfaceState.NO_ACCOUNT,
            BackupSurfaceState.PERMISSION_REQUIRED,
            BackupSurfaceState.ACCOUNT_BLOCKED -> openAppForResolution()

            BackupSurfaceState.PAUSED,
            BackupSurfaceState.SYNCING,
            BackupSurfaceState.WAITING_CONDITION,
            BackupSurfaceState.IDLE -> runUnlocked {
                handleUnlockedStateAction(app, buildSnapshot(app))
            }
        }
    }

    private fun runUnlocked(action: () -> Unit) {
        if (isLocked) {
            unlockAndRun(action)
        } else {
            action()
        }
    }

    private fun handleUnlockedStateAction(app: LumenApplication, snapshot: BackupSurfaceSnapshot) {
        when (snapshot.state) {
            BackupSurfaceState.PAUSED -> {
                if (!DeviceConditions.isInternetAvailable(this)) {
                    Toast.makeText(this, getString(R.string.backup_offline_toast), Toast.LENGTH_SHORT).show()
                    updateTileState()
                    return
                }
                val account = app.accountRepository.selectedAccount.value
                    ?: app.accountRepository.accounts.value.firstOrNull()
                if (account != null) {
                    val settings = app.settingsRepository.settings.value
                    app.startedFromBootBroadcast = false
                    app.uploadRepository.resumeQueue(
                        account = account,
                        storageSaver = settings.storageSaverQuality,
                        useQuota = settings.useQuota
                    )
                }
                updateTileState()
            }

            BackupSurfaceState.SYNCING,
            BackupSurfaceState.WAITING_CONDITION -> {
                app.uploadRepository.pauseQueue()
                updateTileState()
            }

            BackupSurfaceState.IDLE -> {
                if (!DeviceConditions.isInternetAvailable(this)) {
                    Toast.makeText(this, getString(R.string.backup_offline_toast), Toast.LENGTH_SHORT).show()
                    updateTileState()
                    return
                }
                app.startedFromBootBroadcast = false
                app.startHeadlessManualSync()
                updateTileState()
            }

            else -> openAppForResolution()
        }
    }

    private fun openAppForResolution() {
        val launch = {
            val intent = Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    REQUEST_CODE_TILE_SYNC,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                startActivityAndCollapseLegacy(intent)
            }
        }
        if (isLocked) {
            unlockAndRun(launch)
        } else {
            launch()
        }
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun startActivityAndCollapseLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    override fun onDestroy() {
        listenJob?.cancel()
        listenJob = null
        scope.cancel()
        super.onDestroy()
    }

    private fun buildSnapshot(app: LumenApplication): BackupSurfaceSnapshot {
        val selectedAccount = app.accountRepository.selectedAccount.value
            ?: app.accountRepository.accounts.value.firstOrNull()
        val hasAccount = selectedAccount != null
        val block = selectedAccount?.email?.let { app.uploadRepository.peekAccountBlock(it) }
        val pendingCount = app.uploadRepository.queue.value.count {
            it.status == UploadStatus.QUEUED ||
                it.status == UploadStatus.HASHING ||
                it.status == UploadStatus.CHECKING ||
                it.status == UploadStatus.UPLOADING ||
                it.status == UploadStatus.COMMITTING
        }
        return computeBackupSurfaceSnapshot(
            BackupSurfaceInput(
                hasAccount = hasAccount,
                mediaPermissionState = mediaPermissionState(),
                accountBlock = block,
                isUploading = app.uploadRepository.isUploading.value,
                isPaused = app.uploadRepository.isPaused.value,
                conditionNotice = app.uploadRepository.conditionNotice.value,
                pendingCount = pendingCount,
                activeFileName = app.uploadRepository.currentUploadingItem.value?.fileName
            )
        )
    }

    private data class TilePresentation(
        val state: Int,
        val label: String,
        val subtitle: String
    )

    private fun updateTileState() {
        val tile = qsTile ?: return
        val app = applicationContext as? LumenApplication ?: return
        val presentation = resolveTilePresentation(
            snapshot = buildSnapshot(app),
            scanning = app.isHeadlessScanActive.value
        )

        tile.icon = android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_lumen_glyph)
        tile.label = presentation.label
        tile.state = presentation.state
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = presentation.subtitle
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            tile.stateDescription = "${presentation.label} — ${presentation.subtitle}"
        }
        tile.updateTile()
    }

    private fun resolveTilePresentation(snapshot: BackupSurfaceSnapshot, scanning: Boolean): TilePresentation {
        val appTileLabel = getString(R.string.qs_tile_sync_label)
        if (scanning && snapshot.state == BackupSurfaceState.IDLE) {
            return TilePresentation(Tile.STATE_ACTIVE, getString(R.string.qs_tile_scanning), appTileLabel)
        }
        return when (snapshot.state) {
            BackupSurfaceState.PAUSED -> TilePresentation(
                Tile.STATE_INACTIVE,
                getString(R.string.widget_chip_paused),
                getString(R.string.backup_paused_title)
            )
            BackupSurfaceState.WAITING_CONDITION -> TilePresentation(
                Tile.STATE_INACTIVE,
                getString(R.string.widget_chip_waiting),
                snapshot.conditionNotice ?: appTileLabel
            )
            BackupSurfaceState.SYNCING -> {
                val base = getString(R.string.widget_chip_syncing)
                val label = if (snapshot.pendingCount > 0) "$base (${snapshot.pendingCount})" else getString(R.string.qs_tile_syncing)
                TilePresentation(Tile.STATE_ACTIVE, label, appTileLabel)
            }
            BackupSurfaceState.NO_ACCOUNT ->
                TilePresentation(Tile.STATE_UNAVAILABLE, getString(R.string.qs_tile_no_account), appTileLabel)
            BackupSurfaceState.ACCOUNT_BLOCKED ->
                TilePresentation(Tile.STATE_INACTIVE, getString(R.string.widget_chip_attention), getString(R.string.qs_tile_blocked))
            BackupSurfaceState.PERMISSION_REQUIRED ->
                TilePresentation(Tile.STATE_INACTIVE, getString(R.string.qs_tile_permission_needed), appTileLabel)
            BackupSurfaceState.IDLE ->
                TilePresentation(Tile.STATE_INACTIVE, appTileLabel, getString(R.string.qs_tile_idle))
        }
    }

    companion object {
        private const val REQUEST_CODE_TILE_SYNC = 201

        fun requestTileUpdate(context: Context) {
            try {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, LumenSyncTileService::class.java)
                )
            } catch (e: Exception) {
                LumenLogger.d("Service") { "QS tile requestListeningState skipped: ${e.message}" }
            }
        }
    }
}
