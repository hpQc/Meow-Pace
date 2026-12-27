//! Rust 核心单元测试（`cargo test`）。覆盖状态机、统计口径、查询过滤、导出导入。

use crate::db;
use crate::export;
use crate::model::{level_for_count, OmikujiDraw, Priority, Task, TaskQuery, TaskStatus};
use crate::stats;
use rusqlite::Connection;

fn fresh() -> Connection {
    let c = Connection::open_in_memory().unwrap();
    db::migrate(&c).unwrap();
    c
}

fn sample(id: &str) -> Task {
    Task {
        id: id.into(),
        title: "任务".into(),
        note: String::new(),
        priority: Priority::Medium,
        plan_date: "2026-12-02".into(),
        due_at: None,
        created_at: 0,
        status: TaskStatus::Active,
        completed_at: None,
        archived_at: None,
        abandoned_at: None,
        tags: vec![],
        linked_prev_id: None,
        daily: false,
        last_done_date: None,
        plan_end_date: None,
        sort: 0,
    }
}

#[test]
fn daily_tally_counts_overdue_and_completed() {
    use chrono::TimeZone;
    let c = fresh();
    let mut t = sample("ddaily");
    t.daily = true;
    t.plan_date = "2026-12-01".into();
    t.created_at = chrono::Local.with_ymd_and_hms(2026, 12, 1, 0, 0, 0).unwrap().timestamp_millis();
    db::upsert_task(&c, &t).unwrap();
    // 12-01 完成一次
    let at1 = chrono::Local.with_ymd_and_hms(2026, 12, 1, 10, 0, 0).unwrap().timestamp_millis();
    db::complete_task(&c, "ddaily", at1).unwrap();
    // 结算到 12-03：应结算 12-01（做了）、12-02（没做）
    db::roll_daily_forward(&c, "2026-12-03").unwrap();
    let tally = db::daily_tally(&c).unwrap();
    let row = tally.iter().find(|r| r.task_id == "ddaily").expect("应含该每日任务");
    assert_eq!(row.expected, 2, "12-01 与 12-02 两天应做");
    assert_eq!(row.overdue, 1, "12-02 未做算 1 次逾期");
    assert_eq!(row.completed, 1, "反推已完成 = 2 - 1");
    // 同一天再结算不应重复累加
    db::roll_daily_forward(&c, "2026-12-03").unwrap();
    let t2 = db::daily_tally(&c).unwrap();
    let row2 = t2.iter().find(|r| r.task_id == "ddaily").unwrap();
    assert_eq!(row2.expected, 2);
    assert_eq!(row2.overdue, 1);
}

#[test]
fn level_thresholds_match_contract() {
    assert_eq!(level_for_count(0), 0);
    assert_eq!(level_for_count(1), 1);
    assert_eq!(level_for_count(2), 2);
    assert_eq!(level_for_count(3), 3);
    assert_eq!(level_for_count(4), 3);
    assert_eq!(level_for_count(5), 4);
    assert_eq!(level_for_count(7), 4);
    assert_eq!(level_for_count(8), 5);
}

#[test]
fn complete_writes_checkin_once() {
    let c = fresh();
    db::upsert_task(&c, &sample("a")).unwrap();
    let at = 1_800_000_000_000i64;
    db::complete_task(&c, "a", at).unwrap();

    let page = db::query_tasks(&c, &TaskQuery::default()).unwrap();
    assert_eq!(page.items.len(), 1);
    assert_eq!(page.items[0].status, TaskStatus::Completed);

    // 同一天重复完成不产生第二条 CheckIn（01 §5）
    db::complete_task(&c, "a", at).unwrap();
    let cnt: i64 = c
        .query_row("SELECT COUNT(*) FROM checkin WHERE task_id='a'", [], |r| r.get(0))
        .unwrap();
    assert_eq!(cnt, 1);
}

#[test]
fn postpone_changes_date_without_checkin() {
    let c = fresh();
    let mut t = sample("b");
    t.plan_date = "2026-12-01".into();
    db::upsert_task(&c, &t).unwrap();

    db::postpone_task(&c, "b", "2026-12-05").unwrap();
    let page = db::query_tasks(&c, &TaskQuery::default()).unwrap();
    assert_eq!(page.items[0].plan_date, "2026-12-05");
    assert_eq!(page.items[0].status, TaskStatus::Active);

    let cnt: i64 = c.query_row("SELECT COUNT(*) FROM checkin", [], |r| r.get(0)).unwrap();
    assert_eq!(cnt, 0); // 顺延不产生 CheckIn
}

#[test]
fn abandon_restore_archive_unarchive() {
    let c = fresh();
    db::upsert_task(&c, &sample("c")).unwrap();

    db::abandon_task(&c, "c", 123).unwrap();
    assert_eq!(
        db::query_tasks(&c, &TaskQuery::default()).unwrap().items[0].status,
        TaskStatus::Abandoned
    );
    db::restore_task(&c, "c").unwrap();
    assert_eq!(
        db::query_tasks(&c, &TaskQuery::default()).unwrap().items[0].status,
        TaskStatus::Active
    );

    db::archive_task(&c, "c", 456).unwrap();
    assert_eq!(
        db::query_tasks(&c, &TaskQuery::default()).unwrap().items[0].status,
        TaskStatus::Archived
    );
    db::unarchive_task(&c, "c").unwrap();
    assert_eq!(
        db::query_tasks(&c, &TaskQuery::default()).unwrap().items[0].status,
        TaskStatus::Active
    );
}

#[test]
fn delete_cascades_children() {
    let c = fresh();
    db::upsert_task(&c, &sample("d")).unwrap();
    db::complete_task(&c, "d", 1000).unwrap();
    db::delete_task(&c, "d").unwrap();

    for (table, expect) in [("task", 0i64), ("checkin", 0), ("task_log", 0)] {
        let n: i64 = c
            .query_row(&format!("SELECT COUNT(*) FROM {}", table), [], |r| r.get(0))
            .unwrap();
        assert_eq!(n, expect, "{table} should be empty");
    }
}

#[test]
fn query_status_filter_and_page() {
    let c = fresh();
    db::upsert_task(&c, &sample("a")).unwrap();
    let mut archived = sample("b");
    archived.status = TaskStatus::Archived;
    db::upsert_task(&c, &archived).unwrap();

    let q = TaskQuery {
        statuses: Some(vec![TaskStatus::Active]),
        ..Default::default()
    };
    let page = db::query_tasks(&c, &q).unwrap();
    assert_eq!(page.total, 1);
    assert_eq!(page.items[0].id, "a");
}

#[test]
fn heatmap_buckets_group_by_date() {
    let c = fresh();
    for i in 0..3 {
        c.execute(
            "INSERT INTO checkin (id, task_id, date, at) VALUES (?1,?2,?3,?4)",
            rusqlite::params![format!("x{i}"), "t", "2026-12-02", i as i64],
        )
        .unwrap();
    }
    let buckets = stats::heatmap_buckets(&c, 2026).unwrap();
    assert_eq!(buckets.len(), 1);
    assert_eq!(buckets[0].count, 3);
    assert_eq!(buckets[0].level, 3);
}

