package com.premiumnews.dashboard.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [NewsItem::class, RssSource::class], version = 4, exportSchema = false)
abstract class NewsDatabase : RoomDatabase() {
    abstract fun newsDao(): NewsDao
    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE news ADD COLUMN summarySaved INTEGER NOT NULL DEFAULT 0")
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rss_sources ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rss_sources ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rss_sources ADD COLUMN lastFetched INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rss_sources ADD COLUMN lastStatus TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE rss_sources ADD COLUMN lastError TEXT NOT NULL DEFAULT ''")
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE news ADD COLUMN sourceUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE news SET sourceUrl = (SELECT url FROM rss_sources WHERE rss_sources.title = news.source LIMIT 1) WHERE (SELECT COUNT(*) FROM rss_sources WHERE rss_sources.title = news.source) = 1")
            }
        }
        @Volatile private var INSTANCE: NewsDatabase? = null
        fun get(context: Context): NewsDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, NewsDatabase::class.java, "premium-news.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
                .also { INSTANCE = it }
        }
    }
}
