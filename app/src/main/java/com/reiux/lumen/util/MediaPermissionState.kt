package com.reiux.lumen.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Represents the effective level of device media read access granted to Lumen.
 *
 * On Android 14+ (API 34+), users can choose "Allow limited access", which grants
 * [Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] without [Manifest.permission.READ_MEDIA_IMAGES]
 * or [Manifest.permission.READ_MEDIA_VIDEO]. Treating that state as full access breaks background
 * auto-backup and hides the upgrade path, so we distinguish [PartialOnly] from [Full].
 */
enum class MediaPermissionState {
    Full,
    PartialOnly,
    None;

    val hasAnyAccess: Boolean get() = this != None
    val isFull: Boolean get() = this == Full
    val isPartialOnly: Boolean get() = this == PartialOnly

    companion object {
        /**
         * Pure classification helper for media read permission state across Android API levels.
         */
        fun classify(
            sdkInt: Int,
            hasAllFiles: Boolean,
            hasReadExternal: Boolean,
            hasReadImages: Boolean,
            hasReadVideo: Boolean,
            hasUserSelected: Boolean
        ): MediaPermissionState {
            if (sdkInt >= Build.VERSION_CODES.R && hasAllFiles) {
                return Full
            }
            return when {
                sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> when {
                    hasReadImages || hasReadVideo -> Full
                    hasUserSelected -> PartialOnly
                    else -> None
                }
                sdkInt >= Build.VERSION_CODES.TIRAMISU -> {
                    if (hasReadImages || hasReadVideo) Full else None
                }
                else -> {
                    if (hasReadExternal) Full else None
                }
            }
        }
    }
}

/**
 * Evaluates the current [MediaPermissionState] for this [Context].
 */
fun Context.mediaPermissionState(): MediaPermissionState {
    val hasAllFiles = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        Environment.isExternalStorageManager()
    val hasReadExternal = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED
    val hasReadImages = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) ==
        PackageManager.PERMISSION_GRANTED
    val hasReadVideo = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) ==
        PackageManager.PERMISSION_GRANTED
    val hasUserSelected = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
        PackageManager.PERMISSION_GRANTED

    return MediaPermissionState.classify(
        sdkInt = Build.VERSION.SDK_INT,
        hasAllFiles = hasAllFiles,
        hasReadExternal = hasReadExternal,
        hasReadImages = hasReadImages,
        hasReadVideo = hasReadVideo,
        hasUserSelected = hasUserSelected
    )
}

/**
 * Returns the runtime media-read permissions to request for [sdkInt].
 */
@SuppressLint("InlinedApi")
fun mediaReadPermissionsForSdk(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> = when {
    sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
    )
    sdkInt >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/**
 * Opens Android's App Info / Permissions settings page for Lumen.
 */
fun Context.openAppPermissionsSettings(): Boolean {
    return try {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}

/**
 * Opens Android's All Files Access settings page for Lumen (API 30+), falling back to the
 * general All Files Access list if the app-specific action is unavailable.
 */
fun Context.openAllFilesAccessSettings(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
    return try {
        val intent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.fromParts("package", packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
        true
    } catch (_: Exception) {
        try {
            val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(fallback)
            true
        } catch (_: Exception) {
            false
        }
    }
}