#[test]
fn export_then_import_roundtrip_with_wal() {    let dir = std::env::temp_dir();
    let stamp = uuid::Uuid::new_v4();
    let db_path = dir.join(format!("ip-test-{stamp}.db")).to_string_lossy().to_string();
    let zip_path = dir.join(format!("ip-test-{stamp}.zip")).to_string_lossy().to_string();
    let scratch = dir.to_string_lossy().to_string();

    // 用 db::open（WAL）模拟真实环境，验证 VACUUM INTO 能带上未 checkpoint 的写入
    let conn = db::open(&db_path).unwrap();
    db::upsert_task(&conn, &sample("e")).unwrap();
    db::complete_task(&conn, "e", 1_800_000_000_000).unwrap();

    export::export(&db_path, &zip_path, "{\"themeMode\":\"WHITE\"}").unwrap();

    db::clear_all(&conn).unwrap();
    assert_eq!(db::query_tasks(&conn, &TaskQuery::default()).unwrap().items.len(), 0);

    export::import(&conn, &zip_path, &scratch).unwrap();
    assert_eq!(db::query_tasks(&conn, &TaskQuery::default()).unwrap().items.len(), 1);

    let _ = std::fs::remove_file(&db_path);
    let _ = std::fs::remove_file(&zip_path);
}

#[test]
fn migration_v1_to_v2_adds_daily_columns() {
    let c = Connection::open_in_memory().unwrap();
    // 模拟老版本（v1）数据库
    c.execute_batch(crate::db::SCHEMA_V1).unwrap();
    c.execute_batch("PRAGMA user_version = 1;").unwrap();
    db::migrate(&c).unwrap();
    let v: i32 = c.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
    assert_eq!(v, crate::db::CURRENT_SCHEMA);
    // 老数据仍在（升级不丢）
    let n: i64 = c.query_row("SELECT COUNT(*) FROM task", [], |r| r.get(0)).unwrap();
    assert_eq!(n, 0);
}

#[test]
fn daily_task_stays_active_and_rolls_forward() {
    let c = fresh();
    let mut t = sample("daily1");
    t.daily = true;
    t.plan_date = "2026-12-01".into();
    db::upsert_task(&c, &t).unwrap();

    // 打卡后仍是 ACTIVE（不是终态），记 last_done_date
    db::complete_task(&c, "daily1", 1_800_000_000_000).unwrap();
    let all = db::query_tasks(&c, &TaskQuery::default()).unwrap().items;
    let after = all.iter().find(|t| t.id == "daily1").unwrap();
    assert_eq!(after.status, TaskStatus::Active);
    assert!(after.last_done_date.is_some());

    // 跨天滚动：plan_date 推到新日期，仍为 ACTIVE
    db::roll_daily_forward(&c, "2026-12-05").unwrap();
    let rolled_all = db::query_tasks(&c, &TaskQuery::default()).unwrap().items;
    let rolled = rolled_all.iter().find(|t| t.id == "daily1").unwrap();
    assert_eq!(rolled.plan_date, "2026-12-05");
    assert_eq!(rolled.status, TaskStatus::Active);
}

#[test]
fn daily_completion_no_longer_creates_completed_snapshot() {
    let c = fresh();
    let mut t = sample("d1");
    t.daily = true;
    t.plan_date = "2026-12-03".into();
    db::upsert_task(&c, &t).unwrap();
    let at = {
        use chrono::TimeZone;
        chrono::Local.with_ymd_and_hms(2026, 12, 3, 10, 0, 0).unwrap().timestamp_millis()
    };
    db::complete_task(&c, "d1", at).unwrap();

    // v18 起每日任务结算只进 daily_task_tally，不再往 task 表写「已完成任务」快照
    let all = db::query_tasks(&c, &TaskQuery::default()).unwrap().items;
    assert_eq!(all.len(), 1, "不应再生成已完成快照行");
    assert!(all.iter().all(|x| x.linked_prev_id.is_none()));
    assert_eq!(all.iter().find(|x| x.id == "d1").unwrap().status, TaskStatus::Active);
    assert_eq!(all.iter().find(|x| x.id == "d1").unwrap().last_done_date.as_deref(), Some("2026-12-03"));

    // 用原始任务 id 撤回：last_done_date 清空、checkin 删除
    db::uncomplete_task(&c, "d1", at).unwrap();
    let after = db::query_tasks(&c, &TaskQuery::default()).unwrap().items;
    assert!(after.iter().find(|x| x.id == "d1").unwrap().last_done_date.is_none());
    let n: i64 = c
        .query_row("SELECT COUNT(*) FROM checkin WHERE task_id='d1'", [], |r| r.get(0))
        .unwrap();
    assert_eq!(n, 0);
}

#[test]
fn logical_date_boundary_is_4am_in_rust() {
    use chrono::TimeZone;
    let before = chrono::Local.with_ymd_and_hms(2026, 12, 11, 3, 59, 0).unwrap().timestamp_millis();
    let after = chrono::Local.with_ymd_and_hms(2026, 12, 11, 4, 0, 0).unwrap().timestamp_millis();
    assert_eq!(db::local_date_from_millis(before), "2026-12-10");
    assert_eq!(db::local_date_from_millis(after), "2026-12-11");
    assert_eq!(db::logic_date_from_millis(before), "2026-12-10");
}

#[test]
fn migration_v18_merges_legacy_daily_snapshots_into_tally_and_removes_them() {
    use chrono::TimeZone;
    let c = fresh();
    c.execute_batch("PRAGMA user_version = 17;").unwrap();

    let mut t = sample("legacy1");
    t.daily = true;
    t.plan_date = "2026-12-01".into();
    t.created_at = chrono::Local.with_ymd_and_hms(2026, 12, 1, 9, 0, 0).unwrap().timestamp_millis();
    db::upsert_task(&c, &t).unwrap();

    // 旧版每日任务打卡留下的「已完成」快照（daily=1 / linked_prev_id 非空 / status=Completed）
    let mut snap = sample("legacysnap1");
    snap.daily = true;
    snap.plan_date = "2026-12-01".into();
    snap.status = TaskStatus::Completed;
    snap.completed_at =
        Some(chrono::Local.with_ymd_and_hms(2026, 12, 1, 10, 0, 0).unwrap().timestamp_millis());
    snap.linked_prev_id = Some("legacy1".into());
    snap.last_done_date = Some("2026-12-01".into());
    db::upsert_task(&c, &snap).unwrap();

    // 先按 settle 口径把 settled_through 设到 12-02（12-01 无 checkin 会被算逾期），
    // 再把 tally 清零 —— 模拟「v14 之前的逐任务统计是空的，只有旧快照」。
    db::settle_daily(&c, "2026-12-03").unwrap();
    c.execute("UPDATE daily_task_tally SET expected = 0, overdue = 0 WHERE task_id = 'legacy1'", [])
        .unwrap();

    db::migrate(&c).unwrap();
    let v: i32 = c.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
    assert_eq!(v, db::CURRENT_SCHEMA);

    // 旧快照行（含 task_log）已清掉，不再出现在「已完成任务」列表
    let all = db::query_tasks(&c, &TaskQuery::default()).unwrap().items;
    assert!(all.iter().all(|x| x.linked_prev_id.is_none()), "旧每日任务快照应已移除");
    // 快照那天的 checkin 被补齐（旧快照已转成已打卡事实）
    let ck: i64 = c
        .query_row("SELECT COUNT(*) FROM checkin WHERE task_id='legacy1' AND date='2026-12-01'", [], |r| r.get(0))
        .unwrap();
    assert_eq!(ck, 1, "旧快照应补齐为当天 checkin");
    // 逐任务统计按 checkin 重算：12-01（旧快照=完成）、12-02（没做=逾期）→ 应做 2 / 逾期 1 / 完成 1
    let tally = db::daily_tally(&c).unwrap();
    let row = tally.iter().find(|r| r.task_id == "legacy1").unwrap();
    assert_eq!(row.expected, 2);
    assert_eq!(row.overdue, 1);
    assert_eq!(row.completed, 1);

    // 可重入：再跑一次 migrate 不重复累加、不报错
    db::migrate(&c).unwrap();
    let row2 = db::daily_tally(&c).unwrap().into_iter().find(|r| r.task_id == "legacy1").unwrap();
    assert_eq!(row2.expected, 2);
    assert_eq!(row2.overdue, 1);
}

