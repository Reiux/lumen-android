package com.reiux.lumen.util

import okhttp3.HttpUrl
import okhttp3.Interceptor
import java.io.IOException

/**
 * Runtime enforcement gate for Lumen's opt-in Hardened Mode.
 * Synchronized by SettingsRepository so network clients, logging, and credential storage
 * enforce strict lockdown invariants without holding extra repository references.
 */
object HardenedModePolicy {
    @Volatile
    var isEnabled: Boolean = false

    val AUTH_ALLOWED_HOSTS: Set<String> = setOf(
        "android.clients.google.com"
    )

    val PHOTOS_ALLOWED_HOSTS: Set<String> = setOf(
        "photos.googleapis.com",
        "photosdata-pa.googleapis.com",
        "photoslibrary.googleapis.com"
    )

    fun isAllowedGoogleUrl(url: HttpUrl, allowedHosts: Set<String>): Boolean =
        url.isHttps && url.port == 443 && url.host.lowercase() in allowedHosts

    fun createHostGuardInterceptor(allowedHosts: Set<String>): Interceptor = Interceptor { chain ->
        val request = chain.request()
        if (isEnabled && !isAllowedGoogleUrl(request.url, allowedHosts)) {
            throw IOException(
                "Blocked by Hardened Mode: host '${request.url.host}' is outside the Google allowlist"
            )
        }
        chain.proceed(request)
    }

    internal fun resetForTesting() {
        isEnabled = false
    }
}
