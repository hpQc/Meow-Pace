//! 导出/导入打包（01 §8、老文档 6.8）。
//! 导出 zip = manifest.json + app.db + settings.json；导入先校验 schema 与校验和，事务内替换。

use crate::db::{now_millis, CURRENT_SCHEMA};
use rusqlite::{params, Connection};
use std::fs::File;
use std::io::{Read, Write};
use sha2::{Digest, Sha256};

fn sha256_hex(bytes: &[u8]) -> String {
    let mut h = Sha256::new();
    h.update(bytes);
    h.finalize().iter().map(|b| format!("{:02x}", b)).collect()
}

pub fn export(db_path: &str, out_path: &str, settings_json: &str) -> Result<(), String> {
    // 用 VACUUM INTO 导出一个干净副本：会透明读取 WAL 中的已提交数据，
    // 避免直接拷贝 app.db 文件时漏掉未 checkpoint 的写入。
    let parent = std::path::Path::new(db_path)
        .parent()
        .map(|p| p.to_string_lossy().to_string())
        .unwrap_or_else(|| ".".into());
    let tmp_db = format!("{}/export-{}.db", parent, uuid::Uuid::new_v4());
    {
        let c = Connection::open(db_path).map_err(|e| format!("open db: {e}"))?;
        c.execute(
            &format!("VACUUM INTO '{}'", tmp_db.replace('\'', "''")),
            params![],
        )
        .map_err(|e| format!("vacuum into: {e}"))?;
    }
    let db_bytes = std::fs::read(&tmp_db).map_err(|e| format!("read tmp db: {e}"))?;
    let _ = std::fs::remove_file(&tmp_db);
    let checksum = sha256_hex(&db_bytes);

    let file = File::create(out_path).map_err(|e| format!("create zip: {e}"))?;
    let mut zip = zip::ZipWriter::new(file);
    let opts = zip::write::FileOptions::default()
        .compression_method(zip::CompressionMethod::Deflated);

    zip.start_file("app.db", opts).map_err(|e| e.to_string())?;
    zip.write_all(&db_bytes).map_err(|e| e.to_string())?;

    let manifest = serde_json::json!({
        "schemaVersion": CURRENT_SCHEMA,
        "exportedAt": now_millis(),
        "dbChecksum": checksum,
        "app": "infinite-progress",
    });
    zip.start_file("manifest.json", opts).map_err(|e| e.to_string())?;
    zip.write_all(manifest.to_string().as_bytes()).map_err(|e| e.to_string())?;

    zip.start_file("settings.json", opts).map_err(|e| e.to_string())?;
    zip.write_all(settings_json.as_bytes()).map_err(|e| e.to_string())?;

    // 可读全量数据：任务 / 打卡 / 日志 / 练习统计，方便用户直接查看与二次处理
    let data = dump_all_json_from_path(db_path).unwrap_or_else(|_| "{}".to_string());
    zip.start_file("data.json", opts).map_err(|e| e.to_string())?;
    zip.write_all(data.as_bytes()).map_err(|e| e.to_string())?;

    zip.finish().map_err(|e| e.to_string())?;
    Ok(())
}

fn dump_all_json_from_path(db_path: &str) -> Result<String, String> {
    let c = Connection::open(db_path).map_err(|e| e.to_string())?;
    dump_all_json(&c).map_err(|e| e.to_string())
}

