package com.premiumnews.dashboard.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import com.premiumnews.dashboard.network.ThumbnailCache
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.data.forFeed
import android.util.TypedValue
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.SizeF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.premiumnews.dashboard.data.clock
import android.view.View
import android.widget.RemoteViews
import com.premiumnews.dashboard.MainActivity
import com.premiumnews.dashboard.R
import com.premiumnews.dashboard.data.NewsDatabase
import com.premiumnews.dashboard.data.NewsItem


enum class WidgetKind(val layout: Int, val label: String) {
    Compact(R.layout.widget_compact, "Главное"),
    Premium(R.layout.widget_premium, "Новости"),
    Feed(R.layout.widget_feed, "Лента"),
    Dashboard(R.layout.widget_dashboard, "Главное"),
}

/** Сначала источник, потом повторы заголовков: иначе чужая копия новости вытеснит свою. */
internal fun List<NewsItem>.forWidget(category: String, source: String, settings: AppSettings): List<NewsItem> =
    filter { source.isBlank() || it.sourceUrl == source }.forFeed(category, settings.copy(newestFirst = true))

object WidgetUpdater {
    const val EXTRA_ID = "news_id"
    const val ACTION_NEXT = "com.premiumnews.dashboard.WIDGET_NEXT"
    const val ACTION_PREV = "com.premiumnews.dashboard.WIDGET_PREV"
    const val ACTION_REFRESH = "com.premiumnews.dashboard.WIDGET_REFRESH"

