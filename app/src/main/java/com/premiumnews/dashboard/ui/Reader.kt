package com.premiumnews.dashboard.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.premiumnews.dashboard.R
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.data.clock
import com.premiumnews.dashboard.network.Articles
import com.premiumnews.dashboard.network.Cloud
import com.premiumnews.dashboard.ui.components.AISummaryCard
import com.premiumnews.dashboard.ui.components.PremiumButton
import com.premiumnews.dashboard.ui.theme.PremiumTheme

val readerFaces = listOf("Системный", "С засечками", "Моноширинный")

/** Живёт выше раскладки, поэтому текст не перезагружается при складывании телефона. */
class ReaderState {
    var article by mutableStateOf(Articles.ResultText("", "Текст из RSS"))
    var loading by mutableStateOf(false)
    var request by mutableIntStateOf(0)
    /** Своя надпись кнопки полного текста: в окне лаунчера показан пересказ. */
    var fullLabel by mutableStateOf<String?>(null)
}

class ReaderActions(
    val close: () -> Unit,
    val save: (Boolean) -> Unit,
    val summary: (Boolean) -> Unit,
    val settings: (AppSettings) -> Unit,
)

@Composable
private fun ReaderText(item: NewsItem, opt: AppSettings, state: ReaderState, actions: ReaderActions) {
    val colors = PremiumTheme.colors
    val article = state.article
    val stored = article.status == "Текст статьи" && opt.offline
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (stored && !state.loading) {
            Icon(Icons.Filled.Check, null, tint = colors.success, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            if (state.loading) "Загрузка текста…" else if (stored) "Полный текст сохранён, читается без сети" else article.status,
            color = if (stored && !state.loading) colors.success else colors.muted, style = PremiumTheme.type.caption,
        )
    }
    if (opt.aiEnabled && item.aiSummary.isNotBlank() && item.aiSummary.trim() != article.text.trim())
        AISummaryCard(summary = item.aiSummary, fromFeed = false)
    Text(
        article.text.ifBlank { item.description }, color = colors.text,
        fontSize = opt.readerSize.sp, lineHeight = (opt.readerSize * 1.5f).sp,
        fontFamily = listOf(FontFamily.Default, FontFamily.Serif, FontFamily.Monospace)[opt.face],
    )
    if (article.status != "Текст статьи" || (opt.depth == 1 && state.request == 0))
        PremiumButton(
            text = state.fullLabel ?: if (Cloud.gateway(opt.aiEndpoint)) "Загрузить с сайта" else "Загрузить полностью",
            enabled = !state.loading, selected = true, onClick = { state.request++ },
        )
    if (opt.aiEnabled && item.aiSummary.isNotBlank())
        PremiumButton(text = if (item.summarySaved) "Убрать резюме" else "Сохранить резюме", onClick = { actions.summary(!item.summarySaved) })
}

@Composable
private fun RowScope.ReaderButtons(item: NewsItem, opt: AppSettings, actions: ReaderActions) {
    val colors = PremiumTheme.colors
    val context = LocalContext.current
    var type by remember { mutableStateOf(false) }
    IconButton(onClick = { type = true }) { Text("Аа", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Medium) }
    IconButton(onClick = { actions.save(!item.saved) }) {
        Icon(painterResource(if (item.saved) R.drawable.nav_bookmark else R.drawable.nav_bookmark_border),
            if (item.saved) "Убрать из избранного" else "В избранное", tint = if (item.saved) colors.accentBright else colors.text)
    }
    IconButton(onClick = {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, item.title + "\n" + item.link)
        context.startActivity(Intent.createChooser(intent, "Поделиться"))
    }) { Icon(Icons.Filled.Share, "Поделиться", tint = colors.text) }
    IconButton(onClick = {
        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.link))) }
        catch (_: Exception) { Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show() }
    }) { Icon(painterResource(R.drawable.nav_open), "Открыть на сайте", tint = colors.text) }
    if (type) AlertDialog(
        onDismissRequest = { type = false }, containerColor = colors.card,
        title = { Text("Размер и шрифт", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Choices(listOf(14, 16, 18, 20, 22, 24).map { it.toString() }, listOf(14, 16, 18, 20, 22, 24).indexOf(opt.readerSize)) {
                    actions.settings(opt.copy(readerSize = 14 + it * 2))
                }
                readerFaces.forEachIndexed { index, name ->
                    PremiumButton(text = name, selected = opt.face == index, onClick = { actions.settings(opt.copy(face = index)) })
                }
            }
        },
        confirmButton = { TextButton(onClick = { type = false }) { Text("Готово") } },
    )
}

@Composable
private fun Choices(labels: List<String>, selected: Int, choose: (Int) -> Unit) {
    val colors = PremiumTheme.colors
    Row(Modifier.fillMaxWidth().background(colors.divider, RoundedCornerShape(12.dp))) {
        labels.forEachIndexed { index, label ->
            Text(label, color = if (index == selected) colors.onAccent else colors.text, textAlign = TextAlign.Center, style = PremiumTheme.type.body,
                modifier = Modifier.weight(1f).background(if (index == selected) colors.fill else Color.Transparent, RoundedCornerShape(12.dp))
                    .selectable(index == selected, role = Role.RadioButton, onClick = { choose(index) }).padding(vertical = 12.dp))
        }
    }
}

