# DSH / 其他 Agent 插件式联动面板 · 设计方案（只读梳理）

> 对应 0.4.9 需求批次 **任务 4**。本次只做只读梳理与方案，**未改任何业务代码**，待确认后再实施。
> 日期：2026-12-20

## 1. 目标

参考「插件市场」的模式，在 App 内提供插件入口；点开后打开新面板，可与 DSH（或预留其他 Agent）
联动显示任务，并支持一定程度上完成任务或写入任务。

## 2. 现有能力梳理（只读）

### 2.1 任务数据层（唯一写入口）

`data/TaskRepository.kt` 的 `TaskRepository` 接口是全 App 唯一任务写入入口（注释：首页快捷打卡
与打卡页 CRUD 全部走此接口，禁止各页各写一套）：

| 能力 | 方法 | 说明 |
|---|---|---|
| 全量快照 | `val allTasks: StateFlow<List<Task>>` | 内存里派生分组，不重复跨 JNI |
| 按条件读 | `observeTasks(TaskQuery): Flow<List<Task>>` | 内存过滤，字段与 Rust `TaskQuery` 一致 |
| 读取单个 | `suspend fun getById(id): Task?` | |
| 新建/编辑 | `suspend fun create(task: Task)` | 全字段 `upsert_task`（按 id 覆盖） |
| 完成 | `suspend fun complete(id)` | 每日任务只改 `lastDoneDate`，普通任务改 `status=COMPLETED` + `completedAt`；写 `checkin` 与 `task_log` |
| 撤回 | `suspend fun uncomplete(id)` | 删 checkin、清 lastDoneDate |
| 改时间 | `suspend fun postpone(id)` | 把 planDate 改成今天（=`DateUtils.today()`，04:00 逻辑日） |
| 其它 | `abandon/restore/archive/unarchive/delete/reorder` | 删除会级联删 checkin/task_log/daily_task_tally |
| 统计 | `statsOverview()`, `dailyTally()` → `List<DailyTaskTally>`, `heatmap(year)` | |
| 跨天 | `rollDaily()` → NativeBridge.rollDailyForward(today) | 每日必做结算到 `daily_task_tally` |

`data/model/Models.kt` 的 `Task`：`id, title, note, priority, planDate, dueAt, createdAt,
status, completedAt, archivedAt, abandonedAt, tags, linkedPrevId, daily, lastDoneDate,
planEndDate, sort`。`TaskStatus = ACTIVE / COMPLETED / ARCHIVED / ABANDONED`；
`TaskQuery` 支持 `statuses / planDateEq / planDateFrom / planDateTo / keyword / rangeFrom /
rangeTo / dailyOnly / limit / offset`。

### 2.2 Rust JNI 边界（`rust/src/lib.rs` ↔ `rust/NativeBridge.kt`）

- 跨 JNI 只传 **JSON 字符串**（Kotlin `AppJson`：encodeDefaults=true、camelCase；Rust 结构体
  `#[serde(rename_all = "camelCase")]`），枚举 `SCREAMING_SNAKE_CASE`。
- 任务相关导出：`queryTasks(queryJson)`、`upsertTask(taskJson)`、`completeTask(id, at)`、
  `uncompleteTask(id, at)`、`rollDailyForward(date)`、`postponeTask(id,toDate)`、
  `abandonTask / restoreTask / archiveTask / unarchiveTask / deleteTask`、`clearAll`、
  `dailyTally(nowMillis)`、`statsOverview(nowMillis)`、`heatmapBuckets(year)`、`rangeStats(from,to)` 等。
- 数据层内部：`rust/src/db.rs`（rusqlite，schema v18），`AppDb.conn: Mutex<Connection>`；
  所有入口 `guard(...)` 捕 panic 不跨 FFI；`NativeBridge.available` 指示 .so 是否加载成功。
- **没有任何 HTTP / RPC 的对外任务接口**：现有导出/导入只走文件 zip（`exportTo/importFrom`）和
  系统分享面板。「插件」没有可挂的现成 API，需要新设计一层。

### 2.3 网络 / 局域网能力

- `AndroidManifest.xml` 已有 `INTERNET`、`ACCESS_NETWORK_STATE` 权限。全 App 的 OkHttpClient 在
  `util/Http.kt`；现有外网只用于 GitHub 留言板（Giscus GraphQL）、GitHub 头像、更新检查。
