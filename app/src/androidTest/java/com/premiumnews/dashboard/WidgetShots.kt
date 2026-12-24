package com.premiumnews.dashboard

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premiumnews.dashboard.data.NewsDatabase
import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.data.RssSource
import com.premiumnews.dashboard.widget.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Настоящие виджеты в тестовом окне: привязка, отрисовка, снимок. */
@RunWith(AndroidJUnit4::class)
class WidgetShots {
    @Test fun allWidgetsRender() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val ctx = ins.targetContext
        runBlocking {
            val dao = NewsDatabase.get(ctx).newsDao()
            dao.upsertSource(RssSource("https://example.org/rss", "Тест", "Мир"))
            dao.upsertNews((1..9).map {
                NewsItem("t$it", "Проверочный заголовок номер $it, достаточно длинный для переноса на вторую строку", "Краткое описание проверочной новости.",
                    "https://example.org/$it", "Тест", "Мир", imageUrl = if (it < 3) "https://example.org/p.jpg" else "", publishedAt = System.currentTimeMillis() - it * 600_000L,
                    read = it % 3 == 0, sourceUrl = "https://example.org/rss")
            })
        }
        // Готовая миниатюра в кэше, чтобы увидеть фото без сети.
        val name = java.security.MessageDigest.getInstance("SHA-256").digest("https://example.org/p.jpg".toByteArray()).joinToString("") { "%02x".format(it) }
        val dir = File(ctx.cacheDir, "widget-thumbnails").apply { mkdirs() }
        ctx.assets.open("categories/1.webp").use { android.graphics.BitmapFactory.decodeStream(it) }
            .let { bmp -> File(dir, "$name.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        val manager = AppWidgetManager.getInstance(ctx)
        val density = ctx.resources.displayMetrics.density
        val out = File(ctx.getExternalFilesDir(null), "shots").apply { mkdirs() }
        lateinit var host: AppWidgetHost
        ins.runOnMainSync { host = AppWidgetHost(ctx, 7); host.startListening() }
        for ((type, w, h) in listOf(Triple(CompactNewsReceiver::class.java, 170, 180), Triple(PremiumNewsReceiver::class.java, 360, 190),
            Triple(FeedNewsReceiver::class.java, 360, 330), Triple(DashboardNewsReceiver::class.java, 360, 260), Triple(TrafficReceiver::class.java, 170, 180))) {
            val id = host.allocateAppWidgetId()
            assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(ctx, type)))
            val options = Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h); putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
            }
            lateinit var view: View
            ins.runOnMainSync { view = host.createView(ctx, id, manager.getAppWidgetInfo(id)) }
            manager.updateAppWidgetOptions(id, options)
            Thread.sleep(5000)
            ins.runOnMainSync {
                val pw = (w * density).toInt(); val ph = (h * density).toInt()
                view.setPadding(0, 0, 0, 0)
                view.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, pw, ph)
                val bitmap = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap).also { it.drawColor(Color.rgb(36, 52, 77)) })
                File(out, type.simpleName + ".png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                assertNotNull(type.simpleName, view.findViewById<View>(R.id.widget_root))
                view.findViewById<TextView>(R.id.widget_title)?.let { assertTrue(it.text.startsWith("Проверочный")) }
            }
            host.deleteAppWidgetId(id)
        }
    }
}
