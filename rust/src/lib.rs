//! JNI 导出层（01 §8）。跨边界只传 JSON 字符串与基础类型；panic 不跨 FFI（catch_unwind）。

mod db;
mod export;
mod model;
mod stats;

#[cfg(test)]
mod tests;

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jlong, jstring};
use jni::JNIEnv;
use model::{
    DayActivity, DiaryEntry, Exercise, ExercisePlan, HiddenCheckinItem, HiddenCheckinLog,
    OmikujiDraw, Page, SopItem, SopLog, Task, TaskQuery, Top5Event, WorkoutEntry,
};
use rusqlite::Connection;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::{Mutex, OnceLock};

struct AppDb {
    conn: Mutex<Connection>,
    path: String,
    dir: String,
}

static DB: OnceLock<AppDb> = OnceLock::new();

fn db() -> Option<&'static AppDb> {
    DB.get()
}

fn with_conn<T>(f: impl FnOnce(&Connection) -> T) -> Option<T> {
    let app = db()?;
    // Mutex 中毒（某次持锁线程 panic）后 `lock().ok()?` 会永久返回 None，整个 DB 层假死。
    // 改为取回内部 Connection 继续用：SQLite 连接本身没有中毒概念，恢复后仍可安全读写。
    let guard = match app.conn.lock() {
        Ok(g) => g,
        Err(poisoned) => {
            log::warn!("recovering poisoned DB mutex");
            poisoned.into_inner()
        }
    };
    Some(f(&guard))
}

fn guard<T>(fallback: T, f: impl FnOnce() -> T) -> T {
    match catch_unwind(AssertUnwindSafe(f)) {
        Ok(v) => v,
        Err(_) => {
            log::error!("native panic caught at JNI boundary");
            fallback
        }
    }
}

fn read_jstring(env: &mut JNIEnv, s: &JString) -> Option<String> {
    env.get_string(s).ok().map(|s| s.into())
}

