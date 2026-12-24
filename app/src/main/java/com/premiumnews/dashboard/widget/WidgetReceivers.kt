package com.premiumnews.dashboard.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.premiumnews.dashboard.worker.RefreshScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val renderLock = Mutex()
private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
abstract class BaseNewsWidget(private val kind: WidgetKind) : AppWidgetProvider() {
    override fun onEnabled(context: Context) { RefreshScheduler.periodic(context); RefreshScheduler.now(context) }
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, ids)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle) = render(context, intArrayOf(id))
    override fun onDeleted(context: Context, ids: IntArray) {
        val editor = context.getSharedPreferences("widget_instances", Context.MODE_PRIVATE).edit()
        ids.forEach { id -> editor.remove("category_$id").remove("source_$id").remove("anchor_$id") }
        editor.apply()
    }
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WidgetUpdater.ACTION_REFRESH -> { RefreshScheduler.now(context); return }
            WidgetUpdater.ACTION_NEXT, WidgetUpdater.ACTION_PREV -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                if (id !in AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, javaClass))) return
                val prefs = context.getSharedPreferences("widget_instances", Context.MODE_PRIVATE)
                val anchor = intent.getIntExtra("anchor", -1)
                if (anchor < 0) return
                prefs.edit().putInt("anchor_$id", anchor).apply()
                render(context, intArrayOf(id))
                return
            }
        }
        super.onReceive(context, intent)
    }
    private fun render(context: Context, ids: IntArray) {
        val pending = goAsync()
        widgetScope.launch {
            try { renderLock.withLock { WidgetUpdater.render(context, kind, this@BaseNewsWidget.javaClass, ids) } }
            finally { pending.finish() }
        }
    }
}
class CompactNewsReceiver : BaseNewsWidget(WidgetKind.Compact)
class PremiumNewsReceiver : BaseNewsWidget(WidgetKind.Premium)
class FeedNewsReceiver : BaseNewsWidget(WidgetKind.Feed)
class DashboardNewsReceiver : BaseNewsWidget(WidgetKind.Dashboard)
class TrafficReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = WidgetUpdater.renderTraffic(context, ids)
}
