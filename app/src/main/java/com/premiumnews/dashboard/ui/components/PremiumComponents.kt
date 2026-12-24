package com.premiumnews.dashboard.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.asImageBitmap
import com.premiumnews.dashboard.data.ImageTraffic
import com.premiumnews.dashboard.network.ThumbnailCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.painterResource
import com.premiumnews.dashboard.R
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.premiumnews.dashboard.data.NewsCategories
import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.data.clock
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.premiumnews.dashboard.ui.theme.PremiumTheme

val LocalImageTraffic = compositionLocalOf { ImageTraffic.NORMAL }

@Composable
fun PremiumTopBar(title: String, subtitle: String? = null, onRefresh: (() -> Unit)? = null) {
    val colors = PremiumTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = PremiumTheme.space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.text, style = PremiumTheme.type.title)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = colors.muted, style = PremiumTheme.type.caption)
            }
        }
        if (onRefresh != null) {
            IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Обновить", tint = colors.text) }
        }
    }
}

private val tabs = listOf(
    "Главная" to R.drawable.nav_home,
    "Категории" to R.drawable.nav_categories,
    "Избранное" to R.drawable.nav_bookmark,
    "Источники" to R.drawable.nav_rss,
    "Настройки" to R.drawable.nav_settings,
)

@Composable
private fun TabItem(name: String, icon: Int, on: Boolean, modifier: Modifier, onSelect: (String) -> Unit) {
    val colors = PremiumTheme.colors
    val ink = if (on) colors.accent else colors.muted
    Column(
        modifier = modifier.selectable(on, role = Role.Tab, onClick = { onSelect(name) }).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text(name, color = ink, style = PremiumTheme.type.label, maxLines = 1)
    }
}

@Composable
fun BottomNavigationBar(selected: String, onSelect: (String) -> Unit) {
    NavigationBar(containerColor = PremiumTheme.colors.surface, tonalElevation = 0.dp) {
        tabs.forEach { (name, icon) -> TabItem(name, icon, selected == name, Modifier.weight(1f), onSelect) }
    }
}

/** Боковая навигация для раскрытого Fold. */
@Composable
fun SideNavigation(selected: String, onSelect: (String) -> Unit) {
    Column(
        Modifier.width(88.dp).fillMaxHeight().background(PremiumTheme.colors.surface).padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tabs.forEach { (name, icon) -> TabItem(name, icon, selected == name, Modifier.fillMaxWidth(), onSelect) }
    }
}

@Composable
fun PremiumButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = PremiumTheme.colors
    val background = when {
        !enabled -> colors.divider
        selected -> colors.fill
        else -> colors.card
    }
    val foreground = when {
        !enabled -> colors.muted
        selected -> colors.onAccent
        else -> colors.text
    }
    Text(
        text = text,
        color = foreground,
        style = PremiumTheme.type.caption,
        modifier = modifier
            .clip(RoundedCornerShape(PremiumTheme.radius.pill))
            .background(background)
            .border(PremiumTheme.space.xs / 4, if (selected) colors.accent else colors.divider, RoundedCornerShape(PremiumTheme.radius.pill))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = PremiumTheme.space.lg, vertical = PremiumTheme.space.sm),
    )
}

@Composable
fun PremiumSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val colors = PremiumTheme.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.onAccent,
            checkedTrackColor = colors.accent,
            uncheckedThumbColor = colors.muted,
            uncheckedTrackColor = colors.divider,
            disabledCheckedTrackColor = colors.divider,
            disabledUncheckedTrackColor = colors.divider,
        ),
    )
}

/** Строка ленты. У новых новостей точка и яркий заголовок, прочитанные приглушены. */
@Composable
fun NewsRow(item: NewsItem, photos: Boolean, selected: Boolean = false, large: Boolean = false, onClick: () -> Unit, onSave: () -> Unit) {
    val colors = PremiumTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PremiumTheme.radius.md))
            .background(if (selected) colors.card else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = if (selected) 8.dp else 0.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (photos) {
            NewsArtwork(item.imageUrl, item.category, Modifier.size(72.dp, 64.dp).clip(RoundedCornerShape(14.dp)))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                color = if (item.read && !selected) colors.muted else colors.text,
                fontSize = if (large) 17.sp else 15.sp,
                lineHeight = if (large) 22.sp else 20.sp,
                fontWeight = if (item.read) FontWeight.Normal else FontWeight.Medium,
                maxLines = if (large) 4 else 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!item.read) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(colors.accentBright))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    (if (large) item.source + "  ·  " else "") + item.category + "  ·  " + clock(item.publishedAt),
                    color = colors.muted, style = PremiumTheme.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SaveIcon(item.saved, onSave)
    }
}

@Composable
fun LeadCard(item: NewsItem, photos: Boolean, urgent: Boolean, onOpen: () -> Unit, onSave: () -> Unit) {
    val colors = PremiumTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PremiumTheme.radius.lg))
            .background(colors.surface)
            .clickable(onClick = onOpen),
    ) {
        if (photos) NewsArtwork(item.imageUrl, item.category, Modifier.fillMaxWidth().height(160.dp))
        Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 14.dp, end = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    (if (urgent) "Срочно" else "Главное") + "  ·  " + item.category,
                    color = if (urgent) colors.breaking else colors.accentBright, style = PremiumTheme.type.caption, modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(item.title, color = colors.text, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Text(item.source + "  ·  " + clock(item.publishedAt), color = colors.muted, style = PremiumTheme.type.caption)
            }
            SaveIcon(item.saved, onSave)
        }
    }
}

