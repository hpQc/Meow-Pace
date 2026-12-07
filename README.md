# 喵步同行 · Meow Pace · 今日工作台（Android）

按 `docs/无限进步-开发文档-v0.3/`（总纲 + 6 分册 + 数据契约）实现的安卓 App。
原生 **Rust（核心逻辑 + 数据层，JNI）+ Jetpack Compose / Material3（UI）**，非网页套壳。
四主题（日间白 / 夜间深灰 / 纯黑 AMOLED / 莫奈）、底部悬浮胶囊导航（Q 弹指示器）、
今日工作台 + 任务四态生命周期 + GitHub 热力图 + 两段式启动动画（像素字「喵步同行」）。

## 技术栈
- Kotlin 2.0 / AGP 8.7 / Gradle 8.9，compileSdk 35，minSdk 26，仅 arm64-v8a
- Jetpack Compose（BOM 2024.09.03）+ Material3 + navigation-compose 2.8（Predictive Back）
- Rust（`rusqlite` bundled + `jni` 0.21）→ `librust` 产物 `libinterstellar.so`
- Coil3（图片缓存 + 懒加载）、DataStore（设置/配置）
- 应用包名（applicationId）：`top.qwqsky.index`（**namespace 仍为 `com.infinite.progress`**，以保住 R/BuildConfig 与 Rust JNI 符号不变）；当前版本 **0.4.0**（versionCode 8）

## 目录
```
app/src/main/java/com/infinite/progress/
  MainActivity.kt / AppRoot.kt / AppNavHost.kt / AppBootstrap.kt / InfiniteApp.kt
  rust/NativeBridge.kt              # JNI 声明（01 §8）
  data/                             # 模型、Repository、DataStore、导出导入
  ui/theme|nav|component|icons|splash|screen/...
rust/                               # cargo 工程（model/db/stats/export/lib）
docs/progress/                      # 开发进度文档（每累计 1e8 Token 一份）
```

## 构建（需要完整工具链的机器）
1. 安装 Android Studio（含 JDK17、SDK/NDK）、Rust（rustup + `aarch64-linux-android`）、`cargo-ndk`。
2. 生成/更新 Gradle Wrapper（仓库未含 gradlew 二进制）：`gradle wrapper --gradle-version 8.9`。
3. 编译 Rust 并按 arm64-v8a 放入 jniLibs：
   `pwsh scripts/build-rust.ps1`
   产物：`app/src/main/jniLibs/arm64-v8a/libinterstellar.so`
4. 组装 APK：`./gradlew :app:assembleDebug`（或 Android Studio Run）。

> 数据存储位置：`context.filesDir/app.db`（升级/覆盖安装不丢），设置存 DataStore。
> 升级不丢：`PRAGMA user_version` 版本化迁移，禁 DROP；导出/导入经 SAF。

## 实际构建（本机已验证，2026-12-02）
工具链已装在 `D:\AIWork\toolchain`（JDK17 / Gradle8.9 / Android SDK 35 / NDK r27 / Rust(gnu)+android target / MinGW）。
- Kotlin/APK：`cmd /c D:\AIWork\toolchain\build.bat :app:assembleDebug`（或 `:app:assembleRelease`）
- 原生库：`powershell -File scripts\build-rust.ps1`
- 单测：`build.bat :app:testDebugUnitTest`；Rust：在 rust/ 下 `cargo test`

产物：
- `app/build/outputs/apk/debug/app-debug.apk`（含 `lib/arm64-v8a/libinterstellar.so`）
- `app/build/outputs/apk/release/app-release.apk`（R8，**已用正式 keystore 签名**）

> Release 签名：`keystore.properties`（含 `storeFile/storePassword/keyAlias/keyPassword`）+ `keystore/infinite-release.jks`，两者均已在 `.gitignore` 中排除、不入库；缺失时 release 回退为不签名。包名（applicationId）已改为 `top.qwqsky.index`，与旧包 `com.infinite.progress` 是两个独立安装；旧包数据已用 App 自带「导出/导入」迁移到新包（导出 zip 含 app.db + settings.json）。

本机实测：`assembleDebug` / `assembleRelease` 均 BUILD SUCCESSFUL；JVM 单测、Rust 单测通过；真机运行已验证。
