package com.reiux.lumen.util

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.FileProvider
import com.reiux.lumen.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern

enum class LogLevel(val priority: Int, val shortCode: String) {
    VERBOSE(2, "V"),
    DEBUG(3, "D"),
    INFO(4, "I"),
    WARN(5, "W"),
    ERROR(6, "E")
}

enum class LogCategory(val displayName: String) {
    UI("UI"),
    ANIM("Anim"),
    PERF("Perf"),
    INTERACTION("Interaction"),
    NETWORK("Network"),
    UPLOAD("Upload"),
    LIFECYCLE("Lifecycle"),
    STORAGE("Storage"),
    WATCHER("Watcher"),
    OTHER("Other")
}

enum class LogKind {
    GENERAL,
    RUN_START,
    FILE_RESULT,
    RUN_SUMMARY,
    BLOCKED,
    ACCOUNT,
    ERROR,
    SYSTEM
}

enum class UploadOutcome {
    NONE,
    UPLOADED,
    SKIPPED_DUPLICATE,
    FAILED
}

data class LogEntry(
    val id: Long,
    val timestamp: Long,
    val level: LogLevel,
    val tag: String,
    val threadName: String,
    val opId: String? = null,
    val category: LogCategory = LogCategory.OTHER,
    val message: String,
    val throwableText: String? = null,
    val kind: LogKind = LogKind.GENERAL,
    val runId: String? = null,
    val fileName: String? = null,
    val sizeBytes: Long? = null,
    val durationMs: Long? = null,
    val outcome: UploadOutcome = UploadOutcome.NONE,
    val reasonCode: String? = null,
    val userMessage: String? = null,
    val suggestedAction: String? = null,
    val repeatCount: Int = 1,
    val isMock: Boolean = false
) {
    val formattedTime: String
        get() = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(timestamp))

    val opString: String
        get() = if (!opId.isNullOrEmpty()) {
            if (opId.startsWith("op#")) opId else "op#$opId"
        } else {
            "-"
        }

    val fullFormattedText: String
        get() {
            val repeatStr = if (repeatCount > 1) " (x$repeatCount)" else ""
            val base = "[$formattedTime] [${level.name}/$tag] [$threadName] [$opString] $message$repeatStr"
            return if (!throwableText.isNullOrEmpty()) "$base\n$throwableText" else base
        }
}

object LumenLogger {
    private const val MAX_IN_MEMORY_LOGS = 3000
    private const val ROTATING_FILE_COUNT = 5
    private const val MAX_FILE_SIZE_BYTES = 2L * 1024L * 1024L // 2 MiB
    private const val MAX_CRASH_LOG_BYTES = 512L * 1024L // 512 KiB
    private const val BATCH_EMIT_DELAY_MS = 250L

    private var nextId = 0L
    private val droppedCounter = AtomicLong(0L)

    private val memoryLogBuffer = ArrayDeque<LogEntry>()
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _droppedEvents = MutableStateFlow(0L)
    val droppedEvents: StateFlow<Long> = _droppedEvents.asStateFlow()

    var isVerboseEnabled: Boolean = BuildConfig.DEBUG
        private set

    var devDiagnosticsEnabled: Boolean = BuildConfig.DEBUG
        private set

    val activeCategories = ConcurrentHashMap<LogCategory, Boolean>().apply {
        LogCategory.entries.forEach { put(it, true) }
    }

    private var userSaveLogsEnabled = false
    private var isFileLoggingEnabled = false
    private var logDir: File? = null
    private var currentFileIndex = 0
    private val fileLogLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var snapshotJob: Job? = null
    private var batchEmitJob: Job? = null
    private var appContext: Context? = null

    private var lastSnapshotMemMb = -1L
    private var lastSnapshotThreads = -1