    fun updateAll(context: Context) {
        listOf(
            CompactNewsReceiver::class.java,
            PremiumNewsReceiver::class.java,
            FeedNewsReceiver::class.java,
            DashboardNewsReceiver::class.java,
            TrafficReceiver::class.java,
        ).forEach { type ->
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, type))
            if (ids.isNotEmpty()) {
                context.sendBroadcast(
                    Intent(context, type).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                )
            }
        }
    }

    suspend fun render(context: Context, kind: WidgetKind, receiver: Class<*>, ids: IntArray) {
        val manager = AppWidgetManager.getInstance(context)
        val prefs = context.getSharedPreferences("premium_ui", Context.MODE_PRIVATE)
        val settings = AppSettings.load(prefs)
        val theme = prefs.getString("theme", "amoled").orEmpty()
        val palette = palette(theme, settings.widgetOpacity)
        val showTime = settings.widgetTime
        val showImages = settings.widgetPhotos
        val online = online(context)
        val all = NewsDatabase.get(context).newsDao().latestEnabled(500)
        val lastRefresh = prefs.getLong("last_refresh_at", 0L).takeIf { it > 0 }
        ids.forEach { id ->
            val options = manager.getAppWidgetOptions(id)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180)
            val widgetPrefs = context.getSharedPreferences("widget_instances", Context.MODE_PRIVATE)
            val category = widgetPrefs.getString("category_$id", "Все").orEmpty()
            val source = widgetPrefs.getString("source_$id", "").orEmpty()
            val stories = all.forWidget(category, source, settings)
            fun chrome() = RemoteViews(context.packageName, kind.layout).also { views ->
                val label = (if (source.isBlank()) kind.label else (all.firstOrNull { it.sourceUrl == source }?.source ?: "RSS")) + if (category != "Все") " · $category" else ""
                paintChrome(views, palette, label, online, lastRefresh, showTime)
                views.setInt(R.id.widget_root, "setBackgroundResource", background(context, theme, settings.widgetOpacity))
                views.setOnClickPendingIntent(R.id.widget_refresh, refreshIntent(context, receiver, id))
                views.setOnClickPendingIntent(R.id.widget_brand, settingsIntent(context, id))
                // Нажимается весь виджет, даже если новостей ещё нет.
                views.setOnClickPendingIntent(R.id.widget_root, if (kind == WidgetKind.Feed) openApp(context) else stories.firstOrNull()?.let { openIntent(context, it.id) } ?: openApp(context))
            }
            val font = settings.font.coerceIn(14, 18)
            if (kind == WidgetKind.Feed) {
                val sizes = options.sizesForFeed()
                val anchor = widgetPrefs.getInt("anchor_$id", 0)
                val images = mutableMapOf<String, Bitmap?>()
                val cache = if (showImages) ThumbnailCache(context) else null
                val pageItems=linkedSetOf<NewsItem>()
                val variants = sizes.associate { size ->
                    val views = chrome()
                    val titleSp = (font - 2).toFloat()
                    val metrics = withContext(Dispatchers.Main) {
                        measureFeed(context, size, titleSp, showImages, showTime || !online)
                    }
                    val page = feedPage(stories.map { metrics.height(it.title) }, metrics.available,
                        metrics.pager, settings.widgetCount, anchor)
                    views.setViewVisibility(R.id.widget_status, if (metrics.statusVisible) View.VISIBLE else View.GONE)
                    val space = metrics.available - if (page.total > 1) metrics.pager else 0
                    pageItems.addAll(stories.slice(page.indices))
                    bindFeed(context, views, stories.slice(page.indices), palette, showTime, titleSp, cache,
                        images, space < metrics.double)
                    views.setTextViewText(R.id.widget_page, "${page.number} / ${page.total}")
                    views.setTextColor(R.id.widget_page, palette.muted)
                    views.setViewVisibility(R.id.widget_pager, if (page.total > 1) View.VISIBLE else View.GONE)
                    fun arrow(button: Int, action: String, target: Int?) {
                        views.setTextColor(button, palette.accent)
                        views.setViewVisibility(button, if (target != null) View.VISIBLE else View.INVISIBLE)
                        if (target != null) views.setOnClickPendingIntent(button, actionIntent(context, receiver, id, action, target))
                    }
                    arrow(R.id.widget_prev, ACTION_PREV, page.previous)
                    arrow(R.id.widget_next, ACTION_NEXT, page.next)
                    SizeF(size.width, size.height) to views
                }
                if(showImages && pageItems.any{it.imageUrl.startsWith("https://") && images[it.imageUrl]==null})
                    com.premiumnews.dashboard.network.PhotoWorker.enqueue(context,settings.imageTraffic,pageItems.toList())
                manager.updateAppWidget(id, if (variants.size == 1) variants.values.first() else RemoteViews(variants))
                return@forEach
            }
            val views = chrome()
            when (kind) {
                WidgetKind.Compact -> bindCompact(context, views, stories, palette, showTime, showImages && height >= 175, online, height)
                WidgetKind.Premium -> bindPremium(context, views, stories, palette, showTime, showImages, online, height)
                WidgetKind.Feed -> error("Feed already rendered")
                WidgetKind.Dashboard -> bindDashboard(context, views, stories, palette, showTime, showImages, online, height)
            }
            views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, font.toFloat())
            manager.updateAppWidget(id, views)
            if(showImages &&
                height >= (when(kind){ WidgetKind.Dashboard->0; WidgetKind.Compact->175; else->160 })){
                stories.firstOrNull()?.let { story->
                    if(story.imageUrl.startsWith("https://") && !ThumbnailCache(context).has(story.imageUrl))
                        com.premiumnews.dashboard.network.PhotoWorker.enqueue(context,settings.imageTraffic,listOf(story))
                }
            }
        }
    }

    private fun background(context: Context, theme: String, opacity: Int): Int {
        val level = if (opacity <= 55) 40 else if (opacity < 85) 70 else 100
        return context.resources.getIdentifier("widget_bg_${theme}_$level", "drawable", context.packageName)
            .takeIf { it != 0 } ?: R.drawable.widget_bg_samsung_100
    }

    private fun settingsIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getActivity(context, id, Intent(context, WidgetConfigActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun actionIntent(context: Context, receiver: Class<*>, id: Int, action: String, target: Int): PendingIntent =
        PendingIntent.getBroadcast(context, id, Intent(context, receiver).setAction(action)
            .setIdentifier("feed/$id/$target").putExtra("anchor", target)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun bindCompact(context: Context, views: RemoteViews, stories: List<NewsItem>, palette: Palette, showTime: Boolean, showImages: Boolean, online: Boolean, height: Int) {
        val story = stories.firstOrNull()
        if (story == null) {
            views.setTextViewText(R.id.widget_title, if (online) "Лента пустая" else "Нет сети")
            views.setTextColor(R.id.widget_title, palette.text)
            views.setTextViewText(R.id.widget_meta, "Откройте приложение и обновите RSS")
            views.setTextColor(R.id.widget_meta, palette.muted)
            views.setViewVisibility(R.id.widget_thumb, View.GONE)
            return
        }
        views.setTextViewText(R.id.widget_title, story.title)
        views.setTextColor(R.id.widget_title, palette.text)
        views.setTextViewText(R.id.widget_meta, meta(story, showTime))
        views.setTextColor(R.id.widget_meta, palette.muted)
        views.setOnClickPendingIntent(R.id.widget_title, openIntent(context, story.id))
        val bitmap = if (showImages) ThumbnailCache(context).read(story.imageUrl, 320) else null
        if (bitmap == null) views.setViewVisibility(R.id.widget_thumb, View.GONE)
        else {
            views.setViewVisibility(R.id.widget_thumb, View.VISIBLE)
            views.setImageViewBitmap(R.id.widget_thumb, bitmap)
        }
    }

    private fun bindPremium(context: Context, views: RemoteViews, stories: List<NewsItem>, palette: Palette, showTime: Boolean, showImages: Boolean, online: Boolean, height: Int) {
        bindCompact(context, views, stories, palette, showTime, showImages && height >= 160, online, height)
        listOf(R.id.widget_line2, R.id.widget_line3).forEachIndexed { index, id ->
            val story = stories.getOrNull(index + 1)
            if (story == null || height < 170) {
                views.setViewVisibility(id, View.GONE)
            } else {
                views.setViewVisibility(id, View.VISIBLE)
                views.setTextViewText(id, story.title)
                views.setTextColor(id, palette.text)
                views.setOnClickPendingIntent(id, openIntent(context, story.id))
            }
        }
    }

    private fun bindFeed(
        context: Context, views: RemoteViews, stories: List<NewsItem>, palette: Palette,
        showTime: Boolean, titleSp: Float, cache: ThumbnailCache?,
        images: MutableMap<String, Bitmap?>, singleLine: Boolean
    ) {
        views.removeAllViews(R.id.feed_rows)
        repeat(maxOf(1, stories.size)) { index ->
            val item = stories.getOrNull(index)
            val row = RemoteViews(context.packageName, R.layout.widget_feed_row)
            row.setViewVisibility(R.id.feed_divider, if (index == 0) View.INVISIBLE else View.VISIBLE)
            row.setTextViewText(R.id.feed_title, item?.title ?: "Нет сохранённых новостей")
            row.setTextViewTextSize(R.id.feed_title, TypedValue.COMPLEX_UNIT_SP, titleSp)
            row.setInt(R.id.feed_title, "setMaxLines", if (singleLine) 1 else 2)
            row.setTextColor(R.id.feed_title, palette.text)
            row.setTextViewText(R.id.feed_meta, item?.let { meta(it, showTime) } ?: "Обновите ленту в приложении")
            row.setTextColor(R.id.feed_meta, palette.muted)
            row.setViewVisibility(R.id.feed_dot, if (item != null && !item.read) View.VISIBLE else View.INVISIBLE)
            row.setTextColor(R.id.feed_dot, palette.accent)
            if (item != null) {
                row.setOnClickPendingIntent(R.id.feed_row, openIntent(context, item.id))
                if (cache != null) {
                    val url = item.imageUrl
                    if (url !in images) images[url] = cache.read(url, 128)
                    val bitmap = images[url]
                    row.setViewVisibility(R.id.feed_photo, View.VISIBLE)
                    if (bitmap == null) row.setImageViewResource(R.id.feed_photo, R.drawable.widget_placeholder)
                    else row.setImageViewBitmap(R.id.feed_photo, bitmap)
                }
            }
            views.addView(R.id.feed_rows, row)
        }
    }

    private fun bindDashboard(context: Context, views: RemoteViews, stories: List<NewsItem>, palette: Palette, showTime: Boolean, showImages: Boolean, online: Boolean, height: Int) {
        val story = stories.firstOrNull()
        if (story == null) {
            views.setTextViewText(R.id.widget_title, if (online) "Лента пустая" else "Нет сети")
            views.setTextColor(R.id.widget_title, palette.text)
            views.setTextViewText(R.id.widget_summary, "Показаны только новости из локальной базы")
            views.setTextColor(R.id.widget_summary, palette.muted)
            views.setViewVisibility(R.id.widget_hero, View.GONE)
            views.setViewVisibility(R.id.widget_shade, View.GONE)
            views.setTextViewText(R.id.widget_meta, "")
            views.setViewVisibility(R.id.widget_line2, View.GONE)
            views.setViewVisibility(R.id.widget_line3, View.GONE)
            return
        }
        val bitmap = if (showImages) ThumbnailCache(context).read(story.imageUrl, 640) else null
        // Поверх фото текст всегда светлый, в том числе в светлой теме.
        val ink = if (bitmap != null) 0xFFFFFFFF.toInt() else palette.text
        val soft = if (bitmap != null) 0xFFDCE3EE.toInt() else palette.muted
        if (bitmap != null) {
            views.setTextColor(R.id.widget_brand, ink)
            views.setTextColor(R.id.widget_status, soft)
        }
        views.setTextViewText(R.id.widget_title, story.title)
        views.setTextColor(R.id.widget_title, ink)
        views.setTextViewText(R.id.widget_meta, meta(story, showTime))
        views.setTextColor(R.id.widget_meta, soft)
        val summary = story.aiSummary.ifBlank { story.description }.take(220)
        views.setTextViewText(R.id.widget_summary, if (story.aiSummary.isBlank()) summary else "Резюме: $summary")
        views.setTextColor(R.id.widget_summary, soft)
        views.setOnClickPendingIntent(R.id.widget_title, openIntent(context, story.id))
        views.setViewVisibility(R.id.widget_shade, if (bitmap == null) View.GONE else View.VISIBLE)
        if (bitmap == null) views.setViewVisibility(R.id.widget_hero, View.GONE)
        else {
            views.setViewVisibility(R.id.widget_hero, View.VISIBLE)
            views.setImageViewBitmap(R.id.widget_hero, bitmap)
        }
        listOf(R.id.widget_line2, R.id.widget_line3).forEachIndexed { index, id ->
            val next = stories.getOrNull(index + 1)
            if (next == null || height < 340) views.setViewVisibility(id, View.GONE)
            else {
                views.setViewVisibility(id, View.VISIBLE)
                views.setTextViewText(id, next.title)
                views.setTextColor(id, ink)
                views.setOnClickPendingIntent(id, openIntent(context, next.id))
            }
        }
    }

    private fun paintChrome(views: RemoteViews, palette: Palette, label: String, online: Boolean, latest: Long?, showTime: Boolean) {
        // Rounded background resource is bound separately.
        views.setTextViewText(R.id.widget_mark, "●")
        views.setTextColor(R.id.widget_mark, palette.accent)
        views.setTextViewText(R.id.widget_brand, label)
        views.setTextColor(R.id.widget_brand, palette.text)
        views.setTextColor(R.id.widget_refresh, palette.accent)
        val status = when {
            !online -> "Нет сети · показан кэш"
            latest != null && showTime -> "Обновлено ${clock(latest)}"
            else -> if (showTime) "Ожидание обновления" else ""
        }
        views.setTextViewText(R.id.widget_status, status)
        views.setTextColor(R.id.widget_status, palette.muted)
    }

    private fun meta(item: NewsItem, showTime: Boolean): String {
        val time = if (showTime) " · ${clock(item.publishedAt)}" else ""
        return item.source + time
    }

    internal fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(context, 0,
        Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).setIdentifier("open-app"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Счётчик трафика: только местные данные, сеть не используется. */
    fun renderTraffic(context: Context, ids: IntArray) {
        com.premiumnews.dashboard.network.Budget.init(context)
        val prefs = context.getSharedPreferences("premium_ui", Context.MODE_PRIVATE)
        val settings = AppSettings.load(prefs)
        val theme = prefs.getString("theme", "amoled").orEmpty()
        val palette = palette(theme, settings.widgetOpacity)
        val used = com.premiumnews.dashboard.network.Budget.usage()
        val views = RemoteViews(context.packageName, R.layout.widget_traffic)
        views.setInt(R.id.widget_root, "setBackgroundResource", background(context, theme, settings.widgetOpacity))
        views.setOnClickPendingIntent(R.id.widget_root, openApp(context))
        views.setTextColor(R.id.traffic_label, palette.accent)
        views.setTextViewText(R.id.traffic_used, String.format(java.util.Locale("ru"), "%.1f МБ", used / 1_000_000.0))
        views.setTextColor(R.id.traffic_used, palette.text)
        views.setTextViewText(R.id.traffic_limit, if (settings.localOnly) "Офлайн-режим" else if (settings.limitOn) "из ${settings.dailyMb} МБ" else "без лимита")
        views.setTextColor(R.id.traffic_limit, palette.muted)
        views.setViewVisibility(R.id.traffic_bar, if (settings.limitOn) View.VISIBLE else View.INVISIBLE)
        views.setProgressBar(R.id.traffic_bar, 1000, (used / (settings.dailyMb * 1000L)).coerceIn(0L, 1000L).toInt(), false)
        views.setTextViewText(R.id.traffic_time, "На " + clock(System.currentTimeMillis()))
        views.setTextColor(R.id.traffic_time, palette.muted)
        AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
    }

    private fun openIntent(context: Context, id: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ID, id)
        }
        return PendingIntent.getActivity(context, id.hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun refreshIntent(context: Context, receiver: Class<*>, widgetId: Int): PendingIntent {
        val intent = Intent(context, receiver).setAction(ACTION_REFRESH)
        return PendingIntent.getBroadcast(context, widgetId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun online(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun palette(theme: String, opacity: Int): Palette {
        val alpha = (opacity.coerceIn(0, 100) * 255 / 100) shl 24
        return when (theme) {
            "samsung" -> Palette(alpha or 0x071426, 0xFFF5F7FC.toInt(), 0xFF9AA5B7.toInt(), 0xFF2385FF.toInt())
            "light" -> Palette(alpha or 0xF3F6FB, 0xFF121826.toInt(), 0xFF5C6B82.toInt(), 0xFF2385FF.toInt())
            "neon" -> Palette(alpha or 0x07040D, 0xFFF5F7FC.toInt(), 0xFF9AA5B7.toInt(), 0xFFB14BFF.toInt())
            else -> Palette(alpha or 0x000000, 0xFFF5F7FC.toInt(), 0xFF9AA5B7.toInt(), 0xFF2385FF.toInt())
        }
    }

    private data class Palette(val background: Int, val text: Int, val muted: Int, val accent: Int)
}
