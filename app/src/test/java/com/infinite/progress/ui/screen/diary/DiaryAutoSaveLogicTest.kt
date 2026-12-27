package com.infinite.progress.ui.screen.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiaryAutoSaveLogicTest {
    private val blank = diaryDraftSnapshot("2026-12-26", "", "")
    private val text = diaryDraftSnapshot("2026-12-26", "  今天的标题  ", "  今天的故事  ")

    @Test
    fun snapshotTrimsTitleAndContent() {
        assertEquals(DiaryDraftSnapshot("2026-12-26", "今天的标题", "今天的故事"), text)
        assertTrue(diarySnapshotEquals(text, diaryDraftSnapshot("2026-12-26", "今天的标题", "今天的故事")))
        assertFalse(diarySnapshotEquals(text, blank))
    }

    @Test
    fun changedNonBlankDraftShouldAutoSave() {
        assertTrue(shouldAutoSaveDiary(text, blank))
        assertFalse(shouldAutoSaveDiary(text, text))
    }

    @Test
    fun emptyDraftDoesNotAutoSaveAnEmptyRow() {
        assertFalse(shouldAutoSaveDiary(blank, text))
        assertTrue(isBlankDiaryDraft(blank))
        // 只有标题或只有正文也算有内容（canSave）
        assertTrue(shouldAutoSaveDiary(diaryDraftSnapshot("2026-12-26", "只有标题", ""), blank))
        assertTrue(shouldAutoSaveDiary(diaryDraftSnapshot("2026-12-26", "", "只有正文"), blank))
    }

    @Test
    fun onlyNewPersistedDraftBecomesEmptyShouldBeDeleted() {
        assertTrue(shouldDeleteEmptyNewDiaryDraft(blank, isNewDraft = true, hasPersisted = true))
        // 没落过库的空白新草稿没有可删的记录
        assertFalse(shouldDeleteEmptyNewDiaryDraft(blank, isNewDraft = true, hasPersisted = false))
        // 已有日记被清空绝不自动删除
        assertFalse(shouldDeleteEmptyNewDiaryDraft(blank, isNewDraft = false, hasPersisted = true))
        // 有内容不删
        assertFalse(shouldDeleteEmptyNewDiaryDraft(text, isNewDraft = true, hasPersisted = true))
    }

    @Test
    fun commitActionCoversAllBranches() {
        assertEquals(DiaryCommitAction.NONE, diaryCommitAction(text, text, isNewDraft = true, hasPersisted = true))
        assertEquals(DiaryCommitAction.UPSERT, diaryCommitAction(text, blank, isNewDraft = true, hasPersisted = false))
        assertEquals(DiaryCommitAction.DELETE, diaryCommitAction(blank, text, isNewDraft = true, hasPersisted = true))
        // 编辑已有日记清空 → 什么都不做（不写也不删）
        assertEquals(DiaryCommitAction.NONE, diaryCommitAction(blank, text, isNewDraft = false, hasPersisted = true))
    }
}
