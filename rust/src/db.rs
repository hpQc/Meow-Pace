//! SQLite 持久化层（01 §9）。版本化迁移，禁 DROP 重建丢数据。

use crate::model::*;
use chrono::{Days, NaiveDate};
use rusqlite::{params, params_from_iter, types::Value, Connection, OptionalExtension, Result};
use std::time::{SystemTime, UNIX_EPOCH};

pub const CURRENT_SCHEMA: i32 = 19;

pub(crate) const SCHEMA_V1: &str = r#"
CREATE TABLE IF NOT EXISTS task (
  id TEXT PRIMARY KEY, title TEXT NOT NULL, note TEXT, priority INTEGER,
  plan_date TEXT NOT NULL, due_at INTEGER, created_at INTEGER,
  status INTEGER NOT NULL DEFAULT 0, completed_at INTEGER,
  archived_at INTEGER, abandoned_at INTEGER, tags TEXT, linked_prev_id TEXT
);
CREATE TABLE IF NOT EXISTS checkin (
  id TEXT PRIMARY KEY, task_id TEXT NOT NULL, date TEXT NOT NULL, at INTEGER
);
CREATE INDEX IF NOT EXISTS idx_checkin_date ON checkin(date);
CREATE INDEX IF NOT EXISTS idx_task_status_date ON task(status, plan_date);
CREATE TABLE IF NOT EXISTS task_log (
  id TEXT PRIMARY KEY, task_id TEXT NOT NULL, action INTEGER,
  at INTEGER, from_date TEXT, to_date TEXT
);
"#;

pub fn now_millis() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

/// 统一的「今天」口径（当地 04:00 为界）：`local_date_from_millis` 是旧调用名，内部改为逻辑日，
/// 保证打卡日期（complete/uncomplete）、统计概览等所有调用点都按 4:00 切日。
pub fn local_date_from_millis(ms: i64) -> String {
    logic_date_from_millis(ms)
}

/// 逻辑日（当地 04:00 为界）：与 Kotlin `PomodoroTimer.cycleEpochDay` / `DateUtils.logicalToday` 一致。
/// 03:59 仍归属前一天，04:00 起进入新的一天。番茄钟按天聚合（pomodoro_daily）与 SOP 日志共用此口径。
pub fn logic_date_from_millis(ms: i64) -> String {
    use chrono::{Local, TimeZone};
    let dt = Local
        .timestamp_millis_opt(ms)
        .single()
        .unwrap_or_else(now_date);
    (dt - chrono::Duration::hours(4)).format("%Y-%m-%d").to_string()
}

fn now_date() -> chrono::DateTime<chrono::Local> {
    chrono::Local::now()
}

pub fn open(path: &str) -> Result<Connection> {
    let conn = Connection::open(path)?;
    conn.execute_batch("PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON;")?;
    migrate(&conn)?;
    Ok(conn)
}

pub fn migrate(conn: &Connection) -> Result<()> {
    let v: i32 = conn.query_row("PRAGMA user_version", [], |r| r.get(0))?;
    if v < 1 {
        conn.execute_batch(SCHEMA_V1)?;
        conn.execute_batch("PRAGMA user_version = 1;")?;
    }
    if v < 2 {
        // v2：新增「每日必做」循环任务字段。用 ALTER 加列，绝不 DROP 重建（升级不丢数据）。
        conn.execute_batch(
            "BEGIN;
             ALTER TABLE task ADD COLUMN daily INTEGER NOT NULL DEFAULT 0;
             ALTER TABLE task ADD COLUMN last_done_date TEXT;
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 2;")?;
    }
    if v < 3 {
        // v3：节拍器练习统计（陪伴日期 / 热力图数据源）。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS practice (
               date TEXT PRIMARY KEY,
               seconds INTEGER NOT NULL DEFAULT 0,
               sessions INTEGER NOT NULL DEFAULT 0
             );
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 3;")?;
    }
    if v < 4 {
        // v4：「长期目标」结束日 plan_end_date。ALTER 加列，升级不丢数据。
        conn.execute_batch(
            "BEGIN;
             ALTER TABLE task ADD COLUMN plan_end_date TEXT;
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 4;")?;
    }
    if v < 5 {
        // v5：运动打卡（动作定义 + 每完成一组的记录）。内置三个常见动作，开箱可用。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS exercise (
               id TEXT PRIMARY KEY, name TEXT NOT NULL,
               reps INTEGER NOT NULL DEFAULT 10,
               sets INTEGER NOT NULL DEFAULT 3,
               rest_sec INTEGER NOT NULL DEFAULT 60,
               sort INTEGER NOT NULL DEFAULT 0,
               created_at INTEGER NOT NULL DEFAULT 0
             );
             CREATE TABLE IF NOT EXISTS workout_log (
               id TEXT PRIMARY KEY, exercise_id TEXT NOT NULL,
               date TEXT NOT NULL, reps INTEGER NOT NULL DEFAULT 0,
               at INTEGER NOT NULL DEFAULT 0
             );
             CREATE INDEX IF NOT EXISTS idx_workout_date ON workout_log(date);
             INSERT INTO exercise (id,name,reps,sets,rest_sec,sort,created_at) VALUES
               ('crunch','仰卧起坐',20,3,60,0,0),
               ('plank','平板支撑',1,3,60,1,0),
               ('squat','深蹲',20,3,60,2,0);
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 5;")?;
    }
    if v < 6 {
        // v6：动作加「每组时长」（自动训练计时用）+ 明日 TOP5 事件。
        conn.execute_batch(
            "BEGIN;
             ALTER TABLE exercise ADD COLUMN work_sec INTEGER NOT NULL DEFAULT 45;
             CREATE TABLE IF NOT EXISTS top5_event (
               date TEXT NOT NULL,
               slot INTEGER NOT NULL,
               title TEXT NOT NULL DEFAULT '',
               task_id TEXT,
               PRIMARY KEY (date, slot)
             );
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 6;")?;
    }
    if v < 7 {
        // v7：按周递进的训练计划（第 1 周 1 组、第 2 周 3 组…）。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS exercise_plan (
               exercise_id TEXT NOT NULL,
               week INTEGER NOT NULL,
               sets INTEGER NOT NULL DEFAULT 1,
               reps INTEGER NOT NULL DEFAULT 10,
               PRIMARY KEY (exercise_id, week)
             );
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 7;")?;
    }
    if v < 8 {
        // v8：动作加「隔天做」开关（昨天做了，今天算完成/休息，不累加统计）。
        conn.execute_batch(
            "BEGIN;
             ALTER TABLE exercise ADD COLUMN every_other_day INTEGER NOT NULL DEFAULT 0;
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 8;")?;
    }
    if v < 9 {
        // v9：每日抽签历史（最多保留 100 条，写入时裁剪）。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS omikuji_draw (
               id TEXT PRIMARY KEY,
               at INTEGER NOT NULL,
               level TEXT NOT NULL,
               message TEXT NOT NULL,
               kind TEXT NOT NULL,
               batch INTEGER NOT NULL DEFAULT 0
             );
             CREATE INDEX IF NOT EXISTS idx_omikuji_at ON omikuji_draw(at);
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 9;")?;
    }
    if v < 10 {
        // v10：休息日也算训练日（「隔天」的休息日要计入训练天数与热力图）。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS workout_rest (
               date TEXT NOT NULL,
               exercise_id TEXT NOT NULL,
               at INTEGER NOT NULL DEFAULT 0,
               PRIMARY KEY (date, exercise_id)
             );
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 10;")?;
    }
    if v < 11 {
        // v11：任务手动排序（长期目标 / 今天打卡各自可拖动排序，顺序也决定首页显示）。
        conn.execute_batch(
            "BEGIN;
             ALTER TABLE task ADD COLUMN sort INTEGER NOT NULL DEFAULT 0;
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 11;")?;
    }
    if v < 12 {
        // v12：3D 抽签重写所需的「第几番」与 8 类运势。
        conn.execute_batch(
            "BEGIN;
             ALTER TABLE omikuji_draw ADD COLUMN stick_no INTEGER NOT NULL DEFAULT 0;
             ALTER TABLE omikuji_draw ADD COLUMN aspects TEXT NOT NULL DEFAULT '';
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 12;")?;
    }
    if v < 13 {
        // v13：每日任务「逾期/应完成」累计统计（一行汇总）。逾期只做数量累计、不可撤销；
        // 已完成 = expected - overdue（反推，不单独统计每条完成）。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS daily_tally (
               id INTEGER PRIMARY KEY CHECK (id = 1),
               expected INTEGER NOT NULL DEFAULT 0,
               overdue INTEGER NOT NULL DEFAULT 0,
               settled_through TEXT
             );
             INSERT OR IGNORE INTO daily_tally (id, expected, overdue, settled_through) VALUES (1,0,0,NULL);
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 13;")?;
    }
    if v < 14 {
        // v14：每日任务改为「逐任务」统计。v13 的 daily_tally 保留，仅用于记录结算进度 settled_through，
        // 不再累加全局数字；每个原始每日任务在 daily_task_tally 各占一行。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS daily_task_tally (
               task_id TEXT PRIMARY KEY,
               expected INTEGER NOT NULL DEFAULT 0,
               overdue INTEGER NOT NULL DEFAULT 0
             );
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 14;")?;
    }
    if v < 15 {
        // v15：番茄钟从 pomodoro.json 迁到 SQLite。
        //   pomodoro_state：单行，存不含 records 的整体状态 JSON（session/cycle/split，很小）。
        //   pomodoro_record：一条记录一行（整条 JSON 作为 blob），按 started_at 索引、超上限淘汰，
        //   写入不再整体重写整个文件，记录变多也只是按条插入。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS pomodoro_state (
               id INTEGER PRIMARY KEY CHECK (id = 1),
               state TEXT NOT NULL DEFAULT '{}'
             );
             INSERT OR IGNORE INTO pomodoro_state (id, state) VALUES (1, '{}');
             CREATE TABLE IF NOT EXISTS pomodoro_record (
               id TEXT PRIMARY KEY,
               started_at INTEGER NOT NULL,
               record TEXT NOT NULL
             );
             CREATE INDEX IF NOT EXISTS idx_pomodoro_record_started ON pomodoro_record(started_at);
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 15;")?;
    }
    if v < 16 {
        // v16：番茄钟「按天聚合」。detailed pomodoro_record 只保留最近 N 条，
        // 但每天的番茄数/专注分钟/完成率/打断在此累计，裁剪旧记录后长期统计仍完整。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS pomodoro_daily (
               date TEXT PRIMARY KEY,
               focus_count INTEGER NOT NULL DEFAULT 0,
               focus_ms INTEGER NOT NULL DEFAULT 0,
               attempts INTEGER NOT NULL DEFAULT 0,
               interrupted INTEGER NOT NULL DEFAULT 0,
               interruption_count INTEGER NOT NULL DEFAULT 0
             );
             CREATE TABLE IF NOT EXISTS pomodoro_task_daily (
               date TEXT NOT NULL,
               task_id TEXT NOT NULL,
               task_title TEXT,
               focus_ms INTEGER NOT NULL DEFAULT 0,
               focus_count INTEGER NOT NULL DEFAULT 0,
               PRIMARY KEY (date, task_id)
             );
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 16;")?;
    }
    if v < 17 {
        // v17：主页框架面板（SOP / PEST·SWOT / 4P）从 DataStore JSON 迁入 SQLite。
        //   framework_state：PEST·SWOT / 4P 等 JSON 状态（key-value）；
        //   sop_item：SOP 模板与「每日完成模式」开关；
        //   sop_log：每日 SOP 打卡记录，供日历图统计查询（按 date 建索引）。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS framework_state (
               key TEXT PRIMARY KEY,
               value TEXT NOT NULL
             );
             CREATE TABLE IF NOT EXISTS sop_item (
               id TEXT PRIMARY KEY,
               title TEXT NOT NULL,
               steps_json TEXT NOT NULL,
               daily_mode INTEGER NOT NULL DEFAULT 0,
               sort INTEGER NOT NULL DEFAULT 0,
               created_at INTEGER NOT NULL DEFAULT 0
             );
             CREATE TABLE IF NOT EXISTS sop_log (
               date TEXT NOT NULL,
               sop_id TEXT NOT NULL,
               done_steps_json TEXT NOT NULL,
               completed INTEGER NOT NULL DEFAULT 0,
               at INTEGER NOT NULL DEFAULT 0,
               PRIMARY KEY (date, sop_id)
             );
             CREATE INDEX IF NOT EXISTS idx_sop_log_date ON sop_log(date);
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 17;")?;
    }
    if v < 18 {
        // v18：每日任务旧「已完成」快照 → daily_task_tally 并入 + 结算去向调整（禁 DROP）。
        //  1) 旧版每日任务每次打卡会往 task 里写一条「已完成」快照（daily=1, linked_prev_id 非空,
        //     status=Completed）；把它们对应日期的 checkin 补齐（缺才补），作为逐任务统计的完成依据。
        //  2) 删掉这些旧快照行及其 task_log，不再出现在「已完成任务」列表。
        //  3) 以 checkin 为准重算所有原始每日任务的 daily_task_tally（expected/overdue），
        //     把旧快照那几天并入新的逐任务统计。全程只用 INSERT/UPDATE/DELETE，不 DROP 表。
        conn.execute_batch(
            "BEGIN;
             INSERT INTO checkin (id, task_id, date, at)
             SELECT 'legacy-snap-' || s.id, s.linked_prev_id, s.plan_date,
                    COALESCE(s.completed_at, s.created_at, 0)
             FROM task s
             WHERE s.daily = 1 AND s.linked_prev_id IS NOT NULL AND s.status = 1
               AND NOT EXISTS (
                 SELECT 1 FROM checkin c
                 WHERE c.task_id = s.linked_prev_id AND c.date = s.plan_date
               );
             DELETE FROM task_log WHERE task_id IN (
               SELECT id FROM task WHERE daily = 1 AND linked_prev_id IS NOT NULL AND status = 1
             );
             DELETE FROM task WHERE daily = 1 AND linked_prev_id IS NOT NULL AND status = 1;
             COMMIT;",
        )?;
        recompute_all_daily_tallies(conn)?;
        conn.execute_batch("PRAGMA user_version = 18;")?;
    }
    if v < 19 {
        // v19：新增「日记」与「隐藏打卡」两组表。全部 CREATE TABLE IF NOT EXISTS / CREATE INDEX，
        // 绝不 DROP，升级保留所有老数据（老库只有 v1..v18 的表，不受影响）。
        //   diary_entry：按逻辑日（YYYY-MM-DD，04:00 日切）归档的日记；
        //   hidden_checkin_item：隐藏打卡的「习惯项目」；
        //   hidden_checkin_log：每次打卡记录（date 逻辑日 / timestamp 实际或补签时间戳）。
        conn.execute_batch(
            "BEGIN;
             CREATE TABLE IF NOT EXISTS diary_entry (
               id TEXT PRIMARY KEY,
               date TEXT NOT NULL,
               title TEXT NOT NULL DEFAULT '',
               content TEXT NOT NULL,
               created_at INTEGER NOT NULL,
               updated_at INTEGER NOT NULL
             );
             CREATE INDEX IF NOT EXISTS idx_diary_entry_date ON diary_entry(date);
             CREATE TABLE IF NOT EXISTS hidden_checkin_item (
               id TEXT PRIMARY KEY,
               title TEXT NOT NULL,
               note TEXT NOT NULL DEFAULT '',
               sort INTEGER NOT NULL DEFAULT 0,
               created_at INTEGER NOT NULL,
               archived INTEGER NOT NULL DEFAULT 0
             );
             CREATE TABLE IF NOT EXISTS hidden_checkin_log (
               id TEXT PRIMARY KEY,
               item_id TEXT NOT NULL,
               date TEXT NOT NULL,
               timestamp INTEGER NOT NULL,
               note TEXT NOT NULL DEFAULT ''
             );
             CREATE INDEX IF NOT EXISTS idx_hidden_checkin_log_item ON hidden_checkin_log(item_id);
             CREATE INDEX IF NOT EXISTS idx_hidden_checkin_log_date ON hidden_checkin_log(date);
             COMMIT;",
        )?;
        conn.execute_batch("PRAGMA user_version = 19;")?;
    }
    Ok(())
}

