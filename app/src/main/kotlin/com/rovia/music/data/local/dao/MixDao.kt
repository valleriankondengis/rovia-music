package com.rovia.music.data.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import com.rovia.music.data.local.entity.MixEntity
import com.rovia.music.data.local.entity.MixTrackEntity

@Dao
interface MixDao {
    @Insert
    suspend fun insertMix(mix: MixEntity): Long

    @Insert
    suspend fun insertMixTracks(entries: List<MixTrackEntity>): List<Long>

    @Query("SELECT * FROM mixes WHERE mixKey = :mixKey LIMIT 1")
    suspend fun getMixByKey(mixKey: String): MixEntity?

    @Query("SELECT * FROM mix_tracks WHERE mixId = :mixId ORDER BY sortOrder ASC")
    suspend fun getMixTracks(mixId: Long): List<MixTrackEntity>

    @Query("DELETE FROM mixes WHERE mixKey = :mixKey")
    suspend fun deleteMixByKey(mixKey: String)

    @Query("DELETE FROM mixes WHERE validDate < :validDate")
    suspend fun deleteMixesOlderThan(validDate: String)

    /**
     * Atomically replaces the mix stored under [mix] key with the new header
     * and entries. The old header and its entries are removed first, so the
     * unique mixKey index never conflicts with a stale row.
     */
    @Transaction
    suspend fun replaceMix(mix: MixEntity, entries: List<MixTrackEntity>): Long {
        deleteMixByKey(mix.mixKey)
        val mixId = insertMix(mix)
        if (entries.isNotEmpty()) {
            insertMixTracks(entries.map { entry -> entry.copy(mixId = mixId) })
        }
        return mixId
    }
}