@Composable
private fun ReadingProgress(scroll: ScrollState) {
    val colors = PremiumTheme.colors
    val max = scroll.maxValue
    val part = if (max in 1 until Int.MAX_VALUE) scroll.value / max.toFloat() else 0f
    Box(Modifier.fillMaxWidth().height(3.dp).background(colors.divider)) {
        Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).height(3.dp).background(colors.accentBright))
    }
}

@Composable
private fun ColumnScope.ReaderBody(item: NewsItem, opt: AppSettings, state: ReaderState, scroll: ScrollState, actions: ReaderActions, header: Boolean) {
    val colors = PremiumTheme.colors
    Column(
        Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (header) Text(meta(item), color = colors.accentBright, style = PremiumTheme.type.caption)
        Text(item.title, color = colors.text, fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold)
        ReaderText(item, opt, state, actions)
    }
}

private fun meta(item: NewsItem) = item.source + "  ·  " + item.category + "  ·  " + clock(item.publishedAt)

/** Правая половина раскрытого Fold. */
@Composable
fun ReaderPane(item: NewsItem, opt: AppSettings, state: ReaderState, scroll: ScrollState, actions: ReaderActions) {
    val colors = PremiumTheme.colors
    BackHandler(onBack = actions.close)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(meta(item), Modifier.weight(1f), color = colors.accentBright, style = PremiumTheme.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ReaderButtons(item, opt, actions)
        }
        ReadingProgress(scroll)
        ReaderBody(item, opt, state, scroll, actions, header = false)
    }
}

/** Чтение на внешнем экране: во весь экран с кнопками внизу либо в окне. */
@Composable
fun ReaderScreen(item: NewsItem, opt: AppSettings, state: ReaderState, scroll: ScrollState, actions: ReaderActions) {
    val colors = PremiumTheme.colors
    if (!opt.fullReader) {
        AlertDialog(onDismissRequest = actions.close, containerColor = colors.card, titleContentColor = colors.text, textContentColor = colors.text,
            title = { Text(item.title, style = PremiumTheme.type.headline, maxLines = 5, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(meta(item), color = colors.accentBright, style = PremiumTheme.type.caption)
                        ReaderText(item, opt, state, actions)
                    }
                    Row { ReaderButtons(item, opt, actions) }
                }
            },
            confirmButton = { TextButton(onClick = actions.close) { Text("Закрыть") } })
        return
    }
    BackHandler(onBack = actions.close)
    Column(
        Modifier.fillMaxSize().background(if (colors.background == Color.Black) Color(0xFF10151E) else colors.background)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.safeDrawing))
        ReadingProgress(scroll)
        ReaderBody(item, opt, state, scroll, actions, header = true)
        Row(
            Modifier.fillMaxWidth().background(colors.card).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = actions.close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", tint = colors.text) }
            ReaderButtons(item, opt, actions)
        }
    }
}

/** Место окна статьи на экране, в пикселях. */
data class WindowBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Окно статьи поверх лаунчера: выезжает справа на место ленты. Закрывается кнопкой внизу справа, «Назад»
 * и тапом мимо. Если места не передали или экран уже сложен, занимает весь экран.
 */
@Composable
fun ReaderWindow(
    item: NewsItem, opt: AppSettings, state: ReaderState, scroll: ScrollState, actions: ReaderActions,
    bounds: WindowBounds, animations: Boolean,
) {
    val colors = PremiumTheme.colors
    val shown = remember { Animatable(if (animations) 0f else 1f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(260)) }
    val close: () -> Unit = {
        scope.launch {
            if (animations) shown.animateTo(0f, tween(220))
            actions.close()
        }
    }
    BackHandler(onBack = close)
    BoxWithConstraints(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = close),
    ) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val fits = maxWidth >= 600.dp && bounds.right > bounds.left && bounds.bottom > bounds.top &&
            bounds.right <= width && bounds.bottom <= height
        val density = LocalDensity.current
        val shape = RoundedCornerShape(if (fits) 22.dp else 0.dp)
        val place = if (fits) with(density) {
            Modifier.offset { IntOffset(bounds.left, bounds.top) }
                .size((bounds.right - bounds.left).toDp(), (bounds.bottom - bounds.top).toDp())
        } else Modifier.fillMaxSize()
        val travel = width - if (fits) bounds.left else 0
        Column(
            place.graphicsLayer { translationX = (1f - shown.value) * travel }
                .clip(shape)
                .background(if (colors.background == Color.Black) Color(0xFF10151E) else colors.background)
                .border(if (fits) 1.dp else 0.dp, colors.divider, shape)
                // Тап по самой статье окно не закрывает.
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .then(if (fits) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                ReaderButtons(item, opt, actions)
            }
            ReadingProgress(scroll)
            ReaderBody(item, opt, state, scroll, actions, header = true)
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
                PremiumButton(text = "✕  Закрыть", onClick = close)
            }
        }
    }
}
