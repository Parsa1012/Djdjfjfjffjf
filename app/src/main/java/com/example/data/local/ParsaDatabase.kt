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

@Entity(tableName = "recent_videos")
data class RecentVideoEntity(
    @PrimaryKey val uriString: String,
    val title: String,
    val durationMs: Long = 0L,
    val lastPositionMs: Long = 0L,
    val subtitleOffsetMs: Long = 0L,
    val lastPlayedAt: Long = System.currentTimeMillis(),
    val aiTranscriptJson: String? = null,
    val aiTranslatedJson: String? = null
)

@Entity(tableName = "subtitle_jobs")
data class SubtitleJobEntity(
    @PrimaryKey val id: String,
    val videoUri: String,
    val videoTitle: String,
    val durationMs: Long = 0L,
    val targetLanguage: String = "",
    val translateEnabled: Boolean = true,
    val chunkDurationMs: Long = 20_000L,
    val totalChunks: Int = 0,
    val completedTranscribedChunks: Int = 0,
    val transcribedCuesJson: String = "[]",
    val transcribedCueCount: Int = 0,
    val translatedCuesJson: String = "[]",
    val translatedCueCount: Int = 0,
    val completedChunksJson: String = "[]",
    val completedTranslateBatchesJson: String = "[]",
    val status: String = "QUEUED",
    val phase: String = "TRANSCRIBING",
    val errorMessage: String? = null,
    val pausedByUser: Boolean = false,
    val autoRetryCount: Int = 0,
    val autoRetryable: Boolean = true,
    val activeKeyCount: Int = 1,
    val lastModelUsed: String? = null,
    val lastKeyLabelUsed: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface RecentVideoDao {
    @Query("SELECT * FROM recent_videos ORDER BY lastPlayedAt DESC")
    fun getAllRecentVideos(): Flow<List<RecentVideoEntity>>

    @Query("SELECT * FROM recent_videos WHERE uriString = :uriString LIMIT 1")
    suspend fun getVideoByUri(uriString: String): RecentVideoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideo(video: RecentVideoEntity)

    @Query("UPDATE recent_videos SET lastPositionMs = :positionMs, durationMs = :durationMs, lastPlayedAt = :timestamp WHERE uriString = :uriString")
    suspend fun updatePlaybackProgress(uriString: String, positionMs: Long, durationMs: Long, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE recent_videos SET subtitleOffsetMs = :offsetMs WHERE uriString = :uriString")
    suspend fun updateSubtitleOffset(uriString: String, offsetMs: Long)

    @Query("UPDATE recent_videos SET aiTranscriptJson = :transcriptJson WHERE uriString = :uriString")
    suspend fun updateAiTranscript(uriString: String, transcriptJson: String?)

    @Query("UPDATE recent_videos SET aiTranslatedJson = :translatedJson WHERE uriString = :uriString")
    suspend fun updateAiTranslation(uriString: String, translatedJson: String?)

    @Query("UPDATE recent_videos SET aiTranscriptJson = NULL, aiTranslatedJson = NULL WHERE uriString = :uriString")
    suspend fun clearAiCache(uriString: String)

    @Query("DELETE FROM recent_videos WHERE uriString = :uriString")
    suspend fun deleteByUri(uriString: String)
}

@Dao
interface SubtitleJobDao {
    @Query("SELECT * FROM subtitle_jobs ORDER BY updatedAt DESC")
    fun getAllJobs(): Flow<List<SubtitleJobEntity>>

    @Query("SELECT * FROM subtitle_jobs WHERE id = :id LIMIT 1")
    suspend fun getJobById(id: String): SubtitleJobEntity?

    @Query("SELECT * FROM subtitle_jobs WHERE status = 'RUNNING'")
    suspend fun getRunningJobs(): List<SubtitleJobEntity>

    @Query(
        "SELECT * FROM subtitle_jobs " +
            "WHERE status IN ('RUNNING', 'QUEUED', 'ERROR') " +
            "AND pausedByUser = 0 AND autoRetryable = 1 " +
            "ORDER BY updatedAt ASC"
    )
    suspend fun getPendingAutoResumeJobs(): List<SubtitleJobEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJob(job: SubtitleJobEntity)

    @Query("DELETE FROM subtitle_jobs WHERE id = :id")
    suspend fun deleteJobById(id: String)
}

@Database(
    entities = [RecentVideoEntity::class, SubtitleJobEntity::class],
    version = 3,
    exportSchema = false
)
abstract class ParsaDatabase : RoomDatabase() {
    abstract fun recentVideoDao(): RecentVideoDao
    abstract fun subtitleJobDao(): SubtitleJobDao

    companion object {
        @Volatile
        private var INSTANCE: ParsaDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS subtitle_jobs (
                        id TEXT NOT NULL PRIMARY KEY,
                        videoUri TEXT NOT NULL,
                        videoTitle TEXT NOT NULL,
                        durationMs INTEGER NOT NULL,
                        targetLanguage TEXT NOT NULL,
                        translateEnabled INTEGER NOT NULL,
                        chunkDurationMs INTEGER NOT NULL,
                        totalChunks INTEGER NOT NULL,
                        completedTranscribedChunks INTEGER NOT NULL,
                        transcribedCuesJson TEXT NOT NULL,
                        translatedCuesJson TEXT NOT NULL,
                        translatedCueCount INTEGER NOT NULL,
                        status TEXT NOT NULL,
                        phase TEXT NOT NULL,
                        errorMessage TEXT,
                        lastModelUsed TEXT,
                        lastKeyLabelUsed TEXT,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subtitle_jobs ADD COLUMN transcribedCueCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE subtitle_jobs ADD COLUMN completedChunksJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE subtitle_jobs ADD COLUMN completedTranslateBatchesJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE subtitle_jobs ADD COLUMN pausedByUser INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE subtitle_jobs ADD COLUMN autoRetryCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE subtitle_jobs ADD COLUMN autoRetryable INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE subtitle_jobs ADD COLUMN activeKeyCount INTEGER NOT NULL DEFAULT 1")
            }
        }

        fun getInstance(context: Context): ParsaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ParsaDatabase::class.java,
                    "parsa_player.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