pub fn save_omikuji(conn: &Connection, d: &OmikujiDraw) -> Result<()> {
    conn.execute(
        "INSERT OR REPLACE INTO omikuji_draw (id,at,level,message,kind,batch,stick_no,aspects) VALUES (?1,?2,?3,?4,?5,?6,?7,?8)",
        params![d.id, d.at, d.level, d.message, d.kind, d.batch, d.stick_no, d.aspects],
    )?;
    // 历史只留最近 100 条
    conn.execute(
        "DELETE FROM omikuji_draw WHERE id NOT IN (SELECT id FROM omikuji_draw ORDER BY at DESC LIMIT 100)",
        [],
    )?;
    Ok(())
}

pub fn list_omikuji(conn: &Connection, limit: i64) -> Result<Vec<OmikujiDraw>> {
    let mut stmt = conn.prepare(
        "SELECT id,at,level,message,kind,batch,stick_no,aspects FROM omikuji_draw ORDER BY at DESC LIMIT ?1",
    )?;
    let out = stmt
        .query_map(params![limit], |r| {
            Ok(OmikujiDraw {
                id: r.get(0)?,
                at: r.get(1)?,
                level: r.get(2)?,
                message: r.get(3)?,
                kind: r.get(4)?,
                batch: r.get(5)?,
                stick_no: r.get::<_, Option<i64>>(6)?.unwrap_or(0),
                aspects: r.get::<_, Option<String>>(7)?.unwrap_or_default(),
            })
        })?
        .collect::<Result<Vec<OmikujiDraw>>>()?;
    Ok(out)
}

pub fn clear_omikuji(conn: &Connection) -> Result<()> {
    conn.execute("DELETE FROM omikuji_draw", [])?;
    Ok(())
}

/// 3D 版每日抽签：按权重抽档位（带保底），生成签诗/解签/8 类运势并落库。
/// 返回 (本次抽到的签, 抽完后的保底计数)。逻辑全在 Rust，UI 只管展示。
pub fn draw_omikuji(
    conn: &Connection,
    count: i64,
    pity: i64,
    threshold: i64,
    now: i64,
) -> Result<(Vec<OmikujiDraw>, i64)> {
    const TIERS: [(&str, i64); 6] = [
        ("大吉", 6),
        ("吉", 26),
        ("中吉", 22),
        ("小吉", 18),
        ("末吉", 18),
        ("凶", 10),
    ];
    const NAMES: [&str; 8] = ["事业", "学业", "健康", "人际", "财运", "爱情", "出行", "愿望"];

    let mut state = (now as u64)
        .wrapping_mul(6364136223846793005)
        .wrapping_add(1442695040888963407);
    let mut next = |m: u64| -> u64 {
        state = state
            .wrapping_mul(6364136223846793005)
            .wrapping_add(1442695040888963407);
        (state >> 33) % m.max(1)
    };

    let poem = |tier: &str| -> (&'static str, &'static str) {
        match tier {
            "大吉" => ("云开月正明", "万事顺遂，所愿皆成，宜把握良机。"),
            "吉" => ("春风送暖来", "诸事渐顺，稳中有进，宜主动争取。"),
            "中吉" => ("溪水绕青山", "平顺之中略有波折，耐心即可化解。"),
            "小吉" => ("微雨润新芽", "小有收获，宜积少成多，勿急。"),
            "末吉" => ("晚照映归途", "先难后易，守住本心终见晴。"),
            _ => ("风急浪未平", "凡事谨慎，宜守不宜攻，静待转机。"),
        }
    };
    let aspect_text = |tier: &str, i: usize| -> &'static str {
        let good = ["顺遂", "有小成", "渐入佳境", "人缘佳", "有进账", "有缘", "平安", "可成"];
        let bad = ["多阻滞", "需努力", "注意休息", "易生误会", "宜守财", "勿强求", "出行小心", "暂缓为宜"];
        let mid = ["平稳", "按部就班", "尚可", "多沟通", "量入为出", "顺其自然", "顺利", "心诚则灵"];
        match tier {
            "大吉" | "吉" => good[i],
            "凶" | "末吉" => bad[i],
            _ => mid[i],
        }
    };

    let mut pity_cur = pity;
    let batch = if count > 1 { 1 } else { 0 };
    let mut out: Vec<OmikujiDraw> = Vec::new();
    for i in 0..count.max(1) {
        let tier: String = if threshold > 0 && pity_cur + 1 >= threshold {
            "大吉".to_string()
        } else {
            let roll = next(100) as i64;
            let mut acc = 0i64;
            let mut chosen = "吉";
            for (t, w) in TIERS.iter() {
                acc += *w;
                if roll < acc {
                    chosen = t;
                    break;
                }
            }
            chosen.to_string()
        };
        if tier == "大吉" {
            pity_cur = 0;
        } else {
            pity_cur += 1;
        }
        let stick = (next(64) as i64) + 1;
        let (p, m) = poem(&tier);
        let mut aspects = Vec::new();
        for (idx, name) in NAMES.iter().enumerate() {
            aspects.push(serde_json::json!({ "name": name, "text": aspect_text(&tier, idx) }));
        }
        let d = OmikujiDraw {
            id: uuid::Uuid::new_v4().to_string(),
            at: now + i,
            level: tier,
            message: p.to_string(),
            kind: m.to_string(),
            batch,
            stick_no: stick,
            aspects: serde_json::to_string(&aspects).unwrap_or_else(|_| "[]".into()),
        };
        save_omikuji(conn, &d)?;
        out.push(d);
    }
    Ok((out, pity_cur))
}

