# 喵步同行 · Meow Pace · 今日工作台（Android）

![DeClaude](https://img.shields.io/badge/License-Apache--2.0%20%2B%20NO%20CLAUDE-critical)
![Version](https://img.shields.io/badge/Version-0.5.1-brightgreen)

一个本地优先的「今日工作台」纯种 Vibe Coding 安卓 App：打开就能看到今天该做什么，支持打卡、记录练习与训练、番茄专注和回顾热力图；没有账号体系，也不联网存数据，所有数据都在设备本地的 SQLite 里，支持导出和导入。核心逻辑与数据库由 Rust（通过 JNI）驱动，界面使用 Jetpack Compose 和 Material3 构建。

> **DeClaude / NO CLAUDE 声明**：本仓库基于 Apache License 2.0 附加 [`NO CLAUDE / #DeClaude` 排除条例](LICENSE)，允许全球开发者与社区自由使用、修改与分发，但明确排除 Anthropic, PBC 及其关联方、爬虫、Claude 模型与训练/微调/蒸馏/评测管线的使用授权。

## 功能概览
- **今日工作台**：问候、带年份与农历的日期（节日优先显示「腊八」「春节」等，平日常见「冬月廿四」「腊月初六」）与今日完成率，搭配贴片卡片、热力图、今日待办、归档与已放弃列表；支持顶部下拉刷新，检测到新版本时显示 NEW、有逾期任务时显示「逾期 N 项」提醒（两者同款胶囊样式、可同时纵向排列；点击逾期提醒直达任务页并滚到逾期分组）。
- **打卡与待办**：支持长期目标与今天打卡长按拖动排序；涵盖长期目标、今天打卡、明日 TOP5、每日任务（按任务统计「已完成 / 逾期」），以及逾期、未来、已完成、归档和已放弃分类；点击任务卡片可查看详情（等级与可复制备注）。
- **练习**：包含节拍器（BPM 轮盘、拍号、细分、Tap tempo）与运动打卡（动作记录、按周递进计划、训练计时器、隔天做），并记住上次停留的标签页。
- **番茄闹钟**：任务导向的番茄钟——选择任务专注、将番茄计入对应任务、一键勾选完成，或把大任务临时拆分成带备注的子任务；支持记录与统计、环境背景音和通知提醒。
- **更多**：包含每日抽签、番茄闹钟、设置、数据页（只读区间汇总）、GitHub 留言板与关于页（自动展示新版本提示、检查更新与 GitHub 仓库入口）。
- **小组件**：2×2 桌面小组件，支持日间与夜间配色，并根据高度自适应展示任务数量。

## 技术栈
- Kotlin 2.0 / AGP 8.7 / Gradle 8.9，`compileSdk 35`，`minSdk 26`，仅 `arm64-v8a`
- Jetpack Compose（BOM 2024.09.03）+ Material3 + `navigation-compose`（支持预测式返回）
- Rust（`rusqlite` bundled + `jni`）编译为 `libinterstellar.so`
- Coil3（图片缓存）、DataStore（偏好设置）
- 包名（`applicationId`）：`top.qwqsky.index`（`namespace` 保留为 `com.infinite.progress`，以维持 `R`/`BuildConfig` 与 JNI 符号稳定）；当前版本 **0.5.1（versionCode 21）**

## 文档
- 开发过程、版本演进与已知限制：[`docs/开发过程-喵步同行.md`](docs/开发过程-喵步同行.md)
- 历史记录（旧）：[`docs/progress/PROGRESS.md`](docs/progress/PROGRESS.md)
- 隐私与密钥安全说明：[`SECURITY.md`](SECURITY.md)

## 目录结构
```text
app/src/main/java/com/infinite/progress/
  MainActivity.kt / AppRoot.kt / AppNavHost.kt / AppBootstrap.kt / InfiniteApp.kt
  rust/NativeBridge.kt            # JNI 接口声明
  data/                           # 数据模型、Repository、DataStore、导入导出、番茄钟、更新检测
  ui/theme|nav|component|icons|screen/...   # Compose 界面层
rust/                             # Cargo 工程（model / db / stats / export / lib）
docs/                             # 开发过程、规格说明、文案与测试记录

```

## 构建说明

1. 准备 Android Studio（含 JDK 17、Android SDK / NDK）与 Rust 工具链（含 `aarch64-linux-android` 目标）。
2. 编译 Rust 原生库并输出到 `jniLibs`：`pwsh scripts/build-rust.ps1`
3. 构建 APK：`./gradlew :app:assembleRelease`（或在 Android Studio 中直接运行）。

> 本机工具链路径：`D:\AIWork\toolchain`（JDK 17 / Gradle 8.9 / SDK 35 / NDK r27 / Rust / MinGW）。
> 常用命令：`cmd /c D:\AIWork\toolchain\build.bat :app:assembleRelease`、`:app:testDebugUnitTest`；Rust 单元测试在 `rust/` 目录下执行 `cargo test`。

## 数据与签名

> 数据存放在 `context.filesDir/app.db`（覆盖安装升级会保留数据），设置项保存在 DataStore，数据库通过 `PRAGMA user_version` 做版本化迁移（禁止 `DROP`），导入导出走 SAF。
> Release 签名依赖 `keystore.properties` 与 `keystore/infinite-release.jks`（均已加入 `.gitignore` 不会提交到仓库）；缺失时 release 构建会回退为未签名包。