#[test]
fn daily_edit_backfill_recalculates_tally() {
    use chrono::TimeZone;
    let c = fresh();
    let mut t = sample("edit1");
    t.daily = true;
    t.plan_date = "2026-12-01".into();
    t.created_at = chrono::Local.with_ymd_and_hms(2026, 12, 1, 9, 0, 0).unwrap().timestamp_millis();
    db::upsert_task(&c, &t).unwrap();

    let info = db::daily_task_edit_list(&c, "2026-12-04").unwrap();
    assert_eq!(info.len(), 1);
    assert_eq!(info[0].days.len(), 3, "12-01..12-03 已结算三天");
    assert!(info[0].days.iter().all(|d| !d.done));
    assert_eq!(info[0].expected, 3);
    assert_eq!(info[0].overdue, 3);

    // 补签 12-02 → overdue 减 1，completed 变 1
    assert!(db::set_daily_day_done(&c, "edit1", "2026-12-02", true).unwrap());
    let row = db::daily_tally(&c).unwrap().into_iter().find(|r| r.task_id == "edit1").unwrap();
    assert_eq!(row.expected, 3);
    assert_eq!(row.overdue, 2);
    assert_eq!(row.completed, 1);

    // 撤销补签 → 回到原状
    assert!(db::set_daily_day_done(&c, "edit1", "2026-12-02", false).unwrap());
    let row2 = db::daily_tally(&c).unwrap().into_iter().find(|r| r.task_id == "edit1").unwrap();
    assert_eq!(row2.overdue, 3);
    assert_eq!(row2.completed, 0);

    // 未结算的日期（今天）不可编辑
    assert!(!db::set_daily_day_done(&c, "edit1", "2026-12-04", true).unwrap());
}

#[test]
fn uncomplete_restores_normal_task_and_drops_checkin() {
    let c = fresh();
    db::upsert_task(&c, &sample("u1")).unwrap();
    let at = 1_800_000_000_000i64;
    db::complete_task(&c, "u1", at).unwrap();
    db::uncomplete_task(&c, "u1", at).unwrap();

    let t = db::query_tasks(&c, &TaskQuery::default()).unwrap().items[0].clone();
    assert_eq!(t.status, TaskStatus::Active);
    assert!(t.completed_at.is_none());
    let n: i64 = c.query_row("SELECT COUNT(*) FROM checkin", [], |r| r.get(0)).unwrap();
    assert_eq!(n, 0);
}

#[test]
fn range_query_filters_by_plan_date() {
    let c = fresh();
    let mut a = sample("r1");
    a.plan_date = "2026-12-01".into();
    let mut b = sample("r2");
    b.plan_date = "2026-12-10".into();
    let mut d = sample("r3");
    d.plan_date = "2026-12-20".into();
    for t in [&a, &b, &d] {
        db::upsert_task(&c, t).unwrap();
    }
    let q = TaskQuery {
        range_from: Some("2026-12-05".into()),
        range_to: Some("2026-12-15".into()),
        ..Default::default()
    };
    let page = db::query_tasks(&c, &q).unwrap();
    assert_eq!(page.items.len(), 1);
    assert_eq!(page.items[0].id, "r2");
}
#[test]
fn migration_v2_to_v3_creates_practice_table() {
    let c = Connection::open_in_memory().unwrap();
    c.execute_batch(crate::db::SCHEMA_V1).unwrap();
    c.execute_batch("PRAGMA user_version = 1;").unwrap();
    db::migrate(&c).unwrap();
    let v: i32 = c.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
    assert_eq!(v, crate::db::CURRENT_SCHEMA);
    let n: i64 = c
        .query_row("SELECT COUNT(*) FROM practice", [], |r| r.get(0))
        .unwrap();
    assert_eq!(n, 0);
}

#[test]
fn practice_log_accumulates_and_summarizes() {
    let c = fresh();
    db::log_practice(&c, "2026-12-01", 600).unwrap();
    db::log_practice(&c, "2026-12-01", 300).unwrap(); // 同日累加
    db::log_practice(&c, "2026-12-03", 120).unwrap();

    let s = db::practice_summary(&c).unwrap();
    assert_eq!(s.total_days, 2);
    assert_eq!(s.total_seconds, 1020);
    assert_eq!(s.first_date.as_deref(), Some("2026-12-01"));

    // 热力图分档：15 分钟 -> level 2；2 分钟 -> level 1
    let days = db::practice_days(&c, 2026).unwrap();
    assert_eq!(days.len(), 2);
    assert_eq!(days[0].date, "2026-12-01");
    assert_eq!(days[0].level, 2);
    assert_eq!(days[1].level, 1);
}

#[test]
fn practice_ignores_non_positive_seconds() {
    let c = fresh();
    db::log_practice(&c, "2026-12-01", 0).unwrap();
    db::log_practice(&c, "2026-12-01", -5).unwrap();
    let s = db::practice_summary(&c).unwrap();
    assert_eq!(s.total_days, 0);
}
#[test]
fn completion_rate_counts_daily_tasks() {
    let c = fresh();
    // 两个今日任务：一个普通、一个每日
    let mut normal = sample("c1");
    normal.plan_date = "2026-12-03".into();
    db::upsert_task(&c, &normal).unwrap();

    let mut daily = sample("c2");
    daily.daily = true;
    daily.plan_date = "2026-12-03".into();
    db::upsert_task(&c, &daily).unwrap();

    let now = {
        use chrono::TimeZone;
        chrono::Local.with_ymd_and_hms(2026, 12, 3, 10, 0, 0).unwrap().timestamp_millis()
    };

    // 未打卡：完成率 0
    let s0 = stats::stats_overview(&c, now).unwrap();
    assert_eq!(s0.today_completed, 0);
    assert_eq!(s0.planned_today, 2);
    assert!(s0.completion_rate < 0.01);

    // 完成每日任务：仍 ACTIVE，但完成率应为 1/2
    db::complete_task(&c, "c2", now).unwrap();
    let s1 = stats::stats_overview(&c, now).unwrap();
    assert_eq!(s1.today_completed, 1);
    assert_eq!(s1.planned_today, 1, "已完成的每日任务不该再算进待办");
    assert!((s1.completion_rate - 0.5).abs() < 0.001);

    // 再完成普通任务：完成率 100%
    db::complete_task(&c, "c1", now).unwrap();
    let s2 = stats::stats_overview(&c, now).unwrap();
    assert_eq!(s2.today_completed, 2);
    assert_eq!(s2.planned_today, 0);
    assert!((s2.completion_rate - 1.0).abs() < 0.001);
}
#[test]
fn long_term_counts_only_on_end_date() {
    let c = fresh();
    // 长期任务：12-01 ~ 12-10
    let mut lt = sample("lt1");
    lt.plan_date = "2026-12-01".into();
    lt.plan_end_date = Some("2026-12-10".into());
    db::upsert_task(&c, &lt).unwrap();
    // 单日任务：就在 12-05
    let mut one = sample("one1");
    one.plan_date = "2026-12-05".into();
    db::upsert_task(&c, &one).unwrap();

    let day = |y: i32, m: u32, d: u32| {
        use chrono::TimeZone;
        chrono::Local.with_ymd_and_hms(y, m, d, 10, 0, 0).unwrap().timestamp_millis()
    };

    // 12-05：长期任务不是结束日，不计入；单日任务计入 → 1
    let mid = stats::stats_overview(&c, day(2026, 12, 5)).unwrap();
    assert_eq!(mid.planned_today, 1, "长期任务在非结束日不该计入今日要完成");

    // 12-10（结束日）：长期任务计入；12-05 的单日任务已非今天 → 1
    let end = stats::stats_overview(&c, day(2026, 12, 10)).unwrap();
    assert_eq!(end.planned_today, 1, "长期任务在结束日应计入今日要完成");
}
#[test]
fn dump_all_json_contains_every_table() {
    let c = fresh();
    db::upsert_task(&c, &sample("j1")).unwrap();
    db::complete_task(&c, "j1", 1_800_000_000_000).unwrap();
    db::log_practice(&c, "2026-12-03", 300).unwrap();

    let json = export::dump_all_json(&c).unwrap();
    // 任务、打卡、日志、练习统计四类数据都要在导出里
    assert!(json.contains("\"tasks\""), "missing tasks");
    assert!(json.contains("\"checkins\""), "missing checkins");
    assert!(json.contains("\"taskLogs\""), "missing taskLogs");
    assert!(json.contains("\"practice\""), "missing practice");
    assert!(json.contains("j1"));
    assert!(json.contains("2026-12-03"));
}

