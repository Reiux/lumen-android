package com.reiux.lumen.widget

import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.glance.GlanceId
import androidx.glance.GlanceTheme
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale

internal enum class WidgetTone { NEUTRAL, ACTIVE, ATTENTION }

internal data class WidgetFolderItem(
    val displayName: String,
    val isEnabled: Boolean
)

internal data class WidgetPresentation(
    val statusText: String,
    val actionLabelRes: Int,
    val isActiveAccent: Boolean,
    val chipLabelRes: Int = R.string.widget_chip_ready,
    val actionIconRes: Int = R.drawable.ic_widget_sync,
    val tone: WidgetTone = if (isActiveAccent) WidgetTone.ACTIVE else WidgetTone.NEUTRAL,
    val opensAppDirectly: Boolean = false,
    val showProgressBar: Boolean = false,
    val progressFraction: Float? = null
)

internal data class WidgetStateExtra(
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val enabledFoldersCount: Int = 0,
    val folders: List<WidgetFolderItem> = emptyList(),
    val autoBackupEnabled: Boolean = false,
    val activeEventTitle: String? = null,
    val accountLabel: String? = null,
    val transientFeedback: String? = null,
    val totalBackedUpCount: Int = 0,
    val totalBackedUpBytes: Long = 0L
)

internal data class WidgetUiModel(
    val appTitle: String,
    val chipLabel: String,
    val compactTitle: String,
    val compactSubtitle: String,
    val headline: String,
    val subtitle: String,
    val eventBadgeText: String?,
    val accountLabel: String?,
    val backedUpValue: String,
    val backedUpLabel: String,
    val autoBackupEnabled: Boolean,
    val autoStatusValue: String,
    val autoStatusLabel: String,
    val foldersSectionTitle: String,
    val foldersEmptyBody: String,
    val folderActiveLabel: String,
    val folderOffLabel: String,
    val folders: List<WidgetFolderItem>,
    val compactActionLabel: String,
    val cardActionLabel: String,
    val pickLabel: String,
    val actionIconRes: Int,
    val tone: WidgetTone,
    val showProgressBar: Boolean,
    val progressFraction: Float?,
    val openAppAction: Action,
    val pickMediaAction: Action,
    val toggleAutoBackupAction: Action,
    val primaryAction: Action,
    val showPickAction: Boolean
)

class LumenBackupWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = readCurrentSnapshot(context)
        val extra = readStateExtra(context)
        val isScanning = (context.applicationContext as? LumenApplication)?.isHeadlessScanActive?.value == true
        val presentation = resolveWidgetPresentation(snapshot, isScanning, extra) { context.getString(it) }
        val model = buildWidgetUiModel(context, snapshot, extra, presentation)

        provideContent {
            GlanceTheme {
                LumenWidgetContent(model = model)
            }
        }
    }

    companion object {
        internal fun buildOpenAppIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }

        internal fun buildPickMediaIntent(context: Context): Intent {
            val app = context.applicationContext as? LumenApplication
            val token = app?.settingsRepository?.getOrCreateInternalLaunchToken()
            return Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (!token.isNullOrBlank()) {
                    putExtra("action", "shortcut_pick")
                    putExtra("internal_token", token)
                }
            }
        }

        internal fun readCurrentSnapshot(context: Context): BackupSurfaceSnapshot {
            val app = context.applicationContext as? LumenApplication
                ?: return BackupSurfaceSnapshot(BackupSurfaceState.NO_ACCOUNT, 0)
            val selectedAccount = app.accountRepository.selectedAccount.value
                ?: app.accountRepository.accounts.value.firstOrNull()
            val block = selectedAccount?.email?.let { app.uploadRepository.peekAccountBlock(it) }
            val pendingCount = app.uploadRepository.queue.value.count { isPendingUploadStatus(it.status) }
            return computeBackupSurfaceSnapshot(
                BackupSurfaceInput(
                    hasAccount = selectedAccount != null,
                    mediaPermissionState = context.mediaPermissionState(),
                    accountBlock = block,
                    isUploading = app.uploadRepository.isUploading.value,
                    isPaused = app.uploadRepository.isPaused.value,
                    conditionNotice = app.uploadRepository.conditionNotice.value,
                    pendingCount = pendingCount,
                    activeFileName = if (app.settingsRepository.settings.value.hardenedMode) {
                        null
                    } else {
                        app.uploadRepository.currentUploadingItem.value?.fileName
                    }
                )
            )
        }

        internal suspend fun readStateExtra(context: Context): WidgetStateExtra {
            val app = context.applicationContext as? LumenApplication ?: return WidgetStateExtra()
            val queue = app.uploadRepository.queue.value
            val allAccounts = app.accountRepository.accounts.value
            val account = app.accountRepository.selectedAccount.value ?: allAccounts.firstOrNull()
            val signedInEmails = allAccounts.map { it.email.lowercase() }.toSet()
            val currentSettings = app.settingsRepository.settings.value
            val visibleFolders = currentSettings.folders.filter { folder ->
                folder.accountEmail.isNullOrBlank() ||
                    signedInEmails.isEmpty() ||
                    folder.accountEmail.lowercase() in signedInEmails
            }
            val nowMs = System.currentTimeMillis()
            val activeEvent = currentSettings.activeAlbumOverride?.takeIf {
                it.isActive(nowMs) && (it.accountEmail == null || it.accountEmail.equals(account?.email, ignoreCase = true))
            }?.albumTitle
            val stats = try {
                app.uploadRepository.queryBackupStats(Calendar.getInstance().get(Calendar.YEAR))
            } catch (_: Exception) {
                null
            }
            val hardened = currentSettings.hardenedMode
            val enabledFoldersCount = visibleFolders.count { it.enabled }
            val widgetFolders = if (hardened) {
                if (visibleFolders.isEmpty()) emptyList()
                else listOf(WidgetFolderItem(context.getString(R.string.hardened_widget_folders_redacted, enabledFoldersCount), enabledFoldersCount > 0))
            } else {
                visibleFolders
                    .sortedByDescending { it.enabled }
                    .take(6)
                    .map { WidgetFolderItem(it.displayName, it.enabled) }
            }
            return WidgetStateExtra(
                completedCount = queue.count { it.status == UploadStatus.COMPLETED },
                failedCount = queue.count { it.status == UploadStatus.FAILED },
                enabledFoldersCount = enabledFoldersCount,
                folders = widgetFolders,
                autoBackupEnabled = currentSettings.autoBackupEnabled,
                activeEventTitle = if (hardened) null else activeEvent,
                accountLabel = if (hardened) context.getString(R.string.hardened_header_badge) else account?.email?.substringBefore('@'),
                transientFeedback = app.widgetTransientMessage.value,
                totalBackedUpCount = stats?.totalItems ?: 0,
                totalBackedUpBytes = stats?.totalBytes ?: 0L
            )
        }

        internal fun resolveWidgetPresentation(
            snapshot: BackupSurfaceSnapshot,
            isScanning: Boolean,
            extra: WidgetStateExtra = WidgetStateExtra(),
            getString: (Int) -> String
        ): WidgetPresentation {
            if (isScanning && snapshot.state == BackupSurfaceState.IDLE) {
                return WidgetPresentation(
                    statusText = getString(R.string.qs_tile_scanning),
                    actionLabelRes = R.string.widget_action_open,
                    isActiveAccent = true,
                    chipLabelRes = R.string.widget_chip_syncing,
                    actionIconRes = R.drawable.ic_widget_open,
                    tone = WidgetTone.ACTIVE,
                    opensAppDirectly = true,
                    showProgressBar = true,
                    progressFraction = null
                )
            }
            return when (snapshot.state) {
                BackupSurfaceState.SYNCING -> buildSyncingPresentation(snapshot, extra, getString)
                BackupSurfaceState.PAUSED -> WidgetPresentation(
                    statusText = getString(R.string.backup_paused_title),
                    actionLabelRes = R.string.widget_action_resume,
                    isActiveAccent = false,
                    chipLabelRes = R.string.widget_chip_paused,
                    actionIconRes = R.drawable.ic_widget_play,
                    tone = WidgetTone.NEUTRAL
                )
                BackupSurfaceState.WAITING_CONDITION -> WidgetPresentation(
                    statusText = snapshot.conditionNotice ?: getString(R.string.qs_tile_syncing),
                    actionLabelRes = R.string.widget_action_pause,
                    isActiveAccent = false,
                    chipLabelRes = R.string.widget_chip_waiting,
                    actionIconRes = R.drawable.ic_widget_pause,
                    tone = WidgetTone.NEUTRAL
                )
                BackupSurfaceState.NO_ACCOUNT -> buildAttentionPresentation(getString(R.string.qs_tile_no_account))
                BackupSurfaceState.ACCOUNT_BLOCKED -> buildAttentionPresentation(getString(R.string.qs_tile_blocked))
                BackupSurfaceState.PERMISSION_REQUIRED ->
                    buildAttentionPresentation(getString(R.string.qs_tile_permission_needed))
                BackupSurfaceState.IDLE -> buildIdlePresentation(extra, getString)
            }
        }

        private fun buildIdlePresentation(
            extra: WidgetStateExtra,
            getString: (Int) -> String
        ): WidgetPresentation {
            if (extra.failedCount > 0 && extra.transientFeedback == null) {
                return WidgetPresentation(
                    statusText = getString(R.string.widget_status_failed).replace("%1\$d", extra.failedCount.toString()),
                    actionLabelRes = R.string.widget_action_retry,
                    isActiveAccent = false,
                    chipLabelRes = R.string.widget_chip_attention,
                    actionIconRes = R.drawable.ic_widget_sync,
                    tone = WidgetTone.ATTENTION
                )
            }
            if (extra.enabledFoldersCount == 0 && extra.transientFeedback == null) {
                return WidgetPresentation(
                    statusText = getString(R.string.widget_status_no_folders),
                    actionLabelRes = R.string.widget_action_add_folders,
                    isActiveAccent = false,
                    chipLabelRes = R.string.widget_chip_ready,
                    actionIconRes = R.drawable.ic_widget_open,
                    tone = WidgetTone.NEUTRAL,
                    opensAppDirectly = true
                )
            }
            return WidgetPresentation(
                statusText = extra.transientFeedback ?: getString(R.string.qs_tile_idle),
                actionLabelRes = R.string.widget_action_sync,
                isActiveAccent = false,
                chipLabelRes = R.string.widget_chip_ready,
                actionIconRes = R.drawable.ic_widget_sync,
                tone = WidgetTone.NEUTRAL
            )
        }

        private fun buildSyncingPresentation(
            snapshot: BackupSurfaceSnapshot,
            extra: WidgetStateExtra,
            getString: (Int) -> String
        ): WidgetPresentation {
            val base = getString(R.string.qs_tile_syncing)
            val label = if (snapshot.pendingCount > 0) "$base (${snapshot.pendingCount})" else base
            val total = extra.completedCount + snapshot.pendingCount
            val fraction = if (total > 0) (extra.completedCount.toFloat() / total.toFloat()).coerceIn(0.05f, 1f) else null
            return WidgetPresentation(
                statusText = label,
                actionLabelRes = R.string.widget_action_pause,
                isActiveAccent = true,
                chipLabelRes = R.string.widget_chip_syncing,
                actionIconRes = R.drawable.ic_widget_pause,
                tone = WidgetTone.ACTIVE,
                showProgressBar = true,
                progressFraction = fraction
            )
        }

        private fun buildAttentionPresentation(statusText: String): WidgetPresentation = WidgetPresentation(
            statusText = statusText,
            actionLabelRes = R.string.widget_action_open,
            isActiveAccent = false,
            chipLabelRes = R.string.widget_chip_attention,
            actionIconRes = R.drawable.ic_widget_open,
            tone = WidgetTone.ATTENTION,
            opensAppDirectly = true
        )

        suspend fun requestUpdateAll(context: Context) {
            try {
                LumenBackupWidget().updateAll(context.applicationContext)
            } catch (e: Exception) {
                LumenLogger.d("Widget") { "Glance widget update skipped: ${e.message}" }
            }
        }
    }
}