/// 把四张数据表全部导出成 JSON（导出包里的 data.json）。
pub fn dump_all_json(conn: &Connection) -> rusqlite::Result<String> {
    let mut tasks = Vec::new();
    {
        let mut st = conn.prepare(
            "SELECT id,title,note,priority,plan_date,due_at,created_at,status,completed_at,
                    archived_at,abandoned_at,tags,linked_prev_id,daily,last_done_date
             FROM task ORDER BY created_at",
        )?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "id": r.get::<_, String>(0)?,
                "title": r.get::<_, String>(1)?,
                "note": r.get::<_, Option<String>>(2)?,
                "priority": r.get::<_, i32>(3)?,
                "planDate": r.get::<_, String>(4)?,
                "dueAt": r.get::<_, Option<i64>>(5)?,
                "createdAt": r.get::<_, i64>(6)?,
                "status": r.get::<_, i32>(7)?,
                "completedAt": r.get::<_, Option<i64>>(8)?,
                "archivedAt": r.get::<_, Option<i64>>(9)?,
                "abandonedAt": r.get::<_, Option<i64>>(10)?,
                "tags": r.get::<_, Option<String>>(11)?,
                "linkedPrevId": r.get::<_, Option<String>>(12)?,
                "daily": r.get::<_, Option<i64>>(13)?.unwrap_or(0) != 0,
                "lastDoneDate": r.get::<_, Option<String>>(14)?,
            }))
        })?;
        for row in rows {
            tasks.push(row?);
        }
    }

    let mut checkins = Vec::new();
    {
        let mut st = conn.prepare("SELECT id,task_id,date,at FROM checkin ORDER BY date")?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "id": r.get::<_, String>(0)?,
                "taskId": r.get::<_, String>(1)?,
                "date": r.get::<_, String>(2)?,
                "at": r.get::<_, i64>(3)?,
            }))
        })?;
        for row in rows {
            checkins.push(row?);
        }
    }

    let mut logs = Vec::new();
    {
        let mut st =
            conn.prepare("SELECT id,task_id,action,at,from_date,to_date FROM task_log ORDER BY at")?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "id": r.get::<_, String>(0)?,
                "taskId": r.get::<_, String>(1)?,
                "action": r.get::<_, i32>(2)?,
                "at": r.get::<_, i64>(3)?,
                "fromDate": r.get::<_, Option<String>>(4)?,
                "toDate": r.get::<_, Option<String>>(5)?,
            }))
        })?;
        for row in rows {
            logs.push(row?);
        }
    }

    let mut practice = Vec::new();
    {
        let mut st = conn.prepare("SELECT date,seconds,sessions FROM practice ORDER BY date")?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "date": r.get::<_, String>(0)?,
                "seconds": r.get::<_, i64>(1)?,
                "sessions": r.get::<_, i64>(2)?,
            }))
        })?;
        for row in rows {
            practice.push(row?);
        }
    }

    let mut workout_log = Vec::new();
    {
        let mut st = conn
            .prepare("SELECT id,exercise_id,date,reps,at FROM workout_log ORDER BY at")?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "id": r.get::<_, String>(0)?,
                "exerciseId": r.get::<_, String>(1)?,
                "date": r.get::<_, String>(2)?,
                "reps": r.get::<_, i64>(3)?,
                "at": r.get::<_, i64>(4)?,
            }))
        })?;
        for row in rows {
            workout_log.push(row?);
        }
    }

    let mut exercises = Vec::new();
    {
        let mut st = conn
            .prepare("SELECT id,name,reps,sets,rest_sec,work_sec,every_other_day,sort,created_at FROM exercise ORDER BY sort")?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "id": r.get::<_, String>(0)?,
                "name": r.get::<_, String>(1)?,
                "reps": r.get::<_, i64>(2)?,
                "sets": r.get::<_, i64>(3)?,
                "restSec": r.get::<_, i64>(4)?,
                "workSec": r.get::<_, i64>(5)?,
                "everyOtherDay": r.get::<_, bool>(6)?,
                "sort": r.get::<_, i64>(7)?,
                "createdAt": r.get::<_, i64>(8)?,
            }))
        })?;
        for row in rows {
            exercises.push(row?);
        }
    }

    // v17：主页框架面板（SOP 模板 / 每日打卡记录 / PEST·SWOT·4P 状态）
    let mut framework_state = Vec::new();
    {
        let mut st = conn.prepare("SELECT key, value FROM framework_state ORDER BY key")?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "key": r.get::<_, String>(0)?,
                "value": r.get::<_, String>(1)?,
            }))
        })?;
        for row in rows {
            framework_state.push(row?);
        }
    }

    let mut sop_items = Vec::new();
    {
        let mut st = conn.prepare(
            "SELECT id, title, steps_json, daily_mode, sort, created_at FROM sop_item ORDER BY sort, created_at",
        )?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "id": r.get::<_, String>(0)?,
                "title": r.get::<_, String>(1)?,
                "stepsJson": r.get::<_, String>(2)?,
                "dailyMode": r.get::<_, i64>(3)? != 0,
                "sort": r.get::<_, i64>(4)?,
                "createdAt": r.get::<_, i64>(5)?,
            }))
        })?;
        for row in rows {
            sop_items.push(row?);
        }
    }

    let mut sop_logs = Vec::new();
    {
        let mut st = conn.prepare(
            "SELECT date, sop_id, done_steps_json, completed, at FROM sop_log ORDER BY date, sop_id",
        )?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "date": r.get::<_, String>(0)?,
                "sopId": r.get::<_, String>(1)?,
                "doneStepsJson": r.get::<_, String>(2)?,
                "completed": r.get::<_, i64>(3)? != 0,
                "at": r.get::<_, i64>(4)?,
            }))
        })?;
        for row in rows {
            sop_logs.push(row?);
        }
    }

    // v19：日记 + 隐藏打卡（与 SQLite 表列名对齐，供可读 data.json 备份查看）
    let mut diary_entries = Vec::new();
    {
        let mut st = conn.prepare(
            "SELECT id, date, title, content, created_at, updated_at FROM diary_entry ORDER BY date DESC, updated_at DESC",
        )?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "id": r.get::<_, String>(0)?,
                "date": r.get::<_, String>(1)?,
                "title": r.get::<_, String>(2)?,
                "content": r.get::<_, String>(3)?,
                "createdAt": r.get::<_, i64>(4)?,
                "updatedAt": r.get::<_, i64>(5)?,
            }))
        })?;
        for row in rows {
            diary_entries.push(row?);
        }
    }

    let mut hidden_checkin_items = Vec::new();
    {
        let mut st = conn.prepare(
            "SELECT id, title, note, sort, created_at, archived FROM hidden_checkin_item ORDER BY sort, created_at, id",
        )?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "id": r.get::<_, String>(0)?,
                "title": r.get::<_, String>(1)?,
                "note": r.get::<_, String>(2)?,
                "sort": r.get::<_, i64>(3)?,
                "createdAt": r.get::<_, i64>(4)?,
                "archived": r.get::<_, i64>(5)? != 0,
            }))
        })?;
        for row in rows {
            hidden_checkin_items.push(row?);
        }
    }

    let mut hidden_checkin_logs = Vec::new();
    {
        let mut st = conn.prepare(
            "SELECT id, item_id, date, timestamp, note FROM hidden_checkin_log ORDER BY date, timestamp, id",
        )?;
        let rows = st.query_map([], |r| {
            Ok(serde_json::json!({
                "id": r.get::<_, String>(0)?,
                "itemId": r.get::<_, String>(1)?,
                "date": r.get::<_, String>(2)?,
                "timestamp": r.get::<_, i64>(3)?,
                "note": r.get::<_, String>(4)?,
            }))
        })?;
        for row in rows {
            hidden_checkin_logs.push(row?);
        }
    }

    let out = serde_json::json!({
        "schemaVersion": CURRENT_SCHEMA,
        "exportedAt": now_millis(),
        "tasks": tasks,
        "checkins": checkins,
        "taskLogs": logs,
        "practice": practice,
        "workoutLog": workout_log,
        "exercises": exercises,
        "frameworkState": framework_state,
        "sopItems": sop_items,
        "sopLogs": sop_logs,
        "diaryEntries": diary_entries,
        "hiddenCheckinItems": hidden_checkin_items,
        "hiddenCheckinLogs": hidden_checkin_logs,
    });
    Ok(out.to_string())
}

