package com.premiumnews.dashboard

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.lifecycleScope
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.data.NewsRepository
import com.premiumnews.dashboard.feed.LauncherDigest
import com.premiumnews.dashboard.network.Articles
import com.premiumnews.dashboard.network.Budget
import com.premiumnews.dashboard.ui.ReaderActions
import com.premiumnews.dashboard.ui.ReaderState
import com.premiumnews.dashboard.ui.ReaderWindow
import com.premiumnews.dashboard.ui.WindowBounds
import com.premiumnews.dashboard.ui.theme.PremiumTheme
import com.premiumnews.dashboard.ui.theme.PremiumThemeId
import com.premiumnews.dashboard.widget.WidgetUpdater
import kotlinx.coroutines.launch

/**
 * Статья в окне поверх своего лаунчера: он передаёт место (в пикселях экрана), где показывать окно.
 * Отдельная прозрачная Activity в своей задаче, поэтому сама программа не меняется и под окном не появляется.
 */
class LauncherReaderActivity : ComponentActivity() {
    private var newsId by mutableStateOf<String?>(null)
    private var bounds by mutableStateOf(WindowBounds(0, 0, 0, 0))

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else noTransition()
        Budget.init(this)
        read(intent)
        val repository = NewsRepository(this)
        val prefs = getSharedPreferences("premium_ui", MODE_PRIVATE)
        setContent {
            var settings by remember { mutableStateOf(AppSettings.load(prefs)) }
            val theme = remember { PremiumThemeId.from(prefs.getString("theme", null)) }
            val density = LocalDensity.current
            val scale = when (settings.font) {
                14 -> 0.9f
                18 -> 1.15f
                else -> 1f
            }
            val id = newsId
            var item by remember(id) { mutableStateOf<NewsItem?>(null) }
            LaunchedEffect(id) {
                item = id?.let { repository.find(it) }
                if (item == null) finish() else repository.markRead(item!!.id)
            }
            val digested = remember { LauncherDigest.on(settings) }
            val reader = remember(id) { ReaderState().apply { if (digested) fullLabel = "Читать статью" } }
            val scroll = rememberSaveable(id, saver = ScrollState.Saver) { ScrollState(0) }
            val current = item
            if (current != null) LaunchedEffect(current.id, reader.request) {
                reader.loading = true
                try {
                    reader.article = if (!digested) Articles.read(applicationContext, current, manual = reader.request > 0)
                    else if (reader.request > 0) Articles.forLauncher(applicationContext, current)
                    else (LauncherDigest.make(applicationContext, current) ?: LauncherDigest.missing(applicationContext, current)).let { Articles.ResultText(it.text, it.label) }
                }
                finally { reader.loading = false }
            }
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * scale)) {
                PremiumTheme(theme) {
                    if (current != null) ReaderWindow(
                        // Пересказ уже в тексте: резюме программы было бы повтором.
                        if (digested) current.copy(aiSummary = "") else current, settings, reader, scroll,
                        ReaderActions(
                            close = { finish() },
                            save = { value -> lifecycleScope.launch { repository.save(current.id, value); item = repository.find(current.id) } },
                            summary = { value -> lifecycleScope.launch { repository.saveSummary(current.id, value); item = repository.find(current.id) } },
                            settings = { next -> settings = next; next.save(prefs) },
                        ),
                        bounds, settings.animations,
                    )
                }
            }
        }
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT < 34) noTransition()
    }

    /** До Android 14 анимация отключается отдельно при открытии и при закрытии. */
    @Suppress("DEPRECATION")
    private fun noTransition() = overridePendingTransition(0, 0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)
    }

    override fun onStop() {
        super.onStop()
        WidgetUpdater.updateAll(this)
    }

    private fun read(intent: Intent) {
        newsId = intent.getStringExtra(WidgetUpdater.EXTRA_ID)
        bounds = WindowBounds(
            intent.getIntExtra("window_left", 0), intent.getIntExtra("window_top", 0),
            intent.getIntExtra("window_right", 0), intent.getIntExtra("window_bottom", 0),
        )
    }
}
