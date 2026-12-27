package com.infinite.progress.rust

/**
 * JNI 声明（01 §8）。库名 interstellar → librust 产物 librust? 见 scripts/build-rust.ps1。
 * 注意：so 名固定为 libinterstellar.so，System.loadLibrary("interstellar")。
 */
object NativeBridge {

    @Volatile
    var available: Boolean = false
        private set

    /** 显式加载，避免 object init 阶段抛 UnsatisfiedLinkError；失败不崩溃，降级为只读空数据。 */
    fun load(): Boolean = try {
        System.loadLibrary("interstellar")
        available = true
        true
    } catch (t: Throwable) {
        available = false
        false
    }

    external fun initDb(path: String)

    external fun queryTasks(queryJson: String): String
    external fun statsOverview(nowMillis: Long): String
    /** 每日任务累计统计（应做/逾期/已完成=反推）。 */
    external fun dailyTally(nowMillis: Long): String
    /** 数据页「每日任务 · 补签/编辑」：已结算窗口内每天的打卡状态 + 当前统计 JSON。 */
    external fun dailyTaskEditList(today: String): String
    /** 数据页「每日任务 · 补签/编辑」：改某天打卡状态并重算 daily_task_tally，返回是否成功。 */
    external fun setDailyDayDone(taskId: String, date: String, done: Boolean): Boolean
    external fun heatmapBuckets(year: Int): String

    external fun upsertTask(taskJson: String)
    external fun completeTask(id: String, atMillis: Long)
    external fun uncompleteTask(id: String, atMillis: Long)
    external fun rollDailyForward(date: String)
    external fun postponeTask(id: String, toDate: String)
    external fun abandonTask(id: String, atMillis: Long)
    external fun restoreTask(id: String)
    external fun archiveTask(id: String, atMillis: Long)
    external fun unarchiveTask(id: String)
    external fun deleteTask(id: String)
    external fun clearAll()

    external fun schemaVersion(): Int
    external fun exportTo(path: String, settingsJson: String): Boolean
    external fun importFrom(path: String): Boolean

    // 番茄钟（schema v15，SQLite）：整体状态 + 记录按条存取
    external fun pomodoroSaveState(stateJson: String)
    external fun pomodoroLoadState(): String
    external fun pomodoroAppendRecord(recordJson: String, max: Long)
    external fun pomodoroListRecords(limit: Long): String
    /** 番茄钟区间聚合（按天表；来自 date between from..to）。 */
    external fun pomodoroAggSummary(from: String, to: String): String

    // 节拍器练习统计（schema v3）
    external fun logPractice(date: String, seconds: Long)
    external fun practiceSummary(): String
    external fun practiceDays(year: Int): String

    // 运动打卡（schema v5）
    external fun listExercises(): String
    external fun upsertExercise(exerciseJson: String)
    external fun deleteExercise(id: String)
    external fun logWorkout(id: String, exerciseId: String, date: String, reps: Long, atMillis: Long)
    /** 休息日也算训练日：记一条休息标记（同一动作同一天只记一次）。 */
    external fun logWorkoutRest(exerciseId: String, date: String, atMillis: Long)
    external fun deleteWorkoutLog(id: String)
    external fun workoutLogs(date: String): String
    external fun workoutDays(year: Int): String
    external fun workoutSummary(today: String): String

    // 明日 TOP5 事件（schema v6）
    external fun listTop5(date: String): String
    external fun saveTop5(date: String, itemsJson: String)
    external fun convertTop5(today: String): Long

    // 按周训练计划（schema v7）
    external fun listPlans(exerciseId: String): String
    external fun savePlan(planJson: String)
    external fun deletePlan(exerciseId: String, week: Long)

    // 每日抽签（schema v9）
    external fun saveOmikuji(drawJson: String)
    external fun listOmikuji(limit: Long): String
    external fun clearOmikuji()
    /** 3D 版抽签：Rust 侧按权重+保底抽取、生成签诗/运势并落库。 */
    external fun drawOmikuji(argsJson: String): String

    /** 「数据」页只读统计（各表条数）。 */
    external fun dataStats(): String

    /** 任意区间汇总（打卡/练习/运动）。 */
    external fun rangeStats(from: String, to: String): String

    // 主页框架面板（schema v17）：SOP / PEST·SWOT / 4P 从 DataStore 迁入 SQLite
    /** 读取框架状态 JSON（如象限要点）；无记录返回空串。 */
    external fun frameworkGetState(key: String): String
    external fun frameworkSetState(key: String, value: String)
    /** 新表是否为空（供旧 DataStore 一次性自动迁移判断）。 */
    external fun frameworkIsEmpty(): Boolean
    /** SOP 模板列表 JSON（按 sort/created_at 排序）。 */
    external fun sopList(): String
    external fun sopUpsert(itemJson: String)
    /** 删除 SOP 模板及其历史打卡记录。 */
    external fun sopDelete(id: String)
    /** 读取 [from, to] 的 SOP 打卡记录 JSON（日历图按月统计用）。 */
    external fun sopListLogs(from: String, to: String): String
    external fun sopSaveLog(logJson: String)

    // 日记（schema v19）：diary_entry
    external fun diaryList(): String
    external fun diaryListByDate(date: String): String
    external fun diaryUpsert(entryJson: String)
    external fun diaryDelete(id: String)

    // 隐藏打卡（schema v19）：hidden_checkin_item / hidden_checkin_log
    external fun hiddenCheckinList(): String
    external fun hiddenCheckinUpsert(itemJson: String)
    external fun hiddenCheckinDelete(id: String)
    external fun hiddenCheckinLogs(itemId: String, from: String, to: String): String
    external fun hiddenCheckinSaveLog(logJson: String)
    external fun hiddenCheckinDeleteLog(id: String)
    /** 某项目最后一次打卡记录 JSON；没有则返回空串。 */
    external fun hiddenCheckinLastLog(itemId: String): String
    /** 某年每日打卡汇总 JSON（List<DayActivity>，供独立热力图与主热力图标记）。 */
    external fun hiddenCheckinDays(year: Int): String
}
