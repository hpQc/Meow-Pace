//! 统计聚合与热力图分档（01 §5、05 §2）。活跃 = 当日 ≥1 条 CheckIn。

use crate::db::local_date_from_millis;
use crate::model::{level_for_count, DayActivity, RangeBlock, RangeStats, StatsOverview};
use chrono::{Duration, NaiveDate};
use rusqlite::{params, Connection, Result};
use std::collections::HashSet;

pub fn stats_overview(conn: &Connection, now_millis: i64) -> Result<StatsOverview> {
    let today = local_date_from_millis(now_millis);
    let month_prefix = format!("{}%", &today[0..7]);

    let today_completed: i64 = conn.query_row(
        "SELECT COUNT(*) FROM checkin WHERE date = ?1",
        params![today],
        |r| r.get(0),
    )?;
    let month_active_days: i64 = conn.query_row(
        "SELECT COUNT(DISTINCT date) FROM checkin WHERE date LIKE ?1",
        params![month_prefix],
        |r| r.get(0),
    )?;
    let total_tasks: i64 = conn.query_row("SELECT COUNT(*) FROM task", [], |r| r.get(0))?;
    // 「已完成总数」：v18 起每日任务打卡不再落「已完成」快照 task 行（只进 daily_task_tally），
    // 所以统一按 completed_at 计数即可，不再额外把 last_done_date 计入。
    let completed_tasks: i64 = conn.query_row(
        "SELECT COUNT(*) FROM task WHERE completed_at IS NOT NULL",
        [],
        |r| r.get(0),
    )?;
    let active_tasks: i64 =
        conn.query_row("SELECT COUNT(*) FROM task WHERE status = 0", [], |r| r.get(0))?;
    // 今日待办口径：
    //   - 单日任务：plan_date = 今天；
    //   - 长期任务（plan_end_date 非空）：只在**结束日**计入今天要完成的数量，中间几天不算；
    //   - 每日任务：今天已打卡的排除，避免和已完成重复计数。
    // 注意 COALESCE：last_done_date 为 NULL 时 `NULL = ?` 是 NULL，NOT(...) 也会变 NULL 而漏行。
    let planned_today: i64 = conn.query_row(
        "SELECT COUNT(*) FROM task
         WHERE status = 0
           AND (
                 (plan_end_date IS NULL AND plan_date = ?1)
              OR (plan_end_date IS NOT NULL AND plan_end_date = ?1)
               )
           AND NOT (daily = 1 AND COALESCE(last_done_date, '') = ?1)",
        params![today],
        |r| r.get(0),
    )?;
    let streak = compute_streak(conn, &today)?;

    // 完成率按"今天"算：今日已完成 / (今日已完成 + 今日待办)。
    // 用 checkin 统计完成数，天然包含每日任务（它们每天都会写一条 checkin）。
    let today_done = today_completed;
    let today_planned = today_done + planned_today;
    let completion_rate = if today_planned > 0 {
        today_done as f64 / today_planned as f64
    } else {
        0.0
    };

    Ok(StatsOverview {
        today_completed,
        month_active_days,
        streak,
        total_tasks,
        completed_tasks,
        active_tasks,
        planned_today,
        completion_rate,
    })
}

fn compute_streak(conn: &Connection, today: &str) -> Result<i64> {
    let mut stmt = conn.prepare("SELECT DISTINCT date FROM checkin")?;
    let dates: HashSet<String> = stmt
        .query_map([], |r| r.get::<_, String>(0))?
        .collect::<Result<HashSet<String>>>()?;
    if dates.is_empty() {
        return Ok(0);
    }
    let today_nd = NaiveDate::parse_from_str(today, "%Y-%m-%d").unwrap_or_else(|_| {
        NaiveDate::parse_from_str(&crate::db::logic_date_from_millis(crate::db::now_millis()), "%Y-%m-%d")
            .unwrap_or_else(|_| chrono::Local::now().date_naive())
    });
    // 今天活跃从今天算，否则从昨天算——避免"今天还没打卡"就断 streak。
    let mut cur = if dates.contains(today) {
        today_nd
    } else {
        today_nd - Duration::days(1)
    };
    let mut streak = 0i64;
    while dates.contains(&cur.format("%Y-%m-%d").to_string()) {
        streak += 1;
        cur -= Duration::days(1);
    }
    Ok(streak)
}

/// 任意区间汇总：一次查三类记录，按天聚合后算天数/连续/最好一天。
pub fn range_stats(conn: &Connection, from: &str, to: &str) -> Result<RangeStats> {
    let checkin = block_for(
        conn,
        "SELECT date, COUNT(*) FROM checkin WHERE date BETWEEN ?1 AND ?2 GROUP BY date",
        from,
        to,
        false,
    )?;
    let practice = block_for(
        conn,
        "SELECT date, SUM(seconds) FROM practice WHERE date BETWEEN ?1 AND ?2 GROUP BY date",
        from,
        to,
        true,
    )?;
    let workout = workout_block(conn, from, to)?;
    let practice_sessions: i64 = conn.query_row(
        "SELECT COALESCE(SUM(sessions),0) FROM practice WHERE date BETWEEN ?1 AND ?2",
        params![from, to],
        |r| r.get(0),
    )?;
    let workout_reps: i64 = conn.query_row(
        "SELECT COALESCE(SUM(reps),0) FROM workout_log WHERE date BETWEEN ?1 AND ?2",
        params![from, to],
        |r| r.get(0),
    )?;
    let tasks_completed: i64 = conn.query_row(
        "SELECT COUNT(*) FROM task WHERE completed_at IS NOT NULL
           AND date((completed_at / 1000) - 14400, 'unixepoch', 'localtime') BETWEEN ?1 AND ?2",
        params![from, to],
        |r| r.get(0),
    )?;

    let mut practice = practice;
    practice.count = practice_sessions;
    let mut workout = workout;
    workout.total = workout_reps;

    Ok(RangeStats {
        from: from.to_string(),
        to: to.to_string(),
        checkin,
        practice,
        workout,
        tasks_completed,
    })
}

