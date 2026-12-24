package com.premiumnews.dashboard.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import android.widget.*
import com.premiumnews.dashboard.data.NewsDatabase
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Click the widget's header to change its source and category. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val prefs = getSharedPreferences("widget_instances", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 80, 32, 32)
        }
        setContentView(root)
        fun label(value: String) { root.addView(TextView(this).apply { text = value; textSize = 17f; setPadding(0, 16, 0, 12) }) }
        label("Настройки виджета")
        lifecycleScope.launch {
            val sources = NewsDatabase.get(this@WidgetConfigActivity).newsDao().observeSources().first()
            val sourceNames = listOf("Все источники") + sources.map { it.title }
            val sourceUrls = listOf("") + sources.map { it.url }
            val cats = listOf("Все") + sources.map { it.category }.distinct()
            label("RSS-источник")
            val sourceSpinner = Spinner(this@WidgetConfigActivity).apply {
                adapter = ArrayAdapter(this@WidgetConfigActivity, android.R.layout.simple_spinner_dropdown_item, sourceNames)
                setSelection(sourceUrls.indexOf(prefs.getString("source_$id", "")).coerceAtLeast(0))
            }
            root.addView(sourceSpinner)
            label("Категория")
            val catSpinner = Spinner(this@WidgetConfigActivity).apply {
                adapter = ArrayAdapter(this@WidgetConfigActivity, android.R.layout.simple_spinner_dropdown_item, cats)
                setSelection(cats.indexOf(prefs.getString("category_$id", "Все")).coerceAtLeast(0))
            }
            root.addView(catSpinner)
            root.addView(Button(this@WidgetConfigActivity).apply {
                text = "Сохранить"
                setOnClickListener {
                    prefs.edit().putString("source_$id", sourceUrls[sourceSpinner.selectedItemPosition])
                        .putString("category_$id", catSpinner.selectedItem.toString()).putInt("anchor_$id", 0).apply()
                    WidgetUpdater.updateAll(this@WidgetConfigActivity)
                    setResult(Activity.RESULT_OK)
                    finish()
                }
            })
        }
    }
}
