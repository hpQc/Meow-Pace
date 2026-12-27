package com.infinite.progress.ui.screen.diary

import com.infinite.progress.data.model.DiaryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiaryListLogicTest {
    private fun entry(
        id: String,
        date: String,
        title: String = "",
        content: String = "",
        updatedAt: Long = 0L,
    ) = DiaryEntry(id = id, date = date, title = title, content = content, createdAt = updatedAt, updatedAt = updatedAt)

    private val sample = listOf(
        entry("a", "2026-12-20", title = "冬日散步", content = "公园里的猫", updatedAt = 100L),
        entry("b", "2026-12-20", title = "复盘", content = "总结 Today", updatedAt = 300L),
        entry("c", "2026-12-18", title = "读书笔记", content = "读到第 3 章", updatedAt = 200L),
        entry("d", "2026-12-22", title = "周末", content = "睡到自然醒", updatedAt = 400L),
    )

    @Test
    fun filterMatchesTitleContentAndDateIgnoringCase() {
        assertEquals(listOf("a"), filterDiaryEntries(sample, "冬日").map { it.id })
        assertEquals(listOf("b"), filterDiaryEntries(sample, "today").map { it.id })
        assertEquals(listOf("c"), filterDiaryEntries(sample, "第 3 章").map { it.id })
        // 日期也能搜：12-20 命中两条 2026-12-20 的日记
        assertEquals(setOf("a", "b"), filterDiaryEntries(sample, "12-20").map { it.id }.toSet())
    }

    @Test
    fun filterBlankReturnsAllAndNoMatchReturnsEmpty() {
        assertEquals(sample, filterDiaryEntries(sample, "   "))
        assertTrue(filterDiaryEntries(sample, "不存在的关键字").isEmpty())
    }

    @Test
    fun newestFirstSortsByDateThenUpdatedAtDescending() {
        val ids = sortDiaryEntries(sample, DiarySortOrder.NEWEST_FIRST).map { it.id }
        // 同一个日期内 updatedAt 大的在前
        assertEquals(listOf("d", "b", "a", "c"), ids)
    }

    @Test
    fun oldestFirstSortsByDateThenUpdatedAtAscending() {
        val ids = sortDiaryEntries(sample, DiarySortOrder.OLDEST_FIRST).map { it.id }
        assertEquals(listOf("c", "a", "b", "d"), ids)
    }

    @Test
    fun limitClipsToVisibleLimit() {
        assertEquals(2, limitDiaryEntries(sample, 2).size)
        assertEquals(sample, limitDiaryEntries(sample, 99))
        assertTrue(limitDiaryEntries(sample, 0).isEmpty())
        assertTrue(limitDiaryEntries(sample, -3).isEmpty())
    }

    @Test
    fun diaryVisibleEntriesCombinesFilterSortAndLimit() {
        val many = (1..45).map { i ->
            entry("e$i", "2026-01-${(i % 28 + 1).toString().padStart(2, '0')}", title = "日记 $i", updatedAt = i.toLong())
        }
        val visible = diaryVisibleEntries(many, keyword = "日记", order = DiarySortOrder.NEWEST_FIRST, visibleLimit = DIARY_PAGE_SIZE)
        assertEquals(DIARY_PAGE_SIZE, visible.size)
        // 排序后的第一篇应是日期最新的（2026-01-28）中 updatedAt 最大的那个
        assertEquals("2026-01-28", visible.first().date)

        val noMatch = diaryVisibleEntries(many, keyword = "不存在", order = DiarySortOrder.NEWEST_FIRST, visibleLimit = 20)
        assertTrue(noMatch.isEmpty())

        val capped = diaryVisibleEntries(many, keyword = "", order = DiarySortOrder.OLDEST_FIRST, visibleLimit = 100)
        assertEquals(45, capped.size)
        assertEquals("2026-01-01", capped.first().date)
    }
}
