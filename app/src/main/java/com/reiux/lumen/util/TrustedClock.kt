package com.reiux.lumen.util

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal data class TrustedTimeAnchor(
    val serverEpochMs: Long,
    val elapsedRealtimeMs: Long,
    val bootCount: Int
)

/**
 * Network-anchored monotonic clock for anti-clock-tampering guards on seasonal themes,
 * Event Album, and Year in Lumen recap windows.
 *
 * Fails closed when no server-verified anchor exists for the current boot or when the
 * device wall clock diverges beyond [MAX_ALLOWED_CLOCK_SKEW_MS].
 */
object TrustedClock {
    private const val TAG = "TrustedClock"
    private const val PREFS_NAME = "lumen_trusted_clock"
    private const val KEY_SERVER_EPOCH_MS = "server_epoch_ms"
    private const val KEY_ELAPSED_MS = "elapsed_ms"
    private const val KEY_BOOT_COUNT = "boot_count"
    private const val MIN_VALID_EPOCH_MS = 1_704_067_200_000L // 2024-01-01T00:00:00Z
    private const val REFRESH_MIN_INTERVAL_MS = 30L * 60L * 1000L

    const val MAX_ALLOWED_CLOCK_SKEW_MS = 6L * 60L * 60L * 1000L // 6 hours

    private val probeUrls = listOf(
        "https://clients3.google.com/generate_204",
        "https://www.google.com/generate_204"
    )

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    private val lock = Any()
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var anchor: TrustedTimeAnchor? = null

    @Volatile
    private var lastRefreshAttemptElapsedMs: Long = -REFRESH_MIN_INTERVAL_MS