    private val emailPattern = Pattern.compile("(?i)[a-zA-Z0-9_.+-]+@[a-zA-Z0-9-]+\\.[a-zA-Z0-9-.]+")
    private val bearerPattern = Pattern.compile("(?i)(Bearer\\s+)[A-Za-z0-9_\\-\\./+=~:]+")
    private val sensitiveParamPattern = Pattern.compile(
        "(?i)(token|masterToken|credentialString|upload_token|upload_id|uploadId|mediaKey|albumMediaKey|initialMediaKey|password|auth|secret|sid|lsid|oauth_token|access_token|refresh_token|assertion_jwt)=([^&\\s'\"\\)]+)"
    )
    private val sensitiveIdentityOrCustomPattern = Pattern.compile(
        "(?i)\\b(androidId|customName|customNickname)=(?!\\[REDACTED\\])('[^']*'|\"[^\"]*\"|[^&\\s,\\)\\]'\"]+)"
    )
    private val sensitiveJsonPattern = Pattern.compile(
        "(?i)(\"(?:token|masterToken|credentialString|upload_token|upload_id|uploadId|mediaKey|albumMediaKey|initialMediaKey|password|auth|secret|sid|lsid|oauth_token|access_token|refresh_token|assertion_jwt|androidId|customName|customNickname)\"\\s*:\\s*\")([^\"]+)(\")"
    )
    private val spaceTolerantMediaPathPattern = Pattern.compile(
        "(?i)(?:/storage/(?:emulated/\\d+|[A-Za-z0-9_-]+)|/sdcard|/data/(?:user/\\d+|data)/[^\\s:'\"\\]\\)]+)" +
            "(?:/(?:(?!\\s*(?:/storage/|/sdcard/|/data/)|\\s+[A-Za-z_][A-Za-z0-9_]*=)(?:[^\\n:'\"\\]\\)=;,()]|\\([^\\n\\)]{1,32}\\)))*?)" +
            "\\.(?:jpe?g|png|webp|gif|heic|heif|dng|cr2|nef|arw|mp4|mov|mkv|avi|3gp|webm|tmp|apk)\\b"
    )
    private val spaceTolerantFolderPathPattern = Pattern.compile(
        "(?:/storage/(?:emulated/\\d+|[A-Za-z0-9_-]+)|/sdcard|/data/(?:user/\\d+|data)/[^\\s:'\"\\]\\)]+)" +
            "(?:/(?:(?!\\s*(?:/storage/|/sdcard/|/data/)|\\s+(?:and|or|to|from|into|in|on|at|with|for)\\s+(?:/storage/|/sdcard/|/data/)|\\s+[A-Za-z_][A-Za-z0-9_]*=)(?:[^\\n:'\"\\]\\)=;,()]|\\([^\\n\\)]{1,32}\\)))*)"
    )
    private val kvPathOrFilePattern = Pattern.compile(
        "(?i)\\b(path|targetPath|file|fileName|folder)=('[^']*'|\"[^\"]*\"|[^\\s)]+)"
    )
    private val absoluteMediaPathPattern = Pattern.compile(
        "(?:/storage/(?:emulated/\\d+|[A-Za-z0-9_-]+)|/sdcard|/data/(?:user/\\d+|data)/[^\\s:'\"\\]\\)]+)(?:/[^\\s'\"\\]\\)]*)*"
    )
    private val bracketedMediaNamePattern = Pattern.compile(
        "(?i)\\[[^\\]\\n]*?\\.(?:jpe?g|png|webp|gif|heic|heif|dng|cr2|nef|arw|mp4|mov|mkv|avi|3gp|webm|tmp|apk)\\]"
    )
    private val singleQuotedMediaNamePattern = Pattern.compile(
        "(?i)'[^'\\n]*?\\.(?:jpe?g|png|webp|gif|heic|heif|dng|cr2|nef|arw|mp4|mov|mkv|avi|3gp|webm|tmp|apk)'"
    )
    private val doubleQuotedMediaNamePattern = Pattern.compile(
        "(?i)\"[^\"\\n]*?\\.(?:jpe?g|png|webp|gif|heic|heif|dng|cr2|nef|arw|mp4|mov|mkv|avi|3gp|webm|tmp|apk)\""
    )
    private val unquotedMediaNamePattern = Pattern.compile(
        "(?i)\\b[A-Za-z0-9_.\\-]+\\.(?:jpe?g|png|webp|gif|heic|heif|dng|cr2|nef|arw|mp4|mov|mkv|avi|3gp|webm|tmp)\\b"
    )
    private val singleQuotedAlbumOrFolderPattern = Pattern.compile(
        "(?i)\\b(album|folder)\\s+'[^']*'"
    )
    private val doubleQuotedAlbumOrFolderPattern = Pattern.compile(
        "(?i)\\b(album|folder)\\s+\"[^\"]*\""
    )