private fun isPendingUploadStatus(status: UploadStatus): Boolean =
    status == UploadStatus.QUEUED ||
        status == UploadStatus.HASHING ||
        status == UploadStatus.CHECKING ||
        status == UploadStatus.UPLOADING ||
        status == UploadStatus.COMMITTING

private fun buildWidgetUiModel(
    context: Context,
    snapshot: BackupSurfaceSnapshot,
    extra: WidgetStateExtra,
    presentation: WidgetPresentation
): WidgetUiModel {
    val openAction = actionStartActivity(LumenBackupWidget.buildOpenAppIntent(context))
    val primaryAction = if (presentation.opensAppDirectly) openAction else actionRunCallback<LumenWidgetToggleAction>()
    val total = extra.completedCount + snapshot.pendingCount
    val countFormatted = NumberFormat.getIntegerInstance(Locale.getDefault()).format(extra.totalBackedUpCount)
    val isCleanIdle = snapshot.state == BackupSurfaceState.IDLE && extra.failedCount == 0 && extra.transientFeedback == null
    val compactSubtitle = if (extra.totalBackedUpCount > 0) {
        "$countFormatted ${context.getString(R.string.widget_stat_backed_up).lowercase()}"
    } else {
        extra.accountLabel ?: context.getString(R.string.widget_subtitle_tap_open)
    }
    return WidgetUiModel(
        appTitle = context.getString(R.string.app_name),
        chipLabel = context.getString(presentation.chipLabelRes),
        compactTitle = if (isCleanIdle) context.getString(R.string.widget_chip_ready) else presentation.statusText,
        compactSubtitle = compactSubtitle,
        headline = resolveWidgetHeadline(context, snapshot, extra, presentation, total),
        subtitle = buildWidgetSubtitle(context, snapshot, extra, presentation),
        eventBadgeText = extra.activeEventTitle?.takeIf { it.isNotBlank() }?.let { context.getString(R.string.widget_event_prefix, it) },
        accountLabel = extra.accountLabel,
        backedUpValue = countFormatted,
        backedUpLabel = formatBackedUpStatLabel(context, extra.totalBackedUpBytes),
        autoBackupEnabled = extra.autoBackupEnabled,
        autoStatusValue = context.getString(if (extra.autoBackupEnabled) R.string.widget_auto_on else R.string.widget_auto_off),
        autoStatusLabel = context.getString(if (extra.autoBackupEnabled) R.string.widget_auto_tap_pause else R.string.widget_auto_tap_enable),
        foldersSectionTitle = context.getString(R.string.widget_folders_section_title),
        foldersEmptyBody = context.getString(R.string.widget_folders_empty_body),
        folderActiveLabel = context.getString(R.string.widget_folder_state_on),
        folderOffLabel = context.getString(R.string.widget_folder_state_off),
        folders = extra.folders,
        compactActionLabel = context.getString(presentation.actionLabelRes),
        cardActionLabel = context.getString(
            if (presentation.actionLabelRes == R.string.widget_action_sync) R.string.widget_action_sync_now else presentation.actionLabelRes
        ),
        pickLabel = context.getString(R.string.widget_action_pick),
        actionIconRes = presentation.actionIconRes,
        tone = presentation.tone,
        showProgressBar = presentation.showProgressBar,
        progressFraction = presentation.progressFraction,
        openAppAction = openAction,
        pickMediaAction = actionStartActivity(LumenBackupWidget.buildPickMediaIntent(context)),
        toggleAutoBackupAction = actionRunCallback<LumenWidgetToggleAutoBackupAction>(),
        primaryAction = primaryAction,
        showPickAction = snapshot.state != BackupSurfaceState.NO_ACCOUNT &&
            snapshot.state != BackupSurfaceState.ACCOUNT_BLOCKED
    )
}

