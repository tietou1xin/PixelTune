package com.pixeltune.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversionDao {

    @Query("SELECT * FROM conversions ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ConversionEntity>>

    @Query("SELECT * FROM conversions WHERE id = :id")
    suspend fun getById(id: Long): ConversionEntity?

    @Query("SELECT * FROM conversions ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<ConversionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ConversionEntity): Long

    @Query("UPDATE conversions SET outputPath = :path, status = :status, diagnosticsJson = :diag, warnings = :warnings, bpm = :bpm, keyLabel = :key, melodyConfidence = :conf, durationSec = :duration, scorePath = :scorePath WHERE id = :id")
    suspend fun markCompleted(
        id: Long,
        path: String,
        status: String,
        diag: String,
        warnings: String,
        bpm: Double,
        key: String,
        conf: Double,
        duration: Double,
        scorePath: String? = null
    )

    @Query("UPDATE conversions SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)

    @Query("DELETE FROM conversions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM conversions")
    suspend fun count(): Int
}