    fun init(context: Context, saveLogsEnabled: Boolean, isDevDiagnostics: Boolean = BuildConfig.DEBUG) {
        appContext = context.applicationContext
        logDir = File(context.cacheDir, "logs").apply { mkdirs() }
        userSaveLogsEnabled = saveLogsEnabled && !HardenedModePolicy.isEnabled
        devDiagnosticsEnabled = isDevDiagnostics
        isVerboseEnabled = isDevDiagnostics || BuildConfig.DEBUG
        isFileLoggingEnabled = !HardenedModePolicy.isEnabled && (userSaveLogsEnabled || devDiagnosticsEnabled)

        installCrashHandler()
        startPeriodicSnapshot()
        startBatchEmitter()

        writeSessionStartMarker()

        i("LumenLogger") {
            "LumenLogger initialized (verbose=$isVerboseEnabled, fileLogging=$isFileLoggingEnabled, devDiagnostics=$devDiagnosticsEnabled, cacheDir=${logDir?.absolutePath})"
        }
    }

    private fun writeSessionStartMarker() {
        if (!isFileLoggingEnabled) return
        val dir = logDir ?: return
        synchronized(fileLogLock) {
            try {
                val file = File(dir, "lumen_$currentFileIndex.log")
                val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                FileWriter(file, true).use { writer ->
                    writer.appendLine("=== SESSION STARTED: $dateStr ===")
                }
            } catch (_: Exception) {}
        }
    }

    private fun startBatchEmitter() {
        batchEmitJob?.cancel()
        batchEmitJob = scope.launch {
            while (isActive) {
                delay(BATCH_EMIT_DELAY_MS)
                flushMemoryBufferToStateFlow()
            }
        }
    }

    private fun flushMemoryBufferToStateFlow() {
        synchronized(memoryLogBuffer) {
            _logs.value = memoryLogBuffer.toList()
        }
    }

    fun setDevDiagnostics(enabled: Boolean, context: Context? = null) {
        devDiagnosticsEnabled = enabled
        isVerboseEnabled = enabled || BuildConfig.DEBUG
        isFileLoggingEnabled = !HardenedModePolicy.isEnabled && (userSaveLogsEnabled || devDiagnosticsEnabled)
        context?.let { appContext = it.applicationContext }
        i("LumenLogger") { "devDiagnosticsEnabled set to: $enabled (isVerboseEnabled=$isVerboseEnabled, isFileLoggingEnabled=$isFileLoggingEnabled)" }
    }

    fun setFileLogging(enabled: Boolean, context: Context) {
        appContext = context.applicationContext
        userSaveLogsEnabled = enabled && !HardenedModePolicy.isEnabled
        isFileLoggingEnabled = !HardenedModePolicy.isEnabled && (userSaveLogsEnabled || devDiagnosticsEnabled)
        if (logDir == null) {
            logDir = File(context.cacheDir, "logs").apply { mkdirs() }
        }
        i("LumenLogger") { "File logging changed: $enabled (effective=$isFileLoggingEnabled, dir=${logDir?.absolutePath})" }
    }

    fun onHardenedModeChanged(enabled: Boolean, context: Context) {
        appContext = context.applicationContext
        if (enabled) {
            userSaveLogsEnabled = false
            isFileLoggingEnabled = false
            clearLogs(context)
        } else {
            isFileLoggingEnabled = userSaveLogsEnabled || devDiagnosticsEnabled
        }
    }

    fun setCategoryEnabled(category: LogCategory, enabled: Boolean) {
        activeCategories[category] = enabled
    }

    fun isCategoryEnabled(category: LogCategory): Boolean = activeCategories[category] ?: true

    fun redact(text: String): String {
        var result = text
        val emailMatcher = emailPattern.matcher(result)
        val emailSb = StringBuffer()
        while (emailMatcher.find()) {
            val fullEmail = emailMatcher.group()
            val atIdx = fullEmail.indexOf('@')
            val masked = if (atIdx > 1) {
                fullEmail.substring(0, 1) + "***@" + fullEmail.substring(atIdx + 1)
            } else {
                "***@" + fullEmail.substring(atIdx + 1)
            }
            emailMatcher.appendReplacement(emailSb, java.util.regex.Matcher.quoteReplacement(masked))
        }
        emailMatcher.appendTail(emailSb)
        result = emailSb.toString()

        result = bearerPattern.matcher(result).replaceAll("$1[REDACTED]")
        result = sensitiveParamPattern.matcher(result).replaceAll("$1=[REDACTED]")
        result = sensitiveIdentityOrCustomPattern.matcher(result).replaceAll("$1=[REDACTED]")
        result = sensitiveJsonPattern.matcher(result).replaceAll("$1[REDACTED]$3")

        return result
    }