/// 按天聚合后算指标。`sum` 模式表示第二列是要累加的量（练习秒数），否则是条数。
fn block_for(
    conn: &Connection,
    sql: &str,
    from: &str,
    to: &str,
    sum: bool,
) -> Result<RangeBlock> {
    let mut stmt = conn.prepare(sql)?;
    let rows = stmt.query_map(params![from, to], |r| {
        Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?))
    })?;
    let mut per_day: Vec<(String, i64)> = Vec::new();
    for row in rows {
        per_day.push(row?);
    }
    if per_day.is_empty() {
        return Ok(RangeBlock::default());
    }
    per_day.sort_by(|a, b| a.0.cmp(&b.0));

    let days = per_day.len() as i64;
    let total: i64 = per_day.iter().map(|(_, v)| *v).sum();
    let count = if sum { days } else { total };
    let best_day = per_day.iter().map(|(_, v)| *v).max().unwrap_or(0);

    // 最长连续天数：相邻日期差 1 天就续上
    let mut longest = 1i64;
    let mut cur = 1i64;
    for w in per_day.windows(2) {
        let a = NaiveDate::parse_from_str(&w[0].0, "%Y-%m-%d").ok();
        let b = NaiveDate::parse_from_str(&w[1].0, "%Y-%m-%d").ok();
        let contiguous = match (a, b) {
            (Some(a), Some(b)) => b - a == Duration::days(1),
            _ => false,
        };
        if contiguous {
            cur += 1;
            longest = longest.max(cur);
        } else {
            cur = 1;
        }
    }

    Ok(RangeBlock {
        days,
        count,
        total,
        avg_per_day: if days > 0 { total as f64 / days as f64 } else { 0.0 },
        longest_streak: longest,
        best_day,
    })
}

/// 运动块：组数/次数只算真实打卡，但"训练天数"把休息日也算进来。
fn workout_block(conn: &Connection, from: &str, to: &str) -> Result<RangeBlock> {
    let mut stmt = conn.prepare(
        "SELECT date, COUNT(*) FROM workout_log WHERE date BETWEEN ?1 AND ?2 GROUP BY date",
    )?;
    let rows = stmt.query_map(params![from, to], |r| {
        Ok((r.get::<_, String>(0)?, r.get::<_, i64>(1)?))
    })?;
    let mut per_day: Vec<(String, i64)> = Vec::new();
    for row in rows {
        per_day.push(row?);
    }
    per_day.sort_by(|a, b| a.0.cmp(&b.0));

    // 休息日：只算一天活跃，不加组数
    let mut rest_stmt = conn.prepare(
        "SELECT DISTINCT date FROM workout_rest WHERE date BETWEEN ?1 AND ?2",
    )?;
    let rest_days: Vec<String> = rest_stmt
        .query_map(params![from, to], |r| r.get::<_, String>(0))?
        .collect::<Result<Vec<String>>>()?;

    let sets: i64 = per_day.iter().map(|(_, v)| *v).sum();
    let reps: i64 = conn.query_row(
        "SELECT COALESCE(SUM(reps),0) FROM workout_log WHERE date BETWEEN ?1 AND ?2",
        params![from, to],
        |r| r.get(0),
    )?;

    // 所有"训练日"（打卡日 ∪ 休息日），用于天数与连续
    let mut days: Vec<String> = per_day.iter().map(|(d, _)| d.clone()).collect();
    days.extend(rest_days);
    days.sort();
    days.dedup();
    let day_count = days.len() as i64;

    let mut longest = if day_count > 0 { 1 } else { 0 };
    let mut cur = 1i64;
    for w in days.windows(2) {
        let a = NaiveDate::parse_from_str(&w[0], "%Y-%m-%d").ok();
        let b = NaiveDate::parse_from_str(&w[1], "%Y-%m-%d").ok();
        let contiguous = match (a, b) {
            (Some(a), Some(b)) => b - a == Duration::days(1),
            _ => false,
        };
        if contiguous {
            cur += 1;
            longest = longest.max(cur);
        } else {
            cur = 1;
        }
    }

    let best_day = per_day.iter().map(|(_, v)| *v).max().unwrap_or(0);
    Ok(RangeBlock {
        days: day_count,
        count: sets,
        total: reps,
        avg_per_day: if day_count > 0 { sets as f64 / day_count as f64 } else { 0.0 },
        longest_streak: longest,
        best_day,
    })
}

pub fn heatmap_buckets(conn: &Connection, year: i32) -> Result<Vec<DayActivity>> {
    let mut stmt = conn.prepare(
        "SELECT date, COUNT(*) FROM checkin WHERE date LIKE ?1 GROUP BY date ORDER BY date",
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

/// 单项聚焦明细：返回某年每天 (date, count) 列表，供统计详情页逐日朗读。
pub fn daily_counts(conn: &Connection, year: i32) -> Result<Vec<DayActivity>> {
    heatmap_buckets(conn, year)
}
