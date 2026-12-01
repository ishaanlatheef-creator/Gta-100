package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "local_saves")
data class LocalSaveEntity(
    @PrimaryKey val userId: String,
    val driverName: String,
    val selectedCarId: String,
    val credits: Long,
    val bestScore: Long,
    val topSpeedKmh: Long,
    val totalDriftMeters: Long,
    val totalCheckpoints: Long,
    val graphicsMode: String,
    val languageCode: String,
    val unlockedCarsCsv: String,
    val unlockedAchievementsCsv: String,
    val pendingSyncRuns: Int,
    val updatedAtMillis: Long
)

@Dao
interface LocalSaveDao {
    @Query("SELECT * FROM local_saves WHERE userId = :userId LIMIT 1")
    fun observeSave(userId: String): Flow<LocalSaveEntity?>

    @Query("SELECT * FROM local_saves WHERE userId = :userId LIMIT 1")
    suspend fun getSaveOnce(userId: String): LocalSaveEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSave(save: LocalSaveEntity)
}

@Database(entities = [LocalSaveEntity::class], version = 1, exportSchema = false)
abstract class ApexDatabase : RoomDatabase() {
    abstract fun localSaveDao(): LocalSaveDao

    companion object {
        @Volatile
        private var instance: ApexDatabase? = null

        fun getInstance(context: Context): ApexDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ApexDatabase::class.java,
                    "apex_metro_offline.db"
                ).build().also { instance = it }
            }
        }
    }
}