    @JvmOverloads
    fun redactFileNamesAndPaths(text: String, explicitFileName: String? = null): String {
        var result = redact(text)
        result = spaceTolerantMediaPathPattern.matcher(result).replaceAll("[path_hidden]")
        result = spaceTolerantFolderPathPattern.matcher(result).replaceAll("[path_hidden]")
        if (!explicitFileName.isNullOrBlank()) {
            result = result.replace(explicitFileName, "[file_hidden]")
        }
        result = kvPathOrFilePattern.matcher(result).replaceAll("$1=[file_hidden]")
        result = absoluteMediaPathPattern.matcher(result).replaceAll("[path_hidden]")
        result = bracketedMediaNamePattern.matcher(result).replaceAll("[file_hidden]")
        result = singleQuotedMediaNamePattern.matcher(result).replaceAll("'[file_hidden]'")
        result = doubleQuotedMediaNamePattern.matcher(result).replaceAll("\"[file_hidden]\"")
        result = unquotedMediaNamePattern.matcher(result).replaceAll("[file_hidden]")
        result = singleQuotedAlbumOrFolderPattern.matcher(result).replaceAll("$1 '[hidden]'")
        result = doubleQuotedAlbumOrFolderPattern.matcher(result).replaceAll("$1 \"[hidden]\"")
        return result
    }

    fun formatProblemsForReport(problems: List<LogEntry>, hideFileNames: Boolean): List<String> {
        return problems.map { p ->
            val rawBody = p.userMessage ?: p.message
            val safeBody = if (hideFileNames) redactFileNamesAndPaths(rawBody, p.fileName) else redact(rawBody)
            val fileNamePart = when {
                p.fileName == null -> ""
                hideFileNames -> " [file_hidden]"
                else -> " ${redact(p.fileName)}"
            }
            "- [${p.formattedTime}] [${p.reasonCode ?: p.tag}] $safeBody$fileNamePart".trimEnd()
        }
    }

    private fun inferCategory(tag: String): LogCategory {
        return when (tag.lowercase()) {
            "ui", "aboutui", "backupui", "foldersui", "accountsui", "settingsui", "nav", "navbar", "navrail" -> LogCategory.UI
            "anim", "animation" -> LogCategory.ANIM
            "perf", "performance", "recomp", "jank" -> LogCategory.PERF
            "interaction", "gesture", "click", "touch" -> LogCategory.INTERACTION
            "network", "googlephotos", "googlephotosclient", "auth", "googleauth", "googleauthclient", "http" -> LogCategory.NETWORK
            "upload", "uploadengine", "uploadrepository", "uploader", "backup" -> LogCategory.UPLOAD
            "lifecycle", "applifecycle", "layout" -> LogCategory.LIFECYCLE
            "storage", "datastore", "db", "hashcache" -> LogCategory.STORAGE
            "watcher", "folderwatcher", "folderwatchermanager" -> LogCategory.WATCHER
            else -> LogCategory.OTHER
        }
    }

    private fun shouldLog(level: LogLevel, tag: String): Boolean {
        // Suppress noisy categories and sub-INFO levels unless verbose or dev diagnostics is on
        val category = inferCategory(tag)
        if (!isVerboseEnabled && !devDiagnosticsEnabled) {
            if (category == LogCategory.ANIM || category == LogCategory.INTERACTION || category == LogCategory.STORAGE) {
                return false
            }
            if (level.priority < LogLevel.INFO.priority) {
                return false
            }
        }
        return true
    }

