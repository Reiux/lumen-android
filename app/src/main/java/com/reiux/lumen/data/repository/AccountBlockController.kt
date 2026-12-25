package com.reiux.lumen.data.repository

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.util.LumenLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class AccountBlockController(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    private val _accountBlock = MutableStateFlow<AccountBlock?>(null)
    val accountBlock: StateFlow<AccountBlock?> = _accountBlock.asStateFlow()

    /** Pure lookup safe to call inside StateFlow combine blocks without mutating _accountBlock. */
    fun peekAccountBlock(email: String): AccountBlock? {
        val current = _accountBlock.value
        if (current != null && current.accountEmail.equals(email, ignoreCase = true)) {
            if (!SettingsRepository.isBlockExpired(current)) {
                return current
            }
        }
        return settingsRepository.getAccountBlock(email)
    }

    fun getAccountBlock(email: String): AccountBlock? {
        val current = _accountBlock.value
        if (current != null && current.accountEmail.equals(email, ignoreCase = true)) {
            if (current.kind == AuthFailureKind.RATE_LIMITED &&
                current.retryAfterTimestamp != null &&
                System.currentTimeMillis() >= current.retryAfterTimestamp
            ) {
                clearAccountBlock(email)
                return null
            }
            return current
        }
        val persisted = settingsRepository.getAccountBlock(email)
        if (_accountBlock.value != persisted) {
            _accountBlock.value = persisted
        }
        return persisted
    }

    fun recordBlockAndNotify(
        email: String,
        kind: AuthFailureKind,
        rawDetail: String? = null,
        retryAfterSec: Long? = null
    ): AccountBlock {
        val now = System.currentTimeMillis()
        val retryAfterTs = when {
            retryAfterSec != null -> now + (retryAfterSec * 1000L)
            kind == AuthFailureKind.RATE_LIMITED -> now + (30 * 1000L)
            else -> null
        }
        val block = AccountBlock(
            kind = kind,
            timestamp = now,
            accountEmail = email,
            retryAfterTimestamp = retryAfterTs,
            rawDetail = rawDetail
        )
        settingsRepository.setAccountBlock(block)
        _accountBlock.value = block

        LumenLogger.logBlocked(
            runId = "CircuitBreaker",
            reasonCode = kind.name,
            userMessage = when (kind) {
                AuthFailureKind.SIGN_IN_REQUIRED -> "Google is asking you to sign in again. Uploads are paused."
                AuthFailureKind.ACCOUNT_RESTRICTED -> "Google has restricted this account. Uploads are stopped."
                AuthFailureKind.RATE_LIMITED -> "Google upload rate limit reached. Uploads paused."
                else -> "Upload paused due to account protection."
            },
            suggestedAction = when (kind) {
                AuthFailureKind.SIGN_IN_REQUIRED -> "Sign in again in Accounts tab."
                AuthFailureKind.ACCOUNT_RESTRICTED -> "Check your Google account directly; do not keep retrying."
                AuthFailureKind.RATE_LIMITED -> "Uploads will resume automatically when rate limit expires."
                else -> "Check account status."
            }
        )

        postBlockNotification(block)
        return block
    }

    fun clearAccountBlock(email: String) {
        settingsRepository.clearAccountBlock(email)
        if (_accountBlock.value?.accountEmail.equals(email, ignoreCase = true)) {
            _accountBlock.value = null
        }
    }

    fun clearIfMatchesTrimmed(cleanEmail: String) {
        clearAccountBlock(cleanEmail)
        if (_accountBlock.value?.accountEmail?.trim()?.equals(cleanEmail, ignoreCase = true) == true) {
            _accountBlock.value = null
        }
    }

    private fun postBlockNotification(block: AccountBlock) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val title = when (block.kind) {
                AuthFailureKind.SIGN_IN_REQUIRED -> "Lumen: Sign-in Required"
                AuthFailureKind.ACCOUNT_RESTRICTED -> "Lumen: Account Restricted"
                AuthFailureKind.RATE_LIMITED -> "Lumen: Rate Limited"
                else -> "Lumen: Account Action Required"
            }
            val text = when (block.kind) {
                AuthFailureKind.SIGN_IN_REQUIRED -> "Google asked you to sign in again. Uploads paused."
                AuthFailureKind.ACCOUNT_RESTRICTED -> "Google restricted this account. Uploads stopped."
                AuthFailureKind.RATE_LIMITED -> "Rate limit reached. Will resume automatically."
                else -> "Uploads paused."
            }
            val notif = NotificationCompat.Builder(context, "lumen_backup_channel")
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            nm.notify(9001, notif)
        } catch (_: Exception) {}
    }
}
