package com.premiumnews.dashboard.widget

/** The anchor is an item index, so rotating or resizing cannot skip the article being read. */
internal data class FeedPage(
    val indices: IntRange, val number: Int, val total: Int,
    val previous: Int?, val next: Int?
)

internal fun feedPage(
    heights: List<Int>, available: Int, pagerHeight: Int, limit: Int, anchor: Int
): FeedPage {
    val cap = if (limit > 0) limit else Int.MAX_VALUE
    if (heights.size <= cap && heights.sum() <= available) {
        return FeedPage(heights.indices, 1, 1, null, null)
    }
    val budget = (available - pagerHeight).coerceAtLeast(0)
    val starts = mutableListOf(0)
    var used = 0
    for ((index, height) in heights.withIndex()) {
        if (index > starts.last() && (index - starts.last() >= cap || used + height > budget)) {
            starts.add(index)
            used = 0
        }
        used += height
    }
    val page = starts.indexOfLast { it <= anchor }.coerceAtLeast(0)
    val next = starts.getOrNull(page + 1)
    return FeedPage(starts[page] until (next ?: heights.size), page + 1, starts.size,
        starts.getOrNull(page - 1), next)
}

internal data class FeedSize(val width: Float, val height: Float)

internal fun feedSizes(exact: List<FeedSize>, minW: Int, maxW: Int, minH: Int, maxH: Int): List<FeedSize> {
    val sizes = exact.filter { it.width > 0 && it.height > 0 && it.width.isFinite() && it.height.isFinite() }.distinct()
    if (sizes.isNotEmpty()) return sizes.take(16)
    // Launchers without the exact size list provide the two orientation extremes.
    val w = minW.takeIf { it > 0 } ?: maxW.takeIf { it > 0 } ?: 250
    val h = minH.takeIf { it > 0 } ?: maxH.takeIf { it > 0 } ?: 180
    return listOf(FeedSize(w.toFloat(), maxOf(h, maxH).toFloat()),
        FeedSize(maxOf(w, maxW).toFloat(), h.toFloat())).distinct()
}