/// 「数据」页只读统计：各表条数，供用户看当前存了多少数据。
pub fn data_stats(conn: &Connection) -> Result<serde_json::Value> {
    let count = |sql: &str| -> i64 { conn.query_row(sql, [], |r| r.get(0)).unwrap_or(0) };
    Ok(serde_json::json!({
        "tasks": count("SELECT COUNT(*) FROM task"),
        "activeTasks": count("SELECT COUNT(*) FROM task WHERE status=0"),
        "completedTasks": count("SELECT COUNT(*) FROM task WHERE status=1"),
        "archivedTasks": count("SELECT COUNT(*) FROM task WHERE status=2"),
        "checkins": count("SELECT COUNT(*) FROM checkin"),
        "taskLogs": count("SELECT COUNT(*) FROM task_log"),
        "practiceDays": count("SELECT COUNT(*) FROM practice"),
        "exercises": count("SELECT COUNT(*) FROM exercise"),
        "workoutLogs": count("SELECT COUNT(*) FROM workout_log"),
        "top5": count("SELECT COUNT(*) FROM top5_event"),
        "plans": count("SELECT COUNT(*) FROM exercise_plan"),
        "omikuji": count("SELECT COUNT(*) FROM omikuji_draw"),
    }))
}

pub fn list_plans(conn: &Connection, exercise_id: &str) -> Result<Vec<ExercisePlan>> {    let mut stmt = conn.prepare(
        "SELECT exercise_id, week, sets, reps FROM exercise_plan WHERE exercise_id = ?1 ORDER BY week",
    )?;
    let out = stmt
        .query_map(params![exercise_id], |r| {
            Ok(ExercisePlan {
                exercise_id: r.get(0)?,
                week: r.get(1)?,
                sets: r.get(2)?,
                reps: r.get(3)?,
            })
        })?
        .collect::<Result<Vec<ExercisePlan>>>()?;
    Ok(out)
}

pub fn save_plan(conn: &Connection, p: &ExercisePlan) -> Result<()> {
    conn.execute(
        "INSERT INTO exercise_plan (exercise_id, week, sets, reps) VALUES (?1,?2,?3,?4)
         ON CONFLICT(exercise_id, week) DO UPDATE SET sets=excluded.sets, reps=excluded.reps",
        params![p.exercise_id, p.week, p.sets, p.reps],
    )?;
    Ok(())
}

pub fn delete_plan(conn: &Connection, exercise_id: &str, week: i64) -> Result<()> {
    conn.execute(
        "DELETE FROM exercise_plan WHERE exercise_id = ?1 AND week = ?2",
        params![exercise_id, week],
    )?;
    Ok(())
}

/// 读取某天的 TOP5 事件（按 slot 升序）。
pub fn list_top5(conn: &Connection, date: &str) -> Result<Vec<Top5Event>> {
    let mut stmt =
        conn.prepare("SELECT slot, title, task_id FROM top5_event WHERE date = ?1 ORDER BY slot")?;
    let out = stmt
        .query_map(params![date], |r| {
            Ok(Top5Event { slot: r.get(0)?, title: r.get(1)?, task_id: r.get(2)? })
        })?
        .collect::<Result<Vec<Top5Event>>>()?;
    Ok(out)
}

/// 整体保存某天的 TOP5（空标题即删除该槽位）。事务包裹，避免先删后插中途失败留下空表。
pub fn save_top5(conn: &Connection, date: &str, items: &[Top5Event]) -> Result<()> {
    conn.execute_batch("BEGIN;")?;
    let outcome = (move || -> Result<()> {
        conn.execute("DELETE FROM top5_event WHERE date = ?1", params![date])?;
        for it in items {
            let title = it.title.trim();
            if title.is_empty() {
                continue;
            }
            conn.execute(
                "INSERT OR REPLACE INTO top5_event (date, slot, title, task_id) VALUES (?1,?2,?3,?4)",
                params![date, it.slot, title, it.task_id],
            )?;
        }
        Ok(())
    })();
    match outcome {
        Ok(()) => {
            conn.execute_batch("COMMIT;")?;
            Ok(())
        }
        Err(e) => {
            let _ = conn.execute_batch("ROLLBACK;");
            Err(e)
        }
    }
}

/// 到期的 TOP5 自动变成普通任务（每天只会转一次，task_id 非空即已转换）。
/// 事务包裹：任务插入与 top5_event 回填要么全成、要么全不成，避免部分写入中间态。
pub fn convert_top5(conn: &Connection, today: &str) -> Result<i64> {
    // 先把待转换行读干净（释放借用），再开事务写库。
    let rows: Vec<(String, i64, String)> = {
        let mut stmt = conn.prepare(
            "SELECT date, slot, title FROM top5_event
             WHERE task_id IS NULL AND title <> '' AND date <= ?1 ORDER BY date, slot",
        )?;
        let mapped = stmt.query_map(params![today], |r| {
            Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?, r.get::<_, String>(2)?))
        })?;
        mapped.collect::<Result<Vec<(String, i64, String)>>>()?
    };

    conn.execute_batch("BEGIN;")?;
    let outcome = (move || -> Result<i64> {
        let mut made = 0i64;
        for (date, _slot, title) in &rows {
            let id = uuid::Uuid::new_v4().to_string();
            let task = Task {
                id: id.clone(),
                title: title.clone(),
                note: String::new(),
                priority: Priority::High,
                plan_date: date.clone(),
                due_at: None,
                created_at: now_millis(),
                status: TaskStatus::Active,
                completed_at: None,
                archived_at: None,
                abandoned_at: None,
                tags: vec!["TOP5".into()],
                linked_prev_id: None,
                daily: false,
                last_done_date: None,
                plan_end_date: None,
                sort: 0,
            };
            upsert_task(conn, &task)?;
            conn.execute(
                "UPDATE top5_event SET task_id = ?1 WHERE date = ?2 AND title = ?3",
                params![id, date, title],
            )?;
            made += 1;
        }
        Ok(made)
    })();
    match outcome {
        Ok(made) => {
            conn.execute_batch("COMMIT;")?;
            Ok(made)
        }
        Err(e) => {
            let _ = conn.execute_batch("ROLLBACK;");
            Err(e)
        }
    }
}

fn row_to_exercise(row: &rusqlite::Row) -> Result<Exercise> {
    Ok(Exercise {
        id: row.get(0)?,
        name: row.get(1)?,
        reps: row.get(2)?,
        sets: row.get(3)?,
        rest_sec: row.get(4)?,
        work_sec: row.get(5)?,
        every_other_day: row.get(6)?,
        sort: row.get(7)?,
        created_at: row.get(8)?,
    })
}

pub fn list_exercises(conn: &Connection) -> Result<Vec<Exercise>> {
    let mut stmt = conn.prepare(
        "SELECT id,name,reps,sets,rest_sec,work_sec,every_other_day,sort,created_at FROM exercise ORDER BY sort, created_at",
    )?;
    let out = stmt.query_map([], row_to_exercise)?.collect::<Result<Vec<Exercise>>>()?;
    Ok(out)
}

pub fn upsert_exercise(conn: &Connection, e: &Exercise) -> Result<()> {
    conn.execute(
        "INSERT INTO exercise (id,name,reps,sets,rest_sec,work_sec,every_other_day,sort,created_at)
         VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9)
         ON CONFLICT(id) DO UPDATE SET
           name=excluded.name, reps=excluded.reps, sets=excluded.sets,
           rest_sec=excluded.rest_sec, work_sec=excluded.work_sec,
           every_other_day=excluded.every_other_day, sort=excluded.sort",
        params![e.id, e.name, e.reps, e.sets, e.rest_sec, e.work_sec, e.every_other_day, e.sort, e.created_at],
    )?;
    Ok(())
}

/// 删除动作定义。历史打卡记录保留（热力图与统计不丢），重新添加同 id 即可恢复。
pub fn delete_exercise(conn: &Connection, id: &str) -> Result<()> {
    conn.execute("DELETE FROM exercise WHERE id = ?1", params![id])?;
    Ok(())
}

pub fn log_workout(conn: &Connection, id: &str, exercise_id: &str, date: &str, reps: i64, at: i64) -> Result<()> {
    conn.execute(
        "INSERT OR REPLACE INTO workout_log (id, exercise_id, date, reps, at) VALUES (?1,?2,?3,?4,?5)",
        params![id, exercise_id, date, reps, at],
    )?;
    Ok(())
}

/// 撤销一组：按 id 精确删除，避免误删别的记录。
pub fn delete_workout_log(conn: &Connection, id: &str) -> Result<()> {
    conn.execute("DELETE FROM workout_log WHERE id = ?1", params![id])?;
    Ok(())
}

/// 记一天"休息也算训练"（同一动作同一天只记一次）。
pub fn log_workout_rest(conn: &Connection, date: &str, exercise_id: &str, at: i64) -> Result<()> {
    conn.execute(
        "INSERT OR IGNORE INTO workout_rest (date, exercise_id, at) VALUES (?1,?2,?3)",
        params![date, exercise_id, at],
    )?;
    Ok(())
}

