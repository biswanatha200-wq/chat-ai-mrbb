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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_personas")
data class CachedPersonaEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val name: String,
    val gender: String,
    val age: Int,
    val bio: String,
    val systemTrait: String,
    val avatarKey: String,
    val accentHex: String,
    val modelEngine: String,
    val modelId: String,
    val currentMood: String,
    val bondScore: Int,
    val trustScore: Int,
    val energyScore: Int,
    val memorySummary: String,
    val lastMessagePreview: String,
    val unreadCount: Int,
    val pinned: Boolean,
    val avgLatencyMs: Int,
    val messageCount: Int,
    val updatedAtMillis: Long
)

@Entity(tableName = "cached_messages")
data class CachedMessageEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val personaId: String,
    val sender: String,
    val cipherText: String,
    val iv: String,
    val encryptionVersion: String,
    val modelUsed: String,
    val engineUsed: String,
    val latencyMs: Int,
    val tokensPerSec: Double,
    val moodTag: String,
    val readStatus: String,
    val createdAtMillis: Long,
    val pendingCloudSync: Boolean
)

@Entity(tableName = "cached_models")
data class CachedModelEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val name: String,
    val fileName: String,
    val architecture: String,
    val quantization: String,
    val parameterSize: String,
    val contextLength: Int,
    val fileSizeMb: Int,
    val endpointUrl: String,
    val accelerator: String,
    val gpuLayers: Int,
    val threads: Int,
    val active: Boolean,
    val updatedAtMillis: Long
)

@Entity(tableName = "downloaded_gguf_models")
data class DownloadedGgufEntity(
    @PrimaryKey val modelId: String,
    val userId: String,
    val fileName: String,
    val localFilePath: String,
    val sourceUrl: String,
    val fileSizeBytes: Long,
    val validGgufHeader: Boolean,
    val tensorCount: Long,
    val downloadedAtMillis: Long
)

@Dao
interface PersonaCacheDao {
    @Query("SELECT * FROM cached_personas WHERE userId = :userId ORDER BY pinned DESC, updatedAtMillis DESC")
    fun observePersonas(userId: String): Flow<List<CachedPersonaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPersonas(items: List<CachedPersonaEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPersona(item: CachedPersonaEntity)

    @Query("DELETE FROM cached_personas WHERE id = :personaId")
    suspend fun deletePersona(personaId: String)

    @Query("SELECT * FROM cached_messages WHERE userId = :userId AND personaId = :personaId ORDER BY createdAtMillis ASC")
    fun observeMessages(userId: String, personaId: String): Flow<List<CachedMessageEntity>>

    @Query("SELECT * FROM cached_messages WHERE userId = :userId ORDER BY createdAtMillis ASC")
    suspend fun getAllMessagesForUser(userId: String): List<CachedMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(items: List<CachedMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(item: CachedMessageEntity)

    @Query("SELECT * FROM cached_messages WHERE userId = :userId AND pendingCloudSync = 1 ORDER BY createdAtMillis ASC")
    suspend fun getPendingSyncMessages(userId: String): List<CachedMessageEntity>

    @Query("SELECT * FROM cached_models WHERE userId = :userId ORDER BY active DESC, updatedAtMillis DESC")
    fun observeModels(userId: String): Flow<List<CachedModelEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModels(items: List<CachedModelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModel(item: CachedModelEntity)

    @Query("DELETE FROM cached_models WHERE id = :modelId")
    suspend fun deleteModel(modelId: String)

    @Query("SELECT * FROM downloaded_gguf_models WHERE userId = :userId ORDER BY downloadedAtMillis DESC")
    fun observeDownloadedFiles(userId: String): Flow<List<DownloadedGgufEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownloadedFile(item: DownloadedGgufEntity)

    @Query("DELETE FROM downloaded_gguf_models WHERE modelId = :modelId")
    suspend fun deleteDownloadedFileByModelId(modelId: String)
}

@Database(
    entities = [
        CachedPersonaEntity::class,
        CachedMessageEntity::class,
        CachedModelEntity::class,
        DownloadedGgufEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppLocalDatabase : RoomDatabase() {
    abstract fun personaCacheDao(): PersonaCacheDao

    companion object {
        @Volatile
        private var INSTANCE: AppLocalDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `downloaded_gguf_models` (
                        `modelId` TEXT NOT NULL PRIMARY KEY,
                        `userId` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `validGgufHeader` INTEGER NOT NULL,
                        `tensorCount` INTEGER NOT NULL,
                        `downloadedAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): AppLocalDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppLocalDatabase::class.java,
                    "personachat_offline_cache.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
