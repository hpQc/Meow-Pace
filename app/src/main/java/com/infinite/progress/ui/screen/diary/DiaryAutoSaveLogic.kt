package com.infinite.progress.ui.screen.diary

/**
 * 日记自动保存的比对快照：只含真正会落库的三个字段（统一 trim 后比较）。
 * 与 TasksScreen.Top5Row 的 lastCommitted 思路一致：内容没真变就不重复写库。
 */
data class DiaryDraftSnapshot(val date: String, val title: String, val content: String)

fun diaryDraftSnapshot(date: String, title: String, content: String): DiaryDraftSnapshot =
    DiaryDraftSnapshot(date = date, title = title.trim(), content = content.trim())

/** 相对上次已落库值是否真的变了（防抖 / 离开补存 / 完成按钮三路 commit 的去重依据）。 */
fun diarySnapshotEquals(a: DiaryDraftSnapshot, b: DiaryDraftSnapshot): Boolean = a == b

/** 空稿：标题 + 正文都是空白。 */
fun isBlankDiaryDraft(snapshot: DiaryDraftSnapshot): Boolean =
    snapshot.title.isBlank() && snapshot.content.isBlank()

/**
 * 是否应把当前草稿自动写库（upsert）：
 * - 相对 [lastCommitted] 没变化 → 不写（避免重复 JNI 写入）；
 * - 空稿 → 不写空行（新建草稿已落库后被清空走 [shouldDeleteEmptyNewDiaryDraft]）；
 *   编辑已有日记时被清空同样返回 false → 只跳过、绝不删已有日记。
 */
fun shouldAutoSaveDiary(current: DiaryDraftSnapshot, lastCommitted: DiaryDraftSnapshot): Boolean =
    !diarySnapshotEquals(current, lastCommitted) && !isBlankDiaryDraft(current)

/** 新建日记曾自动落库、之后被用户彻底清空 → 应 repo.delete(draftId) 避免留空白记录（已有日记不走这里）。 */
fun shouldDeleteEmptyNewDiaryDraft(
    current: DiaryDraftSnapshot,
    isNewDraft: Boolean,
    hasPersisted: Boolean,
): Boolean = isNewDraft && hasPersisted && isBlankDiaryDraft(current)

/** 一次 commit 该做什么：什么都不做 / 落库 upsert / 删掉被清空的空白新建草稿。 */
enum class DiaryCommitAction { NONE, UPSERT, DELETE }

fun diaryCommitAction(
    current: DiaryDraftSnapshot,
    lastCommitted: DiaryDraftSnapshot,
    isNewDraft: Boolean,
    hasPersisted: Boolean,
): DiaryCommitAction = when {
    diarySnapshotEquals(current, lastCommitted) -> DiaryCommitAction.NONE
    shouldDeleteEmptyNewDiaryDraft(current, isNewDraft, hasPersisted) -> DiaryCommitAction.DELETE
    shouldAutoSaveDiary(current, lastCommitted) -> DiaryCommitAction.UPSERT
    else -> DiaryCommitAction.NONE
}

/** 自动保存的极轻状态提示文案。 */
enum class DiaryAutoSaveStatus(val label: String) {
    IDLE(""),
    SAVING("自动保存中…"),
    SAVED("已自动保存"),
}
