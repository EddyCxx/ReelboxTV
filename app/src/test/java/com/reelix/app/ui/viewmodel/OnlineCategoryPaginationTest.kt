package com.reelix.app.ui.viewmodel

import com.reelix.app.data.model.MediaItem
import com.reelix.app.data.source.CategoryContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineCategoryPaginationTest {

    private fun item(id: String) = MediaItem(
        id = id,
        title = "Title $id",
        poster = null,
        sourceKey = "site",
        sourceId = id,
    )

    @Test
    fun `desiredCategoryTargetPage maps focus index to exact page and never requests next page early`() {
        // pageSize = 20: page 1 = 0..19, page 9 = 160..179, page 10 = 180..199
        assertEquals(
            2,
            desiredCategoryTargetPage(
                focusedIndex = 5,
                pageSizeHint = 20,
                currentTargetPage = 2,
            ),
        )
        assertEquals(
            9,
            desiredCategoryTargetPage(
                focusedIndex = 179,
                pageSizeHint = 20,
                currentTargetPage = 2,
            ),
        )
        assertEquals(
            10,
            desiredCategoryTargetPage(
                focusedIndex = 180,
                pageSizeHint = 20,
                currentTargetPage = 9,
            ),
        )
        assertEquals(
            ONLINE_CATEGORY_MAX_PAGES,
            desiredCategoryTargetPage(
                focusedIndex = 2000,
                pageSizeHint = 20,
                currentTargetPage = 10,
            ),
        )
    }

    @Test
    fun `desiredVisibleSlotCount extends smoothly ahead of focus and collapses when source ends`() {
        // Page 1 has 20 real items, 6 columns -> adds 2 rows (12) of trailing placeholders
        assertEquals(
            32,
            desiredVisibleSlotCount(
                realCount = 20,
                currentSlotCount = 0,
                focusedIndex = 0,
                columns = 6,
                hasMore = true,
            ),
        )
        // User flies into placeholders at index 28 -> extends ahead by 2 rows (28 + 12 + 1 = 41)
        assertEquals(
            41,
            desiredVisibleSlotCount(
                realCount = 20,
                currentSlotCount = 32,
                focusedIndex = 28,
                columns = 6,
                hasMore = true,
            ),
        )
        // Caps at ONLINE_CATEGORY_MAX_ITEMS
        assertEquals(
            ONLINE_CATEGORY_MAX_ITEMS,
            desiredVisibleSlotCount(
                realCount = 995,
                currentSlotCount = 995,
                focusedIndex = 994,
                columns = 6,
                hasMore = true,
            ),
        )
        // When source ends (hasMore = false), collapses immediately to realCount
        assertEquals(
            60,
            desiredVisibleSlotCount(
                realCount = 60,
                currentSlotCount = 180,
                focusedIndex = 170,
                columns = 6,
                hasMore = false,
            ),
        )
    }

    @Test
    fun `mergeCategoryPage deduplicates by id and stops when no new items arrive`() {
        val page1 = CategoryContent(
            items = listOf(item("1"), item("2"), item("3")),
            page = 1,
            pageCount = 5,
            total = 15,
        )
        val page2WithOverlap = CategoryContent(
            items = listOf(item("3"), item("4"), item("5")),
            page = 2,
            pageCount = 5,
            total = 15,
        )

        val merged = mergeCategoryPage(page1, page2WithOverlap, requestedPage = 2)
        assertEquals(listOf("1", "2", "3", "4", "5"), merged.content.items.map { it.id })
        assertEquals(2, merged.content.page)
        assertEquals(2, merged.addedCount)
        assertTrue(merged.hasMore)

        val duplicatePage = CategoryContent(
            items = listOf(item("1"), item("2")),
            page = 3,
            pageCount = 5,
            total = 15,
        )
        val stopped = mergeCategoryPage(merged.content, duplicatePage, requestedPage = 3)
        assertEquals(merged.content.items, stopped.content.items)
        assertEquals(0, stopped.addedCount)
        assertFalse(stopped.hasMore)
    }

    @Test
    fun `mergeCategoryPage respects item and page caps`() {
        val existing = CategoryContent(
            items = (1..598).map { item(it.toString()) },
            page = 29,
            pageCount = 80,
            total = 2000,
        )
        val incoming = CategoryContent(
            items = (599..610).map { item(it.toString()) },
            page = 30,
            pageCount = 80,
            total = 2000,
        )

        val merged = mergeCategoryPage(existing, incoming, requestedPage = 30)
        assertEquals(ONLINE_CATEGORY_MAX_ITEMS, merged.content.items.size)
        assertEquals(2, merged.addedCount)
        assertFalse(merged.hasMore)
    }

    @Test
    fun `sequential image batch advances strictly top-to-bottom and gates lower items`() {
        assertEquals(0 until 6, nextSequentialImageBatchRange(unlockedCount = 0, totalCount = 20, batchSize = 6))
        assertEquals(6 until 12, nextSequentialImageBatchRange(unlockedCount = 6, totalCount = 20, batchSize = 6))
        assertEquals(18 until 20, nextSequentialImageBatchRange(unlockedCount = 18, totalCount = 20, batchSize = 6))
        assertEquals(null, nextSequentialImageBatchRange(unlockedCount = 20, totalCount = 20, batchSize = 6))

        assertTrue(shouldUnlockPosterImage(index = 0, unlockedCount = 6))
        assertTrue(shouldUnlockPosterImage(index = 5, unlockedCount = 6))
        assertFalse(shouldUnlockPosterImage(index = 6, unlockedCount = 6))
    }

    @Test
    fun `initialCategoryHasMore handles exact total and multi-page responses`() {
        assertFalse(
            initialCategoryHasMore(
                CategoryContent(items = listOf(item("1"), item("2")), page = 1, pageCount = 1, total = 2),
            ),
        )
        assertTrue(
            initialCategoryHasMore(
                CategoryContent(items = listOf(item("1"), item("2")), page = 1, pageCount = 1, total = 0),
            ),
        )
        assertTrue(
            initialCategoryHasMore(
                CategoryContent(items = listOf(item("1"), item("2")), page = 1, pageCount = 3, total = 60),
            ),
        )
    }
}
