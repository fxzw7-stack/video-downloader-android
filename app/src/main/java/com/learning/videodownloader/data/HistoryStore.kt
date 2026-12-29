package com.learning.videodownloader.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Lightweight persistent store for download history using a JSON file in app internal storage.
 *
 * Educational note:
 * For larger apps with complex queries/filtering, you'd typically use Room (SQLite).
 * Using kotlinx.serialization + a StateFlow here keeps the code simple, readable,
 * and reactive in Jetpack Compose without extra annotation-processor setup.
 */
class HistoryStore(context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    private val historyFile = File(context.filesDir, "download_history.json")
    private val lock = Any()

    private val _records = MutableStateFlow<List<DownloadRecord>>(loadFromDisk())
    val records: StateFlow<List<DownloadRecord>> = _records.asStateFlow()

    fun addOrUpdate(record: DownloadRecord) {
        synchronized(lock) {
            val updated = buildList {
                add(record)
                addAll(_records.value.filterNot { it.id == record.id })
            }
            _records.value = updated
            saveToDisk(updated)
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            val updated = _records.value.filterNot { it.id == id }
            _records.value = updated
            saveToDisk(updated)
        }
    }

    fun clearAll() {
        synchronized(lock) {
            _records.value = emptyList()
            saveToDisk(emptyList())
        }
    }

    private fun loadFromDisk(): List<DownloadRecord> {
        return try {
            if (!historyFile.exists()) return emptyList()
            val text = historyFile.readText()
            if (text.isBlank()) return emptyList()
            json.decodeFromString<List<DownloadRecord>>(text)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read history file", e)
            emptyList()
        }
    }

    private fun saveToDisk(list: List<DownloadRecord>) {
        try {
            historyFile.writeText(json.encodeToString(list))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write history file", e)
        }
    }

    companion object {
        private const val TAG = "HistoryStore"
    }
}