pub fn workout_days(conn: &Connection, year: i32) -> Result<Vec<DayActivity>> {
    let like = format!("{}-%", year);
    // 打卡记录按组数算；休息日算 1 天活跃（不计组数）
    let mut stmt = conn.prepare(
        "SELECT d, SUM(c) FROM (
            SELECT date AS d, COUNT(*) AS c FROM workout_log WHERE date LIKE ?1 GROUP BY date
            UNION ALL
            SELECT date AS d, 1 AS c FROM workout_rest WHERE date LIKE ?1 GROUP BY date
         ) GROUP BY d ORDER BY d",
    )?;
    let rows = stmt.query_map(params![like], |r| {
        Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?))
    })?;
    let mut out = Vec::new();
    for row in rows {
        let (date, count) = row?;
        out.push(DayActivity {
            date,
            count,
            level: level_for_count(count),
        });
    }
    Ok(out)
}

/// 某天的打卡明细（用于每动作今日进度与精确撤销）。
pub fn workout_logs_on(conn: &Connection, date: &str) -> Result<Vec<WorkoutEntry>> {
    let mut stmt = conn.prepare(
        "SELECT id, exercise_id, reps, at FROM workout_log WHERE date = ?1 ORDER BY at",
    )?;
    let out = stmt
        .query_map(params![date], |r| {
            Ok(WorkoutEntry {
                id: r.get(0)?,
                exercise_id: r.get(1)?,
                reps: r.get(2)?,
                at: r.get(3)?,
            })
        })?
        .collect::<Result<Vec<WorkoutEntry>>>()?;
    Ok(out)
}

pub fn workout_summary(conn: &Connection, today: &str) -> Result<WorkoutSummary> {    let total_sets: i64 = conn.query_row("SELECT COUNT(*) FROM workout_log", [], |r| r.get(0))?;
    let total_reps: i64 =
        conn.query_row("SELECT COALESCE(SUM(reps),0) FROM workout_log", [], |r| r.get(0))?;
    let total_days: i64 = conn.query_row(
        "SELECT COUNT(*) FROM (SELECT date FROM workout_log UNION SELECT date FROM workout_rest)",
        [],
        |r| r.get(0),
    )?;
    let first_date = conn.query_row(
        "SELECT MIN(d) FROM (SELECT date AS d FROM workout_log UNION SELECT date AS d FROM workout_rest)",
        [],
        |r| r.get::<_, Option<String>>(0),
    )?;
    let today_sets: i64 = conn.query_row(
        "SELECT COUNT(*) FROM workout_log WHERE date = ?1",
        params![today],
        |r| r.get(0),
    )?;
    Ok(WorkoutSummary { total_sets, total_reps, total_days, first_date, today_sets })
}

/// 记录一次练习（累加到当天）。
pub fn log_practice(conn: &Connection, date: &str, seconds: i64) -> Result<()> {
    if seconds <= 0 {
        return Ok(());
    }
    conn.execute(
        "INSERT INTO practice (date, seconds, sessions) VALUES (?1, ?2, 1)
         ON CONFLICT(date) DO UPDATE SET seconds = seconds + ?2, sessions = sessions + 1",
        params![date, seconds],
    )?;
    Ok(())
}

/// 陪伴起始日（最早一次练习的日期）；没有记录返回 None。
pub fn practice_first_date(conn: &Connection) -> Result<Option<String>> {
    conn.query_row("SELECT MIN(date) FROM practice", [], |r| r.get::<_, Option<String>>(0))
}

pub fn practice_summary(conn: &Connection) -> Result<PracticeSummary> {
    let total_days: i64 = conn.query_row("SELECT COUNT(*) FROM practice", [], |r| r.get(0))?;
    let total_seconds: i64 =
        conn.query_row("SELECT COALESCE(SUM(seconds),0) FROM practice", [], |r| r.get(0))?;
    let first_date = practice_first_date(conn)?;
    Ok(PracticeSummary {
        total_days,
        total_seconds,
        first_date,
    })
}

/// 练习热力图：按天返回 level（按练习分钟数分档）。
pub fn practice_days(conn: &Connection, year: i32) -> Result<Vec<DayActivity>> {
    let mut stmt = conn.prepare(
        "SELECT date, seconds FROM practice WHERE date LIKE ?1 ORDER BY date",
    )?;
    let like = format!("{}-%", year);
    let rows = stmt.query_map(params![like], |r| {
        Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?))
    })?;
    let mut out = Vec::new();
    for row in rows {
        let (date, seconds) = row?;
        // 分钟向上取整：17 秒也要显示成 1 分钟，否则短练习在 UI 上永远是 0
        let minutes = if seconds > 0 { (seconds + 59) / 60 } else { 0 };
        let level = match minutes {
            0 => 0,
            1..=5 => 1,
            6..=15 => 2,
            16..=30 => 3,
            31..=60 => 4,
            _ => 5,
        };
        out.push(DayActivity { date, count: minutes, level });
    }
    Ok(out)
}

/// 每日任务：把 plan_date 推到今天，使其出现在「今日待办」；只改 plan_date，保留历史与 CheckIn。
/// 推进前先把截至昨天的每日任务做一次「逾期结算」（累计 expected/overdue）。
pub fn roll_daily_forward(conn: &Connection, today: &str) -> Result<()> {
    settle_daily(conn, today)?;
    conn.execute(
        "UPDATE task SET plan_date = ?1 WHERE daily = 1 AND status = 0 AND plan_date < ?1",
        params![today],
    )?;
    Ok(())
}

/// 把「截至昨天」的每一天逐个结算（逐任务）：每天给当天在册的原始每日任务
/// `daily_task_tally.expected += 1`，当天没有打卡则 `overdue += 1`。
/// 只处理尚未结算过的天（`settled_through`），最多回补 90 天；逾期累计后不可撤销。
pub fn settle_daily(conn: &Connection, today: &str) -> Result<()> {
    conn.execute(
        "INSERT OR IGNORE INTO daily_tally (id, expected, overdue, settled_through) VALUES (1,0,0,NULL)",
        [],
    )?;
    let today_nd = NaiveDate::parse_from_str(today, "%Y-%m-%d").unwrap_or_else(|_| {
        NaiveDate::parse_from_str(&logic_date_from_millis(now_millis()), "%Y-%m-%d")
            .unwrap_or_else(|_| chrono::Local::now().date_naive())
    });
    let end = match today_nd.pred_opt() {
        Some(d) => d,
        None => return Ok(()),
    };
    let settled: Option<String> =
        conn.query_row("SELECT settled_through FROM daily_tally WHERE id=1", [], |r| r.get(0))?;
    let mut start = match settled
        .as_deref()
        .and_then(|s| NaiveDate::parse_from_str(s, "%Y-%m-%d").ok())
    {
        Some(sd) => sd.succ_opt().unwrap_or(end),
        None => {
            // 首次结算：从最早的每日任务创建日算起（最多回补 90 天），让历史尽快累积。
            let earliest: Option<String> = conn.query_row(
                "SELECT MIN(date(created_at/1000,'unixepoch','localtime')) FROM task WHERE daily=1 AND linked_prev_id IS NULL",
                [],
                |r| r.get(0),
            )?;
            match earliest.and_then(|s| NaiveDate::parse_from_str(&s, "%Y-%m-%d").ok()) {
                Some(e) => e.max(end.checked_sub_days(Days::new(90)).unwrap_or(e)),
                None => end,
            }
        }
    };
    if start > end {
        return Ok(());
    }
    if end.signed_duration_since(start).num_days() > 90 {
        start = end.checked_sub_days(Days::new(90)).unwrap_or(start);
    }
    let mut d = start;
    while d <= end {
        let ds = d.format("%Y-%m-%d").to_string();
        // 当天在册的原始每日任务（未完成快照 linked_prev_id 非空，排除）。
        let ids: Vec<String> = {
            let mut stmt = conn.prepare(
                "SELECT id FROM task WHERE daily=1 AND status=0 AND linked_prev_id IS NULL AND date(created_at/1000,'unixepoch','localtime') <= ?1",
            )?;
            let rows = stmt.query_map(params![ds], |r| r.get::<_, String>(0))?;
            rows.collect::<Result<Vec<String>>>()?
        };
        for id in ids {
            let done: bool = conn.query_row(
                "SELECT EXISTS(SELECT 1 FROM checkin WHERE task_id=?1 AND date=?2)",
                params![id, ds],
                |r| r.get(0),
            )?;
            let overdue_inc: i64 = if done { 0 } else { 1 };
            conn.execute(
                "INSERT INTO daily_task_tally (task_id, expected, overdue) VALUES (?1, 1, ?2)
                 ON CONFLICT(task_id) DO UPDATE SET expected = expected + 1, overdue = overdue + ?2",
                params![id, overdue_inc],
            )?;
        }
        match d.succ_opt() {
            Some(nd) => d = nd,
            None => break,
        }
    }
    conn.execute(
        "UPDATE daily_tally SET settled_through = ?1 WHERE id=1",
        params![end.format("%Y-%m-%d").to_string()],
    )?;
    Ok(())
}

/// 读每日任务的逐任务统计：返回所有原始每日任务（含 active；已完成快照不算），
/// left join daily_task_tally，缺省 0；completed = expected - overdue（反推）。
pub fn daily_tally(conn: &Connection) -> Result<Vec<DailyTaskTally>> {
    let mut stmt = conn.prepare(
        "SELECT t.id, COALESCE(d.expected,0), COALESCE(d.overdue,0)
         FROM task t LEFT JOIN daily_task_tally d ON d.task_id = t.id
         WHERE t.daily=1 AND t.linked_prev_id IS NULL
         ORDER BY t.sort, t.created_at",
    )?;
    let out = stmt
        .query_map([], |r| {
            let expected: i64 = r.get(1)?;
            let overdue: i64 = r.get(2)?;
            Ok(DailyTaskTally {
                task_id: r.get(0)?,
                expected,
                overdue,
                completed: (expected - overdue).max(0),
            })
        })?
        .collect::<Result<Vec<DailyTaskTally>>>()?;
    Ok(out)
}

/// 逐任务每日统计的结算窗口下界：取「任务创建日」与「结算期末-90 天」的较大者
/// （与 settle_daily 最多回补 90 天的口径一致）。
fn daily_window_start(created_date: &str, end: NaiveDate) -> Option<NaiveDate> {
    let created = NaiveDate::parse_from_str(created_date, "%Y-%m-%d").ok()?;
    let floor = end.checked_sub_days(Days::new(90)).unwrap_or(created);
    Some(if created < floor { floor } else { created })
}