    fun log(
        level: LogLevel,
        tag: String,
        opId: String? = null,
        tr: Throwable? = null,
        kind: LogKind = LogKind.GENERAL,
        runId: String? = null,
        fileName: String? = null,
        sizeBytes: Long? = null,
        durationMs: Long? = null,
        outcome: UploadOutcome = UploadOutcome.NONE,
        reasonCode: String? = null,
        userMessage: String? = null,
        suggestedAction: String? = null,
        isMock: Boolean = false,
        messageProvider: () -> String
    ) {
        if (!shouldLog(level, tag)) return

        val rawMessage = try { messageProvider() } catch (e: Exception) { "<Log evaluation failed: ${e.message}>" }
        val redactedMessage = redact(rawMessage)
        val redactedUserMessage = userMessage?.let { redact(it) }
        val redactedSuggestedAction = suggestedAction?.let { redact(it) }
        val threadName = Thread.currentThread().name
        val category = inferCategory(tag)

        emitLogEntry(
            level = level,
            tag = tag,
            threadName = threadName,
            opId = opId,
            category = category,
            message = redactedMessage,
            throwable = tr,
            kind = kind,
            runId = runId,
            fileName = fileName,
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            outcome = outcome,
            reasonCode = reasonCode,
            userMessage = redactedUserMessage,
            suggestedAction = redactedSuggestedAction,
            isMock = isMock
        )
    }

    private fun emitLogEntry(
        level: LogLevel,
        tag: String,
        threadName: String,
        opId: String?,
        category: LogCategory,
        message: String,
        throwable: Throwable?,
        kind: LogKind = LogKind.GENERAL,
        runId: String? = null,
        fileName: String? = null,
        sizeBytes: Long? = null,
        durationMs: Long? = null,
        outcome: UploadOutcome = UploadOutcome.NONE,
        reasonCode: String? = null,
        userMessage: String? = null,
        suggestedAction: String? = null,
        isMock: Boolean = false
    ) {
        val throwableText = throwable?.let { redact(buildStackTraceString(it)) }
        val redactedUserMessage = userMessage?.let { redact(it) }
        val redactedSuggestedAction = suggestedAction?.let { redact(it) }

        synchronized(memoryLogBuffer) {
            val lastEntry = memoryLogBuffer.peekLast()
            if (lastEntry != null &&
                lastEntry.tag == tag &&
                lastEntry.level == level &&
                lastEntry.message == message &&
                lastEntry.kind == LogKind.GENERAL
            ) {
                val updatedLast = lastEntry.copy(
                    repeatCount = lastEntry.repeatCount + 1,
                    timestamp = System.currentTimeMillis()
                )
                memoryLogBuffer.removeLast()
                memoryLogBuffer.addLast(updatedLast)
                _logs.value = memoryLogBuffer.toList()
                return
            }

            val entry = LogEntry(
                id = ++nextId,
                timestamp = System.currentTimeMillis(),
                level = level,
                tag = tag,
                threadName = threadName,
                opId = opId,
                category = category,
                message = message,
                throwableText = throwableText,
                kind = kind,
                runId = runId,
                fileName = fileName,
                sizeBytes = sizeBytes,
                durationMs = durationMs,
                outcome = outcome,
                reasonCode = reasonCode,
                userMessage = redactedUserMessage,
                suggestedAction = redactedSuggestedAction,
                repeatCount = 1,
                isMock = isMock
            )

            // Mirror to logcat (do not pass raw throwable; fullFormattedText already has redacted stack trace)
            try {
                when (level) {
                    LogLevel.VERBOSE -> Log.v(tag, entry.fullFormattedText)
                    LogLevel.DEBUG -> Log.d(tag, entry.fullFormattedText)
                    LogLevel.INFO -> Log.i(tag, entry.fullFormattedText)
                    LogLevel.WARN -> Log.w(tag, entry.fullFormattedText)
                    LogLevel.ERROR -> Log.e(tag, entry.fullFormattedText)
                }
            } catch (_: Throwable) {}

            if (memoryLogBuffer.size >= MAX_IN_MEMORY_LOGS) {
                memoryLogBuffer.pollFirst()
                _droppedEvents.value = droppedCounter.incrementAndGet()
            }
            memoryLogBuffer.addLast(entry)
            _logs.value = memoryLogBuffer.toList()

            // File logging (exclude mock entries from real disk files)
            if (isFileLoggingEnabled && logDir != null && !isMock) {
                scope.launch {
                    appendToFileRotating(entry)
                }
            }
        }
    }

