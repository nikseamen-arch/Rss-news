package com.premiumnews.dashboard.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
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
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.CachePolicy
import androidx.compose.ui.platform.LocalContext
import com.premiumnews.dashboard.worker.RefreshScheduler
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.painterResource
import com.premiumnews.dashboard.R
import androidx.compose.material3.Icon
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
            PremiumButton(text = "Обновить", onClick = onRefresh)
        }
    }
}

@Composable
fun BottomNavigationBar(selected: String, onSelect: (String) -> Unit) {
    val colors = PremiumTheme.colors
    val items = listOf(
        "Главная" to R.drawable.nav_home,
        "Категории" to R.drawable.nav_categories,
        "Избранное" to R.drawable.nav_bookmark,
        "Источники" to R.drawable.nav_rss,
        "Настройки" to R.drawable.nav_settings,
    )
    NavigationBar(containerColor = colors.surface, tonalElevation = PremiumTheme.space.xs) {
        items.forEach { (name, icon) ->
            val on = selected == name
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(name) }
                    .padding(vertical = PremiumTheme.space.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(icon), contentDescription = name, tint = if (on) colors.accent else colors.muted, modifier = Modifier.size(PremiumTheme.space.xl))
                Text(name, color = if (on) colors.accent else colors.muted, style = PremiumTheme.type.label, maxLines = 1)
            }
        }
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
        selected -> colors.accent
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

@Composable
fun PremiumNewsCard(
    category: String,
    title: String,
    source: String,
    time: String,
    excerpt: String = "",
    imageUrl: String = "",
    compact: Boolean = false,
    unread: Boolean = false,
    saved: Boolean = false,
    onClick: () -> Unit,
    onSave: (() -> Unit)? = null,
) {
    val colors = PremiumTheme.colors
    if (compact) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PremiumTheme.radius.md))
                .background(colors.card)
                .clickable(onClick = onClick)
                .padding(PremiumTheme.space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NewsArtwork(imageUrl, Modifier.padding(end = PremiumTheme.space.md).size(PremiumTheme.space.thumb).clip(RoundedCornerShape(PremiumTheme.radius.sm)))
            Column(Modifier.weight(1f)) {
                Text(category.uppercase(), color = colors.accent, style = PremiumTheme.type.label)
                Text(title, color = colors.text, style = PremiumTheme.type.body, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text("$source  ·  $time", color = colors.muted, style = PremiumTheme.type.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (onSave != null) SaveIcon(saved, onSave)
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PremiumTheme.radius.lg))
            .background(colors.card)
            .clickable(onClick = onClick)
            .padding(PremiumTheme.space.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (unread) {
                Spacer(
                    Modifier
                        .size(PremiumTheme.space.sm)
                        .clip(CircleShape)
                        .background(colors.accent),
                )
                Spacer(Modifier.width(PremiumTheme.space.sm))
            }
            Text(category.uppercase(), color = colors.accent, style = PremiumTheme.type.label, modifier = Modifier.weight(1f))
            if (onSave != null) SaveIcon(saved, onSave)
        }
        Spacer(Modifier.height(PremiumTheme.space.sm))
        Text(title, color = colors.text, style = PremiumTheme.type.headline, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (excerpt.isNotBlank()) {
            Spacer(Modifier.height(PremiumTheme.space.xs))
            Text(excerpt, color = colors.muted, style = PremiumTheme.type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(PremiumTheme.space.sm))
        Text("$source  ·  $time", color = colors.muted, style = PremiumTheme.type.label)
    }
}

@Composable
fun BreakingNewsCard(
    category: String,
    title: String,
    source: String,
    time: String,
    imageUrl: String,
    saved: Boolean,
    onOpen: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = PremiumTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PremiumTheme.radius.lg))
            .background(colors.surface)
            .border(PremiumTheme.space.xs / 4, colors.accent, RoundedCornerShape(PremiumTheme.radius.lg))
            .clickable(onClick = onOpen),
    ) {
        NewsArtwork(imageUrl, Modifier.fillMaxWidth().height(PremiumTheme.space.hero))
        Column(Modifier.padding(PremiumTheme.space.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("BREAKING", color = colors.breaking, style = PremiumTheme.type.label, modifier = Modifier.weight(1f))
                SaveIcon(saved, onSave)
            }
            Spacer(Modifier.height(PremiumTheme.space.sm))
            Text(category, color = colors.accentBright, style = PremiumTheme.type.caption)
            Spacer(Modifier.height(PremiumTheme.space.xs))
            Text(title, color = colors.text, style = PremiumTheme.type.title, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(PremiumTheme.space.md))
            Text("$source  ·  $time", color = colors.muted, style = PremiumTheme.type.caption)
        }
    }
}

@Composable
private fun NewsArtwork(url: String, modifier: Modifier) {
    val mode = LocalImageTraffic.current
    if (url.isBlank() || mode == ImageTraffic.OFF) return
    val context = LocalContext.current
    key(url,mode) {
        val bitmap by produceState<android.graphics.Bitmap?>(null,url,mode) {
            value=withContext(Dispatchers.IO){
                val cache=ThumbnailCache(context)
                cache.read(url,mode.maxEdge) ?: run {
                    if(mode==ImageTraffic.SAVER) kotlinx.coroutines.delay(450)
                    cache.fetch(listOf(url),mode)
                    cache.read(url,mode.maxEdge)
                }
            }
        }
        bitmap?.let { Image(it.asImageBitmap(),contentDescription=null,modifier=modifier,contentScale=ContentScale.Crop) }
    }
}

@Composable
private fun SaveIcon(saved: Boolean, onSave: () -> Unit) {
    val colors = PremiumTheme.colors
    Icon(
        painter = painterResource(if (saved) R.drawable.nav_bookmark else R.drawable.nav_bookmark_border),
        contentDescription = "Избранное",
        tint = if (saved) colors.accent else colors.muted,
        modifier = Modifier.size(PremiumTheme.space.xl).clickable(onClick = onSave),
    )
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
fun CategoryCard(title: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val colors = PremiumTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PremiumTheme.radius.md))
            .background(if (selected) colors.accent else colors.card)
            .clickable(onClick = onClick)
            .padding(PremiumTheme.space.lg),
        verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.xs),
    ) {
        Text(title, color = if (selected) colors.onAccent else colors.text, style = PremiumTheme.type.headline)
        Text(count.toString(), color = if (selected) colors.onAccent else colors.muted, style = PremiumTheme.type.caption)
    }
}

@Composable
fun EmptyState(text: String) {
    Text(text, color = PremiumTheme.colors.muted, style = PremiumTheme.type.body, modifier = Modifier.padding(vertical = PremiumTheme.space.xl))
}