- **`data/LanShareManager.kt`**（可复用的最接近实现）：
  - 发送端 `start(): Result<Session>` 调 `ExportImportManager.exportTo` 出临时 zip，然后
    `ServerSocket(0)` 监听 `0.0.0.0` **随机端口**，6 位数字 `token`，只有
    `GET /backup?token=xxxxxx` 才返回 `application/zip`，其余 403。
  - 接收端 `receive(hostOrUrl, token)` 用 `HttpURLConnection` 下载 zip → `exportImportManager.importFrom`。
  - `findLanIpv4()` 枚举 `NetworkInterface` 挑私有网段 IPv4（192.168 优先）；`buildShareUrl` 补全 URL。
  - 生命周期：`Session.stop()` 关闭 `ServerSocket`、cancel Job、删临时 zip；无保活/前台服务。
  - 局限：明文 HTTP、token 放 query、只读导出、一次性会话、没有服务发现（需手输 IP:端口 或二维码，
    现有 `QrCode.kt` 可复用）。
- 没有 WebView JS 桥 → 原生（`CatOverlay` 的 JS bridge 只是猫猫拦截页专用，不走任务数据）。
- 无账号、无云同步、数据只在设备本地 `app.db`（debug 为 `app_test.db`）。

### 2.4 已有 UI / 导航约定

- 二级页统一 `AppNavHost` 的 `openSecondary(Routes.XXX)` 单层压栈 + `predictive back` 双层过渡。
- 「更多」页 `MoreScreen.kt` 是二级页入口列表；「设置」`SettingsScreen.kt` 用 `SettingsGroup`。
- 容器变换浮层 `ContainerTransformOverlay`、`RangeChips`、`CollapsibleSection` 等可复用组件。
- 新建二级页：`Routes.kt` 加常量 → `AppNavHost.kt` 加 `composable(...)` 分支 → 页面 Compose。

## 3. 方案设计

### 3.1 插件模型（参考插件市场）

以「内置插件 + 可选外部 Agent」的注册表为核心，不做 APK 级动态下载（保持本地优先、不给供应链风险）：

```
AgentPlugin {
  id: "dsh"                      // 稳定 id
  displayName: "DSH"
  description / version / icon
  protocol: HTTP_LAN | MARKDOWN_FILE | ...
  capabilities: [TASK_READ, TASK_COMPLETE, TASK_WRITE, STATS_READ]
  enabled: Boolean               // 默认关闭，需用户打开
  scope settings: readTasks, completeTasks, createTasks ...
}
```

- 内置 `DSH` 插件为第一种实现；`AgentPluginRegistry` 暴露 `list(): List<AgentPlugin>` 与
  `setEnabled(id, Boolean)`，后续其他 Agent 只需实现同一 `AgentPlugin` 接口并登记。
- 「插件市场」列表页（新 `AgentPluginMarketScreen`，从「更多」页入口进）：卡片显示插件名、
  状态（未启用 / 已连接）、权限开关、「打开面板」；点卡片 → 该插件的联动面板（新 `AgentPluginPanelScreen`）。
- 配置存 `appDataStore`（`SettingsRepository` 新增 `agentPluginEnabled:*`、`agentPluginToken`、
  `agentPluginPort` 等键；不碰 SQLite schema，避免为了 UI 配置升 schema；若要留审计日志再另议 v19）。
  开启时需要用户显式确认「允许本机/局域网上的程序读写任务」。

### 3.2 联动协议（第一版：本地局域网 HTTP，复用 LanShare 模式）

```
AgentPluginBridge (前台 Service/协程，默认 127.0.0.1 或 0.0.0.0:随机端口)
  GET  /agent/v1/ping                 → {protocol:"dsh-agent-bridge", protocolVersion:1, app:"喵步同行"}
  GET  /agent/v1/tasks?from=&to=&status=&limit=
  GET  /agent/v1/tasks/{id}
  POST /agent/v1/tasks                → 新建任务（幂等键 X-Request-Id）
  POST /agent/v1/tasks/{id}/complete  → 打卡完成
  POST /agent/v1/tasks/{id}/uncomplete→ 撤回
  PATCH /agent/v1/tasks/{id}          → 只允许 title/note/priority/planDate/tags
  GET  /agent/v1/daily-tally          → 每日任务统计
```

- 认证：每次开启生成随机 token，`Authorization: Bearer <token>`（或 `?token=` 兼容）；所有端点
  强制校验；token 只在本地展示 + 二维码（复用 `QrCode.kt`），可一键轮换。
- 安全边界：绑定 `0.0.0.0` 要限私有网段（同 `findLanIpv4` 的 10/172.16/192.168 判断），只
  监听已开启的插件；默认只读；`TASK_COMPLETE`、`TASK_WRITE` 是独立权限开关；只写不删（不暴露
  `deleteTask` / `clearAll` / `importFrom`）；所有操作走 `TaskRepository`（严守唯一写入口），
  并记一条本地审计（时间 / 来源 / 动作 / 结果，最多 200 条环形）。