    private fun appendToFileRotating(entry: LogEntry) {
        synchronized(fileLogLock) {
            try {
                if (!isFileLoggingEnabled) return
                val dir = logDir ?: return
                val file = File(dir, "lumen_$currentFileIndex.log")

                if (file.exists() && file.length() >= MAX_FILE_SIZE_BYTES) {
                    currentFileIndex = (currentFileIndex + 1) % ROTATING_FILE_COUNT
                    val nextFile = File(dir, "lumen_$currentFileIndex.log")
                    if (nextFile.exists()) {
                        nextFile.delete()
                    }
                }

                val targetFile = File(dir, "lumen_$currentFileIndex.log")
                FileWriter(targetFile, true).use { writer ->
                    writer.appendLine(entry.fullFormattedText)
                }
            } catch (e: Exception) {
                Log.w("LumenLogger", "appendToFileRotating error: ${redact(e.message ?: "unknown")}")
            }
        }
    }

    fun logRunStart(
        runId: String,
        queuedCount: Int,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        storageSaver: Boolean,
        useQuota: Boolean,
        threads: Int,
        isMock: Boolean = false
    ) {
        val msg = "Backup run '$runId' started: $queuedCount files queued (wifiOnly=$wifiOnly, chargingOnly=$chargingOnly, storageSaver=$storageSaver, useQuota=$useQuota, threads=$threads)"
        log(
            level = LogLevel.INFO,
            tag = "UploadEngine",
            kind = LogKind.RUN_START,
            runId = runId,
            isMock = isMock
        ) { msg }
    }

    fun logFileResult(
        runId: String,
        fileName: String,
        sizeBytes: Long,
        durationMs: Long,
        outcome: UploadOutcome,
        reasonCode: String? = null,
        userMessage: String? = null,
        suggestedAction: String? = null,
        rawMessage: String,
        isMock: Boolean = false
    ) {
        val level = when (outcome) {
            UploadOutcome.FAILED -> LogLevel.ERROR
            UploadOutcome.SKIPPED_DUPLICATE -> LogLevel.INFO
            UploadOutcome.UPLOADED -> LogLevel.INFO
            UploadOutcome.NONE -> LogLevel.DEBUG
        }
        log(
            level = level,
            tag = "UploadEngine",
            kind = LogKind.FILE_RESULT,
            runId = runId,
            fileName = fileName,
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            outcome = outcome,
            reasonCode = reasonCode,
            userMessage = userMessage,
            suggestedAction = suggestedAction,
            isMock = isMock
        ) { rawMessage }
    }

    fun logRunSummary(
        runId: String,
        uploadedCount: Int,
        skippedCount: Int,
        failedCount: Int,
        totalBytes: Long,
        durationMs: Long,
        avgSpeedBps: Double,
        isMock: Boolean = false
    ) {
        val speedStr = if (avgSpeedBps >= 1024 * 1024) {
            String.format(Locale.US, "%.1f MB/s", avgSpeedBps / (1024 * 1024))
        } else {
            String.format(Locale.US, "%.1f KB/s", avgSpeedBps / 1024)
        }
        val sizeStr = String.format(Locale.US, "%.1f MB", totalBytes.toDouble() / (1024 * 1024))
        val msg = "Backup run '$runId' summary: $uploadedCount uploaded, $skippedCount skipped, $failedCount failed ($sizeStr total, duration ${durationMs / 1000}s, avg $speedStr)"

        log(
            level = LogLevel.INFO,
            tag = "UploadEngine",
            kind = LogKind.RUN_SUMMARY,
            runId = runId,
            durationMs = durationMs,
            sizeBytes = totalBytes,
            isMock = isMock
        ) { msg }
    }

    fun logBlocked(
        runId: String,
        reasonCode: String,
        userMessage: String,
        suggestedAction: String,
        isMock: Boolean = false
    ) {
        log(
            level = LogLevel.WARN,
            tag = "UploadEngine",
            kind = LogKind.BLOCKED,
            runId = runId,
            reasonCode = reasonCode,
            userMessage = userMessage,
            suggestedAction = suggestedAction,
            isMock = isMock
        ) { "Backup run '$runId' BLOCKED: $userMessage ($suggestedAction)" }
    }

    fun v(tag: String, opId: String? = null, tr: Throwable? = null, msg: () -> String) {
        log(LogLevel.VERBOSE, tag, opId, tr, messageProvider = msg)
    }

    fun d(tag: String, opId: String? = null, tr: Throwable? = null, msg: () -> String) {
        log(LogLevel.DEBUG, tag, opId, tr, messageProvider = msg)
    }

