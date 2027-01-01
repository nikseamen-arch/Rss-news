package com.premiumnews.dashboard.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Bundle
import android.text.Layout
import android.text.TextPaint
import android.util.SizeF
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import com.premiumnews.dashboard.R
import kotlin.math.roundToInt

internal fun Bundle.sizesForFeed() = feedSizes(
    (if (android.os.Build.VERSION.SDK_INT >= 33) getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
    else @Suppress("DEPRECATION") getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES))
        .orEmpty().map { FeedSize(it.width, it.height) },
    getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH),
    getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT), getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
)

internal class FeedMetrics(
    val available: Int, val pager: Int, val statusVisible: Boolean,
    val single: Int, val double: Int, private val width: Int, private val paint: TextPaint
) {
    fun height(title: String): Int {
        if (single == double || title.length > 160 || '\n' in title) return double
        return if (Layout.getDesiredWidth(title, paint) <= width) single else double
    }
}

// Measure the same layouts as the launcher. Only two prototype rows are inflated/measured per size.
internal fun measureFeed(context: Context, size: FeedSize, font: Float, photos: Boolean, status: Boolean): FeedMetrics {
    val density = context.resources.displayMetrics.density
    val w = (size.width * density).toInt().coerceAtLeast(1)
    val h = (size.height * density).toInt()
    val inflater = LayoutInflater.from(context)
    val root = inflater.inflate(R.layout.widget_feed, null)
    val row = inflater.inflate(R.layout.widget_feed_row, null)
    val title = row.findViewById<TextView>(R.id.feed_title)
    val subtitle = root.findViewById<TextView>(R.id.widget_status)
    val pager = root.findViewById<View>(R.id.widget_pager)
    val contentWidth = (w - root.paddingLeft - root.paddingRight).coerceAtLeast(1)
    fun measured(view: View, width: Int): Int {
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        return view.measuredHeight
    }
    row.findViewById<View>(R.id.feed_photo).visibility = if (photos) View.VISIBLE else View.GONE
    row.findViewById<TextView>(R.id.feed_meta).text = "Источник"
    title.textSize = font
    title.text = "Текст"
    val one = measured(row, contentWidth)
    title.text = "Текст\nТекст"
    val two = measured(row, contentWidth)
    val margin = (3 * density).roundToInt()
    subtitle.text = "Обновлено"
    subtitle.visibility = if (status) View.VISIBLE else View.GONE
    var free = h - measured(root, w) - margin
    if (status && free < two) {
        subtitle.visibility = View.GONE
        free = h - measured(root, w) - margin
    }
    return FeedMetrics(free + pager.measuredHeight, pager.measuredHeight,
        subtitle.visibility == View.VISIBLE, one, two, title.measuredWidth - margin, TextPaint(title.paint))
}
