package com.premiumnews.dashboard.data

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.PrimaryKey

@Entity(tableName = "news")
data class NewsItem(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val link: String,
    val source: String,
    val category: String,
    val imageUrl: String = "",
    val publishedAt: Long,
    val saved: Boolean = false,
    val read: Boolean = false,
    val aiSummary: String = "",
    val summarySaved: Boolean = false,
    @ColumnInfo(defaultValue = "''") val sourceUrl: String = ""
)

@Entity(tableName = "rss_sources")
data class RssSource(
    @PrimaryKey val url: String,
    val title: String,
    val category: String = "Общее",
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    val favorite: Boolean = false,
    val sortOrder: Int = 0,
    val lastFetched: Long = 0,
    val lastStatus: String = "",
    val lastError: String = ""
)