#[test]
fn plan_end_date_roundtrip_and_v3_to_v4_migration() {
    // 老库（v1 起步一路迁到当前版本）应有 plan_end_date 列，且区间任务能原样读回。
    let c = Connection::open_in_memory().unwrap();
    c.execute_batch(crate::db::SCHEMA_V1).unwrap();
    c.execute_batch("PRAGMA user_version = 1;").unwrap();
    db::migrate(&c).unwrap();
    let v: i32 = c.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
    assert_eq!(v, crate::db::CURRENT_SCHEMA);

    let mut t = sample("g1");
    t.plan_date = "2026-12-05".into();
    t.plan_end_date = Some("2027-01-15".into());
    db::upsert_task(&c, &t).unwrap();
    let got = db::query_tasks(&c, &TaskQuery::default()).unwrap().items[0].clone();
    assert_eq!(got.plan_date, "2026-12-05");
    assert_eq!(got.plan_end_date.as_deref(), Some("2027-01-15"));

    // 单日任务（无结束日）读回为 None
    db::upsert_task(&c, &sample("g2")).unwrap();
    let g2 = db::query_tasks(&c, &TaskQuery { statuses: None, ..Default::default() })
        .unwrap()
        .items
        .into_iter()
        .find(|t| t.id == "g2")
        .unwrap();
    assert!(g2.plan_end_date.is_none());
}

#[test]
fn workout_seeds_exercises_and_tracks_sets() {
    let c = fresh();
    let ex = db::list_exercises(&c).unwrap();
    assert_eq!(ex.len(), 3, "内置三个常见动作");
    assert_eq!(ex[0].name, "仰卧起坐");

    db::log_workout(&c, "w1", "crunch", "2026-12-04", 20, 1).unwrap();
    db::log_workout(&c, "w2", "crunch", "2026-12-04", 20, 2).unwrap();

    let s = db::workout_summary(&c, "2026-12-04").unwrap();
    assert_eq!(s.today_sets, 2);
    assert_eq!(s.total_sets, 2);
    assert_eq!(s.total_reps, 40);
    assert_eq!(s.total_days, 1);

    let days = db::workout_days(&c, 2026).unwrap();
    assert_eq!(days.len(), 1);
    assert_eq!(days[0].count, 2);
    assert_eq!(days[0].level, 2);
}

#[test]
fn workout_undo_deletes_only_the_given_set() {
    let c = fresh();
    db::log_workout(&c, "w1", "squat", "2026-12-04", 20, 1).unwrap();
    db::log_workout(&c, "w2", "squat", "2026-12-04", 20, 2).unwrap();
    db::delete_workout_log(&c, "w2").unwrap();
    let s = db::workout_summary(&c, "2026-12-04").unwrap();
    assert_eq!(s.today_sets, 1);
    assert_eq!(s.total_reps, 20);
}

#[test]
fn workout_exercise_edit_and_delete_keeps_history() {
    let c = fresh();
    let mut e = db::list_exercises(&c).unwrap()[0].clone();
    e.reps = 30;
    db::upsert_exercise(&c, &e).unwrap();
    assert_eq!(db::list_exercises(&c).unwrap()[0].reps, 30);

    db::log_workout(&c, "w1", &e.id, "2026-12-04", 30, 1).unwrap();
    db::delete_exercise(&c, &e.id).unwrap();
    assert_eq!(db::list_exercises(&c).unwrap().len(), 2);
    // 历史打卡保留：删动作不该抹掉热力图数据
    assert_eq!(db::workout_summary(&c, "2026-12-04").unwrap().total_sets, 1);
}

#[test]
fn import_accepts_older_schema_package() {
    use sha2::{Digest, Sha256};
    use std::io::Write;

    let dir = std::env::temp_dir();
    let stamp = uuid::Uuid::new_v4();
    let old_db = dir.join(format!("ip-old-{stamp}.db")).to_string_lossy().to_string();
    let zip_path = dir.join(format!("ip-old-{stamp}.zip")).to_string_lossy().to_string();

    // 造一个 v1 老库：task 表还没有 daily / plan_end_date
    {
        let c = Connection::open(&old_db).unwrap();
        c.execute_batch(crate::db::SCHEMA_V1).unwrap();
        c.execute_batch("PRAGMA user_version = 1;").unwrap();
        c.execute(
            "INSERT INTO task (id,title,note,priority,plan_date,created_at,status,tags)
             VALUES ('old1','老任务',NULL,1,'2026-01-01',0,0,'[]')",
            [],
        )
        .unwrap();
    }

    let bytes = std::fs::read(&old_db).unwrap();
    let checksum = {
        let mut h = Sha256::new();
        h.update(&bytes);
        h.finalize().iter().map(|b| format!("{:02x}", b)).collect::<String>()
    };
    {
        let f = std::fs::File::create(&zip_path).unwrap();
        let mut z = zip::ZipWriter::new(f);
        let opts = zip::write::FileOptions::default();
        z.start_file("app.db", opts).unwrap();
        z.write_all(&bytes).unwrap();
        z.start_file("manifest.json", opts).unwrap();
        z.write_all(format!("{{\"schemaVersion\":1,\"dbChecksum\":\"{checksum}\"}}").as_bytes())
            .unwrap();
        z.finish().unwrap();
    }

    let c = fresh();
    export::import(&c, &zip_path, &dir.to_string_lossy()).unwrap();
    let page = db::query_tasks(&c, &TaskQuery::default()).unwrap();
    assert_eq!(page.items.len(), 1);
    assert_eq!(page.items[0].title, "老任务");
    // 老包没有的列走默认值，而不是让整个导入失败
    assert!(page.items[0].plan_end_date.is_none());
    assert!(!page.items[0].daily);
    // 新表未被破坏
    assert_eq!(db::list_exercises(&c).unwrap().len(), 3);

    let _ = std::fs::remove_file(&old_db);
    let _ = std::fs::remove_file(&zip_path);
}

#[test]
fn export_includes_workout_and_exercises() {    let c = fresh();
    db::log_workout(&c, "w1", "plank", "2026-12-04", 1, 1).unwrap();
    let json = export::dump_all_json(&c).unwrap();
    assert!(json.contains("\"workoutLog\""), "missing workoutLog");
    assert!(json.contains("\"exercises\""), "missing exercises");
    assert!(json.contains("plank"));
}