/// 按 checkin 的真实打卡记录重算某个每日任务的 daily_task_tally。
/// 用于「每日任务补签/修正」（5c）与 v18 旧快照并入后的对账；幂等、可反复调用。
pub fn recompute_daily_task_tally(conn: &Connection, task_id: &str) -> Result<()> {
    let settled: Option<String> = conn
        .query_row("SELECT settled_through FROM daily_tally WHERE id=1", [], |r| r.get(0))
        .optional()?
        .flatten();
    let Some(end_s) = settled else { return Ok(()) };
    let Ok(end) = NaiveDate::parse_from_str(&end_s, "%Y-%m-%d") else { return Ok(()) };
    let created: Option<String> = conn
        .query_row(
            "SELECT date(created_at/1000,'unixepoch','localtime') FROM task WHERE id = ?1",
            params![task_id],
            |r| r.get(0),
        )
        .optional()?;
    let Some(created_s) = created else { return Ok(()) };
    let Some(start) = daily_window_start(&created_s, end) else { return Ok(()) };
    let expected = if start > end { 0 } else { (end - start).num_days() + 1 };
    let start_s = start.format("%Y-%m-%d").to_string();
    let done: i64 = conn.query_row(
        "SELECT COUNT(DISTINCT date) FROM checkin WHERE task_id = ?1 AND date >= ?2 AND date <= ?3",
        params![task_id, start_s, end_s],
        |r| r.get(0),
    )?;
    let overdue = (expected - done).max(0);
    conn.execute(
        "INSERT INTO daily_task_tally (task_id, expected, overdue) VALUES (?1, ?2, ?3)
         ON CONFLICT(task_id) DO UPDATE SET expected = excluded.expected, overdue = excluded.overdue",
        params![task_id, expected, overdue],
    )?;
    Ok(())
}

/// 按 checkin 口径重算全部原始每日任务的 daily_task_tally（v18 迁移对账用）。
pub fn recompute_all_daily_tallies(conn: &Connection) -> Result<()> {
    let ids: Vec<String> = {
        let mut stmt = conn.prepare(
            "SELECT id FROM task WHERE daily=1 AND linked_prev_id IS NULL ORDER BY sort, created_at",
        )?;
        let rows = stmt.query_map([], |r| r.get::<_, String>(0))?;
        rows.collect::<Result<Vec<String>>>()?
    };
    for id in ids {
        recompute_daily_task_tally(conn, &id)?;
    }
    Ok(())
}

/// 数据页「每日任务 · 补签/编辑」数据：每个原始每日任务 × 已结算的每一天，是否已打卡。
pub fn daily_task_edit_list(conn: &Connection, today: &str) -> Result<Vec<DailyTaskEditInfo>> {
    // 先按 today 结算到昨天，保证刚过去的昨天也能补签
    settle_daily(conn, today)?;
    let settled: Option<String> = conn
        .query_row("SELECT settled_through FROM daily_tally WHERE id=1", [], |r| r.get(0))
        .optional()?
        .flatten();
    let tallies = daily_tally(conn)?;
    let tally_map: std::collections::HashMap<String, &DailyTaskTally> =
        tallies.iter().map(|t| (t.task_id.clone(), t)).collect();
    let rows: Vec<(String, String, String)> = {
        let mut stmt = conn.prepare(
            "SELECT id, title, date(created_at/1000,'unixepoch','localtime') FROM task WHERE daily=1 AND linked_prev_id IS NULL ORDER BY sort, created_at",
        )?;
        let it = stmt.query_map([], |r| {
            Ok((r.get::<_, String>(0)?, r.get::<_, String>(1)?, r.get::<_, String>(2)?))
        })?;
        it.collect::<Result<Vec<_>>>()?
    };
    let mut out = Vec::new();
    for (id, title, created_date) in rows {
        let mut start_date = created_date.clone();
        let mut days: Vec<DailyTaskDay> = Vec::new();
        if let Some(end_s) = settled.as_deref() {
            if let Ok(end) = NaiveDate::parse_from_str(end_s, "%Y-%m-%d") {
                if let Some(start) = daily_window_start(&created_date, end) {
                    start_date = start.format("%Y-%m-%d").to_string();
                    let done_dates: std::collections::HashSet<String> = {
                        let mut stmt = conn.prepare(
                            "SELECT date FROM checkin WHERE task_id = ?1 AND date >= ?2 AND date <= ?3",
                        )?;
                        let it = stmt.query_map(
                            params![id, start_date, end_s],
                            |r| r.get::<_, String>(0),
                        )?;
                        it.collect::<Result<std::collections::HashSet<_>>>()?
                    };
                    let mut d = start;
                    while d <= end {
                        let ds = d.format("%Y-%m-%d").to_string();
                        days.push(DailyTaskDay { date: ds.clone(), done: done_dates.contains(&ds) });
                        match d.succ_opt() {
                            Some(nd) => d = nd,
                            None => break,
                        }
                    }
                }
            }
        }
        let t = tally_map.get(&id);
        out.push(DailyTaskEditInfo {
            task_id: id.clone(),
            title,
            start_date,
            settled_through: settled.clone().unwrap_or_default(),
            expected: t.map(|x| x.expected).unwrap_or(0),
            overdue: t.map(|x| x.overdue).unwrap_or(0),
            completed: t.map(|x| x.completed).unwrap_or(0),
            days,
        });
    }
    Ok(out)
}

/// 数据页「每日任务 · 补签/编辑」：把某个每日任务某一天改成已打卡/未打卡，并重算其 daily_task_tally。
/// 只允许调整「已结算窗口」内的日期（创建日 .. settled_through），返回是否落库成功。
pub fn set_daily_day_done(conn: &Connection, task_id: &str, date: &str, done: bool) -> Result<bool> {
    let task: Option<(i64, Option<String>)> = conn
        .query_row(
            "SELECT daily, linked_prev_id FROM task WHERE id = ?1",
            params![task_id],
            |r| Ok((r.get::<_, i64>(0)?, r.get::<_, Option<String>>(1)?)),
        )
        .optional()?;
    match &task {
        Some((d, lp)) if *d != 0 && lp.is_none() => {}
        _ => return Ok(false),
    }
    let settled: Option<String> = conn
        .query_row("SELECT settled_through FROM daily_tally WHERE id=1", [], |r| r.get(0))
        .optional()?
        .flatten();
    let Some(end_s) = settled else { return Ok(false) };
    let (Ok(end), Ok(day)) = (
        NaiveDate::parse_from_str(&end_s, "%Y-%m-%d"),
        NaiveDate::parse_from_str(date, "%Y-%m-%d"),
    ) else {
        return Ok(false);
    };
    let created_date: Option<String> = conn
        .query_row(
            "SELECT date(created_at/1000,'unixepoch','localtime') FROM task WHERE id = ?1",
            params![task_id],
            |r| r.get(0),
        )
        .optional()?;
    let Some(created_date) = created_date else { return Ok(false) };
    let Some(start) = daily_window_start(&created_date, end) else { return Ok(false) };
    if day < start || day > end {
        return Ok(false);
    }
    let exists: bool = conn.query_row(
        "SELECT EXISTS(SELECT 1 FROM checkin WHERE task_id = ?1 AND date = ?2)",
        params![task_id, date],
        |r| r.get(0),
    )?;
    if done && !exists {
        conn.execute(
            "INSERT INTO checkin (id, task_id, date, at) VALUES (?1,?2,?3,?4)",
            params![uuid::Uuid::new_v4().to_string(), task_id, date, now_millis()],
        )?;
    } else if !done && exists {
        conn.execute(
            "DELETE FROM checkin WHERE task_id = ?1 AND date = ?2",
            params![task_id, date],
        )?;
    }
    recompute_daily_task_tally(conn, task_id)?;
    Ok(true)
}

fn insert_log(
    conn: &Connection,
    task_id: &str,
    action: LogAction,
    at: i64,
    from_date: Option<String>,
    to_date: Option<String>,
) -> Result<()> {
    conn.execute(
        "INSERT INTO task_log (id, task_id, action, at, from_date, to_date) VALUES (?1,?2,?3,?4,?5,?6)",
        params![
            uuid::Uuid::new_v4().to_string(),
            task_id,
            action.to_i32(),
            at,
            from_date,
            to_date
        ],
    )?;
    Ok(())
}

fn row_to_task(row: &rusqlite::Row) -> Result<Task> {
    let tags_json: Option<String> = row.get(11)?;
    let tags: Vec<String> = tags_json
        .and_then(|s| serde_json::from_str(&s).ok())
        .unwrap_or_default();
    Ok(Task {
        id: row.get(0)?,
        title: row.get(1)?,
        note: row.get::<_, Option<String>>(2)?.unwrap_or_default(),
        priority: Priority::from_i32(row.get(3)?),
        plan_date: row.get(4)?,
        due_at: row.get(5)?,
        created_at: row.get(6)?,
        status: TaskStatus::from_i32(row.get(7)?),
        completed_at: row.get(8)?,
        archived_at: row.get(9)?,
        abandoned_at: row.get(10)?,
        tags,
        linked_prev_id: row.get(12)?,
        daily: row.get::<_, Option<i64>>(13)?.unwrap_or(0) != 0,
        last_done_date: row.get(14)?,
        plan_end_date: row.get(15)?,
        sort: row.get::<_, Option<i64>>(16)?.unwrap_or(0),
    })
}

fn get_task(conn: &Connection, id: &str) -> Result<Option<Task>> {
    conn.query_row("SELECT * FROM task WHERE id = ?1", params![id], row_to_task)
        .optional()
}

