package com.infinite.progress.data

/**
 * 成就的三个时间档：短期（上手即得）、中期（周维度习惯）、长期（月 / 季度荣誉）。
 */
enum class AchievementTier(val label: String) {
    SHORT("短期"),
    MID("中期"),
    LONG("长期"),
}

/**
 * 成就判定用的纯本地指标。全部来自仓库里已有的统计，不联网、不上传。
 *
 * [maxBpmUsed] 默认 100：没碰过节拍器时不会凭空达成 180 BPM 的成就。
 */
data class AchievementMetrics(
    val totalCompleted: Int = 0,
    val todayCompleted: Int = 0,
    val currentStreak: Int = 0,
    val pomodoroTotal: Int = 0,
    val practiceMinutes: Long = 0,
    val workoutSessions: Int = 0,
    val maxBpmUsed: Int = 100,
    val omikujiDraws: Int = 0,
    val hasLongTermCompleted: Boolean = false,
)

/**
 * 一条成就的定义。[current] 是只读 [AchievementMetrics] 的纯函数，
 * 判定结果永远可以重算，不依赖任何服务端。
 */
data class AchievementDef(
    val id: String,
    val tier: AchievementTier,
    val title: String,
    val memeTag: String,
    val description: String,
    val target: Int,
    val current: (AchievementMetrics) -> Int,
)

/** 全部 15 条成就：短期 / 中期 / 长期各 5 条，顺序即徽章墙的展示顺序。 */
val achievementDefs: List<AchievementDef> = listOf(
    // ── 短期（上手即得，即时正反馈） ──────────────────────────────
    AchievementDef(
        id = "first_task",
        tier = AchievementTier.SHORT,
        title = "开工大吉",
        memeTag = "初出茅庐",
        description = "累计完成 1 项任务",
        target = 1,
        current = { it.totalCompleted },
    ),
    AchievementDef(
        id = "first_pomo",
        tier = AchievementTier.SHORT,
        title = "心流启动",
        memeTag = "番茄初体验",
        description = "完成 1 个番茄钟",
        target = 1,
        current = { it.pomodoroTotal },
    ),
    AchievementDef(
        id = "first_workout",
        tier = AchievementTier.SHORT,
        title = "迈开腿了",
        memeTag = "拒绝久坐",
        description = "完成 1 天运动打卡",
        target = 1,
        current = { it.workoutSessions },
    ),
    AchievementDef(
        id = "practice_5m",
        tier = AchievementTier.SHORT,
        title = "卡点入门",
        memeTag = "动次打次",
        description = "节拍器累计练习 5 分钟",
        target = 5,
        current = { it.practiceMinutes.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() },
    ),
    AchievementDef(
        id = "first_draw",
        tier = AchievementTier.SHORT,
        title = "玄不救非",
        memeTag = "先抽一签",
        description = "体验 1 次抽签",
        target = 1,
        current = { it.omikujiDraws },
    ),

    // ── 中期（养成习惯，周维度） ──────────────────────────────────
    AchievementDef(
        id = "streak_3",
        tier = AchievementTier.MID,
        title = "三日不鸽",
        memeTag = "奇迹初现",
        description = "连续打卡 3 天",
        target = 3,
        current = { it.currentStreak },
    ),
    AchievementDef(
        id = "today_8",
        tier = AchievementTier.MID,
        title = "时间管理大师",
        memeTag = "火力全开",
        description = "单日完成 8 项任务",
        target = 8,
        current = { it.todayCompleted },
    ),
    AchievementDef(
        id = "tasks_30",
        tier = AchievementTier.MID,
        title = "小有成就",
        memeTag = "稳步推进",
        description = "累计完成 30 项任务",
        target = 30,
        current = { it.totalCompleted },
    ),
    AchievementDef(
        id = "pomo_15",
        tier = AchievementTier.MID,
        title = "专注打工猫",
        memeTag = "沉浸模式",
        description = "累计完成 15 个番茄钟",
        target = 15,
        current = { it.pomodoroTotal },
    ),
    AchievementDef(
        id = "bpm_180",
        tier = AchievementTier.MID,
        title = "人类节拍器",
        memeTag = "手速起飞",
        description = "节拍器使用 ≥ 180 BPM",
        target = 180,
        current = { it.maxBpmUsed },
    ),

    // ── 长期（高荣誉感，月 / 季度维度） ───────────────────────────
    AchievementDef(
        id = "streak_21",
        tier = AchievementTier.LONG,
        title = "习惯成自然",
        memeTag = "告别摆烂",
        description = "连续打卡 21 天",
        target = 21,
        current = { it.currentStreak },
    ),
    AchievementDef(
        id = "tasks_100",
        tier = AchievementTier.LONG,
        title = "百炼成钢",
        memeTag = "清单粉碎机",
        description = "累计完成 100 项任务",
        target = 100,
        current = { it.totalCompleted },
    ),
    AchievementDef(
        id = "pomo_60",
        tier = AchievementTier.LONG,
        title = "时间领主",
        memeTag = "专注老兵",
        description = "累计完成 60 个番茄钟",
        target = 60,
        current = { it.pomodoroTotal },
    ),
    AchievementDef(
        id = "workout_30",
        tier = AchievementTier.LONG,
        title = "自律战神",
        memeTag = "铁人预备",
        description = "累计运动打卡 30 天",
        target = 30,
        current = { it.workoutSessions },
    ),
    AchievementDef(
        id = "practice_300m",
        tier = AchievementTier.LONG,
        title = "律动大师",
        memeTag = "节奏之魂",
        description = "节拍器累计练习 300 分钟",
        target = 300,
        current = { it.practiceMinutes.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() },
    ),
)

/** 按档位筛出成就（徽章墙的分档计数也用同一份定义）。 */
fun achievementsOfTier(tier: AchievementTier): List<AchievementDef> =
    achievementDefs.filter { it.tier == tier }

/** 当前进度 / 目标 的 0..1 比例，进度条直接用。 */
fun AchievementDef.progressFraction(metrics: AchievementMetrics): Float {
    if (target <= 0) return 1f
    return (current(metrics).toFloat() / target).coerceIn(0f, 1f)
}

/** 把 DataStore 里存的已解锁串（逗号分隔）解析成集合；空串得空集，自动去重去空白。 */
fun parseUnlocked(raw: String): Set<String> =
    raw.split(',', '，', ';', '；', '\n', '|')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

/** 编码为稳定顺序的逗号分隔串（去重、排序），写回 DataStore。 */
fun encodeUnlocked(ids: Set<String>): String =
    ids.map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted()
        .joinToString(",")

/**
 * 纯本地判定：返回「本次刚达标、之前还没记入已解锁集合」的成就，保持定义顺序。
 */
fun computeNewlyUnlocked(
    metrics: AchievementMetrics,
    alreadyUnlocked: Set<String>,
): List<AchievementDef> =
    achievementDefs.filter { it.id !in alreadyUnlocked && it.current(metrics) >= it.target }
