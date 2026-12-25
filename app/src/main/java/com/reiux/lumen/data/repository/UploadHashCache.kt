package com.reiux.lumen.data.repository

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.util.LumenLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class HashCacheEntry(
    val accountEmail: String,
    val sha1B64: String,
    val mediaKey: String,
    val fileSize: Long,
    val mtime: Long,
    val mediaType: String = "UNKNOWN",
    val sourceKind: String = "UPLOADED"
)

class UploadHashCache(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_FILE_HASHES_V2_SQL)
        db.execSQL(CREATE_FILE_HASHES_ACC_INDEX_SQL)
        db.execSQL(CREATE_PENDING_QUEUE_SQL)
        db.execSQL(CREATE_PENDING_QUEUE_INDEX_SQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Forward-only fall-through migrations: never DROP file_hashes so dedup cache and stats survive updates.
        if (oldVersion < 2) {
            migrateV1ToV2(db)
        }
    }

    suspend fun get(accountEmail: String, sha1B64: String, fileSize: Long): String? = withContext(Dispatchers.IO) {
        val normalizedEmail = accountEmail.trim().lowercase(Locale.ROOT)
        if (normalizedEmail.isEmpty() || sha1B64.isBlank()) return@withContext null
        try {
            readableDatabase.rawQuery(
                "SELECT media_key FROM file_hashes WHERE LOWER(account_email) = ? AND sha1_b64 = ? AND file_size = ?",
                arrayOf(normalizedEmail, sha1B64, fileSize.toString())
            ).use { cursor ->
                if (cursor.moveToFirst()) return@withContext cursor.getString(0)
            }
            // Fallback: match by account and SHA-1 hash alone if file size metadata differs
            readableDatabase.rawQuery(
                "SELECT media_key FROM file_hashes WHERE LOWER(account_email) = ? AND sha1_b64 = ?",
                arrayOf(normalizedEmail, sha1B64)
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "UploadHashCache.get failed: ${e.javaClass.simpleName}: ${e.message}" }
            null
        }
    }

    /** Strict account + SHA-1 + exact byte-size match required before local space reclamation. */
    suspend fun hasExactMatch(accountEmail: String, sha1B64: String, fileSize: Long): Boolean = withContext(Dispatchers.IO) {
        val normalizedEmail = accountEmail.trim().lowercase(Locale.ROOT)
        if (normalizedEmail.isEmpty() || sha1B64.isBlank() || fileSize <= 0L) return@withContext false
        try {
            readableDatabase.rawQuery(
                "SELECT 1 FROM file_hashes WHERE LOWER(account_email) = ? AND sha1_b64 = ? AND file_size = ? LIMIT 1",
                arrayOf(normalizedEmail, sha1B64, fileSize.toString())
            ).use { cursor ->
                cursor.moveToFirst()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "UploadHashCache.hasExactMatch failed: ${e.message}" }
            false
        }
    }

    suspend fun queryBackupStats(year: Int): BackupStatsSummary = withContext(Dispatchers.IO) {
        try {
            queryBackupStatsSync(readableDatabase, year)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "UploadHashCache.queryBackupStats failed: ${e.message}" }
            BackupStatsSummary(year = year)
        }
    }

    suspend fun hasBackupBeforeRecapCutoff(year: Int): Boolean = withContext(Dispatchers.IO) {
        try {
            hasBackupBeforeRecapCutoffSync(readableDatabase, year)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "UploadHashCache.hasBackupBeforeRecapCutoff failed: ${e.message}" }
            false
        }
    }

    suspend fun put(entry: HashCacheEntry) = withContext(Dispatchers.IO) {
        val normalizedEmail = entry.accountEmail.trim().lowercase(Locale.ROOT)
        if (normalizedEmail.isEmpty() || entry.sha1B64.isBlank() || entry.mediaKey.isBlank()) return@withContext
        try {
            val db = writableDatabase
            db.delete(
                "file_hashes",
                "LOWER(account_email) = ? AND account_email != ? AND sha1_b64 = ? AND file_size = ?",
                arrayOf(normalizedEmail, normalizedEmail, entry.sha1B64, entry.fileSize.toString())
            )
            val values = ContentValues().apply {
                put("account_email", normalizedEmail)
                put("sha1_b64", entry.sha1B64)
                put("media_key", entry.mediaKey)
                put("file_size", entry.fileSize)
                put("mtime", entry.mtime)
                put("created_at", System.currentTimeMillis() / 1000)
                put("media_type", entry.mediaType)
                put("source_kind", entry.sourceKind)
            }
            db.insertWithOnConflict("file_hashes", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "UploadHashCache.put failed: ${e.javaClass.simpleName}: ${e.message}" }
        }
    }

    suspend fun deleteForAccount(accountEmail: String): Unit = withContext(Dispatchers.IO) {
        val normalizedEmail = accountEmail.trim().lowercase(Locale.ROOT)
        if (normalizedEmail.isEmpty()) return@withContext
        try {
            val deletedRows = writableDatabase.delete(
                "file_hashes",
                "LOWER(account_email) = ?",
                arrayOf(normalizedEmail)
            )
            writableDatabase.delete(
                TABLE_PENDING_QUEUE,
                "LOWER(account_email) = ?",
                arrayOf(normalizedEmail)
            )
            LumenLogger.i(TAG) { "Deleted $deletedRows cached hash entry(s) for account ${LumenLogger.redact(normalizedEmail)}" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "UploadHashCache.deleteForAccount failed: ${e.javaClass.simpleName}: ${e.message}" }
        }
    }

    fun upsertPendingItemsSync(items: List<UploadItem>) {
        val persistable = items.filter { isPersistableQueueStatus(it.status) }
        if (persistable.isEmpty()) return
        try {
            val db = writableDatabase
            val now = System.currentTimeMillis()
            db.beginTransaction()
            try {
                persistable.forEachIndexed { idx, item ->
                    db.insertWithOnConflict(
                        TABLE_PENDING_QUEUE,
                        null,
                        toPendingContentValues(item, now + idx),
                        SQLiteDatabase.CONFLICT_REPLACE
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "upsertPendingItemsSync failed: ${e.message}" }
        }
    }

    fun updatePendingItemStatusSync(id: String, status: UploadStatus, error: String? = null) {
        try {
            val db = writableDatabase
            if (!isPersistableQueueStatus(status)) {
                db.delete(TABLE_PENDING_QUEUE, "id = ?", arrayOf(id))
                return
            }
            val values = ContentValues().apply {
                put("status", status.name)
                put("error", error)
                if (status == UploadStatus.QUEUED) put("bytes_uploaded", 0L)
            }
            db.update(TABLE_PENDING_QUEUE, values, "id = ?", arrayOf(id))
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "updatePendingItemStatusSync failed: ${e.message}" }
        }
    }

    fun removePendingItemsSync(ids: Collection<String>) {
        if (ids.isEmpty()) return
        try {
            val db = writableDatabase
            db.beginTransaction()
            try {
                for (id in ids) {
                    db.delete(TABLE_PENDING_QUEUE, "id = ?", arrayOf(id))
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "removePendingItemsSync failed: ${e.message}" }
        }
    }

    fun clearPendingQueueSync() {
        try {
            writableDatabase.delete(TABLE_PENDING_QUEUE, null, null)
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "clearPendingQueueSync failed: ${e.message}" }
        }
    }

    /**
     * Recovers persisted queue items on cold start: any row left in-flight (HASHING/CHECKING/UPLOADING/COMMITTING)
     * resets to QUEUED with bytesUploaded=0, and rows whose backing file vanished are pruned.
     */
    fun loadAndRecoverPendingQueueSync(): List<UploadItem> {
        return try {
            val db = writableDatabase
            db.execSQL(RECOVER_IN_FLIGHT_SQL)
            val recovered = mutableListOf<UploadItem>()
            val vanishedIds = mutableListOf<String>()
            db.rawQuery(SELECT_PENDING_QUEUE_SQL, null).use { cursor ->
                collectRecoveredRows(cursor, recovered, vanishedIds)
            }
            if (vanishedIds.isNotEmpty()) removePendingItemsSync(vanishedIds)
            recovered
        } catch (e: Exception) {
            LumenLogger.w(TAG) { "loadAndRecoverPendingQueueSync failed: ${e.message}" }
            emptyList()
        }
    }

    fun getPendingFilePathsSync(): Set<String> {
        return try {
            readableDatabase.rawQuery("SELECT file_path FROM $TABLE_PENDING_QUEUE", null).use { cursor ->
                readNonBlankPaths(cursor)
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    companion object {
        private const val TAG = "HashCache"
        const val DATABASE_NAME = "lumen_hash_cache.db"
        const val DATABASE_VERSION = 2
        internal const val TABLE_PENDING_QUEUE = "pending_upload_queue"

        private val SELECT_PENDING_QUEUE_SQL = """
            SELECT id, file_path, file_name, file_size, bytes_uploaded, status, error,
                   target_album_mode, custom_album_name, custom_album_nickname,
                   account_email, original_file_path, storage_saver, use_quota, allow_delete_after_backup
            FROM $TABLE_PENDING_QUEUE
            ORDER BY enqueued_at ASC
        """.trimIndent()

        internal val CREATE_FILE_HASHES_V2_SQL = """
            CREATE TABLE IF NOT EXISTS file_hashes (
                account_email TEXT NOT NULL,
                sha1_b64 TEXT NOT NULL,
                media_key TEXT NOT NULL,
                file_size INTEGER NOT NULL,
                mtime INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                media_type TEXT NOT NULL DEFAULT 'UNKNOWN',
                source_kind TEXT NOT NULL DEFAULT 'UPLOADED',
                PRIMARY KEY (account_email, sha1_b64, file_size)
            );
        """.trimIndent()

        internal const val CREATE_FILE_HASHES_ACC_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS idx_file_hashes_acc ON file_hashes(account_email COLLATE NOCASE);"

        internal val CREATE_PENDING_QUEUE_SQL = """
            CREATE TABLE IF NOT EXISTS $TABLE_PENDING_QUEUE (
                id TEXT PRIMARY KEY,
                file_path TEXT NOT NULL,
                file_name TEXT NOT NULL,
                file_size INTEGER NOT NULL,
                bytes_uploaded INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL,
                error TEXT,
                target_album_mode TEXT NOT NULL DEFAULT 'NONE',
                custom_album_name TEXT,
                custom_album_nickname TEXT,
                account_email TEXT,
                original_file_path TEXT,
                storage_saver INTEGER NOT NULL DEFAULT 0,
                use_quota INTEGER NOT NULL DEFAULT 0,
                allow_delete_after_backup INTEGER NOT NULL DEFAULT 0,
                enqueued_at INTEGER NOT NULL
            );
        """.trimIndent()

        internal const val CREATE_PENDING_QUEUE_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS idx_pending_queue_status ON $TABLE_PENDING_QUEUE(status, enqueued_at);"

        internal const val RECOVER_IN_FLIGHT_SQL =
            "UPDATE $TABLE_PENDING_QUEUE SET status = 'QUEUED', bytes_uploaded = 0 " +
                "WHERE status IN ('HASHING', 'CHECKING', 'UPLOADING', 'COMMITTING');"

        internal fun migrationV1ToV2Statements(): List<String> = listOf(
            "ALTER TABLE file_hashes ADD COLUMN media_type TEXT NOT NULL DEFAULT 'UNKNOWN';",
            "ALTER TABLE file_hashes ADD COLUMN source_kind TEXT NOT NULL DEFAULT 'LEGACY';",
            CREATE_PENDING_QUEUE_SQL,
            CREATE_PENDING_QUEUE_INDEX_SQL
        )

        private fun migrateV1ToV2(db: SQLiteDatabase) {
            val existingColumns = HashSet<String>()
            db.rawQuery("PRAGMA table_info(file_hashes)", null).use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0) existingColumns.add(cursor.getString(nameIdx))
                }
            }
            if ("media_type" !in existingColumns) {
                db.execSQL("ALTER TABLE file_hashes ADD COLUMN media_type TEXT NOT NULL DEFAULT 'UNKNOWN';")
            }
            if ("source_kind" !in existingColumns) {
                db.execSQL("ALTER TABLE file_hashes ADD COLUMN source_kind TEXT NOT NULL DEFAULT 'LEGACY';")
            }
            db.execSQL(CREATE_FILE_HASHES_ACC_INDEX_SQL)
            db.execSQL(CREATE_PENDING_QUEUE_SQL)
            db.execSQL(CREATE_PENDING_QUEUE_INDEX_SQL)
        }

        internal fun isPersistableQueueStatus(status: UploadStatus): Boolean =
            status != UploadStatus.COMPLETED && status != UploadStatus.SKIPPED

        internal fun recoverStatusOnColdStart(status: UploadStatus): UploadStatus = when (status) {
            UploadStatus.HASHING,
            UploadStatus.CHECKING,
            UploadStatus.UPLOADING,
            UploadStatus.COMMITTING -> UploadStatus.QUEUED
            else -> status
        }
    }
}