private val coverCache = android.util.LruCache<Int, ImageBitmap>(11)

/** Обложка категории из самого приложения: трафик не тратится. */
@Composable
fun categoryCover(category: String): ImageBitmap? {
    val index = NewsCategories.indexOf(category).let { if (it < 0) 10 else it }
    val assets = LocalContext.current.assets
    val image by produceState(coverCache.get(index), index) {
        value = coverCache.get(index) ?: withContext(Dispatchers.IO) {
            runCatching { assets.open("categories/$index.webp").use { android.graphics.BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
        }?.also { coverCache.put(index, it) }
    }
    return image
}

@Composable
fun NewsArtwork(url: String, category: String, modifier: Modifier) {
    val mode = LocalImageTraffic.current
    val context = LocalContext.current
    val cover = categoryCover(category)
    key(url, mode) {
        val photo by produceState<ImageBitmap?>(null, url, mode) {
            if (url.isNotBlank() && mode != ImageTraffic.OFF) value = withContext(Dispatchers.IO) {
                val cache = ThumbnailCache(context)
                (cache.read(url, mode.maxEdge) ?: run {
                    if (mode == ImageTraffic.SAVER) kotlinx.coroutines.delay(450)
                    cache.fetch(listOf(url), mode)
                    cache.read(url, mode.maxEdge)
                })?.asImageBitmap()
            }
        }
        Box(modifier.background(PremiumTheme.colors.card)) {
            (photo ?: cover)?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
    }
}

@Composable
private fun SaveIcon(saved: Boolean, onSave: () -> Unit) {
    val colors = PremiumTheme.colors
    IconButton(onClick = onSave) {
        Icon(
            painter = painterResource(if (saved) R.drawable.nav_bookmark else R.drawable.nav_bookmark_border),
            contentDescription = if (saved) "Убрать из избранного" else "В избранное",
            tint = if (saved) colors.accent else colors.muted,
            modifier = Modifier.size(PremiumTheme.space.xl),
        )
    }
}

@Composable
fun AISummaryCard(summary: String, fromFeed: Boolean) {
    val colors = PremiumTheme.colors
    var expanded by rememberSaveable(summary) { mutableStateOf(false) }
    val shown = if (expanded || summary.length <= 180) summary else summary.take(180).trimEnd() + "…"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PremiumTheme.radius.md))
            .background(colors.card)
            .padding(PremiumTheme.space.lg),
    ) {
        Text(if (fromFeed) "Текст ленты" else "AI-резюме", color = colors.accent, style = PremiumTheme.type.label)
        Spacer(Modifier.height(PremiumTheme.space.sm))
        Text(shown.ifBlank { "Резюме ещё не готово." }, color = colors.text, style = PremiumTheme.type.body)
        if (summary.length > 180) {
            Spacer(Modifier.height(PremiumTheme.space.sm))
            PremiumButton(text = if (expanded) "Свернуть" else "Полное резюме", onClick = { expanded = !expanded })
        }
    }
}

@Composable
fun SourceCard(
    title: String,
    url: String,
    category: String,
    enabled: Boolean,
    builtIn: Boolean,
    favorite: Boolean,
    status: String,
    onEnabled: (Boolean) -> Unit,
    onFavorite: (Boolean) -> Unit,
    onDelete: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
) {
    val colors = PremiumTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PremiumTheme.radius.md))
            .background(colors.card)
            .padding(PremiumTheme.space.md),
        verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title.take(1).uppercase(), color = colors.onAccent, style = PremiumTheme.type.headline, modifier = Modifier.size(PremiumTheme.space.xxl).clip(CircleShape).background(colors.accent).padding(PremiumTheme.space.xs))
            Spacer(Modifier.width(PremiumTheme.space.sm))
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.text, style = PremiumTheme.type.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(url, color = colors.muted, style = PremiumTheme.type.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (builtIn) "$category  ·  встроенный" else category, color = colors.accent, style = PremiumTheme.type.caption)
                if (status.isNotBlank()) Text(status, color = colors.muted, style = PremiumTheme.type.label)
            }
            PremiumSwitch(checked = enabled, onCheckedChange = onEnabled)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm), verticalAlignment = Alignment.CenterVertically) {
            PremiumButton(text = if (favorite) "В избранных" else "В избранное", selected = favorite, onClick = { onFavorite(!favorite) })
            if (onUp != null) PremiumButton(text = "Выше", onClick = onUp)
            if (onDown != null) PremiumButton(text = "Ниже", onClick = onDown)
        }
        if (onEdit != null || onDelete != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm), verticalAlignment = Alignment.CenterVertically) {
                if (onEdit != null) PremiumButton(text = "Править", onClick = onEdit)
                if (onDelete != null) PremiumButton(text = "Удалить", onClick = onDelete)
            }
        }
    }
}

@Composable
fun EmptyState(text: String) {
    Text(text, color = PremiumTheme.colors.muted, style = PremiumTheme.type.body, modifier = Modifier.padding(vertical = PremiumTheme.space.xl))
}
