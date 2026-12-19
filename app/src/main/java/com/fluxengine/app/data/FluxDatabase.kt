package com.fluxengine.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Insert
    suspend fun insert(entity: DownloadEntity): Long

    @Update
    suspend fun update(entity: DownloadEntity)

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads ORDER BY id")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SegmentDao {
    @Insert
    suspend fun insertAll(entities: List<SegmentEntity>)

    @Insert
    suspend fun insert(entity: SegmentEntity)

    @Update
    suspend fun update(entity: SegmentEntity)

    @Query("SELECT * FROM segments WHERE downloadId = :id ORDER BY start")
    suspend fun forDownload(id: Long): List<SegmentEntity>

    @Query("DELETE FROM segments WHERE downloadId = :id")
    suspend fun clearFor(id: Long)

    @Transaction
    suspend fun replaceFor(id: Long, entities: List<SegmentEntity>) {
        clearFor(id)
        if (entities.isNotEmpty()) insertAll(entities)
    }
}

@Database(
    entities = [DownloadEntity::class, SegmentEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class FluxDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun segmentDao(): SegmentDao

    companion object {
        @Volatile
        private var instance: FluxDatabase? = null

        fun get(context: Context): FluxDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FluxDatabase::class.java,
                    "flux.db",
                ).build().also { instance = it }
            }
    }
}