private fun toPendingContentValues(item: UploadItem, enqueuedAt: Long): ContentValues = ContentValues().apply {
    put("id", item.id)
    put("file_path", item.filePath)
    put("file_name", item.fileName)
    put("file_size", item.fileSize)
    put("bytes_uploaded", item.bytesUploaded)
    put("status", item.status.name)
    put("error", item.error)
    put("target_album_mode", item.targetAlbumMode.name)
    put("custom_album_name", item.customAlbumName)
    put("custom_album_nickname", item.customAlbumNickname)
    put("account_email", item.accountEmail)
    put("original_file_path", item.originalFilePath)
    put("storage_saver", if (item.storageSaver) 1 else 0)
    put("use_quota", if (item.useQuota) 1 else 0)
    put("allow_delete_after_backup", if (item.allowDeleteAfterBackup) 1 else 0)
    put("enqueued_at", enqueuedAt)
}

private fun collectRecoveredRows(
    cursor: Cursor,
    recovered: MutableList<UploadItem>,
    vanishedIds: MutableList<String>
) {
    while (cursor.moveToNext()) {
        val id = cursor.getString(0)
        val filePath = cursor.getString(1)
        val file = File(filePath)
        if (!file.exists() || file.length() <= 0L) {
            vanishedIds.add(id)
            continue
        }
        recovered.add(readQueueItemFromCursor(cursor, id, filePath))
    }
}