- 协议层：JSON、UTF-8、`camelCase`（与现有 `AppJson` 一致）；失败返回 `{error:{code,message}}`；
  `X-Request-Id` 去重（24h 窗口，内存即可）。
- 备选（不做第一版）：手动导入/导出 JSON 文件；DSH 主动轮询本机 `127.0.0.1` 端口；或走
  Android 分享 Intent / 剪贴板。云中继需账号，与「不联网存数据」定位冲突，不采用。

### 3.3 任务读写接口映射

读：`queryTasks(TaskQuery)` 已有全部条件 → 直接序列化 `Page<Task>` 返回（camelCase，
`hasMore` / `total` / `items`）。默认 `limit<=200`，`statuses=[ACTIVE, COMPLETED]`，按
`planDate` 倒序（与 `query_tasks` 的 SQL 排序一致）。
写：
| Agent 动作 | 内部调用 | 约束 |
|---|---|---|
| 新建任务 | `taskRepository.create(Task(id=uuid, title=..., planDate=今天, createdAt=now))` | 必填 `title`、`planDate`；默认 `priority=MEDIUM`、`status=ACTIVE`；`daily` 可选 |
| 完成任务 | `taskRepository.complete(id)` | 每日任务走 `lastDoneDate`（v18 起不写「已完成」快照，只进 `daily_task_tally`）|
| 撤回 | `taskRepository.uncomplete(id)` | 需要 `TASK_COMPLETE` |
| 改标题/备注/日期 | `taskRepository.create(task.copy(...))` | 字段白名单 |
禁止：`deleteTask`、`clearAll`、`importFrom`（插件不碰破坏性操作）。

### 3.4 UI 面板结构

1. 入口：「更多」页新增「Agent 插件 / 联动」一行（`Routes.AGENT_PLUGINS`，`openSecondary`）→
   **插件市场** `AgentPluginMarketScreen`：内置 DSH 卡片（启用开关、连接状态、权限 chips、最近活动）。
2. 点卡片 → **DSH 联动面板** `AgentPluginPanelScreen`：
   - 顶部状态区：插件名 / 已启用 / 地址 `http://<lan-ip>:<port>` / token（可复制、可轮换）/ QR 码。
   - 权限区：`允许读取任务`、`允许完成任务`、`允许写入任务` 三个 Switch（默认关）。
   - 任务区：今天/范围内任务列表（复用 `TaskRow` 外观），每行右侧「完成」按钮；顶部可新建。
   - 活动区：最近 20 条联动操作记录（时间 · agent · 动作 · 结果）。
3. 空态/异常：插件未启用 → 引导；端口占用/无网 → 明确提示可重试；无权限 → 403 提示。
4. 主题：沿用现有 `DashboardCard`/`surfaceContainer` 24dp 圆角 / MaterialTheme（明暗/纯黑/莫奈）。

### 3.5 涉及的新增文件（实施阶段，非本次）

```
data/agent/AgentPlugin.kt          插件 manifest + registry
data/agent/AgentPluginBridge.kt    ServerSocket + token + JSON 路由（复用 LanShare 模式）
data/agent/AgentPluginAudit.kt      环形审计日志
ui/screen/agent/AgentPluginMarketScreen.kt
ui/screen/agent/AgentPluginPanelScreen.kt
ui/screen/agent/AgentPluginViewModel.kt
（Routes.AGENT_PLUGINS、AppNavHost 一条 composable、MoreScreen 一行）
```
不新增 SQLite 表/不升 schema（v18 已完成本批其他需求）；如需持久化审计日志再单独评估 v19。

## 4. 待确认的问题（实施前必须回）

1. DSH 与手机是否同一局域网、是否接受手机端起 HTTP 服务 + 手动 IP/二维码配对？（或 DSH 主动推）
2. 第一版权限范围：是否只允许「读 + 完成任务」，还是同时开放「写入新建任务」？是否要删除？
3. token 是否需要用户每次手动确认/轮换，还是开启时自动生成即授权？
4. 「插件市场」是否需要可安装的外部插件 manifest（会引入网络下载/签名校验），还是只做内置列表？
5. 是否允许 `0.0.0.0` 监听（同 Wi-Fi 可访问）还是只 `127.0.0.1`（需 adb reverse / 同机）？

## 5. 结论

现有 `TaskRepository` + Rust JNI 已提供完整的任务读写能力（`TaskQuery` / `Task` / `completeTask` /
`upsertTask`），`LanShareManager` 的 `ServerSocket(0) + token + 局域网 IPv4` 是现成的可复用模式；
按「插件注册表 → 本地 HTTP 桥 → 任务读写白名单 → 联动面板 UI」四步落地即可。
本次仅出方案，**未修改业务代码**；请确认上述问题后再进入实施。
