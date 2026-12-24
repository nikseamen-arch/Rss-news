package com.premiumnews.dashboard

import com.premiumnews.dashboard.widget.*
import com.premiumnews.dashboard.data.AppSettings
import org.junit.Assert.*
import org.junit.Test

class FeedPagesTest {
    private val rows = List(100) { 60 }

    @Test fun automaticByDefaultAndResizes() {
        assertEquals(0, AppSettings().widgetCount)
        assertEquals(listOf(4, 9, 12, 2), listOf(270, 570, 750, 150).map {
            feedPage(rows, it, 30, 0, 0).indices.count()
        })
    }
    @Test fun shortTitlesUseRemainingSpace() {
        assertEquals(0..4, feedPage(listOf(40, 60, 40, 60, 40, 60),270,30,0,0).indices)
    }
    @Test fun everyStoryOccursExactlyOnceAndPreviousWorks() {
        for (height in 60..900 step 13) for (limit in listOf(0,3,5,8)) {
            val mixed = List(103) { if (it % 3 == 0) 43 else 62 }
            var anchor = 0
            val covered = mutableListOf<Int>()
            var previous: Int? = null
            do {
                val page = feedPage(mixed, height, 28, limit, anchor)
                assertEquals(previous, page.previous)
                assertTrue(!page.indices.isEmpty())
                assertTrue(page.indices.count() == 1 || mixed.slice(page.indices).sum() <= height - 28)
                if (limit > 0) assertTrue(page.indices.count() <= limit)
                covered.addAll(page.indices)
                previous = anchor
                anchor = page.next ?: break
                assertTrue(anchor > previous)
            } while (true)
            assertEquals(mixed.indices.toList(), covered)
        }
    }
    @Test fun resizingKeepsReadingPosition() {
        val old = feedPage(rows, 270, 30, 0, 16)
        assertTrue(old.indices.first in feedPage(rows, 570, 30, 0, old.indices.first).indices)
        assertEquals(99,feedPage(rows, 570, 30, 0, 400).indices.last)
    }
    @Test fun noPagerWhenEveryoneFits() {
        val page = feedPage(rows.take(5),300,30,0,0)
        assertEquals(1, page.total)
        assertEquals(5, page.indices.count())
        assertNull(page.next)
    }
    @Test fun emptyOrTiny() {
        assertTrue(feedPage(emptyList(), 0, 28, 0, 0).indices.isEmpty())
        assertEquals(0..0, feedPage(rows, 12, 28, 0, 0).indices)
    }
    @Test fun preferActualSizesIncludingFoldedAndUnfolded() {
        val sizes = listOf(FeedSize(310f,620f),FeedSize(670f,520f))
        assertEquals(sizes, feedSizes(sizes + sizes + FeedSize(0f,0f), 0,0,0,0))
    }
    @Test fun olderLaunchersUseBothOrientations() {
        assertEquals(listOf(FeedSize(250f,600f),FeedSize(450f,180f)),feedSizes(emptyList(),250,450,180,600))
        assertEquals(listOf(FeedSize(250f,180f)),feedSizes(emptyList(),0,0,0,0))
    }
}