private fun formatBackedUpStatLabel(context: Context, totalBytes: Long): String =
    if (totalBytes > 0L) {
        "${context.getString(R.string.widget_stat_backed_up)} · ${Formatter.formatShortFileSize(context, totalBytes)}"
    } else {
        context.getString(R.string.widget_stat_backed_up)
    }

private fun resolveWidgetHeadline(
    context: Context,
    snapshot: BackupSurfaceSnapshot,
    extra: WidgetStateExtra,
    presentation: WidgetPresentation,
    total: Int
): String = when {
    snapshot.state == BackupSurfaceState.SYNCING && total > 0 && extra.completedCount > 0 ->
        context.getString(R.string.widget_status_progress, extra.completedCount, total)
    snapshot.state == BackupSurfaceState.IDLE && extra.failedCount == 0 && extra.transientFeedback == null ->
        if (extra.enabledFoldersCount > 0) context.getString(R.string.widget_status_all_caught_up)
        else context.getString(R.string.widget_status_no_folders)
    else -> presentation.statusText
}

private fun formatFolderShort(context: Context, enabledFoldersCount: Int): String = when (enabledFoldersCount) {
    0 -> context.getString(R.string.widget_status_no_folders_hint)
    1 -> context.getString(R.string.widget_subtitle_folder_single)
    else -> context.getString(R.string.widget_subtitle_folders, enabledFoldersCount)
}