fn ret_str(env: &mut JNIEnv, s: String) -> jstring {
    env.new_string(s)
        .map(|j| j.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn jbool(b: bool) -> jboolean {
    if b {
        1
    } else {
        0
    }
}

fn empty_page_json() -> String {
    serde_json::to_string(&Page::<Task> {
        items: Vec::new(),
        total: 0,
        has_more: false,
    })
    .unwrap_or_else(|_| "{\"items\":[],\"total\":0,\"hasMore\":false}".into())
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_initDb(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) {
    android_logger::init_once(
        android_logger::Config::default().with_max_level(log::LevelFilter::Debug),
    );
    let p = match read_jstring(&mut env, &path) {
        Some(v) => v,
        None => return,
    };
    let dir = std::path::Path::new(&p)
        .parent()
        .map(|x| x.to_string_lossy().to_string())
        .unwrap_or_else(|| "/data/data/com.infinite.progress/files".into());
    match db::open(&p) {
        Ok(conn) => {
            let _ = DB.set(AppDb {
                conn: Mutex::new(conn),
                path: p,
                dir,
            });
            log::info!("infinite-progress db ready");
        }
        Err(e) => log::error!("db open failed: {}", e),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_queryTasks(
    mut env: JNIEnv,
    _class: JClass,
    query: JString,
) -> jstring {
    let qjson = read_jstring(&mut env, &query).unwrap_or_default();
    let out = guard(empty_page_json(), || {
        let parsed: TaskQuery = serde_json::from_str(&qjson).unwrap_or_default();
        let page = with_conn(|c| db::query_tasks(c, &parsed))
            .and_then(|r| r.ok())
            .unwrap_or(Page {
                items: Vec::new(),
                total: 0,
                has_more: false,
            });
        serde_json::to_string(&page).unwrap_or_else(|_| empty_page_json())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_statsOverview(
    mut env: JNIEnv,
    _class: JClass,
    now_millis: jlong,
) -> jstring {
    let out = guard("{}".to_string(), || {
        with_conn(|c| stats::stats_overview(c, now_millis))
            .and_then(|r| r.ok())
            .map(|o| serde_json::to_string(&o).unwrap_or_else(|_| "{}".into()))
            .unwrap_or_else(|| "{}".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_heatmapBuckets(
    mut env: JNIEnv,
    _class: JClass,
    year: jint,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let days: Vec<DayActivity> =
            with_conn(|c| stats::heatmap_buckets(c, year)).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&days).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_upsertTask(
    mut env: JNIEnv,
    _class: JClass,
    task: JString,
) {
    let json = read_jstring(&mut env, &task).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(t) = serde_json::from_str::<Task>(&json) {
            let _ = with_conn(|c| db::upsert_task(c, &t));
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_completeTask(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
    at: jlong,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::complete_task(c, &idv, at));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_postponeTask(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
    to_date: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let dv = read_jstring(&mut env, &to_date).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::postpone_task(c, &idv, &dv));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_abandonTask(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
    at: jlong,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::abandon_task(c, &idv, at));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_restoreTask(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::restore_task(c, &idv));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_archiveTask(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
    at: jlong,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::archive_task(c, &idv, at));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_unarchiveTask(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::unarchive_task(c, &idv));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_uncompleteTask(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
    at: jlong,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::uncomplete_task(c, &idv, at));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_rollDailyForward(
    mut env: JNIEnv,
    _class: JClass,
    date: JString,
) {
    let d = read_jstring(&mut env, &date).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::roll_daily_forward(c, &d));
    });
}

/// 每日任务逐任务统计（先结算到昨天，再把 Vec<DailyTaskTally> 序列化成 JSON 数组返回）。
#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_dailyTally(
    mut env: JNIEnv,
    _class: JClass,
    now_millis: jlong,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let today = db::local_date_from_millis(now_millis);
        with_conn(|c| {
            let _ = db::settle_daily(c, &today);
            db::daily_tally(c).unwrap_or_default()
        })
        .map(|v| serde_json::to_string(&v).unwrap_or_else(|_| "[]".into()))
        .unwrap_or_else(|| "[]".into())
    });
    ret_str(&mut env, out)
}

/// 数据页「每日任务 · 补签/编辑」：返回每个每日任务已结算窗口内每天的打卡状态 JSON。
#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_dailyTaskEditList(
    mut env: JNIEnv,
    _class: JClass,
    today: JString,
) -> jstring {
    let d = read_jstring(&mut env, &today).unwrap_or_default();
    let out = guard("[]".to_string(), || {
        with_conn(|c| db::daily_task_edit_list(c, &d))
            .and_then(|r| r.ok())
            .map(|v| serde_json::to_string(&v).unwrap_or_else(|_| "[]".into()))
            .unwrap_or_else(|| "[]".into())
    });
    ret_str(&mut env, out)
}

/// 数据页「每日任务 · 补签/编辑」：把某天改成已打卡/未打卡并重算 daily_task_tally。
#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_setDailyDayDone(
    mut env: JNIEnv,
    _class: JClass,
    task_id: JString,
    date: JString,
    done: jboolean,
) -> jboolean {
    let id = read_jstring(&mut env, &task_id).unwrap_or_default();
    let d = read_jstring(&mut env, &date).unwrap_or_default();
    let ok = guard(false, || {
        with_conn(|c| db::set_daily_day_done(c, &id, &d, done != 0))
            .and_then(|r| r.ok())
            .unwrap_or(false)
    });
    jbool(ok)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_logPractice(
    mut env: JNIEnv,
    _class: JClass,
    date: JString,
    seconds: jlong,
) {
    let d = read_jstring(&mut env, &date).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::log_practice(c, &d, seconds));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_practiceSummary(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = guard(
        "{\"totalDays\":0,\"totalSeconds\":0,\"firstDate\":null}".to_string(),
        || {
            with_conn(db::practice_summary)
                .and_then(|r| r.ok())
                .map(|s| serde_json::to_string(&s).unwrap_or_else(|_| "{}".into()))
                .unwrap_or_else(|| "{}".into())
        },
    );
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_practiceDays(
    mut env: JNIEnv,
    _class: JClass,
    year: jint,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let days: Vec<DayActivity> =
            with_conn(|c| db::practice_days(c, year)).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&days).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_listExercises(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let list: Vec<Exercise> =
            with_conn(db::list_exercises).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_upsertExercise(
    mut env: JNIEnv,
    _class: JClass,
    exercise: JString,
) {
    let json = read_jstring(&mut env, &exercise).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(e) = serde_json::from_str::<Exercise>(&json) {
            let _ = with_conn(|c| db::upsert_exercise(c, &e));
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_deleteExercise(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::delete_exercise(c, &idv));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_logWorkout(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
    exercise_id: JString,
    date: JString,
    reps: jlong,
    at: jlong,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let eid = read_jstring(&mut env, &exercise_id).unwrap_or_default();
    let d = read_jstring(&mut env, &date).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::log_workout(c, &idv, &eid, &d, reps, at));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_deleteWorkoutLog(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::delete_workout_log(c, &idv));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_workoutLogs(
    mut env: JNIEnv,
    _class: JClass,
    date: JString,
) -> jstring {
    let d = read_jstring(&mut env, &date).unwrap_or_default();
    let out = guard("[]".to_string(), || {
        let list: Vec<WorkoutEntry> =
            with_conn(|c| db::workout_logs_on(c, &d)).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_logWorkoutRest(
    mut env: JNIEnv,
    _class: JClass,
    exercise_id: JString,
    date: JString,
    at: jlong,
) {
    let eid = read_jstring(&mut env, &exercise_id).unwrap_or_default();
    let d = read_jstring(&mut env, &date).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::log_workout_rest(c, &d, &eid, at));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_workoutDays(
    mut env: JNIEnv,
    _class: JClass,
    year: jint,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let days: Vec<DayActivity> =
            with_conn(|c| db::workout_days(c, year)).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&days).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_workoutSummary(
    mut env: JNIEnv,
    _class: JClass,
    today: JString,
) -> jstring {
    let d = read_jstring(&mut env, &today).unwrap_or_default();
    let out = guard(
        "{\"totalSets\":0,\"totalReps\":0,\"totalDays\":0,\"firstDate\":null,\"todaySets\":0}".to_string(),
        || {
            with_conn(|c| db::workout_summary(c, &d))
                .and_then(|r| r.ok())
                .map(|s| serde_json::to_string(&s).unwrap_or_else(|_| "{}".into()))
                .unwrap_or_else(|| "{}".into())
        },
    );
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_listTop5(
    mut env: JNIEnv,
    _class: JClass,
    date: JString,
) -> jstring {
    let d = read_jstring(&mut env, &date).unwrap_or_default();
    let out = guard("[]".to_string(), || {
        let list: Vec<Top5Event> =
            with_conn(|c| db::list_top5(c, &d)).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_saveTop5(
    mut env: JNIEnv,
    _class: JClass,
    date: JString,
    items_json: JString,
) {
    let d = read_jstring(&mut env, &date).unwrap_or_default();
    let j = read_jstring(&mut env, &items_json).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(items) = serde_json::from_str::<Vec<Top5Event>>(&j) {
            let _ = with_conn(|c| db::save_top5(c, &d, &items));
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_convertTop5(
    mut env: JNIEnv,
    _class: JClass,
    today: JString,
) -> jlong {
    let d = read_jstring(&mut env, &today).unwrap_or_default();
    guard(0, || with_conn(|c| db::convert_top5(c, &d)).and_then(|r| r.ok()).unwrap_or(0))
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_listPlans(
    mut env: JNIEnv,
    _class: JClass,
    exercise_id: JString,
) -> jstring {
    let id = read_jstring(&mut env, &exercise_id).unwrap_or_default();
    let out = guard("[]".to_string(), || {
        let list: Vec<ExercisePlan> =
            with_conn(|c| db::list_plans(c, &id)).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_savePlan(
    mut env: JNIEnv,
    _class: JClass,
    plan_json: JString,
) {
    let json = read_jstring(&mut env, &plan_json).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(p) = serde_json::from_str::<ExercisePlan>(&json) {
            let _ = with_conn(|c| db::save_plan(c, &p));
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_deletePlan(
    mut env: JNIEnv,
    _class: JClass,
    exercise_id: JString,
    week: jlong,
) {
    let id = read_jstring(&mut env, &exercise_id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::delete_plan(c, &id, week));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_deleteTask(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::delete_task(c, &idv));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_clearAll(
    _env: JNIEnv,
    _class: JClass,
) {
    let _ = guard((), || {
        let _ = with_conn(db::clear_all);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_rangeStats(
    mut env: JNIEnv,
    _class: JClass,
    from: JString,
    to: JString,
) -> jstring {
    let f = read_jstring(&mut env, &from).unwrap_or_default();
    let t = read_jstring(&mut env, &to).unwrap_or_default();
    let out = guard("{}".to_string(), || {
        with_conn(|c| stats::range_stats(c, &f, &t))
            .and_then(|r| r.ok())
            .map(|v| serde_json::to_string(&v).unwrap_or_else(|_| "{}".into()))
            .unwrap_or_else(|| "{}".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_saveOmikuji(
    mut env: JNIEnv,
    _class: JClass,
    draw_json: JString,
) {
    let json = read_jstring(&mut env, &draw_json).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(d) = serde_json::from_str::<OmikujiDraw>(&json) {
            let _ = with_conn(|c| db::save_omikuji(c, &d));
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_listOmikuji(
    mut env: JNIEnv,
    _class: JClass,
    limit: jlong,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let list: Vec<OmikujiDraw> = with_conn(|c| db::list_omikuji(c, limit))
            .and_then(|r| r.ok())
            .unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_clearOmikuji(
    _env: JNIEnv,
    _class: JClass,
) {
    let _ = guard((), || {
        let _ = with_conn(db::clear_omikuji);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_drawOmikuji(
    mut env: JNIEnv,
    _class: JClass,
    args_json: JString,
) -> jstring {
    let json = read_jstring(&mut env, &args_json).unwrap_or_default();
    let out = guard("{}".to_string(), || {
        let v: serde_json::Value = serde_json::from_str(&json).unwrap_or_else(|_| serde_json::json!({}));
        let count = v.get("count").and_then(|x| x.as_i64()).unwrap_or(1);
        let pity = v.get("pity").and_then(|x| x.as_i64()).unwrap_or(0);
        let threshold = v.get("threshold").and_then(|x| x.as_i64()).unwrap_or(10);
        let now = v.get("now").and_then(|x| x.as_i64()).unwrap_or_else(db::now_millis);
        match with_conn(|c| db::draw_omikuji(c, count, pity, threshold, now)) {
            Some(Ok((draws, next))) => serde_json::json!({ "draws": draws, "pity": next }).to_string(),
            _ => "{}".to_string(),
        }
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_dataStats(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = guard("{}".to_string(), || {
        with_conn(db::data_stats)
            .and_then(|r| r.ok())
            .map(|v| v.to_string())
            .unwrap_or_else(|| "{}".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_schemaVersion(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    guard(db::CURRENT_SCHEMA, || {
        with_conn(|c| {
            c.query_row("PRAGMA user_version", [], |r| r.get::<_, i32>(0))
                .unwrap_or(db::CURRENT_SCHEMA)
        })
        .unwrap_or(db::CURRENT_SCHEMA)
    })
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_exportTo(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    settings_json: JString,
) -> jboolean {
    let out = read_jstring(&mut env, &path).unwrap_or_default();
    let settings = read_jstring(&mut env, &settings_json).unwrap_or_else(|| "{}".into());
    guard(0, || {
        let app = match db() {
            Some(a) => a,
            None => return 0,
        };
        jbool(export::export(&app.path, &out, &settings).is_ok())
    })
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_importFrom(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    let inp = read_jstring(&mut env, &path).unwrap_or_default();
    guard(0, || {
        let app = match db() {
            Some(a) => a,
            None => return 0,
        };
        let r = with_conn(|c| export::import(c, &inp, &app.dir));
        jbool(matches!(r, Some(Ok(()))))
    })
}

// ---- 番茄钟（schema v15） ----

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_pomodoroSaveState(
    mut env: JNIEnv,
    _class: JClass,
    state_json: JString,
) {
    let json = read_jstring(&mut env, &state_json).unwrap_or_else(|| "{}".into());
    let _ = guard((), || {
        let _ = with_conn(|c| db::pomodoro_save_state(c, &json));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_pomodoroLoadState(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = guard("{}".to_string(), || {
        with_conn(db::pomodoro_load_state)
            .and_then(|r| r.ok())
            .unwrap_or_else(|| "{}".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_pomodoroAppendRecord(
    mut env: JNIEnv,
    _class: JClass,
    record_json: JString,
    max: jlong,
) {
    let json = read_jstring(&mut env, &record_json).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::pomodoro_append_record(c, &json, max));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_pomodoroListRecords(
    mut env: JNIEnv,
    _class: JClass,
    limit: jlong,
) -> jstring {
    let out = guard("[]".to_string(), || {
        with_conn(|c| db::pomodoro_list_records(c, limit))
            .and_then(|r| r.ok())
            .unwrap_or_else(|| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_pomodoroAggSummary(
    mut env: JNIEnv,
    _class: JClass,
    from: JString,
    to: JString,
) -> jstring {
    let from_s = read_jstring(&mut env, &from).unwrap_or_else(|| "0000-01-01".into());
    let to_s = read_jstring(&mut env, &to).unwrap_or_else(|| "9999-12-31".into());
    let out = guard("{}".to_string(), || {
        with_conn(|c| db::pomodoro_agg_summary(c, &from_s, &to_s))
            .and_then(|r| r.ok())
            .map(|v| v.to_string())
            .unwrap_or_else(|| "{}".into())
    });
    ret_str(&mut env, out)
}

// ---- 主页框架面板（schema v17）：SOP / PEST·SWOT / 4P ----

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_frameworkGetState(
    mut env: JNIEnv,
    _class: JClass,
    key: JString,
) -> jstring {
    let k = read_jstring(&mut env, &key).unwrap_or_default();
    let out = guard(String::new(), || {
        with_conn(|c| db::framework_state_get(c, &k))
            .and_then(|r| r.ok())
            .flatten()
            .unwrap_or_default()
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_frameworkSetState(
    mut env: JNIEnv,
    _class: JClass,
    key: JString,
    value: JString,
) {
    let k = read_jstring(&mut env, &key).unwrap_or_default();
    let v = read_jstring(&mut env, &value).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::framework_state_set(c, &k, &v));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_frameworkIsEmpty(
    _env: JNIEnv,
    _class: JClass,
) -> jboolean {
    guard(0, || {
        jbool(
            with_conn(db::framework_is_empty)
                .and_then(|r| r.ok())
                .unwrap_or(false),
        )
    })
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_sopList(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let list: Vec<SopItem> =
            with_conn(db::list_sop_items).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_sopUpsert(
    mut env: JNIEnv,
    _class: JClass,
    item_json: JString,
) {
    let json = read_jstring(&mut env, &item_json).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(item) = serde_json::from_str::<SopItem>(&json) {
            let _ = with_conn(|c| db::upsert_sop_item(c, &item));
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_sopDelete(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::delete_sop_item(c, &idv));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_sopListLogs(
    mut env: JNIEnv,
    _class: JClass,
    from: JString,
    to: JString,
) -> jstring {
    let f = read_jstring(&mut env, &from).unwrap_or_else(|| "0000-01-01".into());
    let t = read_jstring(&mut env, &to).unwrap_or_else(|| "9999-12-31".into());
    let out = guard("[]".to_string(), || {
        let list: Vec<SopLog> =
            with_conn(|c| db::list_sop_logs(c, &f, &t)).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_sopSaveLog(
    mut env: JNIEnv,
    _class: JClass,
    log_json: JString,
) {
    let json = read_jstring(&mut env, &log_json).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(log) = serde_json::from_str::<SopLog>(&json) {
            let _ = with_conn(|c| db::save_sop_log(c, &log));
        }
    });
}

// ---- 日记（schema v19）：diary_entry ----

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_diaryList(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let list: Vec<DiaryEntry> =
            with_conn(db::list_diary_entries).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_diaryListByDate(
    mut env: JNIEnv,
    _class: JClass,
    date: JString,
) -> jstring {
    let d = read_jstring(&mut env, &date).unwrap_or_default();
    let out = guard("[]".to_string(), || {
        let list: Vec<DiaryEntry> = with_conn(|c| db::list_diary_entries_on(c, &d))
            .and_then(|r| r.ok())
            .unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_diaryUpsert(
    mut env: JNIEnv,
    _class: JClass,
    entry_json: JString,
) {
    let json = read_jstring(&mut env, &entry_json).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(e) = serde_json::from_str::<DiaryEntry>(&json) {
            let _ = with_conn(|c| db::upsert_diary_entry(c, &e));
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_diaryDelete(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::delete_diary_entry(c, &idv));
    });
}

// ---- 隐藏打卡（schema v19）：hidden_checkin_item / hidden_checkin_log ----

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_hiddenCheckinList(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let list: Vec<HiddenCheckinItem> =
            with_conn(db::list_hidden_checkin_items).and_then(|r| r.ok()).unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_hiddenCheckinUpsert(
    mut env: JNIEnv,
    _class: JClass,
    item_json: JString,
) {
    let json = read_jstring(&mut env, &item_json).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(item) = serde_json::from_str::<HiddenCheckinItem>(&json) {
            let _ = with_conn(|c| db::upsert_hidden_checkin_item(c, &item));
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_hiddenCheckinDelete(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::delete_hidden_checkin_item(c, &idv));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_hiddenCheckinLogs(
    mut env: JNIEnv,
    _class: JClass,
    item_id: JString,
    from: JString,
    to: JString,
) -> jstring {
    let item = read_jstring(&mut env, &item_id).unwrap_or_default();
    let f = read_jstring(&mut env, &from).unwrap_or_else(|| "0000-01-01".into());
    let t = read_jstring(&mut env, &to).unwrap_or_else(|| "9999-12-31".into());
    let out = guard("[]".to_string(), || {
        let list: Vec<HiddenCheckinLog> = with_conn(|c| db::list_hidden_checkin_logs(c, &item, &f, &t))
            .and_then(|r| r.ok())
            .unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_hiddenCheckinSaveLog(
    mut env: JNIEnv,
    _class: JClass,
    log_json: JString,
) {
    let json = read_jstring(&mut env, &log_json).unwrap_or_default();
    let _ = guard((), || {
        if let Ok(log) = serde_json::from_str::<HiddenCheckinLog>(&json) {
            let _ = with_conn(|c| db::save_hidden_checkin_log(c, &log));
        }
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_hiddenCheckinDeleteLog(
    mut env: JNIEnv,
    _class: JClass,
    id: JString,
) {
    let idv = read_jstring(&mut env, &id).unwrap_or_default();
    let _ = guard((), || {
        let _ = with_conn(|c| db::delete_hidden_checkin_log(c, &idv));
    });
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_hiddenCheckinLastLog(
    mut env: JNIEnv,
    _class: JClass,
    item_id: JString,
) -> jstring {
    let item = read_jstring(&mut env, &item_id).unwrap_or_default();
    let out = guard(String::new(), || {
        with_conn(|c| db::last_hidden_checkin_log(c, &item))
            .and_then(|r| r.ok())
            .flatten()
            .map(|l| serde_json::to_string(&l).unwrap_or_default())
            .unwrap_or_default()
    });
    ret_str(&mut env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_infinite_progress_rust_NativeBridge_hiddenCheckinDays(
    mut env: JNIEnv,
    _class: JClass,
    year: jint,
) -> jstring {
    let out = guard("[]".to_string(), || {
        let list: Vec<DayActivity> = with_conn(|c| db::hidden_checkin_days(c, year as i32))
            .and_then(|r| r.ok())
            .unwrap_or_default();
        serde_json::to_string(&list).unwrap_or_else(|_| "[]".into())
    });
    ret_str(&mut env, out)
}