    fun i(tag: String, opId: String? = null, tr: Throwable? = null, msg: () -> String) {
        log(LogLevel.INFO, tag, opId, tr, messageProvider = msg)
    }

    fun w(tag: String, opId: String? = null, tr: Throwable? = null, msg: () -> String) {
        log(LogLevel.WARN, tag, opId, tr, messageProvider = msg)
    }

    fun e(tag: String, opId: String? = null, tr: Throwable? = null, msg: () -> String) {
        log(LogLevel.ERROR, tag, opId, tr, messageProvider = msg)
    }

    fun v(tag: String, message: String, tr: Throwable?) = log(LogLevel.VERBOSE, tag, null, tr) { message }
    fun d(tag: String, message: String, tr: Throwable?) = log(LogLevel.DEBUG, tag, null, tr) { message }
    fun i(tag: String, message: String, tr: Throwable?) = log(LogLevel.INFO, tag, null, tr) { message }
    fun w(tag: String, message: String, tr: Throwable?) = log(LogLevel.WARN, tag, null, tr) { message }
    fun e(tag: String, message: String, tr: Throwable?) = log(LogLevel.ERROR, tag, null, tr) { message }

    fun v(tag: String, message: String, opId: String? = null, tr: Throwable? = null) {
        log(LogLevel.VERBOSE, tag, opId, tr) { message }
    }

    fun d(tag: String, message: String, opId: String? = null, tr: Throwable? = null) {
        log(LogLevel.DEBUG, tag, opId, tr) { message }
    }

    fun i(tag: String, message: String, opId: String? = null, tr: Throwable? = null) {
        log(LogLevel.INFO, tag, opId, tr) { message }
    }

    fun w(tag: String, message: String, opId: String? = null, tr: Throwable? = null) {
        log(LogLevel.WARN, tag, opId, tr) { message }
    }

    fun e(tag: String, message: String, opId: String? = null, tr: Throwable? = null) {
        log(LogLevel.ERROR, tag, opId, tr) { message }
    }

    inline fun <T> timed(tag: String, operation: String, opId: String? = null, block: () -> T): T {
        d(tag, opId = opId) { "[START] $operation" }
        val start = System.currentTimeMillis()
        return try {
            val result = block()
            val duration = System.currentTimeMillis() - start
            d(tag, opId = opId) { "[END] $operation completed in ${duration}ms" }
            result
        } catch (t: Throwable) {
            val duration = System.currentTimeMillis() - start
            e(tag, opId = opId, tr = t) { "[FAILED] $operation failed after ${duration}ms: ${t.message}" }
            throw t
        }
    }

    suspend inline fun <T> timedSuspend(tag: String, operation: String, opId: String? = null, crossinline block: suspend () -> T): T {
        d(tag, opId = opId) { "[START] $operation" }
        val start = System.currentTimeMillis()
        return try {
            val result = block()
            val duration = System.currentTimeMillis() - start
            d(tag, opId = opId) { "[END] $operation completed in ${duration}ms" }
            result
        } catch (t: Throwable) {
            val duration = System.currentTimeMillis() - start
            e(tag, opId = opId, tr = t) { "[FAILED] $operation failed after ${duration}ms: ${t.message}" }
            throw t
        }
    }

    fun animStart(
        name: String,
        target: String,
        property: String,
        from: Any?,
        to: Any?,
        spec: String,
        trigger: String,
        token: String? = null
    ) {
        v("Anim") {
            "[ANIM START] name='$name' target='$target' prop='$property' from='$from' -> to='$to' spec='$spec' trigger='$trigger'${token?.let { " token='$it'" } ?: ""}"
        }
    }

    fun animEnd(
        name: String,
        target: String,
        durationMs: Long,
        finalValue: Any?,
        completed: Boolean,
        interruptedBy: String? = null
    ) {
        v("Anim") {
            "[ANIM END] name='$name' target='$target' duration=${durationMs}ms finalValue='$finalValue' status=${if (completed) "COMPLETED" else "INTERRUPTED by '$interruptedBy'"}"
        }
    }

    private fun threadIdCompat(thread: Thread): Long {
        return if (Build.VERSION.SDK_INT >= 36) {
            thread.threadId()
        } else {
            @Suppress("DEPRECATION")
            thread.id
        }
    }

