//! 领域模型（权威来源：docs/无限进步-开发文档-v0.3/01-数据模型契约.md）。
//! 所有跨 JNI 的 JSON 字段均为 camelCase，与 Kotlin @Serializable 模型对齐。

use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum TaskStatus {
    Active,
    Completed,
    Archived,
    Abandoned,
}

impl TaskStatus {
    pub fn to_i32(self) -> i32 {
        match self {
            TaskStatus::Active => 0,
            TaskStatus::Completed => 1,
            TaskStatus::Archived => 2,
            TaskStatus::Abandoned => 3,
        }
    }
    pub fn from_i32(v: i32) -> Self {
        match v {
            1 => TaskStatus::Completed,
            2 => TaskStatus::Archived,
            3 => TaskStatus::Abandoned,
            _ => TaskStatus::Active,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum Priority {
    Low,
    Medium,
    High,
    Urgent,
}

impl Priority {
    pub fn to_i32(self) -> i32 {
        match self {
            Priority::Low => 0,
            Priority::Medium => 1,
            Priority::High => 2,
            Priority::Urgent => 3,
        }
    }
    pub fn from_i32(v: i32) -> Self {
        match v {
            0 => Priority::Low,
            2 => Priority::High,
            3 => Priority::Urgent,
            _ => Priority::Medium,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum LogAction {
    Create,
    Complete,
    Postpone,
    Abandon,
    Restore,
    Archive,
    Unarchive,
    Delete,
}

impl LogAction {
    pub fn to_i32(self) -> i32 {
        match self {
            LogAction::Create => 0,
            LogAction::Complete => 1,
            LogAction::Postpone => 2,
            LogAction::Abandon => 3,
            LogAction::Restore => 4,
            LogAction::Archive => 5,
            LogAction::Unarchive => 6,
            LogAction::Delete => 7,
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Task {
    pub id: String,
    pub title: String,
    #[serde(default)]
    pub note: String,
    pub priority: Priority,
    pub plan_date: String,
    #[serde(default)]
    pub due_at: Option<i64>,
    pub created_at: i64,
    pub status: TaskStatus,
    #[serde(default)]
    pub completed_at: Option<i64>,
    #[serde(default)]
    pub archived_at: Option<i64>,
    #[serde(default)]
    pub abandoned_at: Option<i64>,
    #[serde(default)]
    pub tags: Vec<String>,
    #[serde(default)]
    pub linked_prev_id: Option<String>,
    /// 「每日必做」：每天自动出现，无需每日新建。
    #[serde(default)]
    pub daily: bool,
    /// 最近一次每日任务打卡日，用于判定「今天是否已完成」。
    #[serde(default)]
    pub last_done_date: Option<String>,
    /// 「长期目标」结束日：有值表示跨天区间任务（plan_date ~ plan_end_date），
    /// 无值表示单日任务（归入「打卡」区）。
    #[serde(default)]
    pub plan_end_date: Option<String>,
    /// 手动排序序号（长期目标 / 今天打卡各自从 0 递增，决定列表与首页顺序）。
    #[serde(default)]
    pub sort: i64,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct TaskLog {
    pub id: String,
    pub task_id: String,
    pub action: LogAction,
    pub at: i64,
    #[serde(default)]
    pub from_date: Option<String>,
    #[serde(default)]
    pub to_date: Option<String>,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct CheckIn {
    pub id: String,
    pub task_id: String,
    pub date: String,
    pub at: i64,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct DayActivity {
    pub date: String,
    pub count: i64,
    pub level: i32,
}

/// 节拍器练习概况（陪伴日期 = firstDate）。
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct PracticeSummary {
    pub total_days: i64,
    pub total_seconds: i64,
    pub first_date: Option<String>,
}

/// 运动打卡动作（仰卧起坐 / 平板支撑 / 深蹲 …），可编辑。
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Exercise {
    pub id: String,
    pub name: String,
    /// 每组个数（平板支撑这类按时长的动作填 1，配合秒数说明）。
    pub reps: i64,
    /// 每天计划组数。
    pub sets: i64,
    /// 组间休息秒数。
    pub rest_sec: i64,
    /// 每组时长（秒）：自动训练计时器按它倒计时。
    #[serde(default = "default_work_sec")]
    pub work_sec: i64,
    /// 隔天做：昨天已完成则今天算"完成/休息"，不计入累计组数与次数。
    #[serde(default)]
    pub every_other_day: bool,
    pub sort: i64,
    pub created_at: i64,
}

fn default_work_sec() -> i64 {
    45
}

/// 按周递进的训练计划：第 N 周做 sets 组、每组 reps 个。
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct ExercisePlan {
    pub exercise_id: String,
    pub week: i64,
    pub sets: i64,
    pub reps: i64,
}

/// 明日 TOP5 事件（今天定，到期自动转成普通任务）。
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Top5Event {
    pub slot: i64,
    pub title: String,
    #[serde(default)]
    pub task_id: Option<String>,
}

/// 单条运动打卡记录（一次「完成一组」）。
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct WorkoutEntry {
    pub id: String,
    pub exercise_id: String,
    pub reps: i64,
    pub at: i64,
}

/// 运动打卡概况。
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct WorkoutSummary {
    pub total_sets: i64,
    pub total_reps: i64,
    pub total_days: i64,
    pub first_date: Option<String>,
    pub today_sets: i64,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct DailyTaskTally {
    pub task_id: String,
    pub expected: i64,
    pub overdue: i64,
    pub completed: i64,
}

/// 数据页「每日任务 · 补签/编辑」：某一天是否已打卡。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct DailyTaskDay {
    pub date: String,
    pub done: bool,
}

/// 数据页「每日任务 · 补签/编辑」：单个每日任务的已结算日期列表 + 当前统计。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct DailyTaskEditInfo {
    pub task_id: String,
    pub title: String,
    pub start_date: String,
    pub settled_through: String,
    pub expected: i64,
    pub overdue: i64,
    pub completed: i64,
    pub days: Vec<DailyTaskDay>,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct StatsOverview {
    pub today_completed: i64,
    pub month_active_days: i64,
    pub streak: i64,
    pub total_tasks: i64,
    pub completed_tasks: i64,
    pub active_tasks: i64,
    pub planned_today: i64,
    pub completion_rate: f64,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Page<T> {
    pub items: Vec<T>,
    pub total: i64,
    pub has_more: bool,
}

/// 查询下推契约（01 §7）：状态过滤、日期范围、关键词、分页全部在 SQLite 侧执行。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase", default)]
pub struct TaskQuery {
    pub statuses: Option<Vec<TaskStatus>>,
    pub plan_date_eq: Option<String>,
    pub plan_date_from: Option<String>,
    pub plan_date_to: Option<String>,
    pub keyword: Option<String>,
    pub limit: Option<i64>,
    pub offset: Option<i64>,
    /// 日期区间（含两端）过滤。
    pub range_from: Option<String>,
    pub range_to: Option<String>,
    /// 仅每日必做任务。
    pub daily_only: Option<bool>,
}

/// 一次抽签记录（单抽或十连里的一张）。
#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct OmikujiDraw {
    pub id: String,
    pub at: i64,
    /// 大吉 / 中吉 / 小吉 / 吉 / 凶 / 大凶
    pub level: String,
    pub message: String,
    /// 事业 / 学业 / 健康 / 人际 / 财运 / 爱情
    pub kind: String,
    /// 0 = 单抽，1 = 十连
    pub batch: i64,
    /// 签筒里的第几番（1..=64）
    #[serde(default)]
    pub stick_no: i64,
    /// 8 类运势，JSON 数组字符串：[{"name":"事业","text":"顺遂"}, ...]
    #[serde(default)]
    pub aspects: String,
}

/// 一个统计块（打卡 / 练习 / 运动通用）：区间内的天数、次数、总量与派生指标。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct RangeBlock {
    pub days: i64,
    pub count: i64,
    pub total: i64,
    /// 平均每天（按有记录的天数算）。
    pub avg_per_day: f64,
    /// 区间内最长连续天数。
    pub longest_streak: i64,
    /// 单日最高值。
    pub best_day: i64,
}

/// 任意日期区间的汇总（贴片卡片 / 数据页 / 练习汇总共用）。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct RangeStats {
    pub from: String,
    pub to: String,
    /// 打卡：count = 打卡条数，total 同 count。
    pub checkin: RangeBlock,
    /// 练习：count = 练习次数，total = 秒数。
    pub practice: RangeBlock,
    /// 运动：count = 组数，total = 次数。
    pub workout: RangeBlock,
    /// 区间内完成的任务数。
    pub tasks_completed: i64,
}

/// count -> level (01 §5 / 05 §2)。阈值固化在 Rust 侧，Kotlin 只读 level。
pub fn level_for_count(count: i64) -> i32 {
    match count {
        0 => 0,
        1 => 1,
        2 => 2,
        3..=4 => 3,
        5..=7 => 4,
        _ => 5,
    }
}

/// 主页 SOP 流程模板（schema v17）。steps_json 存步骤数组 JSON：
/// 非每日模式带各步 done 状态；每日模式只存模板（done 恒为 false），勾选进度存 sop_log。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct SopItem {
    pub id: String,
    pub title: String,
    #[serde(default)]
    pub steps_json: String,
    #[serde(default)]
    pub daily_mode: bool,
    #[serde(default)]
    pub sort: i64,
    #[serde(default)]
    pub created_at: i64,
}

/// SOP 某一逻辑日（当地 04:00 起算）的打卡记录（schema v17）。
/// done_steps_json 存当天已勾选的步骤 id 数组 JSON。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct SopLog {
    pub date: String,
    pub sop_id: String,
    #[serde(default)]
    pub done_steps_json: String,
    #[serde(default)]
    pub completed: bool,
    #[serde(default)]
    pub at: i64,
}

/// 日记条目（schema v19）：按逻辑日（YYYY-MM-DD，04:00 日切）归档。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct DiaryEntry {
    pub id: String,
    pub date: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub content: String,
    #[serde(default)]
    pub created_at: i64,
    #[serde(default)]
    pub updated_at: i64,
}

/// 隐藏打卡项目（schema v19）。仅本机存储，不出现在任务 / 首页待办 / 热力图流里。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct HiddenCheckinItem {
    pub id: String,
    pub title: String,
    #[serde(default)]
    pub note: String,
    #[serde(default)]
    pub sort: i64,
    #[serde(default)]
    pub created_at: i64,
    #[serde(default)]
    pub archived: bool,
}

/// 隐藏打卡记录（schema v19）：date 为逻辑日 YYYY-MM-DD，timestamp 为实际 / 补签时间戳。
#[derive(Serialize, Deserialize, Clone, Debug, Default)]
#[serde(rename_all = "camelCase")]
pub struct HiddenCheckinLog {
    pub id: String,
    pub item_id: String,
    pub date: String,
    pub timestamp: i64,
    #[serde(default)]
    pub note: String,
}
