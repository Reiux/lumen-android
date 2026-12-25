package com.reiux.lumen.data.repository

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.compose.runtime.Immutable
import java.util.Calendar
import java.util.TimeZone

@Immutable
data class AccountStatsBreakdown(
    val accountEmail: String,
    val itemCount: Int,
    val totalBytes: Long
)

@Immutable
data class BackupStatsSummary(
    val year: Int,
    val totalItems: Int = 0,
    val totalBytes: Long = 0L,
    val yearItems: Int = 0,
    val yearBytes: Long = 0L,
    val photoCount: Int = 0,
    val videoCount: Int = 0,
    val legacyVerifiedCount: Int = 0,
    val dedupSavedCount: Int = 0,
    val dedupSavedBytes: Long = 0L,
    val busiestMonthIndex: Int? = null,
    val busiestMonthCount: Int = 0,
    val accountBreakdown: List<AccountStatsBreakdown> = emptyList()
)

private class BackupStatsAccumulator(private val year: Int) {
    private val yearBounds = yearEpochBoundsSec(year)
    private val cal = Calendar.getInstance()
    private var totalItems = 0
    private var totalBytes = 0L
    private var yearItems = 0
    private var yearBytes = 0L
    private var photoCount = 0
    private var videoCount = 0
    private var legacyCount = 0
    private var dedupCount = 0
    private var dedupBytes = 0L
    private val monthCounts = IntArray(12)
    private val byAccount = LinkedHashMap<String, Pair<Int, Long>>()

    fun record(cursor: Cursor) {
        val email = cursor.getString(0) ?: ""
        val size = cursor.getLong(1).coerceAtLeast(0L)
        val createdAt = cursor.getLong(2)
        val mediaType = cursor.getString(3) ?: "UNKNOWN"
        val sourceKind = cursor.getString(4) ?: "LEGACY"

        totalItems++
        totalBytes += size
        val prev = byAccount[email] ?: (0 to 0L)
        byAccount[email] = (prev.first + 1) to (prev.second + size)

        if (mediaType == "PHOTO") photoCount++ else if (mediaType == "VIDEO") videoCount++
        if (sourceKind == "LEGACY") legacyCount++
        if (sourceKind == "DEDUP_REMOTE" || sourceKind == "ALBUM_SYNC") {
            dedupCount++
            dedupBytes += size
        }
        if (createdAt in yearBounds.first until yearBounds.second) {
            yearItems++
            yearBytes += size
            cal.timeInMillis = createdAt * 1000L
            monthCounts[cal.get(Calendar.MONTH).coerceIn(0, 11)]++
        }
    }

    fun toSummary(): BackupStatsSummary {
        var bestMonth: Int? = null
        var bestCount = 0
        monthCounts.forEachIndexed { idx, cnt ->
            if (cnt > bestCount) {
                bestCount = cnt
                bestMonth = idx
            }
        }
        val breakdown = byAccount.entries
            .map { (email, pair) -> AccountStatsBreakdown(email, pair.first, pair.second) }
            .sortedByDescending { it.totalBytes }
        return BackupStatsSummary(
            year = year,
            totalItems = totalItems,
            totalBytes = totalBytes,
            yearItems = yearItems,
            yearBytes = yearBytes,
            photoCount = photoCount,
            videoCount = videoCount,
            legacyVerifiedCount = legacyCount,
            dedupSavedCount = dedupCount,
            dedupSavedBytes = dedupBytes,
            busiestMonthIndex = bestMonth,
            busiestMonthCount = bestCount,
            accountBreakdown = breakdown
        )
    }
}

internal fun queryBackupStatsSync(db: SQLiteDatabase, year: Int): BackupStatsSummary {
    val acc = BackupStatsAccumulator(year)
    db.rawQuery(
        "SELECT account_email, file_size, created_at, media_type, source_kind FROM file_hashes",
        null
    ).use { cursor ->
        while (cursor.moveToNext()) {
            acc.record(cursor)
        }
    }
    return acc.toSummary()
}

internal fun recapEligibilityCutoffEpochSec(year: Int, tz: TimeZone = TimeZone.getDefault()): Long =
    Calendar.getInstance(tz).apply {
        set(year, Calendar.DECEMBER, 20, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis / 1000L

internal fun isTimestampBeforeRecapCutoff(
    epochSec: Long,
    year: Int,
    tz: TimeZone = TimeZone.getDefault()
): Boolean = epochSec > 0L && epochSec < recapEligibilityCutoffEpochSec(year, tz)

internal fun hasBackupBeforeRecapCutoffSync(db: SQLiteDatabase, year: Int): Boolean {
    val cutoff = recapEligibilityCutoffEpochSec(year)
    return db.rawQuery(
        "SELECT 1 FROM file_hashes WHERE created_at > 0 AND created_at < ? LIMIT 1",
        arrayOf(cutoff.toString())
    ).use { cursor ->
        cursor.moveToFirst()
    }
}

internal fun yearEpochBoundsSec(year: Int, tz: TimeZone = TimeZone.getDefault()): Pair<Long, Long> {
    val start = Calendar.getInstance(tz).apply {
        set(year, Calendar.JANUARY, 1, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis / 1000L
    val end = Calendar.getInstance(tz).apply {
        set(year + 1, Calendar.JANUARY, 1, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis / 1000L
    return start to end
}