pub struct ImportManifest {
    pub schema_version: i32,
    pub db_checksum: String,
}

pub fn read_manifest(in_path: &str) -> Result<ImportManifest, String> {
    let file = File::open(in_path).map_err(|e| format!("open zip: {e}"))?;
    let mut archive = zip::ZipArchive::new(file).map_err(|e| format!("bad zip: {e}"))?;
    let mut mf = archive
        .by_name("manifest.json")
        .map_err(|_| "missing manifest.json".to_string())?;
    let mut s = String::new();
    mf.read_to_string(&mut s).map_err(|e| e.to_string())?;
    drop(mf);
    let v: serde_json::Value = serde_json::from_str(&s).map_err(|e| format!("bad manifest: {e}"))?;
    Ok(ImportManifest {
        schema_version: v.get("schemaVersion").and_then(|x| x.as_i64()).unwrap_or(0) as i32,
        db_checksum: v
            .get("dbChecksum")
            .and_then(|x| x.as_str())
            .unwrap_or("")
            .to_string(),
    })
}

/// 导入：校验 schema ≤ 当前、校验和匹配后，ATTACH 临时库并事务内替换三张业务表。
pub fn import(conn: &Connection, in_path: &str, scratch_dir: &str) -> Result<(), String> {
    let manifest = read_manifest(in_path)?;
    if manifest.schema_version > CURRENT_SCHEMA {
        return Err("导入包 schema 版本高于当前 App，请先升级 App".into());
    }

    // 解出 app.db 到临时文件
    let tmp_path = format!("{}/import-{}.db", scratch_dir, uuid::Uuid::new_v4());
    {
        let file = File::open(in_path).map_err(|e| format!("open zip: {e}"))?;
        let mut archive = zip::ZipArchive::new(file).map_err(|e| e.to_string())?;
        let mut db_entry = archive
            .by_name("app.db")
            .map_err(|_| "missing app.db".to_string())?;
        let mut out = File::create(&tmp_path).map_err(|e| e.to_string())?;
        std::io::copy(&mut db_entry, &mut out).map_err(|e| e.to_string())?;
    }

    // 校验和（防止半包损坏）
    let bytes = std::fs::read(&tmp_path).map_err(|e| e.to_string())?;
    if !manifest.db_checksum.is_empty() && sha256_hex(&bytes) != manifest.db_checksum {
        let _ = std::fs::remove_file(&tmp_path);
        return Err("导入包校验和不匹配，可能已损坏".into());
    }

    conn.execute(&format!("ATTACH DATABASE '{}' AS src", tmp_path.replace('\'', "''")), params![])
        .map_err(|e| format!("attach: {e}"))?;

    let tables = [
        "task", "checkin", "task_log", "practice", "exercise", "workout_log", "top5_event",
        "exercise_plan", "omikuji_draw", "workout_rest", "pomodoro_state", "pomodoro_record",
        // v13/v14 每日任务累计统计 + v16 番茄钟按天聚合表：老备份没有这些表时由
        // `!table_exists(conn, "src", t)` 自动跳过，不影响旧包导入。
        "daily_task_tally", "daily_tally", "pomodoro_daily", "pomodoro_task_daily",
        // v17 主页框架面板（SOP / PEST·SWOT / 4P）；旧备份缺表自动跳过。
        "framework_state", "sop_item", "sop_log",
        // v19 日记 + 隐藏打卡；旧备份缺表自动跳过，按列名交集兼容旧包。
        "diary_entry", "hidden_checkin_item", "hidden_checkin_log",
    ];
    let result = (|| -> Result<(), String> {
        conn.execute_batch("BEGIN;").map_err(|e| format!("begin: {e}"))?;
        for t in tables {
            // 老版本导出包里没有的表直接跳过（不清空现有数据）
            if !table_exists(conn, "src", t)? {
                continue;
            }
            conn.execute(&format!("DELETE FROM main.{}", t), params![])
                .map_err(|e| format!("clear {}: {e}", t))?;
            copy_common_columns(conn, t)?;
        }
        conn.execute_batch("COMMIT;").map_err(|e| format!("commit: {e}"))?;
        Ok(())
    })();

    if result.is_err() {
        let _ = conn.execute_batch("ROLLBACK;");
    }
    let _ = conn.execute_batch("DETACH DATABASE src;");
    let _ = std::fs::remove_file(&tmp_path);
    result?;
    Ok(())
}