pub fn query_tasks(conn: &Connection, q: &TaskQuery) -> Result<Page<Task>> {
    let mut where_clauses: Vec<String> = Vec::new();
    let mut values: Vec<Value> = Vec::new();

    if let Some(sts) = &q.statuses {
        if !sts.is_empty() {
            let ph = vec!["?"; sts.len()].join(",");
            where_clauses.push(format!("status IN ({})", ph));
            for s in sts {
                values.push(Value::Integer(s.to_i32() as i64));
            }
        }
    }
    if let Some(eq) = &q.plan_date_eq {
        where_clauses.push("plan_date = ?".into());
        values.push(Value::Text(eq.clone()));
    }
    if let Some(from) = &q.plan_date_from {
        where_clauses.push("plan_date >= ?".into());
        values.push(Value::Text(from.clone()));
    }
    if let Some(to) = &q.plan_date_to {
        where_clauses.push("plan_date <= ?".into());
        values.push(Value::Text(to.clone()));
    }
    if let Some(kw) = &q.keyword {
        if !kw.is_empty() {
            where_clauses.push("(title LIKE ? OR note LIKE ?)".into());
            let like = format!("%{}%", kw);
            values.push(Value::Text(like.clone()));
            values.push(Value::Text(like));
        }
    }
    // 日期区间：计划日落在 [rangeFrom, rangeTo]（任一端可空）。
    // 单日选择由 Kotlin 传 rangeFrom == rangeTo，避免两条查询路径口径不一致。
    if let Some(from) = &q.range_from {
        where_clauses.push("plan_date >= ?".into());
        values.push(Value::Text(from.clone()));
    }
    if let Some(to) = &q.range_to {
        where_clauses.push("plan_date <= ?".into());
        values.push(Value::Text(to.clone()));
    }
    if let Some(d) = q.daily_only {
        where_clauses.push("daily = ?".into());
        values.push(Value::Integer(if d { 1 } else { 0 }));
    }

    let where_sql = if where_clauses.is_empty() {
        String::new()
    } else {
        format!(" WHERE {}", where_clauses.join(" AND "))
    };

    let total: i64 = conn.query_row(
        &format!("SELECT COUNT(*) FROM task{}", where_sql),
        params_from_iter(values.clone()),
        |r| r.get(0),
    )?;

    let limit = q.limit.unwrap_or(200).clamp(1, 1000);
    let offset = q.offset.unwrap_or(0).max(0);

    let mut data_values = values.clone();
    data_values.push(Value::Integer(limit));
    data_values.push(Value::Integer(offset));

    let sql = format!(
        "SELECT * FROM task{} ORDER BY plan_date DESC, created_at DESC LIMIT ? OFFSET ?",
        where_sql
    );
    let mut stmt = conn.prepare(&sql)?;
    let items = stmt
        .query_map(params_from_iter(data_values), row_to_task)?
        .collect::<Result<Vec<Task>>>()?;

    let has_more = offset + (items.len() as i64) < total;
    Ok(Page {
        items,
        total,
        has_more,
    })
}

pub fn upsert_task(conn: &Connection, t: &Task) -> Result<()> {
    let tags = serde_json::to_string(&t.tags).unwrap_or_else(|_| "[]".into());
    let existed: bool = conn.query_row(
        "SELECT EXISTS(SELECT 1 FROM task WHERE id = ?1)",
        params![t.id],
        |r| r.get(0),
    )?;
    conn.execute(
        "INSERT INTO task (id,title,note,priority,plan_date,due_at,created_at,status,completed_at,archived_at,abandoned_at,tags,linked_prev_id,daily,last_done_date,plan_end_date,sort)
         VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12,?13,?14,?15,?16,?17)
         ON CONFLICT(id) DO UPDATE SET
           title=excluded.title, note=excluded.note, priority=excluded.priority,
           plan_date=excluded.plan_date, due_at=excluded.due_at, status=excluded.status,
           completed_at=excluded.completed_at, archived_at=excluded.archived_at,
           abandoned_at=excluded.abandoned_at, tags=excluded.tags, linked_prev_id=excluded.linked_prev_id,
           daily=excluded.daily, last_done_date=excluded.last_done_date, plan_end_date=excluded.plan_end_date,
           sort=excluded.sort",
        params![
            t.id, t.title, t.note, t.priority.to_i32(), t.plan_date, t.due_at, t.created_at,
            t.status.to_i32(), t.completed_at, t.archived_at, t.abandoned_at, tags, t.linked_prev_id,
            if t.daily { 1 } else { 0 }, t.last_done_date, t.plan_end_date, t.sort
        ],
    )?;
    if !existed {
        insert_log(conn, &t.id, LogAction::Create, now_millis(), None, Some(t.plan_date.clone()))?;
    }
    Ok(())
}

/// 打卡。每日必做任务不打成终态（否则明天就消失了），只记 last_done_date 并保持 ACTIVE。
pub fn complete_task(conn: &Connection, id: &str, at: i64) -> Result<()> {
    let task = match get_task(conn, id)? {
        Some(t) => t,
        None => return Ok(()),
    };
    let date = local_date_from_millis(at);

    if task.daily {
        // 只记完成日，不改 plan_date：今天是否算完成由 last_done_date 判定，
        // 而 plan_date 只由 roll_daily_forward 推进，测试与真实时序才一致。
        conn.execute(
            "UPDATE task SET last_done_date = ?1 WHERE id = ?2",
            params![date, id],
        )?;
        // v18 起：每日任务结算统一进入 daily_task_tally（逐任务统计，completed = expected - overdue），
        // 不再往 task 表写「已完成任务」快照行。当天是否完成看 checkin 与 last_done_date。
    } else {
        conn.execute(
            "UPDATE task SET status = ?1, completed_at = ?2 WHERE id = ?3",
            params![TaskStatus::Completed.to_i32(), at, id],
        )?;
    }

    let dup: bool = conn.query_row(
        "SELECT EXISTS(SELECT 1 FROM checkin WHERE task_id = ?1 AND date = ?2)",
        params![id, date],
        |r| r.get(0),
    )?;
    if !dup {
        conn.execute(
            "INSERT INTO checkin (id, task_id, date, at) VALUES (?1,?2,?3,?4)",
            params![uuid::Uuid::new_v4().to_string(), id, date, at],
        )?;
    }
    insert_log(conn, id, LogAction::Complete, at, None, Some(date))?;
    Ok(())
}

/// 误触撤销：把任务改回未完成，并删除该日 CheckIn。
pub fn uncomplete_task(conn: &Connection, id: &str, at: i64) -> Result<()> {
    let task = match get_task(conn, id)? {
        Some(t) => t,
        None => return Ok(()),
    };
    let date = local_date_from_millis(at);
    // 这是「每日任务已完成快照」行：撤回应作用到原始每日任务的当天记录。
    if task.daily && task.linked_prev_id.is_some() {
        let orig = task.linked_prev_id.clone().unwrap();
        let d = task.plan_date.clone();
        conn.execute("DELETE FROM task WHERE id = ?1", params![id])?;
        conn.execute(
            "DELETE FROM checkin WHERE task_id = ?1 AND date = ?2",
            params![orig, d],
        )?;
        conn.execute(
            "UPDATE task SET last_done_date = NULL WHERE id = ?1 AND last_done_date = ?2",
            params![orig, d],
        )?;
        insert_log(conn, &orig, LogAction::Restore, at, None, Some(d))?;
        return Ok(());
    }
    if task.daily {
        // 只有当"最近完成日"就是今天时才清空，避免抹掉更早的记录
        conn.execute(
            "UPDATE task SET last_done_date = NULL WHERE id = ?1 AND last_done_date = ?2",
            params![id, date],
        )?;
        // 同时清掉当天那条已完成快照，保持「已完成」与打卡记录一致
        conn.execute(
            "DELETE FROM task WHERE linked_prev_id = ?1 AND plan_date = ?2 AND status = ?3",
            params![id, date, TaskStatus::Completed.to_i32()],
        )?;
    } else {
        conn.execute(
            "UPDATE task SET status = ?1, completed_at = NULL WHERE id = ?2",
            params![TaskStatus::Active.to_i32(), id],
        )?;
    }
    conn.execute(
        "DELETE FROM checkin WHERE task_id = ?1 AND date = ?2",
        params![id, date],
    )?;
    insert_log(conn, id, LogAction::Restore, at, None, Some(date))?;
    Ok(())
}

pub fn postpone_task(conn: &Connection, id: &str, to_date: &str) -> Result<()> {
    let old: Option<String> = conn
        .query_row("SELECT plan_date FROM task WHERE id = ?1", params![id], |r| r.get(0))
        .optional()?;
    let old = match old {
        Some(o) => o,
        None => return Ok(()),
    };
    conn.execute(
        "UPDATE task SET plan_date = ?1 WHERE id = ?2",
        params![to_date, id],
    )?;
    insert_log(conn, id, LogAction::Postpone, now_millis(), Some(old), Some(to_date.to_string()))?;
    Ok(())
}

pub fn abandon_task(conn: &Connection, id: &str, at: i64) -> Result<()> {
    conn.execute(
        "UPDATE task SET status = ?1, abandoned_at = ?2 WHERE id = ?3",
        params![TaskStatus::Abandoned.to_i32(), at, id],
    )?;
    insert_log(conn, id, LogAction::Abandon, at, None, None)?;
    Ok(())
}

pub fn restore_task(conn: &Connection, id: &str) -> Result<()> {
    conn.execute(
        "UPDATE task SET status = ?1, abandoned_at = NULL WHERE id = ?2",
        params![TaskStatus::Active.to_i32(), id],
    )?;
    insert_log(conn, id, LogAction::Restore, now_millis(), None, None)?;
    Ok(())
}

pub fn archive_task(conn: &Connection, id: &str, at: i64) -> Result<()> {
    conn.execute(
        "UPDATE task SET status = ?1, archived_at = ?2 WHERE id = ?3",
        params![TaskStatus::Archived.to_i32(), at, id],
    )?;
    insert_log(conn, id, LogAction::Archive, at, None, None)?;
    Ok(())
}

pub fn unarchive_task(conn: &Connection, id: &str) -> Result<()> {
    conn.execute(
        "UPDATE task SET status = ?1, archived_at = NULL WHERE id = ?2",
        params![TaskStatus::Active.to_i32(), id],
    )?;
    insert_log(conn, id, LogAction::Unarchive, now_millis(), None, None)?;
    Ok(())
}

/// 硬删 + 级联删 checkin / task_log（01 §3/§8）；仅打卡页调用。
pub fn delete_task(conn: &Connection, id: &str) -> Result<()> {
    conn.execute("DELETE FROM checkin WHERE task_id = ?1", params![id])?;
    conn.execute("DELETE FROM task_log WHERE task_id = ?1", params![id])?;
    // 清掉这个任务的逐任务每日统计，避免删除后统计里残留一条孤儿
    conn.execute("DELETE FROM daily_task_tally WHERE task_id = ?1", params![id])?;
    conn.execute("DELETE FROM task WHERE id = ?1", params![id])?;
    Ok(())
}

