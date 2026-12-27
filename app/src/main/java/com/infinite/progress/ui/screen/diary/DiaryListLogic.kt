package com.infinite.progress.ui.screen.diary

import com.infinite.progress.data.model.DiaryEntry

/** 日记列表每次交给分组 / LazyColumn 渲染的篇数（避免一次把上百张日记卡全量渲染）。 */
const val DIARY_PAGE_SIZE: Int = 20

/** 日记列表排序方式。 */
enum class DiarySortOrder(val label: String) {
    NEWEST_FIRST("最新优先"),
    OLDEST_FIRST("最早优先"),
}

/**
 * 关键字过滤：不区分大小写匹配 title / content / date（如搜 `12-20` 或正文关键词）。
 * 关键字为空白时原样返回全部。
 */
fun filterDiaryEntries(entries: List<DiaryEntry>, keyword: String): List<DiaryEntry> {
    val q = keyword.trim()
    if (q.isEmpty()) return entries
    return entries.filter { e ->
        e.title.contains(q, ignoreCase = true) ||
            e.content.contains(q, ignoreCase = true) ||
            e.date.contains(q, ignoreCase = true)
    }
}

/** 按逻辑日期 date 为主、updatedAt 为次排序：[DiarySortOrder.NEWEST_FIRST] 倒序，最早优先正序。 */
fun sortDiaryEntries(entries: List<DiaryEntry>, order: DiarySortOrder): List<DiaryEntry> {
    val cmp = compareBy<DiaryEntry> { it.date }.thenBy { it.updatedAt }.thenBy { it.id }
    return when (order) {
        DiarySortOrder.NEWEST_FIRST -> entries.sortedWith(cmp.reversed())
        DiarySortOrder.OLDEST_FIRST -> entries.sortedWith(cmp)
    }
}

/** 只保留前 [visibleLimit] 篇（分页裁剪），剩下的交给「加载更多」。 */
fun limitDiaryEntries(entries: List<DiaryEntry>, visibleLimit: Int): List<DiaryEntry> =
    entries.take(visibleLimit.coerceAtLeast(0))

/** 搜索 + 排序 + 限流渲染的一站式纯函数。 */
fun diaryVisibleEntries(
    all: List<DiaryEntry>,
    keyword: String,
    order: DiarySortOrder,
    visibleLimit: Int,
): List<DiaryEntry> = limitDiaryEntries(sortDiaryEntries(filterDiaryEntries(all, keyword), order), visibleLimit)