private fun readQueueItemFromCursor(cursor: Cursor, id: String, filePath: String): UploadItem {
    val rawStatus = try { UploadStatus.valueOf(cursor.getString(5)) } catch (_: Exception) { UploadStatus.QUEUED }
    val status = UploadHashCache.recoverStatusOnColdStart(rawStatus)
    val mode = try { AlbumTargetMode.valueOf(cursor.getString(7)) } catch (_: Exception) { AlbumTargetMode.NONE }
    return UploadItem(
        id = id,
        filePath = filePath,
        fileName = cursor.getString(2),
        fileSize = cursor.getLong(3),
        bytesUploaded = if (status == UploadStatus.QUEUED) 0L else cursor.getLong(4),
        status = status,
        error = cursor.getString(6),
        targetAlbumMode = mode,
        customAlbumName = cursor.getString(8),
        customAlbumNickname = cursor.getString(9),
        accountEmail = cursor.getString(10),
        originalFilePath = cursor.getString(11),
        storageSaver = cursor.getInt(12) != 0,
        useQuota = cursor.getInt(13) != 0,
        allowDeleteAfterBackup = cursor.getInt(14) != 0
    )
}

private fun readNonBlankPaths(cursor: Cursor): Set<String> {
    val paths = HashSet<String>()
    while (cursor.moveToNext()) {
        val path = cursor.getString(0)
        if (!path.isNullOrBlank()) paths.add(path)
    }
    return paths
}
