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
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Framework BiometricPrompt / device-credential gate (zero external dependencies),
 * sensitive clipboard copy, and email redaction helpers used while Hardened Mode is active.
 */
object HardenedAuthGate {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val GATE_KEY_ALIAS = "lumen_hardened_gate_v1"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private val GATE_CHALLENGE = "lumen-gate".toByteArray(Charsets.UTF_8)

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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            authenticateApi30Crypto(activity, title, subtitle, onAuthenticated, onDenied)
        } else {
            authenticateApi29(activity, title, subtitle, onAuthenticated, onDenied)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun authenticateApi30Crypto(
        activity: Activity,
        title: String,
        subtitle: String,
        onAuthenticated: () -> Unit,
        onDenied: () -> Unit
    ) {
        val cipher = createGateCipher()
        if (cipher == null) {
            onDenied()
            return
        }
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                val verified = try {
                    val unlockedCipher = result?.cryptoObject?.cipher ?: return onDenied()
                    unlockedCipher.doFinal(GATE_CHALLENGE).isNotEmpty()
                } catch (_: Exception) {
                    false
                }
                if (verified) onAuthenticated() else onDenied()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                onDenied()
            }
        }
        try {
            prompt.authenticate(BiometricPrompt.CryptoObject(cipher), CancellationSignal(), executor, callback)
        } catch (_: Exception) {
            onDenied()
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun authenticateApi29(
        activity: Activity,
        title: String,
        subtitle: String,
        onAuthenticated: () -> Unit,
        onDenied: () -> Unit
    ) {
        @Suppress("DEPRECATION")
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setDeviceCredentialAllowed(true)
            .build()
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
            prompt.authenticate(CancellationSignal(), executor, callback)
        } catch (_: Exception) {
            onDenied()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun createGateCipher(): Cipher? = try {
        initGateCipher(getOrCreateGateKey(recreate = false))
    } catch (_: KeyPermanentlyInvalidatedException) {
        try {
            initGateCipher(getOrCreateGateKey(recreate = true))
        } catch (_: Exception) {
            null
        }
    } catch (_: Exception) {
        null
    }

    private fun initGateCipher(key: SecretKey): Cipher =
        Cipher.getInstance(CIPHER_TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key)
        }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun getOrCreateGateKey(recreate: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (recreate && keyStore.containsAlias(GATE_KEY_ALIAS)) {
            keyStore.deleteEntry(GATE_KEY_ALIAS)
        }
        val existing = keyStore.getKey(GATE_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            GATE_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(
                0,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
            )
            .setInvalidatedByBiometricEnrollment(false)
            .build()

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(spec)
            generateKey()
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
