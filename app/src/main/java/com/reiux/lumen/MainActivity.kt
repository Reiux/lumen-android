package com.reiux.lumen

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.reiux.lumen.ui.LumenAppShell
import com.reiux.lumen.ui.MainViewModel
import com.reiux.lumen.ui.ShareUploadBatch
import com.reiux.lumen.ui.theme.LumenTheme
import com.reiux.lumen.util.mediaPermissionState
import com.reiux.lumen.util.mediaReadPermissionsForSdk

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        com.reiux.lumen.util.LumenLogger.i("Permissions", "Permission results: $results")
    }

    private fun clearShareIntentExtras() {
        intent?.action = null
        intent?.clipData = null
        intent?.removeExtra(Intent.EXTRA_STREAM)
        intent?.data = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?, skipShareIntent: Boolean = false) {
        if (intent == null) return
        if (!skipShareIntent) {
            handleShareIntent(intent)
        }
        if (isValidInternalUpdateIntent(intent)) {
            viewModel.setPendingShowUpdate(true)
        }
        val extraAction = intent.getStringExtra("action")
        val token = intent.getStringExtra("internal_token")
        val hasValidToken = (application as? LumenApplication)
            ?.settingsRepository
            ?.isValidInternalLaunchToken(token) == true

        val resolvedShortcut = if (
            (extraAction == "shortcut_sync" || extraAction == "shortcut_pick") && hasValidToken
        ) {
            extraAction
        } else {
            null
        }
        if (resolvedShortcut != null) {
            viewModel.setPendingShortcutAction(resolvedShortcut)
        } else if (extraAction == "shortcut_sync" || extraAction == "shortcut_pick" ||
            intent.action == "com.reiux.lumen.action.SHORTCUT_SYNC" ||
            intent.action == "com.reiux.lumen.action.SHORTCUT_PICK"
        ) {
            com.reiux.lumen.util.LumenLogger.w("Shortcuts") {
                "Ignored unauthenticated shortcut launch intent: ${extraAction ?: intent.action}"
            }
        }
    }

    private fun isValidInternalUpdateIntent(intent: Intent?): Boolean {
        if (intent?.getStringExtra("action") != "show_update") return false
        val token = intent.getStringExtra("internal_token")
        val isValid = (application as? LumenApplication)
            ?.settingsRepository
            ?.isValidInternalLaunchToken(token) == true
        if (!isValid) {
            com.reiux.lumen.util.LumenLogger.w("Updater") {
                "Ignored unauthenticated show_update launch intent"
            }
        }
        return isValid
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return

        val extracted = mutableListOf<android.net.Uri>()
        if (action == Intent.ACTION_SEND) {
            val streamUri = androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)
            if (streamUri != null) {
                extracted.add(streamUri)
            } else if (intent.data != null) {
                extracted.add(intent.data!!)
            }
        } else if (action == Intent.ACTION_SEND_MULTIPLE) {
            val streamUris = androidx.core.content.IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, android.net.Uri::class.java)
            if (!streamUris.isNullOrEmpty()) {
                for (item in (streamUris as List<*>)) {
                    val uri = item as? android.net.Uri ?: continue
                    extracted.add(uri)
                    if (extracted.size > MAX_SHARE_URIS) break
                }
            }
        }
        if (extracted.isEmpty() && intent.clipData != null) {
            val clipData = intent.clipData!!
            for (i in 0 until clipData.itemCount) {
                val itemUri = clipData.getItemAt(i).uri
                if (itemUri != null) {
                    extracted.add(itemUri)
                    if (extracted.size > MAX_SHARE_URIS) break
                }
            }
        }

        val wasCapped = extracted.size > MAX_SHARE_URIS
        val selfAuthority = "${packageName}.fileprovider"
        val safeUris = filterAndCapShareUris(extracted, selfAuthority, MAX_SHARE_URIS)

        if (safeUris.isNotEmpty()) {
            if (wasCapped) {
                com.reiux.lumen.util.LumenLogger.w("ShareTarget") {
                    "Share intent exceeded $MAX_SHARE_URIS URIs; capped batch at ${safeUris.size}"
                }
                android.widget.Toast.makeText(
                    this,
                    getString(R.string.share_uris_capped_toast, MAX_SHARE_URIS),
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
            val batch = ShareUploadBatch(uris = safeUris)
            val active = viewModel.incomingShareBatch.value
            if (active == null) {
                com.reiux.lumen.util.LumenLogger.i("ShareTarget") {
                    "Received ${safeUris.size} shared media URIs via share sheet (batch=${batch.batchId})"
                }
                viewModel.setIncomingShareBatch(batch)
            } else if (batch.uris != active.uris) {
                com.reiux.lumen.util.LumenLogger.w("ShareTarget") {
                    "Queued replacement share batch (${safeUris.size} URIs, batch=${batch.batchId}) while active batch=${active.batchId} is awaiting confirmation"
                }
                viewModel.setQueuedShareReplacement(batch)
            }
        } else if (extracted.isNotEmpty()) {
            com.reiux.lumen.util.LumenLogger.w("ShareTarget") { "Rejected ${extracted.size} untrusted share URI(s)" }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val isRestored = savedInstanceState != null
        handleIntent(
            intent,
            skipShareIntent = isRestored && viewModel.incomingShareBatch.value != null
        )
        com.reiux.lumen.util.LumenLogger.i("AppLifecycle") {
            "MainActivity onCreate (SDK ${Build.VERSION.SDK_INT}, processRestore=$isRestored)"
        }
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }

        // Release legacy SAF persisted URI permissions to clean up App Info external storage grants
        try {
            contentResolver.persistedUriPermissions.forEach { perm ->
                try {
                    contentResolver.releasePersistableUriPermission(
                        perm.uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}

        setContent {
            val settings by viewModel.settings.collectAsState()
            val isSecureStorageAvailable by viewModel.isSecureStorageAvailable.collectAsState()
            val verifiedEpochMs by com.reiux.lumen.util.TrustedClock.verifiedEpochMs.collectAsState()

            val activeSeason = remember(settings.forcedSeason, verifiedEpochMs) {
                com.reiux.lumen.util.EasterEggsManager.resolveActiveSeason(settings.forcedSeason)
            }

            LaunchedEffect(settings.hardenedMode) {
                if (settings.hardenedMode) {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            
            LaunchedEffect(isSecureStorageAvailable) {
                if (!isSecureStorageAvailable && !viewModel.secureStorageWarningShown) {
                    android.widget.Toast.makeText(
                        this@MainActivity, 
                        getString(R.string.secure_storage_unavailable_warning), 
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    viewModel.secureStorageWarningShown = true
                }
            }

            val showUpdateRequest by viewModel.pendingShowUpdate.collectAsState()
            val showUpdateSheet by viewModel.showUpdateSheet.collectAsState()
            val incomingShareBatch by viewModel.incomingShareBatch.collectAsState()
            val shortcutAction by viewModel.pendingShortcutAction.collectAsState()

            LaunchedEffect(showUpdateRequest) {
                if (showUpdateRequest) {
                    viewModel.setPendingShowUpdate(false)
                    intent?.removeExtra("action")
                    intent?.removeExtra("internal_token")
                    viewModel.openUpdateFromNotification(this@MainActivity)
                }
            }

            LaunchedEffect(Unit) {
                viewModel.loadAlbums()
            }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_START) {
                        com.reiux.lumen.util.TrustedClock.onAppForegrounded(this@MainActivity)
                        val currentSettings = viewModel.settings.value
                        val allowAutoUpdate = !currentSettings.hardenedMode && currentSettings.autoCheckUpdates
                        val noPendingModal = !viewModel.pendingShowUpdate.value && viewModel.incomingShareBatch.value == null
                        if (allowAutoUpdate && currentSettings.hasCompletedOnboarding && noPendingModal) {
                            viewModel.checkForForegroundUpdateOnResume(this@MainActivity)
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            var wasOnboardingCompleted by remember { mutableStateOf(settings.hasCompletedOnboarding) }
            LaunchedEffect(settings.hasCompletedOnboarding) {
                val transitionedToComplete = !wasOnboardingCompleted && settings.hasCompletedOnboarding
                wasOnboardingCompleted = settings.hasCompletedOnboarding
                val allowAutoUpdate = !settings.hardenedMode && settings.autoCheckUpdates
                val noPendingModal = !viewModel.pendingShowUpdate.value && viewModel.incomingShareBatch.value == null
                if (transitionedToComplete && allowAutoUpdate && noPendingModal) {
                    viewModel.checkForForegroundUpdateOnResume(this@MainActivity)
                }
            }

            LaunchedEffect(
                settings.hasCompletedOnboarding,
                incomingShareBatch,
                showUpdateRequest,
                showUpdateSheet,
                shortcutAction
            ) {
                if (settings.hasCompletedOnboarding &&
                    incomingShareBatch == null &&
                    !showUpdateRequest &&
                    !showUpdateSheet &&
                    shortcutAction == null
                ) {
                    viewModel.checkPostUpdateWhatsNewSheet()
                }
            }

            LaunchedEffect(settings.hasCompletedOnboarding) {
                if (settings.hasCompletedOnboarding &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    !viewModel.hasRequestedMediaLocationUpgrade
                ) {
                    val hasAllFilesAccess = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        android.os.Environment.isExternalStorageManager()
                    if (!hasAllFilesAccess) {
                        val mediaState = this@MainActivity.mediaPermissionState()
                        val hasMediaLocation = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.ACCESS_MEDIA_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        if (mediaState.hasAnyAccess && !hasMediaLocation) {
                            viewModel.hasRequestedMediaLocationUpgrade = true
                            com.reiux.lumen.util.LumenLogger.i("Permissions") {
                                "Requesting ACCESS_MEDIA_LOCATION to preserve original EXIF/GPS metadata and deduplication"
                            }
                            requestPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_MEDIA_LOCATION))
                        }
                    }
                }
            }

            LumenTheme(
                colorPreset = settings.colorPreset,
                activeSeason = activeSeason,
                hardenedMode = settings.hardenedMode
            ) {
                LumenAppShell(
                    activity = this@MainActivity,
                    viewModel = viewModel,
                    settings = settings,
                    activeSeason = activeSeason,
                    onClearIntentActionExtras = {
                        intent?.removeExtra("action")
                        intent?.removeExtra("internal_token")
                    },
                    onClearShareIntentExtras = { clearShareIntentExtras() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        com.reiux.lumen.util.LumenLogger.d("AppLifecycle") { "MainActivity onStart" }
    }

    override fun onResume() {
        super.onResume()
        com.reiux.lumen.util.LumenLogger.d("AppLifecycle") { "MainActivity onResume" }
    }

    override fun onPause() {
        super.onPause()
        com.reiux.lumen.util.LumenLogger.d("AppLifecycle") { "MainActivity onPause" }
    }

    override fun onStop() {
        super.onStop()
        com.reiux.lumen.util.LumenLogger.d("AppLifecycle") { "MainActivity onStop" }
    }

    override fun onDestroy() {
        super.onDestroy()
        com.reiux.lumen.util.LumenLogger.d("AppLifecycle") { "MainActivity onDestroy" }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val orientation = if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE) "LANDSCAPE" else "PORTRAIT"
        com.reiux.lumen.util.LumenLogger.i("AppLifecycle") {
            "onConfigurationChanged: orientation=$orientation width=${newConfig.screenWidthDp}dp height=${newConfig.screenHeightDp}dp"
        }
    }

    private fun requestPermissions() {
        val permissions = mutableListOf<String>()
        if (!mediaPermissionState().hasAnyAccess) {
            permissions.addAll(mediaReadPermissionsForSdk())
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_MEDIA_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            permissions.add(Manifest.permission.ACCESS_MEDIA_LOCATION)
        }

        if (permissions.isNotEmpty()) {
            requestPermissionLauncher.launch(permissions.toTypedArray())
        }
    }

    companion object {
        internal const val MAX_SHARE_URIS = 100

        internal fun filterAndCapShareUris(
            uris: List<android.net.Uri>,
            selfAuthority: String,
            maxItems: Int = MAX_SHARE_URIS
        ): List<android.net.Uri> {
            if (maxItems <= 0) return emptyList()
            val blockedAuthority = selfAuthority.trim()
            return uris.asSequence()
                .filter { uri ->
                    val scheme = uri.scheme?.lowercase(java.util.Locale.ROOT)
                    val authority = uri.authority?.trim()
                    scheme == "content" &&
                        !authority.isNullOrBlank() &&
                        !authority.contains('@') &&
                        !authority.substringAfterLast('@').equals(blockedAuthority, ignoreCase = true)
                }
                .distinct()
                .take(maxItems)
                .toList()
        }
    }
}
