package com.reiux.lumen.data.repository

import android.content.Context
import android.media.MediaScannerConnection
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.util.FolderWatcherManager
import com.reiux.lumen.util.LogLevel
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaFileReader
import java.io.File
import java.nio.file.Files

internal class PostBackupCleaner(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    fun handlePostBackupDeletion(
        item: UploadItem,
        file: File,
        opId: String,
        hasOtherPendingForSameFile: (canonicalTargetPath: String) -> Boolean
    ) {
        MediaFileReader.cleanupStagedFile(context, file)
        if (!item.allowDeleteAfterBackup) return
        if (settingsRepository.settings.value.hardenedMode) return

        val deleteAfterBackupSetting = settingsRepository.settings.value.deleteAfterBackup
        val configuredFolders = settingsRepository.getAllFolders()
        if (!deleteAfterBackupSetting && configuredFolders.none { it.enabled && it.deleteAfterBackup }) return

        val targetPath = item.originalFilePath ?: item.filePath
        val stagingDir = File(context.cacheDir, "staging")
        val stagingDirCanonicalPrefix = try {
            stagingDir.canonicalPath.trimEnd('/') + "/"
        } catch (_: Exception) {
            stagingDir.absolutePath.trimEnd('/') + "/"
        }

        if (!isEligibleForPostBackupDeletion(
                item = item,
                targetPath = targetPath,
                configuredFolders = configuredFolders,
                deleteAfterBackupSetting = deleteAfterBackupSetting,
                stagingDirCanonicalPrefix = stagingDirCanonicalPrefix
            )
        ) {
            LumenLogger.d("UploadEngine", opId = opId) {
                "Skipping post-backup deletion for '${item.fileName}' (outside configured enabled folder scope)"
            }
            return
        }

        val targetFile = File(targetPath)
        val canonicalTargetPath = canonicalize(targetFile)
        if (hasOtherPendingForSameFile(canonicalTargetPath)) {
            LumenLogger.d("UploadEngine", opId = opId) {
                "Skipping post-backup deletion for '${item.fileName}' (another active queue item references the same file)"
            }
            return
        }

        if (isBlockedByOtherAccountFolder(configuredFolders, item, deleteAfterBackupSetting, targetPath)) {
            LumenLogger.d("UploadEngine", opId = opId) {
                "Skipping post-backup deletion for '${item.fileName}' (another account's enabled folder has deleteAfterBackup disabled)"
            }
            return
        }

        deleteAndNotifyMediaScanner(targetFile, targetPath, item.fileName, opId)
    }

    private fun isBlockedByOtherAccountFolder(
        configuredFolders: List<BackupFolder>,
        item: UploadItem,
        deleteAfterBackupSetting: Boolean,
        targetPath: String
    ): Boolean = configuredFolders.any { otherFolder ->
        otherFolder.enabled &&
            !otherFolder.accountEmail.equals(item.accountEmail, ignoreCase = true) &&
            !deleteAfterBackupSetting &&
            !otherFolder.deleteAfterBackup &&
            FolderWatcherManager.isPathMatchingFolder(targetPath, otherFolder)
    }

    private fun deleteAndNotifyMediaScanner(targetFile: File, targetPath: String, fileName: String, opId: String) {
        if (!targetFile.exists()) return
        try {
            val deleted = targetFile.delete()
            LumenLogger.log(
                level = LogLevel.INFO,
                tag = "UploadEngine",
                opId = opId,
                fileName = fileName,
                userMessage = "Post-backup original file deletion: deleted=$deleted"
            ) {
                "Post-backup original file deletion: path=$targetPath deleted=$deleted"
            }
            if (deleted) {
                try {
                    MediaScannerConnection.scanFile(context, arrayOf(targetPath), null, null)
                } catch (_: Exception) {}
            }
        } catch (delEx: Exception) {
            LumenLogger.log(
                level = LogLevel.WARN,
                tag = "UploadEngine",
                opId = opId,
                tr = delEx,
                fileName = fileName,
                userMessage = "Failed to delete original file after backup"
            ) {
                "Failed to delete original file after backup: path=$targetPath"
            }
        }
    }

    companion object {
        internal fun isDisallowedSystemOrPrivatePath(path: String): Boolean {
            val lower = path.replace('\\', '/').lowercase()
            if (lower.startsWith("/data/") || lower == "/data") return true
            return !com.reiux.lumen.ui.components.isAllowedBackupFolderPath(path)
        }

        internal fun canonicalize(file: File): String = try {
            file.canonicalPath
        } catch (_: Exception) {
            file.absolutePath
        }.replace('\\', '/')

        internal fun isEligibleForPostBackupDeletion(
            item: UploadItem,
            targetPath: String,
            configuredFolders: List<BackupFolder>,
            deleteAfterBackupSetting: Boolean,
            stagingDirCanonicalPrefix: String
        ): Boolean {
            if (!item.allowDeleteAfterBackup || targetPath.isBlank()) return false

            val targetFile = File(targetPath)
            val isSymlink = try {
                Files.isSymbolicLink(targetFile.toPath())
            } catch (_: Exception) {
                true
            }
            if (isSymlink) return false
            val cleanCanonical = canonicalize(targetFile)
            val cleanRaw = targetPath.replace('\\', '/')
            if (isDisallowedSystemOrPrivatePath(cleanCanonical) || isDisallowedSystemOrPrivatePath(cleanRaw)) {
                return false
            }
            val cleanStagingPrefix = stagingDirCanonicalPrefix.replace('\\', '/').trimEnd('/')
            if (cleanStagingPrefix.isNotEmpty() &&
                (cleanCanonical == cleanStagingPrefix || cleanCanonical.startsWith("$cleanStagingPrefix/"))
            ) {
                return false
            }
            if (cleanCanonical.contains("/cache/staging/") || cleanRaw.contains("/cache/staging/")) {
                return false
            }

            return configuredFolders.any { folder ->
                if (!folder.enabled) return@any false
                if (!deleteAfterBackupSetting && !folder.deleteAfterBackup) return@any false
                val accountMatches = !folder.accountEmail.isNullOrBlank() &&
                    !item.accountEmail.isNullOrBlank() &&
                    folder.accountEmail.equals(item.accountEmail, ignoreCase = true)
                accountMatches && FolderWatcherManager.isPathMatchingFolder(targetPath, folder)
            }
        }
    }
}
