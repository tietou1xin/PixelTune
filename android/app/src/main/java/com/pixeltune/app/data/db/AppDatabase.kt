package com.pixeltune.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [ConversionEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun conversionDao(): ConversionDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null
        private var instanceContext: Context? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversions ADD COLUMN scorePath TEXT")
            }
        }

        fun get(context: Context): AppDatabase {
            val app = context.applicationContext
            val existing = INSTANCE
            if (existing != null && instanceContext === app) return existing
            return synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    app,
                    AppDatabase::class.java,
                    "pixeltune.db"
                ).addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build().also {
                        INSTANCE = it
                        instanceContext = app
                    }
            }
        }
    }
}
