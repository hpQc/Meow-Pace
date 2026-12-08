# 喵步同行 · Meow Pace · 今日工作台（Android）

一个本地优先的「今日工作台」安卓 App：打开就看到今天该做什么，能打卡、记练习/训练、番茄专注、回顾热力图；不做账号体系、不联网存数据，数据全在本机 SQLite，可导出/导入。
原生 **Rust（核心逻辑 + 数据层，JNI）+ Jetpack Compose / Material3（UI）**，非网页套壳。

## 功能简介
- **今日工作台**：问候 / 日期 / 今日完成率、贴片卡片、热力图、今日待办、归档 / 已放弃；顶部下拉刷新；检测到新版本时显示 NEW（点进关于）。
- **打卡与待办**：长期目标 / 今天打卡（长按拖动排序）→ 明日 TOP5 → 每日任务（逐任务「已完成 / 逾期」统计）→ 逾期 / 未来 / 已完成 / 归档 / 已放弃；任务详情（等级 + 备注，可复制）。
- **练习**：节拍器（BPM 轮盘 / 拍号 / 细分 / Tap tempo）+ 运动打卡（动作、按周计划、训练计时、隔天做）。
- **番茄闹钟**：任务导向番茄钟——选任务专注、番茄计入所选任务、勾选完成、可把大任务内部临时拆成子任务（带备注）、记录 / 统计、背景音、通知。
- **更多**：每日抽签（3D WebView）、番茄闹钟、设置、数据（只读区间汇总）、GitHub 留言板、关于（检查更新 / GitHub 仓库入口）。
- **小组件**：2×2 桌面 / 负一屏小组件，日 / 夜双配色，按尺寸自适应任务数。

## 技术栈
- Kotlin 2.0 / AGP 8.7 / Gradle 8.9，compileSdk 35，minSdk 26，仅 arm64-v8a
- Jetpack Compose（BOM 2024.09.03）+ Material3 + navigation-compose（Predictive Back）
- Rust（`rusqlite` bundled + `jni`）→ `libinterstellar.so`
- Coil3（图片缓存）、DataStore（设置）
- 包名（applicationId）：`top.qwqsky.index`（namespace 仍 `com.infinite.progress`，以保住 R/BuildConfig 与 JNI 符号）；当前版本 **0.4.6（versionCode 16）**

## 文档
- 开发过程 / 版本演进 / 已知限制：[`docs/开发过程-喵步同行.md`](docs/开发过程-喵步同行.md)
- 历史流水账（旧）：[`docs/progress/PROGRESS.md`](docs/progress/PROGRESS.md)
- 隐私与上传须知（禁止提交密钥）：[`SECURITY.md`](SECURITY.md)

## 目录
```
app/src/main/java/com/infinite/progress/
  MainActivity.kt / AppRoot.kt / AppNavHost.kt / AppBootstrap.kt / InfiniteApp.kt
  rust/NativeBridge.kt            # JNI 声明
  data/                           # 模型、Repository、DataStore、导出导入、番茄钟、更新检查
  ui/theme|nav|component|icons|screen/...   # 全部界面（Compose）
rust/                             # cargo 工程（model/db/stats/export/lib）
docs/                             # 开发过程、规格对照、UI 文案、进度、截图
```

## 构建（需要完整工具链的机器）
1. 安装 Android Studio（含 JDK17、SDK/NDK）、Rust（rustup + `aarch64-linux-android`）。
2. 编译 Rust 并放入 jniLibs：`pwsh scripts/build-rust.ps1`
3. 组装 APK：`./gradlew :app:assembleRelease`（或 Android Studio Run）。

> 本机工具链：`D:\AIWork\toolchain`（JDK17 / Gradle8.9 / SDK35 / NDK r27 / Rust(gnu)+android target / MinGW）。
> 常用命令：`cmd /c D:\AIWork\toolchain\build.bat :app:assembleRelease`、`:app:testDebugUnitTest`；Rust 单测在 `rust/` 下 `cargo test`。

## 数据与签名
> 数据存储：`context.filesDir/app.db`（升级/覆盖安装不丢），设置存 DataStore；`PRAGMA user_version` 版本化迁移、禁 DROP；导出/导入经 SAF。
> Release 签名：`keystore.properties` + `keystore/infinite-release.jks`（均已在 `.gitignore` 排除、不入库；缺失时 release 回退不签名）。