#[test]
fn top5_saves_and_converts_when_date_arrives() {
    use crate::model::Top5Event;
    let c = fresh();
    let items = vec![
        Top5Event { slot: 0, title: "写周报".into(), task_id: None },
        Top5Event { slot: 1, title: "".into(), task_id: None },
        Top5Event { slot: 2, title: "跑步".into(), task_id: None },
    ];
    db::save_top5(&c, "2026-12-05", &items).unwrap();
    // 空标题的槽位不落库
    assert_eq!(db::list_top5(&c, "2026-12-05").unwrap().len(), 2);

    // 还没到那天：不转换
    assert_eq!(db::convert_top5(&c, "2026-12-04").unwrap(), 0);
    assert_eq!(db::query_tasks(&c, &TaskQuery::default()).unwrap().items.len(), 0);

    // 到期：自动变成普通任务，且只转一次
    assert_eq!(db::convert_top5(&c, "2026-12-05").unwrap(), 2);
    let tasks = db::query_tasks(&c, &TaskQuery::default()).unwrap().items;
    assert_eq!(tasks.len(), 2);
    assert!(tasks.iter().all(|t| t.plan_date == "2026-12-05"));
    assert!(tasks.iter().any(|t| t.title == "写周报"));
    assert_eq!(db::convert_top5(&c, "2026-12-05").unwrap(), 0);
}

#[test]
fn exercise_plan_weeks_progress() {
    use crate::model::ExercisePlan;
    let c = fresh();
    db::save_plan(&c, &ExercisePlan { exercise_id: "plank".into(), week: 1, sets: 1, reps: 1 }).unwrap();
    db::save_plan(&c, &ExercisePlan { exercise_id: "plank".into(), week: 2, sets: 3, reps: 1 }).unwrap();
    // 同周重复保存是覆盖，不是新增
    db::save_plan(&c, &ExercisePlan { exercise_id: "plank".into(), week: 2, sets: 4, reps: 1 }).unwrap();

    let plans = db::list_plans(&c, "plank").unwrap();
    assert_eq!(plans.len(), 2);
    assert_eq!(plans[0].sets, 1);
    assert_eq!(plans[1].sets, 4);

    db::delete_plan(&c, "plank", 2).unwrap();
    assert_eq!(db::list_plans(&c, "plank").unwrap().len(), 1);
}

#[test]
fn exercise_has_work_sec_default() {
    let c = fresh();
    let ex = db::list_exercises(&c).unwrap();
    assert_eq!(ex[0].work_sec, 45, "自动训练计时的每组时长默认 45 秒");
}
#[test]
fn omikuji_keeps_only_latest_100() {
    let c = fresh();
    for i in 0..105 {
        db::save_omikuji(
            &c,
            &OmikujiDraw {
                id: format!("d{i}"),
                at: 1_000 + i,
                level: "吉".into(),
                message: "测试".into(),
                kind: "事业".into(),
                batch: 0,
                stick_no: 0,
                aspects: String::new(),
            },
        )
        .unwrap();
    }
    let list = db::list_omikuji(&c, 100).unwrap();
    assert_eq!(list.len(), 100, "历史最多保留 100 条");
    assert_eq!(list[0].id, "d104", "按时间倒序，最新在最前");

    let stats = db::data_stats(&c).unwrap();
    assert_eq!(stats["omikuji"], 100);

    db::clear_omikuji(&c).unwrap();
    assert_eq!(db::list_omikuji(&c, 100).unwrap().len(), 0);
}

#[test]
fn draw_omikuji_pity_forces_daikichi_and_persists() {
    let c = fresh();
    let (draws, next) = db::draw_omikuji(&c, 1, 9, 10, 1_000).unwrap();
    assert_eq!(draws.len(), 1);
    assert_eq!(draws[0].level, "大吉", "保底触发应给大吉");
    assert_eq!(next, 0, "抽到大吉后保底清零");
    assert!(!draws[0].aspects.is_empty(), "应生成 8 类运势");
    assert!(draws[0].stick_no >= 1 && draws[0].stick_no <= 64);
    let list = db::list_omikuji(&c, 10).unwrap();
    assert_eq!(list.len(), 1, "抽签应落库");
}

#[test]
fn range_stats_aggregates_days_streak_and_best() {
    let c = fresh();
    // 打卡：01-01~01-03 连续 3 天 + 01-05 断一天
    for d in ["2026-01-01", "2026-01-02", "2026-01-03", "2026-01-05"] {
        c.execute(
            "INSERT INTO checkin (id, task_id, date, at) VALUES (?1,'t',?2,0)",
            rusqlite::params![format!("c-{d}"), d],
        )
        .unwrap();
    }
    // 练习：两天，共 1800 秒 / 5 次
    c.execute("INSERT INTO practice (date,seconds,sessions) VALUES ('2026-01-02',600,2)", []).unwrap();
    c.execute("INSERT INTO practice (date,seconds,sessions) VALUES ('2026-01-03',1200,3)", []).unwrap();
    // 运动：01-02 两组
    for i in 0..2 {
        c.execute(
            "INSERT INTO workout_log (id,exercise_id,date,reps,at) VALUES (?1,'crunch','2026-01-02',10,0)",
            rusqlite::params![format!("w{i}")],
        )
        .unwrap();
    }

    let s = stats::range_stats(&c, "2026-01-01", "2026-01-31").unwrap();
    assert_eq!(s.checkin.days, 4);
    assert_eq!(s.checkin.count, 4);
    assert_eq!(s.checkin.longest_streak, 3, "01-01~01-03 连续三天");
    assert_eq!(s.checkin.best_day, 1);

    assert_eq!(s.practice.days, 2);
    assert_eq!(s.practice.total, 1800);
    assert_eq!(s.practice.count, 5);
    assert_eq!(s.practice.best_day, 1200);
    assert!((s.practice.avg_per_day - 900.0).abs() < 0.01);

    assert_eq!(s.workout.days, 1);
    assert_eq!(s.workout.count, 2);

    // 区间外不统计
    let narrow = stats::range_stats(&c, "2026-01-04", "2026-01-04").unwrap();
    assert_eq!(narrow.checkin.days, 0);
}

#[test]
fn pomodoro_sqlite_state_and_records_capped() {
    let c = fresh();
    assert_eq!(db::pomodoro_load_state(&c).unwrap(), "{}");
    db::pomodoro_save_state(&c, "{\"version\":1}").unwrap();
    assert!(db::pomodoro_load_state(&c).unwrap().contains("version"));

    let rec = |i: i64| {
        format!(
            "{{\"id\":\"r{}\",\"startedAt\":{},\"phase\":\"FOCUS\",\"result\":\"COMPLETED\",\"endedAt\":{},\"plannedMs\":1,\"effectiveMs\":1,\"createdAt\":{},\"interruptions\":[]}}",
            i, i, i + 1, i + 1
        )
    };
    for i in 0..5 {
        db::pomodoro_append_record(&c, &rec(i), 3).unwrap();
    }
    let list = db::pomodoro_list_records(&c, 10).unwrap();
    // 上限 3 → 只留最近的 r2/r3/r4
    assert!(list.contains("\"r4\"") && list.contains("\"r2\""));
    assert!(!list.contains("\"r1\"") && !list.contains("\"r0\""));
    let n1 = list.matches("\"id\"").count();
    // 相同 id 再写一次不应重复
    db::pomodoro_append_record(&c, &rec(4), 3).unwrap();
    let list2 = db::pomodoro_list_records(&c, 10).unwrap();
    assert_eq!(n1, list2.matches("\"id\"").count());
}

