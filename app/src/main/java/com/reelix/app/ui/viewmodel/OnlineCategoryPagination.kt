package com.reelix.app.ui.viewmodel

import com.reelix.app.data.source.CategoryContent

internal const val ONLINE_CATEGORY_MAX_ITEMS = 600
internal const val ONLINE_CATEGORY_MAX_PAGES = 30
internal const val ONLINE_IMAGE_PREFETCH_BATCH_SIZE = 6
internal const val ONLINE_PLACEHOLDER_KEY_PREFIX = "__online_placeholder_"

internal data class CategoryMergeResult(
    val content: CategoryContent,
    val hasMore: Boolean,
    val addedCount: Int,
)

/**
 * 判断第 1 页是否还有继续翻页的可能。
 * 许多 TVBox 源第 1 页会把 pageCount 写成 1 或 0，因此只有在明确返回总数且已全部覆盖、
 * 或 pageCount > 1 且已到末页时，才直接判定没有下一页；其余情况允许触底试探一次下一页。
 */
internal fun initialCategoryHasMore(
    firstPage: CategoryContent,
    maxItems: Int = ONLINE_CATEGORY_MAX_ITEMS,
    maxPages: Int = ONLINE_CATEGORY_MAX_PAGES,
): Boolean {
    if (firstPage.items.isEmpty()) return false
    if (firstPage.items.size >= maxItems || firstPage.page >= maxPages) return false
    if (firstPage.total > 0 && firstPage.items.size >= firstPage.total) return false
    if (firstPage.pageCount > 1 && firstPage.page >= firstPage.pageCount) return false
    return true
}

/** 按第 1 页条数估算焦点当前所在页；焦点停在第 N 页时只追到第 N 页，触碰第 N+1 页才推进。 */
internal fun desiredCategoryTargetPage(
    focusedIndex: Int,
    pageSizeHint: Int,
    currentTargetPage: Int,
    maxPages: Int = ONLINE_CATEGORY_MAX_PAGES,
): Int {
    val safePageSize = pageSizeHint.coerceAtLeast(1)
    val pageForFocus = if (focusedIndex < 0) 1 else (focusedIndex / safePageSize) + 1
    return maxOf(currentTargetPage.coerceAtLeast(1), pageForFocus).coerceAtMost(maxPages)
}

/**
 * 动态延伸底部占位格子：
 * - hasMore=true 时始终在真实数据与当前焦点下方多保留 2 行占位，防止长按下键撞墙；
 * - hasMore=false（源到底或达到上限）时立即收缩回 realCount，不留多余空框。
 */
internal fun desiredVisibleSlotCount(
    realCount: Int,
    currentSlotCount: Int,
    focusedIndex: Int,
    columns: Int,
    hasMore: Boolean,
    maxItems: Int = ONLINE_CATEGORY_MAX_ITEMS,
): Int {
    if (realCount <= 0 || !hasMore) return realCount.coerceAtLeast(0)
    val safeColumns = columns.coerceAtLeast(1)
    val minAfterReal = realCount + safeColumns * 2
    val minAfterFocus = if (focusedIndex >= 0) focusedIndex + safeColumns * 2 + 1 else 0
    return maxOf(realCount, currentSlotCount, minAfterReal, minAfterFocus).coerceAtMost(maxItems)
}

/** 计算下一批需要按从上往下顺序预热的海报下标区间；全部完成返回 null。 */
internal fun nextSequentialImageBatchRange(
    unlockedCount: Int,
    totalCount: Int,
    batchSize: Int = ONLINE_IMAGE_PREFETCH_BATCH_SIZE,
): IntRange? {
    val start = unlockedCount.coerceAtLeast(0)
    if (start >= totalCount) return null
    val endExclusive = (start + batchSize.coerceAtLeast(1)).coerceAtMost(totalCount)
    return start until endExclusive
}

/** 只有当前序批次全部完成、下标落在已解锁范围内时，才允许卡片展示/加载海报。 */
internal fun shouldUnlockPosterImage(index: Int, unlockedCount: Int): Boolean =
    index in 0 until unlockedCount

/** 按 id 去重追加下一页；本页无新增条目或达到软上限即停止。 */
internal fun mergeCategoryPage(
    existing: CategoryContent,
    incoming: CategoryContent,
    requestedPage: Int,
    maxItems: Int = ONLINE_CATEGORY_MAX_ITEMS,
    maxPages: Int = ONLINE_CATEGORY_MAX_PAGES,
): CategoryMergeResult {
    val seenIds = existing.items.mapTo(HashSet(existing.items.size)) { it.id }
    val appended = incoming.items.filter { seenIds.add(it.id) }
    if (appended.isEmpty()) {
        return CategoryMergeResult(
            content = existing,
            hasMore = false,
            addedCount = 0,
        )
    }

    val remainingCapacity = (maxItems - existing.items.size).coerceAtLeast(0)
    val toAdd = appended.take(remainingCapacity)
    val mergedItems = existing.items + toAdd
    val effectivePage = maxOf(existing.page, requestedPage)
    val effectivePageCount = maxOf(existing.pageCount, incoming.pageCount, effectivePage)
    val effectiveTotal = maxOf(existing.total, incoming.total, mergedItems.size)
    val reachedPageEnd = incoming.pageCount > 0 && requestedPage >= incoming.pageCount
    val reachedCap = mergedItems.size >= maxItems || requestedPage >= maxPages

    return CategoryMergeResult(
        content = CategoryContent(
            items = mergedItems,
            page = effectivePage,
            pageCount = effectivePageCount,
            total = effectiveTotal,
        ),
        hasMore = toAdd.isNotEmpty() && !reachedPageEnd && !reachedCap,
        addedCount = toAdd.size,
    )
}