fn table_exists(conn: &Connection, schema: &str, table: &str) -> Result<bool, String> {
    let n: i64 = conn
        .query_row(
            &format!("SELECT COUNT(*) FROM {}.sqlite_master WHERE type='table' AND name=?1", schema),
            params![table],
            |r| r.get(0),
        )
        .map_err(|e| e.to_string())?;
    Ok(n > 0)
}

fn table_columns(conn: &Connection, schema: &str, table: &str) -> Result<Vec<String>, String> {
    let mut st = conn
        .prepare(&format!("PRAGMA {}.table_info({})", schema, table))
        .map_err(|e| e.to_string())?;
    let rows = st
        .query_map([], |r| r.get::<_, String>(1))
        .map_err(|e| e.to_string())?
        .collect::<rusqlite::Result<Vec<String>>>()
        .map_err(|e| e.to_string())?;
    Ok(rows)
}

/// 按列名交集复制：老导出包缺的列（如 plan_end_date）走目标表默认值，导入不再因列数不符失败。
fn copy_common_columns(conn: &Connection, table: &str) -> Result<(), String> {
    let dst = table_columns(conn, "main", table)?;
    let src = table_columns(conn, "src", table)?;
    let common: Vec<String> = dst.into_iter().filter(|c| src.contains(c)).collect();
    if common.is_empty() {
        return Ok(());
    }
    let list = common.join(",");
    conn.execute(
        &format!("INSERT INTO main.{t} ({list}) SELECT {list} FROM src.{t}", t = table),
        params![],
    )
    .map_err(|e| format!("copy {}: {e}", table))?;
    Ok(())
}
