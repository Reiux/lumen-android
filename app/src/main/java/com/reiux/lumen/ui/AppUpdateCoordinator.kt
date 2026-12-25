package com.reiux.lumen.ui

import android.content.Context
import android.widget.Toast
import com.reiux.lumen.R
import com.reiux.lumen.data.model.UpdateInfo
import com.reiux.lumen.data.repository.SettingsRepository
import com.reiux.lumen.data.repository.UpdateRepository
import com.reiux.lumen.service.UpdateCheckWorker
import com.reiux.lumen.ui.components.launchApkInstall
import com.reiux.lumen.util.LumenLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class AppUpdateCoordinator(
    private val appContext: Context,
    private val settingsRepo: SettingsRepository,
    private val scope: CoroutineScope
) {
    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateInfo?> = _updateInfo.asStateFlow()

    private val _updateDownloadProgress = MutableStateFlow(-1)
    val updateDownloadProgress: StateFlow<Int> = _updateDownloadProgress.asStateFlow()

    private val _updateDownloadError = MutableStateFlow<String?>(null)
    val updateDownloadError: StateFlow<String?> = _updateDownloadError.asStateFlow()

    private val _showUpdateSheet = MutableStateFlow(false)
    val showUpdateSheet: StateFlow<Boolean> = _showUpdateSheet.asStateFlow()

    private var updateDownloadJob: Job? = null
    private var updateCheckJob: Job? = null
    private var isManualUpdateCheckInFlight = false

    fun presentSimulatedUpdate(info: UpdateInfo) {
        _updateInfo.value = info
        _updateDownloadProgress.value = -1
        _updateDownloadError.value = null
        _showUpdateSheet.value = true
    }

    private fun getCurrentAppVersion(): String = try {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0)?.versionName ?: "1.0.0"
    } catch (_: Exception) {
        "1.0.0"
    }

    fun checkForForegroundUpdateOnResume() {
        val currentSettings = settingsRepo.settings.value
        if (currentSettings.hardenedMode || !currentSettings.autoCheckUpdates || !currentSettings.hasCompletedOnboarding) return
        if (updateDownloadJob?.isActive == true || _showUpdateSheet.value || updateCheckJob?.isActive == true) return

        val pending = settingsRepo.getPendingUpdateInfo()
        val currentVersion = getCurrentAppVersion()
        val now = System.currentTimeMillis()
        if (pending != null) {
            if (!UpdateRepository.isNewerVersion(currentVersion, pending.versionName)) {
                settingsRepo.clearPendingUpdateInfo()
                settingsRepo.clearDismissedUpdate()
                UpdateCheckWorker.cancelUpdateNotification(appContext)
            } else if (pending.downloadUrl.isNotBlank() &&
                UpdateRepository.shouldPromptInAppForUpdate(
                    pending.versionName,
                    settingsRepo.getDismissedUpdateVersion(),
                    settingsRepo.getDismissedUpdateMillis(),
                    now
                )
            ) {
                showUpdatePrompt(pending)
                UpdateCheckWorker.cancelUpdateNotification(appContext)
                return
            }
        }

        if (UpdateRepository.shouldAutoCheck(settingsRepo.getLastForegroundUpdateCheckMillis(), now)) {
            checkAndShowUpdate(forceShow = false, isAutoCheck = true)
        }
    }

    fun openUpdateFromNotification() {
        UpdateCheckWorker.cancelUpdateNotification(appContext)
        if (settingsRepo.settings.value.hardenedMode) {
            Toast.makeText(appContext, appContext.getString(R.string.hardened_mode_updates_blocked), Toast.LENGTH_SHORT).show()
            return
        }
        if (updateDownloadJob?.isActive == true) {
            _showUpdateSheet.value = true
            return
        }

        val currentVersion = getCurrentAppVersion()
        val pending = settingsRepo.getPendingUpdateInfo()
        if (pending != null) {
            if (!UpdateRepository.isNewerVersion(currentVersion, pending.versionName)) {
                settingsRepo.clearPendingUpdateInfo()
                settingsRepo.clearDismissedUpdate()
            } else if (pending.downloadUrl.isNotBlank()) {
                updateCheckJob?.cancel()
                updateCheckJob = null
                isManualUpdateCheckInFlight = false
                showUpdatePrompt(pending)
                return
            }
        }

        checkAndShowUpdate(
            forceShow = false,
            isAutoCheck = false,
            onUpToDate = {
                Toast.makeText(appContext, appContext.getString(R.string.update_up_to_date), Toast.LENGTH_SHORT).show()
            },
            onError = {
                Toast.makeText(appContext, appContext.getString(R.string.update_check_failed), Toast.LENGTH_SHORT).show()
            }
        )
    }

    fun checkAndShowUpdate(
        forceShow: Boolean = false,
        isAutoCheck: Boolean = false,
        onUpToDate: (() -> Unit)? = null,
        onError: (() -> Unit)? = null
    ) {
        if (settingsRepo.settings.value.hardenedMode) {
            if (!isAutoCheck) {
                Toast.makeText(appContext, appContext.getString(R.string.hardened_mode_updates_blocked), Toast.LENGTH_SHORT).show()
            }
            return
        }
        if (updateDownloadJob?.isActive == true) {
            if (!isAutoCheck) _showUpdateSheet.value = true
            return
        }

        if (updateCheckJob?.isActive == true) {
            if (isAutoCheck || isManualUpdateCheckInFlight) return
            updateCheckJob?.cancel()
        }

        if (!isAutoCheck) isManualUpdateCheckInFlight = true

        updateCheckJob = scope.launch {
            try {
                val repo = UpdateRepository()
                val currentVersion = getCurrentAppVersion()
                val info = try {
                    repo.checkForUpdates(currentVersion)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    LumenLogger.e("Updater", tr = e) { "Update check failed" }
                    null
                }

                if (info == null) {
                    withContext(Dispatchers.Main) { onError?.invoke() }
                    return@launch
                }

                val now = System.currentTimeMillis()
                settingsRepo.setLastForegroundUpdateCheckMillis(now)

                // Re-check after network I/O so a download started in the meantime isn't clobbered.
                if (updateDownloadJob?.isActive == true) return@launch

                handleCheckResult(info, currentVersion, now, forceShow, isAutoCheck, onUpToDate)
            } finally {
                if (!isAutoCheck) isManualUpdateCheckInFlight = false
            }
        }
    }

    private suspend fun handleCheckResult(
        info: UpdateInfo,
        currentVersion: String,
        now: Long,
        forceShow: Boolean,
        isAutoCheck: Boolean,
        onUpToDate: (() -> Unit)?
    ) {
        if (info.isUpdateAvailable) {
            settingsRepo.savePendingUpdateInfo(info)
            UpdateCheckWorker.cancelUpdateNotification(appContext)
            val shouldSkipAutoPrompt = isAutoCheck && !UpdateRepository.shouldPromptInAppForUpdate(
                info.versionName,
                settingsRepo.getDismissedUpdateVersion(),
                settingsRepo.getDismissedUpdateMillis(),
                now
            )
            if (!shouldSkipAutoPrompt && info.downloadUrl.isNotBlank()) {
                showUpdatePrompt(info)
            }
            return
        }

        settingsRepo.clearPendingUpdateInfo()
        settingsRepo.clearDismissedUpdate()
        UpdateCheckWorker.cancelUpdateNotification(appContext)
        val newerReleaseMissingApk = info.downloadUrl.isBlank() &&
            UpdateRepository.isNewerVersion(currentVersion, info.versionName)

        when {
            forceShow && info.downloadUrl.isNotBlank() -> showUpdatePrompt(info)
            forceShow || (newerReleaseMissingApk && !isAutoCheck) -> {
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, appContext.getString(R.string.update_no_compatible_apk), Toast.LENGTH_SHORT).show()
                }
            }
            else -> withContext(Dispatchers.Main) { onUpToDate?.invoke() }
        }
    }

    private fun showUpdatePrompt(info: UpdateInfo) {
        _updateInfo.value = info
        _updateDownloadProgress.value = -1
        _updateDownloadError.value = null
        _showUpdateSheet.value = true
    }

    fun dismissUpdateSheet() {
        val currentInfo = _updateInfo.value
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _showUpdateSheet.value = false
        _updateDownloadProgress.value = -1
        _updateDownloadError.value = null
        if (currentInfo != null &&
            currentInfo.isUpdateAvailable &&
            currentInfo.downloadUrl != "mock://update" &&
            currentInfo.versionName.isNotBlank()
        ) {
            settingsRepo.setDismissedUpdate(currentInfo.versionName, System.currentTimeMillis())
            settingsRepo.setLastNotifiedUpdateVersion(currentInfo.versionName)
            UpdateCheckWorker.cancelUpdateNotification(appContext)
        }
    }

    fun startUpdateDownload() {
        if (settingsRepo.settings.value.hardenedMode) {
            _showUpdateSheet.value = false
            Toast.makeText(appContext, appContext.getString(R.string.hardened_mode_updates_blocked), Toast.LENGTH_SHORT).show()
            return
        }
        val info = _updateInfo.value ?: return
        if (info.downloadUrl.isBlank()) {
            val msg = appContext.getString(R.string.update_no_compatible_apk)
            _updateDownloadError.value = msg
            Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
            return
        }
        if (updateDownloadJob?.isActive == true) return
        updateCheckJob?.cancel()
        updateCheckJob = null
        isManualUpdateCheckInFlight = false

        updateDownloadJob = scope.launch {
            _updateDownloadError.value = null
            _updateDownloadProgress.value = 0

            if (info.downloadUrl == "mock://update") {
                runSimulatedDownload()
                return@launch
            }

            val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val safeVersion = info.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val destFile = File(updatesDir, "lumen_update_${safeVersion}.apk")
            try {
                UpdateRepository().downloadUpdate(info.downloadUrl, destFile, info.expectedSha256).collect { p ->
                    _updateDownloadProgress.value = p
                }
                _showUpdateSheet.value = false
                _updateDownloadProgress.value = -1
                launchApkInstall(appContext, destFile)
            } catch (ce: CancellationException) {
                _updateDownloadProgress.value = -1
                throw ce
            } catch (e: Exception) {
                LumenLogger.e("Updater", tr = e) { "Failed to download update" }
                _updateDownloadError.value = e.message?.takeIf { it.isNotBlank() }
                    ?: appContext.getString(R.string.update_download_failed_retry)
                _updateDownloadProgress.value = -1
                Toast.makeText(
                    appContext,
                    "Update download failed: ${e.message ?: "Check network and try again"}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private suspend fun runSimulatedDownload() {
        try {
            for (step in listOf(15, 42, 73, 100)) {
                delay(180L)
                _updateDownloadProgress.value = step
            }
            _showUpdateSheet.value = false
            _updateDownloadProgress.value = -1
            Toast.makeText(appContext, "Simulated update download complete", Toast.LENGTH_SHORT).show()
        } catch (ce: CancellationException) {
            _updateDownloadProgress.value = -1
            throw ce
        }
    }
}