    private val isCrashHandlerInstalled = AtomicBoolean(false)
    fun installCrashHandler() {
        if (isCrashHandlerInstalled.compareAndSet(false, true)) {
            val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    val tid = threadIdCompat(thread)
                    e("Crash", opId = "CRASH", tr = throwable) {
                        "FATAL UNCAUGHT EXCEPTION on thread '${thread.name}' (id=$tid): ${throwable.message}"
                    }
                    if (isFileLoggingEnabled) {
                        synchronized(fileLogLock) {
                            logDir?.let { dir ->
                                val crashFile = File(dir, "lumen_crash.log")
                                if (crashFile.exists() && crashFile.length() >= MAX_CRASH_LOG_BYTES) {
                                    val backupFile = File(dir, "lumen_crash.log.1")
                                    if (backupFile.exists()) {
                                        backupFile.delete()
                                    }
                                    if (!crashFile.renameTo(backupFile)) {
                                        crashFile.delete()
                                    }
                                }
                                FileWriter(crashFile, true).use { writer ->
                                    writer.appendLine("==========================================")
                                    writer.appendLine("LUMEN CRASH: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())}")
                                    writer.appendLine("Thread: ${redact(thread.name)} (id=$tid)")
                                    writer.appendLine("Message: ${redact(throwable.message ?: "null")}")
                                    writer.appendLine(redact(buildStackTraceString(throwable)))
                                    writer.appendLine("==========================================")
                                }
                            }
                        }
                    }
                } catch (_: Exception) {}
                originalHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun startPeriodicSnapshot() {
        snapshotJob?.cancel()
        snapshotJob = scope.launch {
            while (isActive) {
                delay(30_000L)
                if (isVerboseEnabled) {
                    takeSystemSnapshot()
                }
            }
        }
    }

    private fun takeSystemSnapshot() {
        val runtime = Runtime.getRuntime()
        val usedMemMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
        val activeThreads = Thread.activeCount()

        // Emit only when memory delta >= 10 MB or thread count changed
        if (Math.abs(usedMemMb - lastSnapshotMemMb) >= 10 || activeThreads != lastSnapshotThreads) {
            lastSnapshotMemMb = usedMemMb
            lastSnapshotThreads = activeThreads
            v("Perf") {
                "System snapshot: usedMem=${usedMemMb}MB activeThreads=$activeThreads"
            }
        }
    }

    fun exportLogs(context: Context) {
        if (HardenedModePolicy.isEnabled) return
        val dir = logDir ?: return
        scope.launch(Dispatchers.IO) {
            try {
                val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val exportFile = File(exportDir, "lumen_export_logs.txt")
                synchronized(fileLogLock) {
                    FileWriter(exportFile, false).use { writer ->
                        dir.listFiles()?.sortedBy { it.name }?.forEach { logFile ->
                            writer.appendLine("--- FILE: ${logFile.name} ---")
                            writer.append(redactFileNamesAndPaths(redact(logFile.readText())))
                            writer.appendLine()
                        }
                    }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", exportFile)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, "Export Lumen Logs")
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(chooser)
            } catch (e: Exception) {
                LumenLogger.e("LumenLogger", "Export logs failed: ${e.message}", e)
            }
        }
    }

    fun clearLogs(context: Context? = null) {
        synchronized(memoryLogBuffer) {
            memoryLogBuffer.clear()
            _logs.value = emptyList()
        }
        synchronized(fileLogLock) {
            logDir?.listFiles()?.forEach { it.delete() }
            val cacheRoot = try {
                context?.cacheDir ?: appContext?.cacheDir ?: logDir?.parentFile
            } catch (_: Exception) {
                logDir?.parentFile
            }
            if (cacheRoot != null) {
                val exportDir = File(cacheRoot, "exports")
                exportDir.listFiles()?.forEach { it.delete() }
            }
        }
        i("LumenLogger") { "Cleared all logs" }
    }

    private fun buildStackTraceString(t: Throwable): String {
        val sb = StringBuilder()
        sb.append(t.javaClass.name).append(": ").append(t.message).append("\n")
        for (element in t.stackTrace.take(15)) {
            sb.append("\tat ").append(element.toString()).append("\n")
        }
        t.cause?.let { cause ->
            sb.append("Caused by: ").append(buildStackTraceString(cause))
        }
        return sb.toString()
    }
}