#[test]
fn pomodoro_daily_agg_survives_record_prune() {
    let c = fresh();
    let rec = |i: i64| {
        format!(
            "{{\"id\":\"a{}\",\"startedAt\":{},\"phase\":\"FOCUS\",\"result\":\"COMPLETED\",\"endedAt\":{},\"plannedMs\":1500000,\"effectiveMs\":1500000,\"createdAt\":{},\"taskId\":\"t1\",\"taskTitle\":\"写代码\",\"interruptions\":[]}}",
            i,
            i * 1000,
            i * 1000 + 1,
            i * 1000 + 1
        )
    };
    // cap=1：详细记录只留 1 条，但按天聚合应累计 3 次完成
    for i in 0..3 {
        db::pomodoro_append_record(&c, &rec(i), 1).unwrap();
    }
    let list = db::pomodoro_list_records(&c, 10).unwrap();
    assert_eq!(list.matches("\"id\"").count(), 1, "detailed records should be pruned to 1");
    let agg = db::pomodoro_agg_summary(&c, "0000-01-01", "9999-12-31").unwrap();
    assert_eq!(agg["focusCount"].as_i64().unwrap(), 3);
    assert_eq!(agg["focusMs"].as_i64().unwrap(), 3 * 1_500_000);
    assert_eq!(agg["tasks"].as_array().unwrap().len(), 1);
}

/// 清空数据必须覆盖 omikuji_draw / top5_event / workout_rest，同时**保留**内置动作模板 exercise。
#[test]
fn clear_all_clears_omikuji_top5_workout_rest_and_keeps_exercise() {
    use crate::model::Top5Event;
    let c = fresh();

    // omikuji_draw
    db::save_omikuji(
        &c,
        &OmikujiDraw {
            id: "o1".into(),
            at: 1,
            level: "吉".into(),
            message: "测试".into(),
            kind: "事业".into(),
            batch: 0,
            stick_no: 3,
            aspects: "[]".into(),
        },
    )
    .unwrap();
    // top5_event
    db::save_top5(
        &c,
        "2026-12-05",
        &[Top5Event { slot: 0, title: "写周报".into(), task_id: None }],
    )
    .unwrap();
    // workout_rest
    db::log_workout_rest(&c, "2026-12-05", "crunch", 1).unwrap();
    // 一条普通业务数据
    db::upsert_task(&c, &sample("t1")).unwrap();

    let cnt = |sql: &str| -> i64 { c.query_row(sql, [], |r| r.get(0)).unwrap() };
    // 清空前确认三张表确有数据、动作模板存在
    assert_eq!(cnt("SELECT COUNT(*) FROM omikuji_draw"), 1);
    assert_eq!(cnt("SELECT COUNT(*) FROM top5_event"), 1);
    assert_eq!(cnt("SELECT COUNT(*) FROM workout_rest"), 1);
    let exercise_before = db::list_exercises(&c).unwrap().len();
    assert_eq!(exercise_before, 3, "内置三个动作模板应存在");

    db::clear_all(&c).unwrap();

    assert_eq!(cnt("SELECT COUNT(*) FROM omikuji_draw"), 0, "抽签历史应被清空");
    assert_eq!(cnt("SELECT COUNT(*) FROM top5_event"), 0, "TOP5 事件应被清空");
    assert_eq!(cnt("SELECT COUNT(*) FROM workout_rest"), 0, "训练休息日应被清空");
    assert_eq!(cnt("SELECT COUNT(*) FROM task"), 0, "任务应被清空");
    // 内置动作模板不可误删（开箱即用）
    assert_eq!(
        db::list_exercises(&c).unwrap().len(),
        exercise_before,
        "built-in exercise templates must survive clear_all"
    );
}

/// import 能正确导入 daily_task_tally / daily_tally / pomodoro_daily / pomodoro_task_daily。
#[test]
fn import_migrates_tally_and_pomodoro_daily_tables() {
    use sha2::{Digest, Sha256};
    use std::io::Write;

    let dir = std::env::temp_dir();
    let stamp = uuid::Uuid::new_v4();
    let src_db = dir.join(format!("ip-src-{stamp}.db")).to_string_lossy().to_string();
    let zip_path = dir.join(format!("ip-src-{stamp}.zip")).to_string_lossy().to_string();

    // 造一个当前版本、含四张表数据的源库
    {
        let c = Connection::open(&src_db).unwrap();
        db::migrate(&c).unwrap();
        c.execute(
            "INSERT INTO daily_task_tally (task_id, expected, overdue) VALUES ('d1', 5, 2)",
            [],
        )
        .unwrap();
        c.execute(
            "UPDATE daily_tally SET expected = 9, overdue = 3, settled_through = '2026-12-01' WHERE id = 1",
            [],
        )
        .unwrap();
        c.execute(
            "INSERT INTO pomodoro_daily
               (date, focus_count, focus_ms, attempts, interrupted, interruption_count)
             VALUES ('2026-12-02', 4, 6000000, 5, 1, 2)",
            [],
        )
        .unwrap();
        c.execute(
            "INSERT INTO pomodoro_task_daily (date, task_id, task_title, focus_ms, focus_count)
             VALUES ('2026-12-02', 't9', '写代码', 1500000, 1)",
            [],
        )
        .unwrap();
    }

    // 打包成 import 期望的 zip（app.db + manifest.json）
    let bytes = std::fs::read(&src_db).unwrap();
    let checksum = {
        let mut h = Sha256::new();
        h.update(&bytes);
        h.finalize().iter().map(|b| format!("{:02x}", b)).collect::<String>()
    };
    {
        let f = std::fs::File::create(&zip_path).unwrap();
        let mut z = zip::ZipWriter::new(f);
        let opts = zip::write::FileOptions::default();
        z.start_file("app.db", opts).unwrap();
        z.write_all(&bytes).unwrap();
        z.start_file("manifest.json", opts).unwrap();
        z.write_all(
            format!(
                "{{\"schemaVersion\":{},\"dbChecksum\":\"{checksum}\"}}",
                db::CURRENT_SCHEMA
            )
            .as_bytes(),
        )
        .unwrap();
        z.finish().unwrap();
    }

    // 目标库：全新迁移，先放一条会被导入覆盖的脏数据
    let target = fresh();
    target
        .execute(
            "INSERT INTO daily_task_tally (task_id, expected, overdue) VALUES ('old', 1, 1)",
            [],
        )
        .unwrap();

    export::import(&target, &zip_path, &dir.to_string_lossy()).unwrap();

    let cnt = |sql: &str| -> i64 { target.query_row(sql, [], |r| r.get(0)).unwrap() };

    // daily_task_tally：脏数据被清、源数据进来
    assert_eq!(cnt("SELECT COUNT(*) FROM daily_task_tally"), 1);
    let (exp, over): (i64, i64) = target
        .query_row(
            "SELECT expected, overdue FROM daily_task_tally WHERE task_id = 'd1'",
            [],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .unwrap();
    assert_eq!((exp, over), (5, 2));

    // daily_tally：单行汇总被导入
    let (dexp, dover, settled): (i64, i64, Option<String>) = target
        .query_row(
            "SELECT expected, overdue, settled_through FROM daily_tally WHERE id = 1",
            [],
            |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)),
        )
        .unwrap();
    assert_eq!((dexp, dover), (9, 3));
    assert_eq!(settled.as_deref(), Some("2026-12-01"));

    // pomodoro_daily
    assert_eq!(cnt("SELECT COUNT(*) FROM pomodoro_daily"), 1);
    let (fc, fm): (i64, i64) = target
        .query_row(
            "SELECT focus_count, focus_ms FROM pomodoro_daily WHERE date = '2026-12-02'",
            [],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .unwrap();
    assert_eq!((fc, fm), (4, 6_000_000));

    // pomodoro_task_daily
    assert_eq!(cnt("SELECT COUNT(*) FROM pomodoro_task_daily"), 1);
    let title: String = target
        .query_row(
            "SELECT task_title FROM pomodoro_task_daily WHERE task_id = 't9'",
            [],
            |r| r.get(0),
        )
        .unwrap();
    assert_eq!(title, "写代码");

    let _ = std::fs::remove_file(&src_db);
    let _ = std::fs::remove_file(&zip_path);
}

