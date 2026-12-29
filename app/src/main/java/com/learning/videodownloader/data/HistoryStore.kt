package com.learning.videodownloader.data

import android.content.Context
import android.util.Log
import com.learning.videodownloader.data.db.AppDatabase
import com.learning.videodownloader.data.db.toEntity
import com.learning.videodownloader.data.db.toRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Filter chips shown on the History screen.
 */
enum class HistoryFilter(val label: String) {
    ALL("All"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    AUDIO("Audio (MP3)")
}

/**
 * Repository wrapping Room Database (`DownloadDao`) for download history.
 *
 * Also performs a one-time automatic migration if an older `download_history.json`
 * file exists from v1.0.0 / v1.1.0, so existing users keep their history.
 */
class HistoryStore(context: Context) {

    private val dao = AppDatabase.getInstance(context).downloadDao()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val legacyJsonFile = File(context.filesDir, "download_history.json")

    private val json = Json { ignoreUnknownKeys = true }

    val records: Flow<List<DownloadRecord>> = dao.observeAll()
        .map { list -> list.map { it.toRecord() } }

    init {
        migrateLegacyJsonIfNeeded()
    }

    fun observeFiltered(
        query: String,
        filter: HistoryFilter
    ): Flow<List<DownloadRecord>> {
        val statusFilter = when (filter) {
            HistoryFilter.COMPLETED -> DownloadStatus.COMPLETED
            HistoryFilter.FAILED -> DownloadStatus.FAILED
            HistoryFilter.ALL, HistoryFilter.AUDIO -> null
        }
        val audioOnly = filter == HistoryFilter.AUDIO

        return dao.observeFiltered(
            query = query.trim(),
            status = statusFilter,
            audioOnly = audioOnly
        ).map { list -> list.map { it.toRecord() } }
    }

    fun addOrUpdate(record: DownloadRecord) {
        ioScope.launch {
            dao.upsert(record.toEntity())
        }
    }

    fun remove(id: String) {
        ioScope.launch {
            dao.deleteById(id)
        }
    }

    fun clearAll() {
        ioScope.launch {
            dao.clearAll()
        }
    }

    private fun migrateLegacyJsonIfNeeded() {
        if (!legacyJsonFile.exists()) return
        ioScope.launch {
            try {
                val text = legacyJsonFile.readText()
                if (text.isNotBlank()) {
                    val legacyRecords = json.decodeFromString<List<DownloadRecord>>(text)
                    if (legacyRecords.isNotEmpty()) {
                        dao.insertAllIgnore(legacyRecords.map { it.toEntity() })
                    }
                }
                legacyJsonFile.delete()
                Log.i(TAG, "Migrated legacy JSON history to Room database")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to migrate legacy JSON history", e)
            }
        }
    }

    companion object {
        private const val TAG = "HistoryStore"
    }
}