/// 清空业务表（保留 schema 与设置）。用于「清空数据」，事务内执行。
pub fn clear_all(conn: &Connection) -> Result<()> {
    conn.execute_batch(
        "BEGIN;
         DELETE FROM checkin;
         DELETE FROM task_log;
         DELETE FROM task;
         DELETE FROM practice;
         DELETE FROM workout_log;
         DELETE FROM workout_rest;
         DELETE FROM top5_event;
         DELETE FROM omikuji_draw;
         DELETE FROM daily_task_tally;
         DELETE FROM daily_tally;
         DELETE FROM pomodoro_record;
         DELETE FROM pomodoro_state;
         DELETE FROM pomodoro_daily;
         DELETE FROM pomodoro_task_daily;
         DELETE FROM framework_state;
         DELETE FROM sop_item;
         DELETE FROM sop_log;
         DELETE FROM diary_entry;
         DELETE FROM hidden_checkin_item;
         DELETE FROM hidden_checkin_log;
         -- 注意：exercise / exercise_plan 是内置动作模板，清空数据时保留，不在此删除。
         INSERT OR IGNORE INTO pomodoro_state (id, state) VALUES (1, '{}');
         COMMIT;",
    )?;
    Ok(())
}

// ---- 主页框架面板（schema v17）：framework_state / sop_item / sop_log ----

/// 读取某个框架状态键（如 PEST·SWOT / 4P 的 JSON）；不存在返回 None。
pub fn framework_state_get(conn: &Connection, key: &str) -> Result<Option<String>> {
    conn.query_row(
        "SELECT value FROM framework_state WHERE key = ?1",
        params![key],
        |r| r.get::<_, String>(0),
    )
    .optional()
}

/// 整体写入某个框架状态键（JSON 文本）。
pub fn framework_state_set(conn: &Connection, key: &str, value: &str) -> Result<()> {
    conn.execute(
        "INSERT INTO framework_state (key, value) VALUES (?1, ?2)
         ON CONFLICT(key) DO UPDATE SET value = excluded.value",
        params![key, value],
    )?;
    Ok(())
}

/// 新表是否为空：用于 DataStore → SQLite 的一次性自动迁移判断。
pub fn framework_is_empty(conn: &Connection) -> Result<bool> {
    let n: i64 = conn.query_row(
        "SELECT (SELECT COUNT(*) FROM framework_state) + (SELECT COUNT(*) FROM sop_item)",
        [],
        |r| r.get(0),
    )?;
    Ok(n == 0)
}

pub fn list_sop_items(conn: &Connection) -> Result<Vec<SopItem>> {
    let mut stmt = conn.prepare(
        "SELECT id, title, steps_json, daily_mode, sort, created_at
         FROM sop_item ORDER BY sort, created_at, id",
    )?;
    let out = stmt
        .query_map([], |r| {
            Ok(SopItem {
                id: r.get(0)?,
                title: r.get(1)?,
                steps_json: r.get(2)?,
                daily_mode: r.get::<_, i64>(3)? != 0,
                sort: r.get(4)?,
                created_at: r.get(5)?,
            })
        })?
        .collect::<Result<Vec<SopItem>>>()?;
    Ok(out)
}

pub fn upsert_sop_item(conn: &Connection, item: &SopItem) -> Result<()> {
    conn.execute(
        "INSERT INTO sop_item (id, title, steps_json, daily_mode, sort, created_at)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6)
         ON CONFLICT(id) DO UPDATE SET
           title = excluded.title,
           steps_json = excluded.steps_json,
           daily_mode = excluded.daily_mode,
           sort = excluded.sort,
           created_at = excluded.created_at",
        params![
            item.id,
            item.title,
            item.steps_json,
            if item.daily_mode { 1 } else { 0 },
            item.sort,
            item.created_at
        ],
    )?;
    Ok(())
}

/// 删除 SOP 模板，同时清掉它的历史打卡记录（避免日历图残留孤儿统计）。
pub fn delete_sop_item(conn: &Connection, id: &str) -> Result<()> {
    conn.execute("DELETE FROM sop_log WHERE sop_id = ?1", params![id])?;
    conn.execute("DELETE FROM sop_item WHERE id = ?1", params![id])?;
    Ok(())
}

/// 保存某天某条 SOP 的勾选进度（同一天同一 SOP 覆盖）。
pub fn save_sop_log(conn: &Connection, log: &SopLog) -> Result<()> {
    conn.execute(
        "INSERT INTO sop_log (date, sop_id, done_steps_json, completed, at)
         VALUES (?1, ?2, ?3, ?4, ?5)
         ON CONFLICT(date, sop_id) DO UPDATE SET
           done_steps_json = excluded.done_steps_json,
           completed = excluded.completed,
           at = excluded.at",
        params![
            log.date,
            log.sop_id,
            log.done_steps_json,
            if log.completed { 1 } else { 0 },
            log.at
        ],
    )?;
    Ok(())
}

/// 读取 [from, to]（YYYY-MM-DD，含两端）区间内的 SOP 打卡记录，供日历图按月统计。
pub fn list_sop_logs(conn: &Connection, from: &str, to: &str) -> Result<Vec<SopLog>> {
    let mut stmt = conn.prepare(
        "SELECT date, sop_id, done_steps_json, completed, at
         FROM sop_log WHERE date BETWEEN ?1 AND ?2 ORDER BY date, sop_id",
    )?;
    let out = stmt
        .query_map(params![from, to], |r| {
            Ok(SopLog {
                date: r.get(0)?,
                sop_id: r.get(1)?,
                done_steps_json: r.get(2)?,
                completed: r.get::<_, i64>(3)? != 0,
                at: r.get(4)?,
            })
        })?
        .collect::<Result<Vec<SopLog>>>()?;
    Ok(out)
}

// ---- 番茄钟（schema v15，JSON 文本按条落 SQLite） ----

/// 保存番茄钟整体状态（不含 records；session/cycle/split 的小 JSON）。
pub fn pomodoro_save_state(conn: &Connection, state_json: &str) -> Result<()> {
    conn.execute(
        "INSERT INTO pomodoro_state (id, state) VALUES (1, ?1)
         ON CONFLICT(id) DO UPDATE SET state = excluded.state",
        params![state_json],
    )?;
    Ok(())
}

/// 读取番茄钟整体状态 JSON；没有则返回 "{}"。
pub fn pomodoro_load_state(conn: &Connection) -> Result<String> {
    let s: Option<String> = conn
        .query_row("SELECT state FROM pomodoro_state WHERE id = 1", [], |r| r.get(0))
        .ok();
    Ok(s.unwrap_or_else(|| "{}".to_string()))
}

/// 追加一条番茄记录（整条 JSON blob）。按 id 去重；超过 max 条按 started_at 淘汰最旧。
pub fn pomodoro_append_record(conn: &Connection, record_json: &str, max: i64) -> Result<()> {
    let v: serde_json::Value =
        serde_json::from_str(record_json).map_err(|_| rusqlite::Error::InvalidQuery)?;
    let id = v.get("id").and_then(|x| x.as_str()).unwrap_or_default().to_string();
    if id.is_empty() {
        return Ok(());
    }
    let started = v.get("startedAt").and_then(|x| x.as_i64()).unwrap_or(0);
    conn.execute(
        "INSERT OR IGNORE INTO pomodoro_record (id, started_at, record) VALUES (?1, ?2, ?3)",
        params![id, started, record_json],
    )?;
    // 只有真正新插入（未重复）才累加聚合，避免同一阶段重复结算导致统计翻倍
    let inserted = conn.changes() > 0;
    if inserted {
        pomodoro_update_agg(conn, &v)?;
    }
    conn.execute(
        "DELETE FROM pomodoro_record WHERE id NOT IN
           (SELECT id FROM pomodoro_record ORDER BY started_at DESC LIMIT ?1)",
        params![max.max(1)],
    )?;
    Ok(())
}

/// 只统计 FOCUS 记录：累加当天 & 每任务的聚合（供记录被裁剪后仍保留长期统计）。
fn pomodoro_update_agg(conn: &Connection, v: &serde_json::Value) -> Result<()> {
    if v.get("phase").and_then(|x| x.as_str()) != Some("FOCUS") {
        return Ok(());
    }
    let started = v.get("startedAt").and_then(|x| x.as_i64()).unwrap_or(0);
    // 按当地 04:00 逻辑日归属，与 Kotlin PomodoroStats.dateOf / PomodoroTimer.cycleEpochDay 一致。
    let date = logic_date_from_millis(started);
    let result = v.get("result").and_then(|x| x.as_str()).unwrap_or("");
    let effective = v.get("effectiveMs").and_then(|x| x.as_i64()).unwrap_or(0);
    let ints = v
        .get("interruptions")
        .and_then(|x| x.as_array())
        .map(|a| a.len() as i64)
        .unwrap_or(0);
    let completed = if result == "COMPLETED" { 1 } else { 0 };
    let ms = if result == "COMPLETED" { effective } else { 0 };
    conn.execute(
        "INSERT INTO pomodoro_daily (date, focus_count, focus_ms, attempts, interrupted, interruption_count)
         VALUES (?1, ?2, ?3, 1, ?4, ?5)
         ON CONFLICT(date) DO UPDATE SET
           focus_count = focus_count + ?2,
           focus_ms = focus_ms + ?3,
           attempts = attempts + 1,
           interrupted = interrupted + ?4,
           interruption_count = interruption_count + ?5",
        params![date, completed, ms, if ints > 0 { 1 } else { 0 }, ints],
    )?;
    if completed > 0 {
        let task_id = v.get("taskId").and_then(|x| x.as_str()).unwrap_or("__free__");
        let title = v.get("taskTitle").and_then(|x| x.as_str()).unwrap_or("");
        conn.execute(
            "INSERT INTO pomodoro_task_daily (date, task_id, task_title, focus_ms, focus_count)
             VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(date, task_id) DO UPDATE SET
               focus_ms = focus_ms + ?4,
               focus_count = focus_count + ?5,
               task_title = CASE WHEN excluded.task_title <> '' THEN excluded.task_title ELSE task_title END",
            params![date, task_id, title, ms, completed],
        )?;
    }
    Ok(())
}

