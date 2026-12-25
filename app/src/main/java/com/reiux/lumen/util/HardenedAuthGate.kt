package com.reiux.lumen.util

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.PersistableBundle
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

/**
 * Framework BiometricPrompt / device-credential gate (zero external dependencies),
 * sensitive clipboard copy, and email redaction helpers used while Hardened Mode is active.
 */
object HardenedAuthGate {

    fun canPromptDeviceAuth(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard?.isDeviceSecure != true) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bm = context.getSystemService(BiometricManager::class.java) ?: return false
            val allowed = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            return bm.canAuthenticate(allowed) == BiometricManager.BIOMETRIC_SUCCESS
        }
        return true
    }

    fun authenticate(
        activity: Activity,
        title: String,
        subtitle: String,
        onAuthenticated: () -> Unit,
        onDenied: () -> Unit = {}
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !canPromptDeviceAuth(activity)) {
            onAuthenticated()
            return
        }
        authenticateApi29Plus(activity, title, subtitle, onAuthenticated, onDenied)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun authenticateApi29Plus(
        activity: Activity,
        title: String,
        subtitle: String,
        onAuthenticated: () -> Unit,
        onDenied: () -> Unit
    ) {
        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                onAuthenticated()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                onDenied()
            }
        }
        try {
            builder.build().authenticate(CancellationSignal(), executor, callback)
        } catch (_: Exception) {
            onDenied()
        }
    }

    fun copySensitiveToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        clipboard.setPrimaryClip(clip)
    }

    fun maskEmailForDisplay(email: String): String {
        val atIdx = email.indexOf('@')
        if (atIdx <= 0) return "••••"
        val local = email.substring(0, atIdx)
        val domain = email.substring(atIdx)
        val maskedLocal = when {
            local.length <= 1 -> "•"
            local.length == 2 -> "${local.first()}•"
            else -> "${local.first()}•••${local.last()}"
        }
        return "$maskedLocal$domain"
    }
}