private fun buildWidgetSubtitle(
    context: Context,
    snapshot: BackupSurfaceSnapshot,
    extra: WidgetStateExtra,
    presentation: WidgetPresentation
): String {
    if (!snapshot.activeFileName.isNullOrBlank() && snapshot.state == BackupSurfaceState.SYNCING) {
        return snapshot.activeFileName
    }
    if (presentation.tone == WidgetTone.ATTENTION && extra.failedCount == 0) {
        return context.getString(R.string.widget_subtitle_tap_open)
    }
    return formatFolderShort(context, extra.enabledFoldersCount)
}

private suspend fun showWidgetToast(context: Context, message: String) {
    withContext(Dispatchers.Main) {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
    }
}

class LumenWidgetToggleAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? LumenApplication ?: return
        val snapshot = LumenBackupWidget.readCurrentSnapshot(context)
        LumenLogger.i("Widget") { "Toggle action clicked: state=${snapshot.state} pending=${snapshot.pendingCount}" }
        when (snapshot.state) {
            BackupSurfaceState.SYNCING,
            BackupSurfaceState.WAITING_CONDITION -> app.uploadRepository.pauseQueue()

            BackupSurfaceState.PAUSED -> handleResumeFromWidget(context, app)
            BackupSurfaceState.IDLE -> handleIdleOrRetryFromWidget(context, app)

            BackupSurfaceState.NO_ACCOUNT,
            BackupSurfaceState.PERMISSION_REQUIRED,
            BackupSurfaceState.ACCOUNT_BLOCKED -> Unit
        }
        LumenBackupWidget.requestUpdateAll(context)
    }

    private suspend fun handleResumeFromWidget(context: Context, app: LumenApplication) {
        if (!DeviceConditions.isInternetAvailable(context)) {
            val msg = context.getString(R.string.widget_status_offline)
            app.flashWidgetFeedback(msg)
            showWidgetToast(context, msg)
            return
        }
        val account = app.accountRepository.selectedAccount.value
            ?: app.accountRepository.accounts.value.firstOrNull() ?: return
        val s = app.settingsRepository.settings.value
        app.startedFromBootBroadcast = false
        app.uploadRepository.resumeQueue(account, s.storageSaverQuality, s.useQuota)
    }

    private suspend fun handleIdleOrRetryFromWidget(context: Context, app: LumenApplication) {
        if (!DeviceConditions.isInternetAvailable(context)) {
            val msg = context.getString(R.string.widget_status_offline)
            app.flashWidgetFeedback(msg)
            showWidgetToast(context, msg)
            return
        }
        val failedIds = app.uploadRepository.queue.value
            .filter { it.status == UploadStatus.FAILED }
            .mapTo(mutableSetOf()) { it.id }
        if (failedIds.isNotEmpty()) {
            val account = app.accountRepository.selectedAccount.value
                ?: app.accountRepository.accounts.value.firstOrNull() ?: return
            val s = app.settingsRepository.settings.value
            app.startedFromBootBroadcast = false
            app.uploadRepository.retryFailedItems(failedIds)
            app.uploadRepository.startQueue(account, s.storageSaverQuality, s.useQuota)
        } else {
            showWidgetToast(context, context.getString(R.string.widget_toast_scanning))
            app.startedFromBootBroadcast = false
            app.startHeadlessManualSync()
        }
    }
}

class LumenWidgetToggleAutoBackupAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as? LumenApplication ?: return
        val next = !app.settingsRepository.settings.value.autoBackupEnabled
        LumenLogger.i("Widget") { "Auto-backup toggled from widget: next=$next" }
        app.settingsRepository.updateAutoBackup(next)
        val msg = context.getString(if (next) R.string.widget_auto_on_feedback else R.string.widget_auto_off_feedback)
        app.flashWidgetFeedback(msg, durationMs = 3_500L)
        showWidgetToast(context, msg)
    }
}

class LumenWidgetOpenAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        LumenBackupWidget.requestUpdateAll(context)
    }
}

class LumenBackupWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LumenBackupWidget()
}
