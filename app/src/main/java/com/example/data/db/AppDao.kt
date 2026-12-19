package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    // Makamlar
    @Query("SELECT * FROM makamlar ORDER BY isCustom ASC, ad ASC")
    fun observeMakams(): Flow<List<MakamEntity>>

    @Query("SELECT COUNT(*) FROM makamlar")
    suspend fun getMakamCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMakam(makam: MakamEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMakams(makams: List<MakamEntity>)

    @Query("DELETE FROM makamlar WHERE id = :id AND isCustom = 1")
    suspend fun deleteCustomMakam(id: String)

    // Learning events (personal templates are deterministically derived from these!)
    @Query("SELECT * FROM learning_events ORDER BY createdAtMs DESC")
    fun observeLearningEvents(): Flow<List<LearningEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLearningEvent(event: LearningEventEntity): Long

    @Query("DELETE FROM learning_events WHERE id = :id")
    suspend fun deleteLearningEventById(id: Long)

    @Query("DELETE FROM learning_events WHERE makamId = :makamId")
    suspend fun deleteLearningEventsForMakam(makamId: String)

    @Query("DELETE FROM learning_events")
    suspend fun clearAllLearningEvents()

    // Sessions
    @Query("SELECT * FROM sessions ORDER BY startedAtMs DESC")
    fun observeSessions(): Flow<List<SessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: SessionEntity): Long

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun deleteSessionById(id: Long)

    @Query("DELETE FROM sessions")
    suspend fun clearAllSessions()
}