    private val _verifiedEpochMs = MutableStateFlow<Long?>(null)
    val verifiedEpochMs: StateFlow<Long?> = _verifiedEpochMs.asStateFlow()

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
        synchronized(lock) {
            val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedServer = prefs.getLong(KEY_SERVER_EPOCH_MS, 0L)
            val savedElapsed = prefs.getLong(KEY_ELAPSED_MS, -1L)
            val savedBoot = prefs.getInt(KEY_BOOT_COUNT, -1)
            if (savedServer >= MIN_VALID_EPOCH_MS && savedElapsed >= 0L && savedBoot >= 0) {
                anchor = TrustedTimeAnchor(savedServer, savedElapsed, savedBoot)
            }
        }
        recomputeVerifiedEpoch(app)
    }

    fun onAppForegrounded(context: Context) {
        val app = context.applicationContext ?: context
        if (appContext == null) init(app) else recomputeVerifiedEpoch(app)
        if (HardenedModePolicy.isEnabled) return
        val nowElapsed = safeElapsedRealtime()
        val needsRefresh = synchronized(lock) {
            val validAnchor = anchor?.let {
                it.bootCount == readBootCount(app) && nowElapsed >= it.elapsedRealtimeMs
            } == true
            !validAnchor || (nowElapsed - lastRefreshAttemptElapsedMs) >= REFRESH_MIN_INTERVAL_MS
        }
        if (needsRefresh) {
            refreshScope.launch { refreshFromNetwork(app) }
        }
    }

    suspend fun refreshFromNetwork(context: Context? = appContext): Boolean = withContext(Dispatchers.IO) {
        if (HardenedModePolicy.isEnabled) return@withContext false
        val ctx = context?.applicationContext ?: appContext
        lastRefreshAttemptElapsedMs = safeElapsedRealtime()
        for (url in probeUrls) {
            val headerDate = probeServerDateHeader(url)
            if (headerDate != null && recordHttpDateHeader(headerDate, ctx)) {
                return@withContext true
            }
        }
        recomputeVerifiedEpoch(ctx)
        false
    }

    fun recordHttpDateHeader(dateHeader: String?, context: Context? = appContext): Boolean {
        val parsed = parseHttpDateMillis(dateHeader) ?: return false
        return recordServerEpochMs(parsed, context)
    }

    fun recordServerEpochMs(serverEpochMs: Long, context: Context? = appContext): Boolean {
        if (serverEpochMs < MIN_VALID_EPOCH_MS) return false
        val ctx = context?.applicationContext ?: appContext
        val nowElapsed = safeElapsedRealtime()
        val boot = readBootCount(ctx)
        val newAnchor = TrustedTimeAnchor(serverEpochMs, nowElapsed, boot)
        synchronized(lock) {
            anchor = newAnchor
            if (ctx != null) {
                try {
                    ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putLong(KEY_SERVER_EPOCH_MS, serverEpochMs)
                        .putLong(KEY_ELAPSED_MS, nowElapsed)
                        .putInt(KEY_BOOT_COUNT, boot)
                        .apply()
                } catch (_: Exception) {}
            }
        }
        recomputeVerifiedEpoch(ctx)
        return true
    }

    fun currentVerifiedEpochMs(context: Context? = appContext): Long? {
        val ctx = context?.applicationContext ?: appContext
        val snap = synchronized(lock) { anchor }
        val resolved = resolveTrustedEpochMs(
            anchor = snap,
            currentElapsedMs = safeElapsedRealtime(),
            currentBootCount = readBootCount(ctx),
            wallClockMs = System.currentTimeMillis()
        )
        _verifiedEpochMs.value = resolved
        return resolved
    }

    fun verifiedCalendar(context: Context? = appContext): Calendar? {
        val verifiedMs = currentVerifiedEpochMs(context) ?: return null
        return Calendar.getInstance().apply { timeInMillis = verifiedMs }
    }

    internal fun resolveTrustedEpochMs(
        anchor: TrustedTimeAnchor?,
        currentElapsedMs: Long,
        currentBootCount: Int,
        wallClockMs: Long
    ): Long? {
        if (anchor == null) return null
        if (anchor.serverEpochMs < MIN_VALID_EPOCH_MS) return null
        if (currentBootCount != anchor.bootCount) return null
        if (currentElapsedMs < anchor.elapsedRealtimeMs) return null
        val trustedNowMs = anchor.serverEpochMs + (currentElapsedMs - anchor.elapsedRealtimeMs)
        if (abs(wallClockMs - trustedNowMs) > MAX_ALLOWED_CLOCK_SKEW_MS) {
            return null
        }
        return trustedNowMs
    }

    internal fun parseHttpDateMillis(headerValue: String?): Long? {
        val raw = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEEE, dd-MMM-yy HH:mm:ss zzz",
            "EEE MMM d HH:mm:ss yyyy"
        )
        for (pattern in patterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("GMT")
                    isLenient = false
                }
                val parsed = fmt.parse(raw)?.time
                if (parsed != null && parsed >= MIN_VALID_EPOCH_MS) return parsed
            } catch (_: Exception) {}
        }
        return null
    }

    internal fun resetForTesting() {
        synchronized(lock) {
            anchor = null
            appContext = null
            lastRefreshAttemptElapsedMs = -REFRESH_MIN_INTERVAL_MS
            _verifiedEpochMs.value = null
        }
    }

    private fun recomputeVerifiedEpoch(context: Context?) {
        val verified = currentVerifiedEpochMs(context)
        if (verified == null && anchor != null) {
            LumenLogger.w(TAG) { "Device wall clock diverges from network-anchored time; seasonal features paused" }
        }
    }

    private fun probeServerDateHeader(url: String): String? = try {
        val request = Request.Builder()
            .url(url)
            .head()
            .header("Cache-Control", "no-store")
            .build()
        probeClient.newCall(request).execute().use { response ->
            response.header("Date")
        }
    } catch (_: Exception) {
        null
    }

    private fun safeElapsedRealtime(): Long = try {
        SystemClock.elapsedRealtime()
    } catch (_: Exception) {
        0L
    }

    private fun readBootCount(context: Context?): Int {
        if (context == null) return 0
        return try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        } catch (_: Exception) {
            0
        }
    }
}
