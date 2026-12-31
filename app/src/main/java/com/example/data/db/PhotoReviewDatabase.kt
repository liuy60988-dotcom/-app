package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        PhotoEntity::class,
        PhotoGroupEntity::class,
        PhotoEmbeddingEntity::class,
        ReviewEntity::class,
        PhotoNoteEntity::class,
        AnalysisTaskEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PhotoReviewDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun photoDao(): PhotoDao
    abstract fun photoGroupDao(): PhotoGroupDao
    abstract fun photoEmbeddingDao(): PhotoEmbeddingDao
    abstract fun reviewDao(): ReviewDao
    abstract fun photoNoteDao(): PhotoNoteDao
    abstract fun analysisTaskDao(): AnalysisTaskDao

    companion object {
        const val DB_NAME = "ai_photo_review.db"

        @Volatile
        private var instance: PhotoReviewDatabase? = null

        // Ready for future schema evolution without losing review history
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // No-op baseline migration placeholder for schema version upgrades
            }
        }

        fun getInstance(context: Context): PhotoReviewDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PhotoReviewDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
