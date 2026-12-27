package com.premiumnews.dashboard.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface NewsDao {
    @Query("SELECT * FROM news ORDER BY publishedAt DESC LIMIT 500") fun observeLatest(): Flow<List<NewsItem>>
    @Query("SELECT * FROM news WHERE EXISTS (SELECT 1 FROM rss_sources WHERE (rss_sources.url = news.sourceUrl OR (news.sourceUrl = '' AND rss_sources.title = news.source)) AND enabled = 1) ORDER BY publishedAt DESC LIMIT 500") fun observeEnabled(): Flow<List<NewsItem>>
    @Query("SELECT * FROM news WHERE EXISTS (SELECT 1 FROM rss_sources WHERE (rss_sources.url = news.sourceUrl OR (news.sourceUrl = '' AND rss_sources.title = news.source)) AND enabled = 1) ORDER BY publishedAt DESC LIMIT :limit") suspend fun latestEnabled(limit: Int = 500): List<NewsItem>
    @Query("SELECT * FROM news WHERE saved = 1 ORDER BY publishedAt DESC") fun observeSaved(): Flow<List<NewsItem>>
    @Query("SELECT * FROM news WHERE summarySaved = 1 ORDER BY publishedAt DESC") fun observeSavedSummaries(): Flow<List<NewsItem>>
    @Query("SELECT * FROM news WHERE id = :id LIMIT 1") suspend fun find(id: String): NewsItem?
    @Query("SELECT * FROM news ORDER BY publishedAt DESC LIMIT :limit") suspend fun latest(limit: Int = 20): List<NewsItem>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertNews(items: List<NewsItem>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertOne(item: NewsItem)
    @Query("UPDATE news SET imageUrl = :image WHERE id = :id AND imageUrl = ''") suspend fun setImage(id: String, image: String)
    @Query("UPDATE news SET read = 1 WHERE id = :id") suspend fun markRead(id: String)
    @Query("SELECT * FROM news WHERE aiSummary = '' ORDER BY publishedAt DESC LIMIT :limit") suspend fun withoutSummary(limit: Int = 8): List<NewsItem>
    @Query("UPDATE news SET aiSummary = :summary WHERE id = :id") suspend fun updateSummary(id: String, summary: String)
    @Query("SELECT id FROM news WHERE saved = 1") suspend fun savedIds(): List<String>
    @Query("SELECT * FROM news WHERE saved = 1 OR summarySaved = 1") suspend fun keptNews(): List<NewsItem>
    @Query("SELECT * FROM rss_sources ORDER BY sortOrder ASC, builtIn DESC, title") suspend fun allSources(): List<RssSource>
    @Query("UPDATE news SET saved = :saved WHERE id = :id") suspend fun setSaved(id: String, saved: Boolean)
    @Query("UPDATE news SET summarySaved = :saved WHERE id = :id") suspend fun setSummarySaved(id: String, saved: Boolean)
    @Query("SELECT COUNT(*) FROM news WHERE read = 0") suspend fun unreadCount(): Int
    @Query("DELETE FROM news WHERE publishedAt < :before AND saved = 0 AND summarySaved = 0") suspend fun prune(before: Long)
    /** Отдельно для включённых и отключённых лент, чтобы вторые не вытесняли первые. */
    @Query("DELETE FROM news WHERE saved = 0 AND summarySaved = 0 AND id NOT IN (SELECT id FROM news WHERE EXISTS (SELECT 1 FROM rss_sources WHERE (rss_sources.url = news.sourceUrl OR (news.sourceUrl = '' AND rss_sources.title = news.source)) AND enabled = 1) ORDER BY publishedAt DESC LIMIT :keep) AND id NOT IN (SELECT id FROM news WHERE NOT EXISTS (SELECT 1 FROM rss_sources WHERE (rss_sources.url = news.sourceUrl OR (news.sourceUrl = '' AND rss_sources.title = news.source)) AND enabled = 1) ORDER BY publishedAt DESC LIMIT :keep)") suspend fun trimTo(keep: Int)
    @Query("DELETE FROM news WHERE (sourceUrl = :url OR (sourceUrl = '' AND source = :title AND (SELECT COUNT(*) FROM rss_sources WHERE title = :title) = 0)) AND saved = 0 AND summarySaved = 0") suspend fun deleteUnsavedBySource(url: String, title: String)
    @Query("DELETE FROM news WHERE saved = 0 AND summarySaved = 0") suspend fun clearCache()
    @Query("UPDATE news SET category = :category WHERE sourceUrl = :url OR (sourceUrl = '' AND source = :source AND (SELECT COUNT(*) FROM rss_sources WHERE title = :source) = 1)") suspend fun setNewsCategory(url: String, source: String, category: String)
    @Query("UPDATE news SET source = :title, sourceUrl = :url WHERE sourceUrl = :url OR (sourceUrl = '' AND source = :old AND (SELECT COUNT(*) FROM rss_sources WHERE title = :old) = 1)") suspend fun renameNewsSource(url: String, old: String, title: String)
    @Query("SELECT COUNT(*) FROM rss_sources WHERE title = :title") suspend fun countByTitle(title: String): Int

    @Query("SELECT * FROM rss_sources ORDER BY sortOrder ASC, builtIn DESC, title") fun observeSources(): Flow<List<RssSource>>
    @Query("SELECT * FROM rss_sources WHERE url = :url LIMIT 1") suspend fun findSource(url: String): RssSource?
    @Query("UPDATE rss_sources SET enabled = :enabled") suspend fun setAllEnabled(enabled: Boolean)
    @Query("UPDATE rss_sources SET favorite = :favorite WHERE url = :url") suspend fun setSourceFavorite(url: String, favorite: Boolean)
    @Query("UPDATE rss_sources SET sortOrder = :order WHERE url = :url") suspend fun setSourceOrder(url: String, order: Int)
    @Query("UPDATE rss_sources SET title = :title, category = :category WHERE url = :url") suspend fun updateSourceMeta(url: String, title: String, category: String)
    @Query("UPDATE rss_sources SET lastFetched = :at, lastStatus = :status, lastError = :error WHERE url = :url") suspend fun markFetch(url: String, at: Long, status: String, error: String)
    @Query("SELECT * FROM rss_sources WHERE enabled = 1") suspend fun enabledSources(): List<RssSource>
    @Query("SELECT COUNT(*) FROM rss_sources") suspend fun sourceCount(): Int
    @Query("UPDATE rss_sources SET enabled = :enabled WHERE url = :url") suspend fun setEnabled(url: String, enabled: Boolean)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertSource(source: RssSource)
    @Delete suspend fun deleteSource(source: RssSource)
}
