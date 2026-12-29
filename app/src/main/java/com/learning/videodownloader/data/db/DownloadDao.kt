package com.learning.videodownloader.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.learning.videodownloader.data.DownloadStatus
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object (DAO) defining SQL queries for download history.
 *
 * Returning `Flow<List<DownloadEntity>>` makes Room automatically push
 * updated results to Jetpack Compose whenever rows change!
 */
@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT * FROM downloads
        WHERE (:query = '' OR title LIKE '%' || :query || '%' OR uploader LIKE '%' || :query || '%')
          AND (:status IS NULL OR status = :status)
          AND (:audioOnly = 0 OR quality = 'AUDIO_MP3')
        ORDER BY timestampMillis DESC
        """
    )
    fun observeFiltered(
        query: String,
        status: DownloadStatus?,
        audioOnly: Boolean
    ): Flow<List<DownloadEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(entities: List<DownloadEntity>)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM downloads")
    suspend fun clearAll()
}