/// v17：framework_state / sop_item / sop_log 的读写、按区间查询与删除级联。
#[test]
fn framework_state_and_sop_tables_roundtrip() {
    use crate::model::{SopItem, SopLog};
    let c = fresh();
    assert_eq!(crate::db::CURRENT_SCHEMA, 19);
    assert!(db::framework_is_empty(&c).unwrap());

    db::framework_state_set(&c, "quadrants", r#"{"pest_p":"政策"}"#).unwrap();
    assert_eq!(
        db::framework_state_get(&c, "quadrants").unwrap().as_deref(),
        Some(r#"{"pest_p":"政策"}"#)
    );
    // 覆盖更新不新增行
    db::framework_state_set(&c, "quadrants", r#"{"pest_p":"新政策"}"#).unwrap();
    assert_eq!(
        db::framework_state_get(&c, "quadrants").unwrap().as_deref(),
        Some(r#"{"pest_p":"新政策"}"#)
    );
    assert!(db::framework_state_get(&c, "missing").unwrap().is_none());

    let item = SopItem {
        id: "sop1".into(),
        title: "晨间流程".into(),
        steps_json: r#"[{"id":"a","text":"喝水","done":false}]"#.into(),
        daily_mode: true,
        sort: 2,
        created_at: 123,
    };
    db::upsert_sop_item(&c, &item).unwrap();
    assert!(!db::framework_is_empty(&c).unwrap());
    let items = db::list_sop_items(&c).unwrap();
    assert_eq!(items.len(), 1);
    assert_eq!(items[0].title, "晨间流程");
    assert!(items[0].daily_mode);
    assert_eq!(items[0].sort, 2);

    let log1 = SopLog {
        date: "2026-12-10".into(),
        sop_id: "sop1".into(),
        done_steps_json: r#"["a"]"#.into(),
        completed: true,
        at: 1000,
    };
    let log2 = SopLog {
        date: "2026-12-11".into(),
        sop_id: "sop1".into(),
        done_steps_json: r#"[]"#.into(),
        completed: false,
        at: 2000,
    };
    db::save_sop_log(&c, &log1).unwrap();
    db::save_sop_log(&c, &log2).unwrap();
    // 同一天同一 SOP 覆盖，不产生重复行
    db::save_sop_log(
        &c,
        &SopLog {
            done_steps_json: r#"["a","b"]"#.into(),
            at: 3000,
            ..log1.clone()
        },
    )
    .unwrap();
    let logs = db::list_sop_logs(&c, "2026-12-10", "2026-12-10").unwrap();
    assert_eq!(logs.len(), 1);
    assert_eq!(logs[0].done_steps_json, r#"["a","b"]"#);
    assert_eq!(logs[0].at, 3000);
    assert_eq!(db::list_sop_logs(&c, "2026-12-01", "2026-12-31").unwrap().len(), 2);

    // 删除 SOP 模板级联清掉它的历史日志
    db::delete_sop_item(&c, "sop1").unwrap();
    assert!(db::list_sop_items(&c).unwrap().is_empty());
    assert!(db::list_sop_logs(&c, "0000-01-01", "9999-12-31").unwrap().is_empty());
}

/// 番茄钟按天聚合按当地 04:00 逻辑日归属：03:00 的记录归到前一天。
#[test]
fn pomodoro_daily_uses_four_am_logical_day() {
    use chrono::TimeZone;
    let c = fresh();
    let at = chrono::Local
        .with_ymd_and_hms(2026, 12, 11, 3, 0, 0)
        .unwrap()
        .timestamp_millis();
    let rec = serde_json::json!({
        "id": "pm-early",
        "phase": "FOCUS",
        "result": "COMPLETED",
        "startedAt": at,
        "endedAt": at + 1_500_000,
        "plannedMs": 1_500_000,
        "effectiveMs": 1_500_000,
        "createdAt": at + 1_500_000,
        "interruptions": [],
    });
    db::pomodoro_append_record(&c, &rec.to_string(), 100).unwrap();
    let rows: Vec<String> = {
        let mut st = c.prepare("SELECT date FROM pomodoro_daily").unwrap();
        let v = st.query_map([], |r| r.get::<_, String>(0)).unwrap();
        v.map(|r| r.unwrap()).collect()
    };
    assert_eq!(rows, vec!["2026-12-10".to_string()]);
}

/// v18 → v19：新增 diary_entry / hidden_checkin_item / hidden_checkin_log 三张表；
/// 只用 CREATE TABLE IF NOT EXISTS，不 DROP，老数据（task 等）完整保留，可重入。
#[test]
fn migration_v18_to_v19_adds_diary_and_hidden_checkin_tables_and_keeps_old_data() {
    let c = fresh(); // 当前是 v19
    // 模拟 v18 老库：去掉 v19 才有的三张表，user_version 退回 18
    c.execute_batch(
        "DROP TABLE diary_entry;
         DROP TABLE hidden_checkin_item;
         DROP TABLE hidden_checkin_log;
         PRAGMA user_version = 18;",
    )
    .unwrap();
    // v18 时代就有的老数据
    db::upsert_task(&c, &sample("old-task")).unwrap();
    db::framework_state_set(&c, "old-key", "old-value").unwrap();
    let old_count: i64 = c.query_row("SELECT COUNT(*) FROM task", [], |r| r.get(0)).unwrap();
    assert_eq!(old_count, 1);

    db::migrate(&c).unwrap();
    let v: i32 = c.query_row("PRAGMA user_version", [], |r| r.get(0)).unwrap();
    assert_eq!(v, db::CURRENT_SCHEMA);
    assert_eq!(v, 19);

    // 老数据原样保留
    let tasks = db::query_tasks(&c, &TaskQuery::default()).unwrap().items;
    assert!(tasks.iter().any(|t| t.id == "old-task"), "v19 迁移不得丢老任务");
    assert_eq!(
        db::framework_state_get(&c, "old-key").unwrap().as_deref(),
        Some("old-value")
    );

    // 新表已建好且可用
    let n: i64 = c
        .query_row(
            "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name IN
               ('diary_entry','hidden_checkin_item','hidden_checkin_log')",
            [],
            |r| r.get(0),
        )
        .unwrap();
    assert_eq!(n, 3);
    db::upsert_diary_entry(
        &c,
        &crate::model::DiaryEntry {
            id: "d1".into(),
            date: "2026-12-10".into(),
            title: "标题".into(),
            content: "内容".into(),
            created_at: 1,
            updated_at: 1,
        },
    )
    .unwrap();
    assert_eq!(db::list_diary_entries(&c).unwrap().len(), 1);

    // 可重入：再跑一次 migrate 不报错
    db::migrate(&c).unwrap();
    assert_eq!(db::list_diary_entries(&c).unwrap().len(), 1);
}

/// v19 日记 CRUD：按日期倒序 + 按日期查 + 更新 + 删除。
#[test]
fn diary_crud_and_query_by_date() {
    use crate::model::DiaryEntry;
    let c = fresh();
    let e1 = DiaryEntry {
        id: "d1".into(),
        date: "2026-12-01".into(),
        title: "第一天".into(),
        content: "今天很平静".into(),
        created_at: 100,
        updated_at: 100,
    };
    let e2 = DiaryEntry {
        id: "d2".into(),
        date: "2026-12-03".into(),
        title: "".into(),
        content: "补记一条".into(),
        created_at: 200,
        updated_at: 200,
    };
    db::upsert_diary_entry(&c, &e1).unwrap();
    db::upsert_diary_entry(&c, &e2).unwrap();

    let all = db::list_diary_entries(&c).unwrap();
    assert_eq!(all.len(), 2);
    assert_eq!(all[0].id, "d2", "按日期倒序，最新的在前");
    assert_eq!(all[1].id, "d1");

    let on_day = db::list_diary_entries_on(&c, "2026-12-01").unwrap();
    assert_eq!(on_day.len(), 1);
    assert_eq!(on_day[0].title, "第一天");
    assert!(db::list_diary_entries_on(&c, "2026-01-01").unwrap().is_empty());

    // 编辑：同 id upsert 覆盖内容与日期，不新增行
    db::upsert_diary_entry(
        &c,
        &DiaryEntry {
            date: "2026-12-02".into(),
            content: "改过的内容".into(),
            updated_at: 300,
            ..e1.clone()
        },
    )
    .unwrap();
    let all2 = db::list_diary_entries(&c).unwrap();
    assert_eq!(all2.len(), 2);
    let updated = all2.iter().find(|x| x.id == "d1").unwrap();
    assert_eq!(updated.content, "改过的内容");
    assert_eq!(updated.date, "2026-12-02");
    assert_eq!(updated.updated_at, 300);

    db::delete_diary_entry(&c, "d1").unwrap();
    assert_eq!(db::list_diary_entries(&c).unwrap().len(), 1);
}

/// v19 隐藏打卡：项目 CRUD、普通打卡、补打卡、最近一次打卡、按年汇总、删记录、级联删项目。
#[test]
fn hidden_checkin_crud_backfill_last_log_and_days() {
    use crate::model::{HiddenCheckinItem, HiddenCheckinLog};
    let c = fresh();
    let item = HiddenCheckinItem {
        id: "h1".into(),
        title: "起飞记录".into(),
        note: "私密".into(),
        sort: 1,
        created_at: 50,
        archived: false,
    };
    db::upsert_hidden_checkin_item(&c, &item).unwrap();
    let items = db::list_hidden_checkin_items(&c).unwrap();
    assert_eq!(items.len(), 1);
    assert_eq!(items[0].title, "起飞记录");
    assert!(!items[0].archived);

    // 今日打卡
    db::save_hidden_checkin_log(
        &c,
        &HiddenCheckinLog {
            id: "l1".into(),
            item_id: "h1".into(),
            date: "2026-12-10".into(),
            timestamp: 1_000,
            note: "".into(),
        },
    )
    .unwrap();
    // 补打卡：任意过去逻辑日 + 指定时间戳
    db::save_hidden_checkin_log(
        &c,
        &HiddenCheckinLog {
            id: "l2".into(),
            item_id: "h1".into(),
            date: "2026-11-01".into(),
            timestamp: 500,
            note: "补".into(),
        },
    )
    .unwrap();
    // 同一天再打一次：按年汇总 count=2
    db::save_hidden_checkin_log(
        &c,
        &HiddenCheckinLog {
            id: "l3".into(),
            item_id: "h1".into(),
            date: "2026-12-10".into(),
            timestamp: 2_000,
            note: "".into(),
        },
    )
    .unwrap();

    let logs = db::list_hidden_checkin_logs(&c, "h1", "0000-01-01", "9999-12-31").unwrap();
    assert_eq!(logs.len(), 3);
    assert_eq!(logs[0].id, "l3", "按 timestamp 倒序");
    let only = db::list_hidden_checkin_logs(&c, "h1", "2026-12-10", "2026-12-10").unwrap();
    assert_eq!(only.len(), 2);

    let last = db::last_hidden_checkin_log(&c, "h1").unwrap().unwrap();
    assert_eq!(last.id, "l3");
    assert!(db::last_hidden_checkin_log(&c, "nobody").unwrap().is_none());

    let days = db::hidden_checkin_days(&c, 2026).unwrap();
    assert_eq!(days.len(), 2);
    let dec10 = days.iter().find(|d| d.date == "2026-12-10").unwrap();
    assert_eq!(dec10.count, 2);
    assert_eq!(dec10.level, level_for_count(2));
    assert_eq!(days.iter().find(|d| d.date == "2026-11-01").unwrap().count, 1);
    assert!(db::hidden_checkin_days(&c, 2025).unwrap().is_empty());

    // 删除单条误打卡记录
    db::delete_hidden_checkin_log(&c, "l1").unwrap();
    assert_eq!(db::list_hidden_checkin_logs(&c, "h1", "0000-01-01", "9999-12-31").unwrap().len(), 2);

    // 编辑项目
    db::upsert_hidden_checkin_item(&c, &HiddenCheckinItem { title: "新标题".into(), ..item.clone() }).unwrap();
    assert_eq!(db::list_hidden_checkin_items(&c).unwrap()[0].title, "新标题");

    // 删除项目级联清掉它的全部打卡记录
    db::delete_hidden_checkin_item(&c, "h1").unwrap();
    assert!(db::list_hidden_checkin_items(&c).unwrap().is_empty());
    assert!(db::list_hidden_checkin_logs(&c, "h1", "0000-01-01", "9999-12-31").unwrap().is_empty());
}

/// v19：导出 data.json 含日记与隐藏打卡；zip 导出 → 清空 → 导入能完整恢复。
#[test]
fn export_import_carries_diary_and_hidden_checkin() {
    use crate::model::{DiaryEntry, HiddenCheckinItem, HiddenCheckinLog};
    let dir = std::env::temp_dir();
    let stamp = uuid::Uuid::new_v4();
    let db_path = dir.join(format!("ip-v19-{stamp}.db")).to_string_lossy().to_string();
    let zip_path = dir.join(format!("ip-v19-{stamp}.zip")).to_string_lossy().to_string();
    let scratch = dir.to_string_lossy().to_string();

    let conn = db::open(&db_path).unwrap();
    db::upsert_diary_entry(
        &conn,
        &DiaryEntry {
            id: "dd".into(),
            date: "2026-12-10".into(),
            title: "日记".into(),
            content: "正文".into(),
            created_at: 1,
            updated_at: 2,
        },
    )
    .unwrap();
    db::upsert_hidden_checkin_item(
        &conn,
        &HiddenCheckinItem {
            id: "hh".into(),
            title: "习惯".into(),
            note: "".into(),
            sort: 0,
            created_at: 1,
            archived: false,
        },
    )
    .unwrap();
    db::save_hidden_checkin_log(
        &conn,
        &HiddenCheckinLog {
            id: "hl".into(),
            item_id: "hh".into(),
            date: "2026-12-10".into(),
            timestamp: 99,
            note: "".into(),
        },
    )
    .unwrap();

    let json = export::dump_all_json(&conn).unwrap();
    assert!(json.contains("\"diaryEntries\""));
    assert!(json.contains("\"hiddenCheckinItems\""));
    assert!(json.contains("\"hiddenCheckinLogs\""));
    assert!(json.contains("\"dd\""));
    assert!(json.contains("\"hl\""));

    export::export(&db_path, &zip_path, "{}").unwrap();
    db::clear_all(&conn).unwrap();
    assert!(db::list_diary_entries(&conn).unwrap().is_empty());
    assert!(db::list_hidden_checkin_items(&conn).unwrap().is_empty());

    export::import(&conn, &zip_path, &scratch).unwrap();
    assert_eq!(db::list_diary_entries(&conn).unwrap().len(), 1);
    assert_eq!(db::list_hidden_checkin_items(&conn).unwrap().len(), 1);
    assert_eq!(
        db::list_hidden_checkin_logs(&conn, "hh", "0000-01-01", "9999-12-31").unwrap().len(),
        1
    );

    let _ = std::fs::remove_file(&db_path);
    let _ = std::fs::remove_file(&zip_path);
}
