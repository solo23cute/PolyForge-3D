package com.example.data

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

@Entity(tableName = "saved_models")
data class SavedModelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val prompt: String,
    val category: String,
    val detailLevel: String,
    val blueprintJson: String,
    val vertexCount: Int,
    val triangleCount: Int,
    val partCount: Int,
    val primaryColorHex: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_videos")
data class SavedVideoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sourceText: String,
    val aspectRatio: String,
    val durationSec: Float,
    val filePath: String,
    val linkedModelTitle: String?,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_instructions")
data class CustomInstructionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val instructionText: String,
    val isActive: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface StudioDao {
    @Query("SELECT * FROM saved_models ORDER BY createdAt DESC")
    fun observeModels(): Flow<List<SavedModelEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertModel(entity: SavedModelEntity): Long

    @Query("DELETE FROM saved_models WHERE id = :id")
    suspend fun deleteModelById(id: Long)

    @Query("SELECT * FROM saved_videos ORDER BY createdAt DESC")
    fun observeVideos(): Flow<List<SavedVideoEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVideo(entity: SavedVideoEntity): Long

    @Query("DELETE FROM saved_videos WHERE id = :id")
    suspend fun deleteVideoById(id: Long)

    @Query("SELECT * FROM custom_instructions ORDER BY isActive DESC, updatedAt DESC")
    fun observeCustomInstructions(): Flow<List<CustomInstructionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCustomInstruction(entity: CustomInstructionEntity): Long

    @Query("UPDATE custom_instructions SET isActive = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setActiveCustomInstruction(id: Long)

    @Query("UPDATE custom_instructions SET isActive = 0")
    suspend fun clearActiveCustomInstruction()

    @Query("DELETE FROM custom_instructions WHERE id = :id")
    suspend fun deleteCustomInstructionById(id: Long)
}

@Database(
    entities = [SavedModelEntity::class, SavedVideoEntity::class, CustomInstructionEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun studioDao(): StudioDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "polyforge_studio.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

class StudioRepository(private val dao: StudioDao) {
    val models: Flow<List<SavedModelEntity>> = dao.observeModels()
    val videos: Flow<List<SavedVideoEntity>> = dao.observeVideos()
    val customInstructions: Flow<List<CustomInstructionEntity>> = dao.observeCustomInstructions()

    suspend fun saveModel(entity: SavedModelEntity): Long = dao.insertModel(entity)
    suspend fun deleteModel(id: Long) = dao.deleteModelById(id)

    suspend fun saveVideo(entity: SavedVideoEntity): Long = dao.insertVideo(entity)
    suspend fun deleteVideo(id: Long) = dao.deleteVideoById(id)

    suspend fun saveCustomInstruction(entity: CustomInstructionEntity): Long =
        dao.insertCustomInstruction(entity)

    suspend fun activateCustomInstruction(id: Long) = dao.setActiveCustomInstruction(id)
    suspend fun deactivateAllCustomInstructions() = dao.clearActiveCustomInstruction()
    suspend fun deleteCustomInstruction(id: Long) = dao.deleteCustomInstructionById(id)
}
