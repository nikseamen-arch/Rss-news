package com.premiumnews.dashboard.data

import android.content.SharedPreferences
import java.util.Locale

data class AppSettings(
    val dailyMb: Int = 100,
    val limitOn: Boolean = true,
    val localOnly: Boolean = false,
    val homeSearch: Boolean = true,
    val homeCategories: Boolean = true,
    val homeSummary: Boolean = true,
    val homeText: Boolean = false,
    val fullReader: Boolean = true,
    val extraName:String="", val extraValue:String="", val aiModel:String=com.premiumnews.dashboard.network.Cloud.modelDefault,
    val token: String = "",
    val readerSize: Int = 18,
    val face: Int = 0,
    val keywords: String = "",
    val font: Int = 16,
    val animations: Boolean = true,
    val widgetOpacity: Int = 100,
    val refreshMinutes: Int = 30,
    val wifiOnly: Boolean = false,
    val notifyBreaking: Boolean = false,
    val notifyTop: Boolean = false,
    val notifyMuted: Boolean = false,
    val includeWords: String = "",
    val excludeWords: String = "",
    val dedupe: Boolean = true,
    val aiEnabled: Boolean = false,
    val aiLong: Boolean = false,
    val aiLanguage: String = "ru",
    val aiEndpoint: String = "",
    val keepNews: Int = 200,
    val imageTraffic: ImageTraffic = ImageTraffic.NORMAL,
    val keepImages: Boolean = true,
    val depth:Int = 0, val fullWifi:Boolean = true, val offline:Boolean = true,
    val widgetCount: Int = 0,
    val widgetImages: Boolean = true,
    val widgetTime: Boolean = true,
    val timeFilter: String = "all",
    val newestFirst: Boolean = true,
    val customCategories: Set<String> = emptySet(),
    val unsubscribed: Set<String> = emptySet(),
    /** Отдельный Worker, который готовит пересказы только для лаунчера. */
    val launcherUrl: String = "", val launcherToken: String = "",
) {
    val feedPhotos get() = imageTraffic.allowsImages && keepImages
    val widgetPhotos get() = imageTraffic.allowsImages && widgetImages
    val lookUpCovers get() = imageTraffic.fetchPages && (keepImages || widgetImages)
    val prepareImages get() = widgetPhotos || feedPhotos

    fun save(prefs: SharedPreferences) {
        prefs.edit()
            .putInt("dailyMb",dailyMb)
            .putBoolean("limitOn",limitOn)
            .putBoolean("localOnly",localOnly)
            .putBoolean("homeSearch",homeSearch)
            .putBoolean("homeCategories",homeCategories)
            .putBoolean("homeSummary",homeSummary)
            .putBoolean("home_text",homeText)
            .putBoolean("fullReader",fullReader)
            .putString("extraName",extraName).putString("extraValue",extraValue).putString("aiModel",aiModel)
            .putString("token",token)
            .putInt("readerSize",readerSize)
            .putInt("face",face)
            .putString("keywords",keywords)
            .putInt("font", font)
            .putBoolean("animations", animations)
            .putInt("widget_opacity", widgetOpacity.coerceIn(0, 100))
            .putInt("refresh_minutes", refreshMinutes)
            .putBoolean("wifi_only", wifiOnly)
            .putBoolean("notify_breaking", notifyBreaking)
            .putBoolean("notify_top", notifyTop)
            .putBoolean("notify_muted", notifyMuted)
            .putString("include_words", includeWords)
            .putString("exclude_words", excludeWords)
            .putBoolean("dedupe", dedupe)
            .putBoolean("ai_enabled", aiEnabled)
            .putBoolean("ai_long", aiLong)
            .putString("ai_language", aiLanguage)
            .putString("ai_endpoint", aiEndpoint)
            .putInt("keep_news", keepNews)
            .putString("image_traffic", imageTraffic.key)
            .putBoolean("keep_images", keepImages)
            .putInt("depth",depth).putBoolean("full_wifi",fullWifi).putBoolean("offline",offline)
            .putInt("widget_count", widgetCount.coerceIn(0, 8))
            .putBoolean("widget_images", widgetImages)
            .putBoolean("widget_time", widgetTime)
            .putString("time_filter", timeFilter)
            .putBoolean("newest_first", newestFirst)
            .putStringSet("custom_categories", customCategories)
            .putStringSet("unsubscribed", unsubscribed)
            .putString("launcher_url", launcherUrl).putString("launcher_token", launcherToken)
            .also { if(aiEndpoint.isBlank()) it.remove("ai_endpoint").remove("token").remove("extraName").remove("extraValue").remove("aiModel") }
            .apply()
    }

    companion object {
        fun load(prefs: SharedPreferences) = AppSettings(
            dailyMb=prefs.getInt("dailyMb",100),
            limitOn=prefs.getBoolean("limitOn",true),
            localOnly=prefs.getBoolean("localOnly",false),
            homeSearch=prefs.getBoolean("homeSearch",true),
            homeCategories=prefs.getBoolean("homeCategories",true),
            homeSummary=prefs.getBoolean("homeSummary",true),
            homeText=prefs.getBoolean("home_text",false),
            fullReader=prefs.getBoolean("fullReader",true),
            extraName=prefs.getString("extraName","").orEmpty(),extraValue=prefs.getString("extraValue","").orEmpty(),aiModel=prefs.getString("aiModel",com.premiumnews.dashboard.network.Cloud.modelDefault).orEmpty(),
            token=prefs.getString("token","").orEmpty(),
            readerSize=prefs.getInt("readerSize",18).coerceIn(14,24),
            face=prefs.getInt("face",0).coerceIn(0,2),
            keywords=prefs.getString("keywords","").orEmpty(),
            font = prefs.getInt("font", 16),
            animations = prefs.getBoolean("animations", true),
            widgetOpacity = prefs.getInt("widget_opacity", 100),
            refreshMinutes = prefs.getInt("refresh_minutes", 30).let { if (it in setOf(15, 30, 60)) it else 30 },
            wifiOnly = prefs.getBoolean("wifi_only", false),
            notifyBreaking = prefs.getBoolean("notify_breaking", false),
            notifyTop = prefs.getBoolean("notify_top", false),
            notifyMuted = prefs.getBoolean("notify_muted", false),
            includeWords = prefs.getString("include_words", "").orEmpty(),
            excludeWords = prefs.getString("exclude_words", "").orEmpty(),
            dedupe = prefs.getBoolean("dedupe", true),
            aiEnabled = prefs.getBoolean("ai_enabled", false),
            aiLong = prefs.getBoolean("ai_long", false),
            aiLanguage = prefs.getString("ai_language", "ru").orEmpty().ifBlank { "ru" },
            aiEndpoint = prefs.getString("ai_endpoint", "").orEmpty(),
            keepNews = prefs.getInt("keep_news", 200).coerceIn(20, 500),
            imageTraffic = ImageTraffic.from(prefs.getString("image_traffic", null)),
            keepImages = prefs.getBoolean("keep_images", true),
            depth=prefs.getInt("depth",0).coerceIn(0,2), fullWifi=prefs.getBoolean("full_wifi",true), offline=prefs.getBoolean("offline",true),
            widgetCount = prefs.getInt("widget_count", 0).coerceIn(0, 8),
            widgetImages = prefs.getBoolean("widget_images", true),
            widgetTime = prefs.getBoolean("widget_time", true),
            timeFilter = prefs.getString("time_filter", "all").orEmpty(),
            newestFirst = prefs.getBoolean("newest_first", true),
            customCategories = prefs.getStringSet("custom_categories", emptySet()).orEmpty(),
            unsubscribed = prefs.getStringSet("unsubscribed", emptySet()).orEmpty(),
            launcherUrl = prefs.getString("launcher_url", "").orEmpty(), launcherToken = prefs.getString("launcher_token", "").orEmpty(),
        )
    }
}