/// 番茄钟区间聚合（按天表），裁剪 detailed 记录后长期统计仍完整。
pub fn pomodoro_agg_summary(conn: &Connection, from: &str, to: &str) -> Result<serde_json::Value> {
    let (focus_count, focus_ms, attempts, interrupted, interruption_count, days): (
        i64,
        i64,
        i64,
        i64,
        i64,
        i64,
    ) = conn.query_row(
        "SELECT COALESCE(SUM(focus_count),0), COALESCE(SUM(focus_ms),0),
                COALESCE(SUM(attempts),0), COALESCE(SUM(interrupted),0),
                COALESCE(SUM(interruption_count),0), COUNT(*)
         FROM pomodoro_daily WHERE date BETWEEN ?1 AND ?2",
        params![from, to],
        |r| {
            Ok((
                r.get(0)?,
                r.get(1)?,
                r.get(2)?,
                r.get(3)?,
                r.get(4)?,
                r.get(5)?,
            ))
        },
    )?;
    let mut tasks: Vec<serde_json::Value> = Vec::new();
    let mut stmt = conn.prepare(
        "SELECT task_title, task_id, COALESCE(SUM(focus_ms),0), COALESCE(SUM(focus_count),0)
         FROM pomodoro_task_daily WHERE date BETWEEN ?1 AND ?2
         GROUP BY task_id ORDER BY SUM(focus_ms) DESC, SUM(focus_count) DESC LIMIT 8",
    )?;
    let rows = stmt.query_map(params![from, to], |r| {
        let title: Option<String> = r.get(0)?;
        let id: String = r.get(1)?;
        let ms: i64 = r.get(2)?;
        let count: i64 = r.get(3)?;
        let label = if id == "__free__" || title.as_deref().unwrap_or("").is_empty() {
            "自由专注".to_string()
        } else {
            title.unwrap_or_default()
        };
        Ok(serde_json::json!({ "label": label, "focusMs": ms, "focusCount": count }))
    })?;
    for r in rows {
        tasks.push(r?);
    }
    Ok(serde_json::json!({
        "focusCount": focus_count,
        "focusMs": focus_ms,
        "attempts": attempts,
        "interrupted": interrupted,
        "interruptionCount": interruption_count,
        "days": days,
        "tasks": tasks,
    }))
}

/// 列出最近 limit 条番茄记录（新的在前），拼成 JSON 数组返回。
pub fn pomodoro_list_records(conn: &Connection, limit: i64) -> Result<String> {
    let mut stmt = conn.prepare(
        "SELECT record FROM pomodoro_record ORDER BY started_at DESC LIMIT ?1",
    )?;
    let rows = stmt.query_map(params![limit.max(1)], |r| r.get::<_, String>(0))?;
    let mut parts: Vec<String> = Vec::new();
    for r in rows {
        parts.push(r?);
    }
    Ok(format!("[{}]", parts.join(",")))
}

// ---- 日记（schema v19）：diary_entry ----

/// 全部日记：按日期倒序（同一天按更新时间倒序）。
pub fn list_diary_entries(conn: &Connection) -> Result<Vec<DiaryEntry>> {
    let mut stmt = conn.prepare(
        "SELECT id, date, title, content, created_at, updated_at
         FROM diary_entry ORDER BY date DESC, updated_at DESC, created_at DESC, id",
    )?;
    let out = stmt
        .query_map([], |r| {
            Ok(DiaryEntry {
                id: r.get(0)?,
                date: r.get(1)?,
                title: r.get(2)?,
                content: r.get(3)?,
                created_at: r.get(4)?,
                updated_at: r.get(5)?,
            })
        })?
        .collect::<Result<Vec<DiaryEntry>>>()?;
    Ok(out)
}

/// 按逻辑日查某天的日记。
pub fn list_diary_entries_on(conn: &Connection, date: &str) -> Result<Vec<DiaryEntry>> {
    let mut stmt = conn.prepare(
        "SELECT id, date, title, content, created_at, updated_at
         FROM diary_entry WHERE date = ?1 ORDER BY updated_at DESC, created_at DESC, id",
    )?;
    let out = stmt
        .query_map(params![date], |r| {
            Ok(DiaryEntry {
                id: r.get(0)?,
                date: r.get(1)?,
                title: r.get(2)?,
                content: r.get(3)?,
                created_at: r.get(4)?,
                updated_at: r.get(5)?,
            })
        })?
        .collect::<Result<Vec<DiaryEntry>>>()?;
    Ok(out)
}

/// 新增或更新一条日记（同 id 覆盖；保留原 created_at 由调用方传入）。
pub fn upsert_diary_entry(conn: &Connection, e: &DiaryEntry) -> Result<()> {
    conn.execute(
        "INSERT INTO diary_entry (id, date, title, content, created_at, updated_at)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6)
         ON CONFLICT(id) DO UPDATE SET
           date = excluded.date,
           title = excluded.title,
           content = excluded.content,
           updated_at = excluded.updated_at",
        params![e.id, e.date, e.title, e.content, e.created_at, e.updated_at],
    )?;
    Ok(())
}

pub fn delete_diary_entry(conn: &Connection, id: &str) -> Result<()> {
    conn.execute("DELETE FROM diary_entry WHERE id = ?1", params![id])?;
    Ok(())
}

// ---- 隐藏打卡（schema v19）：hidden_checkin_item / hidden_checkin_log ----

pub fn list_hidden_checkin_items(conn: &Connection) -> Result<Vec<HiddenCheckinItem>> {
    let mut stmt = conn.prepare(
        "SELECT id, title, note, sort, created_at, archived
         FROM hidden_checkin_item ORDER BY archived, sort, created_at, id",
    )?;
    let out = stmt
        .query_map([], |r| {
            Ok(HiddenCheckinItem {
                id: r.get(0)?,
                title: r.get(1)?,
                note: r.get(2)?,
                sort: r.get(3)?,
                created_at: r.get(4)?,
                archived: r.get::<_, i64>(5)? != 0,
            })
        })?
        .collect::<Result<Vec<HiddenCheckinItem>>>()?;
    Ok(out)
}

pub fn upsert_hidden_checkin_item(conn: &Connection, item: &HiddenCheckinItem) -> Result<()> {
    conn.execute(
        "INSERT INTO hidden_checkin_item (id, title, note, sort, created_at, archived)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6)
         ON CONFLICT(id) DO UPDATE SET
           title = excluded.title,
           note = excluded.note,
           sort = excluded.sort,
           archived = excluded.archived",
        params![
            item.id,
            item.title,
            item.note,
            item.sort,
            item.created_at,
            if item.archived { 1 } else { 0 }
        ],
    )?;
    Ok(())
}

/// 删除隐藏打卡项目，同时清掉它的全部打卡记录（避免孤儿）。
pub fn delete_hidden_checkin_item(conn: &Connection, id: &str) -> Result<()> {
    conn.execute("DELETE FROM hidden_checkin_log WHERE item_id = ?1", params![id])?;
    conn.execute("DELETE FROM hidden_checkin_item WHERE id = ?1", params![id])?;
    Ok(())
}

/// 列出隐藏打卡记录；item_id 为空表示所有项目。时间范围按逻辑日 date（含两端）。
pub fn list_hidden_checkin_logs(
    conn: &Connection,
    item_id: &str,
    from: &str,
    to: &str,
) -> Result<Vec<HiddenCheckinLog>> {
    let map_row = |r: &rusqlite::Row<'_>| -> Result<HiddenCheckinLog> {
        Ok(HiddenCheckinLog {
            id: r.get(0)?,
            item_id: r.get(1)?,
            date: r.get(2)?,
            timestamp: r.get(3)?,
            note: r.get(4)?,
        })
    };
    if item_id.is_empty() {
        let mut stmt = conn.prepare(
            "SELECT id, item_id, date, timestamp, note FROM hidden_checkin_log
             WHERE date BETWEEN ?1 AND ?2 ORDER BY timestamp DESC, date DESC, id",
        )?;
        let out = stmt
            .query_map(params![from, to], map_row)?
            .collect::<Result<Vec<HiddenCheckinLog>>>()?;
        Ok(out)
    } else {
        let mut stmt = conn.prepare(
            "SELECT id, item_id, date, timestamp, note FROM hidden_checkin_log
             WHERE item_id = ?1 AND date BETWEEN ?2 AND ?3 ORDER BY timestamp DESC, date DESC, id",
        )?;
        let out = stmt
            .query_map(params![item_id, from, to], map_row)?
            .collect::<Result<Vec<HiddenCheckinLog>>>()?;
        Ok(out)
    }
}

/// 新增 / 覆盖一条隐藏打卡记录（打卡与补打卡共用；补打卡由调用方指定 date / timestamp）。
pub fn save_hidden_checkin_log(conn: &Connection, log: &HiddenCheckinLog) -> Result<()> {
    conn.execute(
        "INSERT INTO hidden_checkin_log (id, item_id, date, timestamp, note)
         VALUES (?1, ?2, ?3, ?4, ?5)
         ON CONFLICT(id) DO UPDATE SET
           item_id = excluded.item_id,
           date = excluded.date,
           timestamp = excluded.timestamp,
           note = excluded.note",
        params![log.id, log.item_id, log.date, log.timestamp, log.note],
    )?;
    Ok(())
}

pub fn delete_hidden_checkin_log(conn: &Connection, id: &str) -> Result<()> {
    conn.execute("DELETE FROM hidden_checkin_log WHERE id = ?1", params![id])?;
    Ok(())
}

/// 某项目最后一次打卡记录（按实际 / 补签时间戳倒序，同时间按日期倒序）。
pub fn last_hidden_checkin_log(conn: &Connection, item_id: &str) -> Result<Option<HiddenCheckinLog>> {
    conn.query_row(
        "SELECT id, item_id, date, timestamp, note FROM hidden_checkin_log
         WHERE item_id = ?1 ORDER BY timestamp DESC, date DESC, id DESC LIMIT 1",
        params![item_id],
        |r| {
            Ok(HiddenCheckinLog {
                id: r.get(0)?,
                item_id: r.get(1)?,
                date: r.get(2)?,
                timestamp: r.get(3)?,
                note: r.get(4)?,
            })
        },
    )
    .optional()
}

/// 某年每天的隐藏打卡次数汇总（独立热力图 + 主热力图标记共用；level 与主热力图分档一致）。
pub fn hidden_checkin_days(conn: &Connection, year: i32) -> Result<Vec<DayActivity>> {
    let mut stmt = conn.prepare(
        "SELECT date, COUNT(*) FROM hidden_checkin_log WHERE date LIKE ?1 GROUP BY date ORDER BY date",
    )?;
    let like = format!("{}-%", year);
    let rows = stmt.query_map(params![like], |r| {
        Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?))
    })?;
    let mut out = Vec::new();
    for row in rows {
        let (date, count) = row?;
        out.push(DayActivity {
            date,
            count,
            level: level_for_count(count),
        });
    }
    Ok(out)
}