fun List<NewsItem>.forFeed(selected: String, settings: AppSettings): List<NewsItem> {
    val now = System.currentTimeMillis()
    val minTime = when (settings.timeFilter) {
        "day" -> now - 24L * 60 * 60 * 1000
        "week" -> now - 7L * 24 * 60 * 60 * 1000
        else -> 0L
    }
    val include = settings.includeWords.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val exclude = settings.excludeWords.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val filtered = filter { item ->
        if (item.publishedAt < minTime) return@filter false
        if (item.category in settings.unsubscribed) return@filter false
        if (selected != "Все" && !item.category.equals(selected, true)) return@filter false
        val hay = item.title + " " + item.description
        if (include.isNotEmpty() && include.none { hay.hasWord(it) }) return@filter false
        if (exclude.any { hay.hasWord(it) }) return@filter false
        true
    }
    val unique = if (settings.dedupe) filtered.distinctBy { it.title.trim().lowercase(Locale.ROOT) } else filtered
    return if (settings.newestFirst) unique.sortedByDescending { it.publishedAt } else unique.sortedBy { it.publishedAt }
}

fun NewsItem.urgent(settings: AppSettings): Boolean {
    val words = settings.keywords.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    return listOf("срочно", "молния", "breaking").any { title.hasWord(it) } || words.any { title.contains(it, true) }
}

val NewsCategories = listOf("Мир", "Ближний Восток", "Политика", "Экономика", "Технологии", "Военные события", "Наука", "Спорт", "Космос", "Бизнес")

fun List<NewsItem>.premiumLead(settings: AppSettings, homeFilter: String = "Все"): NewsItem? {
    val names = (NewsCategories + settings.customCategories + map { it.category }).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val active = names.filter { it !in settings.unsubscribed }
    val wanted = when {
        homeFilter != "Все" -> homeFilter
        active.size == 1 -> active.first()
        active.isNotEmpty() && active.size == names.size -> "Мир"
        else -> null
    }
    return filter { item ->
        if (wanted != null) item.category.equals(wanted, true) else item.category !in settings.unsubscribed
    }.maxByOrNull { it.publishedAt }
}

private fun String.hasWord(word: String): Boolean {
    val clean = Regex.escape(word.trim())
    if (clean.isEmpty()) return false
    return Regex("(?<!\\p{L})$clean(?!\\p{L})", RegexOption.IGNORE_CASE).containsMatchIn(this)
}
