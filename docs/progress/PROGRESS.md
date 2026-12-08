# 开发进度 · 喵步同行（今日工作台）

> **本文件已转为历史流水账**（太长，不再追加新内容）。
> 现行开发过程文档见 `docs/开发过程-喵步同行.md`。

> 本文件是**唯一**的「无限进步」开发进度文档（按要求已将原第 1–4 份分册合并归档至
> `D:\AIWork\_archive\20261202-progress-merge\`）。记录目标、决策、里程碑、构建环境、验证证据、风险与变更历史。

## 0. 目标
按 `docs/无限进步-开发文档-v0.3/`（总纲 + 6 分册 + 数据模型契约）开发安卓 App「无限进步」：
原生 Rust（核心逻辑/数据层，JNI）+ Jetpack Compose / Material3（UI），非网页套壳。
工程位置：`D:\AIWork\infinite-progress`。
工具链统一安装在：`D:\AIWork\toolchain`。

## 1. 关键决策
- **以 v0.3 文档为权威规范**（工作台定位重构版，README 明示 v0.2→v0.3，状态"可开写"）；v0.2 仅作 UI/动画细节兜底。
- **按最新指令：工具链全部装在 `D:\AIWork` 下，并已实际编译出 APK**（此前"仅源码、不装工具链"的限制已解除）。
- 构建工具链全部落在 `D:\AIWork\toolchain`（见 §5），不污染系统盘；`GRADLE_USER_HOME`、`ANDROID_USER_HOME`、`RUSTUP_HOME/CARGO_HOME`、临时目录均重定向到 D:。

## 2. 里程碑状态
| 里程碑 | 内容 | 状态 |
|---|---|---|
| M0 骨架 | 工程结构、Gradle/版本目录、Manifest、资源、MD3 主题、底部悬浮胶囊（4 键+添加键）、自适应 Rail | ✅ |
| M1 Rust 接入 | cargo 工程、JNI 契约（01 §8）、`libinterstellar.so`（2.96 MB，arm64-v8a） | ✅ 已编译并打进 APK |
| M2 数据层 | SQLite schema + `user_version` 迁移、任务四态状态机、统计/热力图分档、导出/导入 | ✅（Rust 单测 8 项通过） |
| M3 主页+打卡 | 今日工作台（只读+快捷打卡、模块显隐、归档/已放弃分区）、打卡页 CRUD/顺延/放弃/归档/删除 | ✅ |
| M4 热力图 | Canvas 单块自绘 + 点击 tooltip + 单项聚焦统计详情 | ✅ |
| M5 更多+Giscus | 更多入口列表、二级设置页、Giscus WebView + 配置编辑 | ✅ |
| M6 启动动画 | **已按真机反馈移除**（含像素字）；仅保留系统 splash 盖住初始化 | ➖ 已删 |
| M7 数据与样式闭环 | 导出/导入（SAF，含配置恢复）、Coil 缓存、像素字自定义、Predictive Back | ✅ |
| M8 打磨 | 四主题、无障碍语义；debug/release 均编译通过；真机走查进行中 | 🟡 |
| M9 节拍器（Tab3） | BPM 轮盘 + 拍数 + AudioTrack 节拍 + 陪伴天数/练习天数/累计时长 + 练习热力图 | ✅ |
| M10 任务详情 + 签名 | 点任务卡弹出二级弹层显示等级/备注（叉/空白关闭）；Release 正式 keystore 签名 | ✅ |
| M11 包名迁移 + 0.4.0 | applicationId 改 `top.qwqsky.index`（namespace 不变）；正式版安装并用导出/导入迁移数据 | ✅ |

## 3. 交付物
- **APK**
  - Debug（含原生库，可直接安装测试）：`app/build/outputs/apk/debug/app-debug.apk`（内含 `lib/arm64-v8a/libinterstellar.so`）
  - Release（R8 压缩，**正式 keystore 签名**）：`app/build/outputs/apk/release/app-release.apk`（约 5.15 MB，内含 `libinterstellar.so`）
  - 包信息（实测 badging）：`top.qwqsky.index` v0.4.2（versionCode 12），minSdk 26，targetSdk 35，native-code `arm64-v8a`（namespace 仍 `com.infinite.progress`，R/BuildConfig 与 Rust JNI 符号不变）
  - 签名：`keystore/infinite-release.jks` + `keystore.properties`（均 `.gitignore` 排除）；`apksigner verify` 通过，证书 `CN=Infinite Progress`，SHA-256 `1e770461…97c9da`
  - 旧包 `com.infinite.progress` 仍在设备上（与新包 `top.qwqsky.index` 独立共存）；数据已由 App 自带导出/导入迁到新包。
- 源码：`app/src/main/java/com/infinite/progress/**`（44 Kotlin）、`rust/src/**`（6 Rust，含 `tests.rs`）、`app/src/test/**`（JVM 单测）
- 构建脚本：`scripts/build-rust.ps1`、`D:\AIWork\toolchain\build.bat`（Gradle 构建封装）
- 文档：本文件、`docs/规格覆盖对照.md`、`README.md`

## 4. 数据契约一致性（Kotlin ↔ Rust）
- 跨 JNI 只传 JSON 字符串；Kotlin `AppJson { encodeDefaults=true; explicitNulls=true }` 保证 Rust required 字段（如 priority）不被省略。
- Rust 结构体 `#[serde(rename_all="camelCase")]` 对齐 Kotlin `@Serializable`；枚举 `SCREAMING_SNAKE_CASE`。
- JNI 方法名 `Java_com_infinite_progress_rust_NativeBridge_*` 与 `NativeBridge` 声明一一对应（object 单例，忽略第 2 个 jobject 参数）。

## 5. 构建环境（全部安装在 D:\AIWork\toolchain，实测可用）
| 组件 | 版本 | 路径 |
|---|---|---|
| JDK | Zulu OpenJDK 17.0.13 | `toolchain\jdk\zulu17.54.21-ca-jdk17.0.13-win_x64` |
| Gradle | 8.9 | `toolchain\gradle\gradle-8.9` |
| Android SDK | platform 35 / build-tools 35.0.0 / platform-tools 37.0.3 | `toolchain\android-sdk` |
| Android NDK | r27 (27.0.12077973) | `toolchain\ndk\android-ndk-r27` |
| Rust | 1.100.1（host `x86_64-pc-windows-gnu`）+ target `aarch64-linux-android` | `toolchain\rust\{rustup,cargo}` |
| C/C++ 编译器 | WinLibs MinGW-w64 GCC 16.2（host 链接/proc-macro 用） | `toolchain\mingw\mingw64` |
| Gradle 用户目录/Android 用户目录/临时目录 | — | `toolchain\{gradle-home,userhome,tmp}` |

构建命令：
- Kotlin/APK：`cmd /c D:\AIWork\toolchain\build.bat :app:assembleDebug`（或 `:app:assembleRelease`）
- 原生库：`powershell -File D:\AIWork\infinite-progress\scripts\build-rust.ps1`（产出 `libinterstellar.so` 并复制到 jniLibs）

> 说明：本沙箱 Windows 用户目录 `C:\Users\q1695\.android` 不可写、系统盘 Temp 不可写、Gradle 原生服务库无法加载，已通过 `ANDROID_USER_HOME`/`TMP`/`GRADLE_USER_HOME` 重定向到 D: 且以 `-Dorg.gradle.native=false` 解决；curl 可访问 dl.google.com / services.gradle.org(经镜像) / static.rust-lang.org / Maven，但 github.com 不可达（Gradle 分发与部分工具改用国内镜像/Google 直链下载）。

## 6. 验证证据（measured，本轮实跑）
- **编译/测试**：debug 与 release 均 BUILD SUCCESSFUL；JVM 单测 7/7；`cargo test` **17 passed / 0 failed**。
- **性能实测（`adb shell am start -W` + `dumpsys gfxinfo`，同一台真机、同一组操作：来回切 4 个 Tab ×3 轮）**：
  | 版本 | 冷启动 TotalTime | 总帧数 | Janky | 50 分位 | 90 分位 | 95 分位 |
  |---|---|---|---|---|---|---|
  | debug（优化前） | 439 ms | 348 | 10.34% | 8 ms | 121 ms | 150 ms |
  | debug（优化后，首轮） | 450–493 ms | 246–276 | 13.4–15.0% | 12–16 ms | 150 ms | 150 ms |
  | debug（优化后，二次访问） | — | 424 | **4.95%** | 7 ms | 77 ms | 117 ms |
  | **release（R8，本次交付）** | **342 ms** | 652 | **0.61%** | **6 ms** | **14 ms** | **30 ms** |
  - 结论（measured）：debug 版的 150ms 尖峰主要来自 **debug 构建开销 + 页面首次组合**；release 下几乎消失（0.61% janky、90 分位 14ms）。
  - 因此**日常使用建议装 release 包**，debug 包仅供开发调试。
- **真机功能回归（release 包）**：新建任务成功（打卡页显示「今日（1）· release-check」），R8 未破坏 JNI/序列化。
- **节拍器记忆**：调到 108 BPM → `force-stop` 后重开 → 仍是 108（DataStore 持久化生效）。
- **导航着色**：稳态截图只有当前 Tab 图标为亮色，其余为次级色。
- **本轮（第 15 轮）新增验证（measured）**：
  - `assembleDebug` / `assembleRelease` 均 **BUILD SUCCESSFUL**（仅 1 条既有 `when` 重复分支警告，非本轮引入）。
  - `apksigner verify --print-certs app-release.apk` **通过**，签名者 `CN=Infinite Progress`（正式 keystore，已不是 debug 证书）；`aapt2 dump badging` 实测 `versionCode=7 / versionName=0.3.6 / native-code arm64-v8a`。
  - 真机（debug 包，与旧装同一 debug 签名 `install -r` **Success**、数据保留）用 `uiautomator dump` 逐条核对，不靠截图：
    - 点首页/打卡页任务卡 → 弹层文本为「任务详情：…／关闭任务详情／等级 · 中／状态：进行中／计划：…／备注／无备注」；
    - 把 `release-check` 暂设「高」并保备注 `1234` 后打开详情 →「等级 · 高／计划：2026-12-04 ~ 2026-12-20／备注 1234」均正确显示；
    - 点卡片外空白 → 弹层消失；点右上角 ×（坐标 960,1155）→ 弹层消失（`dialog still open = False`）。
    - 测试后已把 `release-check` 等级改回「中」，未改动用户数据。
- **第 16 轮（包名迁移 + 0.4.0）验证（measured）**：
  - `aapt2 dump badging` 新版 release：`package name='top.qwqsky.index' versionCode='8' versionName='0.4.0'`，signer `CN=Infinite Progress`（与 0.3.6 同一正式 keystore）。
  - adb 直装新包被 HyperOS 拦（`INSTALL_FAILED_USER_RESTRICTED`）；改用 `adb push` + 系统安装器 `VIEW application/vnd.android.package-archive` → 点「继续安装」→ **安装成功**，`dumpsys package` 显示 `versionCode=8 / versionName=0.4.0`，冷启动 `am start -W` `TotalTime=230 ms`。
  - 迁移：旧包 `com.infinite.progress` 用「更多→设置→数据→导出数据」导出到 `Download/Files/interstellar-backup-*.zip`（9.36 kB，含 app.db/settings.json），`adb pull` 备份到 `D:\AIWork\_verify\ip-backup.zip`；新包「设置→数据→导入数据」选该 zip → 提示「**导入成功，数据已刷新**」。
  - 数据核对（新包 0.4.0，`uiautomator dump`）：打卡页「长期目标 release-check（12-04–12-20 剩 16 天）」「今天打卡 打斐济（优先级中）」「明日 TOP5 撸管 …」均在；打开 release-check 详情弹层显示「等级 · 中／计划 2026-12-04 ~ 2026-12-20／备注 1234」，说明备注与等级也随迁移到位。

## 7. 未验证 / 限制
- **数据被清空（本轮操作导致，已如实记录）**：为安装 release 包我执行了 `adb uninstall`，卸载会删除应用数据，因此之前测试用的 3 条任务、28 秒练习记录、以及主题/节拍器设置被清掉。release 与 debug 用的是同一个 debug keystore，其实可以直接 `install -r` 覆盖，这次是我的判断失误。
- **无法代发 GitHub 测试评论**：需要 GitHub OAuth/token，本环境无凭证。
- Release 已改用**正式 keystore**签名（`CN=Infinite Progress`），不再是 debug 证书。**换签名后首个正式包不能覆盖升级到旧（debug 签名）安装**：真机上我保留 debug 包验证功能、未覆盖安装正式包，避免卸载清数据；正式发布首装需先卸载旧包或先「导出→导入」迁移数据，之后同 keystore 可正常 `install -r` 升级。
- **包名迁移（第 16 轮）后新旧两包并存**：`com.infinite.progress`（旧，0.3.6 debug）与 `top.qwqsky.index`（新，0.4.0 release）在设备上独立共存；数据已迁移到新包。**是否卸载旧包留待主人确认**（卸载=删除其数据，不可逆，故未自动执行）。HyperOS 下 adb 直装新包会被 `INSTALL_FAILED_USER_RESTRICTED` 拦，需走系统安装器手动「继续安装」（已在设备验证可行）。
- 节拍器音频节奏精度未做仪器测量。

## 8. 风险与待办
1. 真机安装验证：设备需先授权，再 `adb install -r` 检查首启、tab 切换、打卡落库、热力图、区间选择、每日必做跨天、撤销完成、导出/导入、Giscus。
2. 时区：CheckIn 日期由 Rust `chrono::Local` 计算，需真机确认。
3. 可选打磨：AMOLED 卡片描边、启动底色随主题、图片 maxAge 软过期。
4. `gradlew` 未生成（用 `build.bat` 直接调 Gradle）；如需标准 wrapper 可执行 `gradle wrapper`。

## 9. 变更日志（按轮次，均已落地）
- **第 20 轮（2026-12-05，统计区间/数据治理/抽签拟物/小组件/WebView 评估，0.4.2）**
  - 贴片卡片改「叠层可切」并与热力图共用选中项；新增 本周/本月/今年/自定义 区间（Rust `range_stats`：天数/次数/最长连续/最好一天/平均）。
  - 数据页与运动页加区间汇总；休息日也算训练日（schema v10 `workout_rest`，计入训练天数与热力图，不改组数/次数）。
  - 小组件改 3 条任务 + 进度（2x2）；GitHub 留言板跟随 App 明暗主题；关于页开源组件更新。
  - 抽签：更拟物竹筒 + 朱红印章，结果改「弹窗+压暗背景+缩放浮现」，修掉进页面重复弹窗；新增摇一摇（设置开启+提示）。
  - 用户数据膨胀治理：图片缓存"过期天数"真正生效（启动清理过期文件）+ 导出/导入残留临时包清理。
  - 性能实测：冷启 159–182ms；切页 jank 0%；WebView 打开 App PSS 124.8→179MB（+54MB）并拉起 ~200MB chromium 进程、关闭后残留 —— 已 destroy，但系统进程不保证回收。
  - 灵动岛：加 `miui.focus.extra_param_v2` 试探，系统仍判定非焦点通知（官方文档：扩展焦点通知仅支持 MiPush regId 下发）。
- **第 19 轮（2026-12-05，抽签/数据页/小组件/灵动岛/动效接管，0.4.1）**
  - 移除预测返回开关（manifest 静态开关运行时关不掉预览动画）；动效开关真正接管导航图标按压与首页百分比动画。
  - 明日 TOP5 改输入停顿 500ms 自动保存 + 离开补存；运动计时开始自动滚到动作卡；运动进度按本周计划汇总。
  - 新增：每日抽签（Canvas NPR 竹筒、六档签、单抽/十连/历史100/重置）、数据只读页、桌面小组件、灵动岛常驻通知、GitHub Cookie 持久化。
  - 去重：GitHub 资料改用共用 OkHttp；`mmss` 抽到 `util/Http.kt`。
  - 验证：Rust 27/27；release 装成功 code 11；冷启 115–138ms；快速切页 janky 11–12%、90 分位 25–32ms、无长帧。
  - 限制：灵动岛被系统判定非焦点通知（未授权）；负一屏未实测；隔天做待跨天验证。
  - 新增精简文档 `docs/开发过程-喵步同行.md`。
- **第 18 轮（2026-12-04，缺陷修复批次 + 运动计时器重做，versionCode 10）**
  - **首页 0%→100%**：无任务的一天今日完成率显示 100%（`DashboardHero` 与 `StatCards` 的 `ratePct` planned==0 时取 100）。
  - **百分比防抽搐**：Hero 百分比放进固定宽 104dp 的独立区域（右对齐、单行），数字位数变化不再挤压旁边提示文字。
  - **明日 TOP5 必存**：`Top5Row` 改为输入停顿 500ms 自动保存 + 离开页面补存，不再依赖按回车/失焦。
  - **动效开关**：Hero 百分比回弹动画接入 `LocalMotionEnabled`（关闭动效时不弹）。
  - **运动训练计时器重做**：开始后按「今天剩余组数」确定轮数；WORK 段向上计时，用户点「完成本组」记一组→进入休息倒计时→休息结束自动下一组，循环到剩余组数；每个节点 `Chime` 提示音。大计时器**内联到对应动作卡**（紧挨「完成本组」，往下看也看得见）；顶部仅选择/精简状态。
  - **运动今日进度条**：目标改按「本周计划」`effectiveTarget` 汇总（不再是动作自身 sets），把每周组数调小后能正常打满（实测 3 组×1 / 目标 3 组 100%）。
  - **隔天做**：`Exercise` 新增 `everyOtherDay`（Rust model + schema **v8** ALTER 加列 + 读写/导出列），编辑弹窗加开关；昨天做满、今天自动算「隔天休息」（显示完成、按钮禁用），且**不新增今日记录 → 不累加累计组数/次数**。
  - **热力图↔贴片卡片联动**：热力图选中类别提升到 HomeScreen，贴片卡片随「打卡/练习/运动」显示 活跃/练习天数·分钟 / 训练天数·组数。
  - **验证（measured）**：`cargo test` **26/26**；debug/release `BUILD SUCCESSFUL`；`install -r` Success（code 10，数据保留，schema 升 v8）。真机逐项：无任务首页显示 **100%**；TOP5 输入不回车、切主页再回来内容仍在；热力图切「运动」后贴片卡片变「本月训练/今年组数/今日训练」；运动计时器启动→内联 0:25「第1/3组」→「完成本组」→ 休息 0:55「下一组 2/3」→ 跳过/自动继续均正常。
- **第 17 轮（2026-12-04，更名「喵步同行」+ 新图标 + 全量文案）**
  - **应用名**：`strings.xml` 的 `app_name` 与「关于」页标题等**所有用户可见的「无限进步」**改为 **「喵步同行」**；源码已 grep 确认无遗漏（仅剩的一处注释随旧图标一并归档）。
  - **图标**：用提供的插画（683×576）生成自适应前景 `drawable-nodpi/ic_launcher_foreground.png`、传统 `mipmap-{mdpi..xxxhdpi}/ic_launcher(_round).png`、启动图 `ic_splash_logo.png`；`ic_launcher_background` 改白；旧矢量图标归档至 `_archive/20261204-maobu-icon`。
  - **UI 文案**：按 `喵步同行 · UI 文案全量导出（v0.4.0）.md` 写回 **61 处**（16 个文件，“喵化”语气）；脚本按“旧→新”内容替换，并与 md 逐行校验 **485/485 命中**（含名称与首页空状态 6 处人工对齐）。docs/ui-strings.md 已用该 md 覆盖为最新文案表。
  - **版本**：versionCode 8→9（versionName 保持 0.4.0）。
  - **验证（measured）**：release BUILD SUCCESSFUL；`install -r`（同签名覆盖）成功；真机核对 应用名=喵步同行、图标更新、示例文案「导出失败了喵」生效。
- **第 16 轮（2026-12-04，包名变更 top.qwqsky.index + 0.4.0 + 数据迁移）**
  - **包名（applicationId）**：`com.infinite.progress` → **`top.qwqsky.index`**；`namespace` 保持 `com.infinite.progress` 不变（R/BuildConfig 与 Rust JNI 符号 `Java_com_infinite_progress_*` 因此无需改动）。Manifest 用相对类名，未受影响。
  - **版本**：versionCode 7→8，versionName 0.3.6→**0.4.0**；关于页 VersionLog 顶部加 0.4.0 条目。
  - **安装**：HyperOS 下 `adb install` 新包被 `INSTALL_FAILED_USER_RESTRICTED` 拦；改用推包 + 系统安装器手动「继续安装」，`dumpsys package` 确认 `versionCode=8 / 0.4.0`，冷启 230 ms。
  - **数据迁移（用 App 自带导出/导入）**：旧包导出 zip（Download/Files）→ 拉回本地备份 → 新包导入提示「导入成功，数据已刷新」；任务/长期目标/TOP5/备注全部到位（详见 §6）。
  - **文档**：README 补包名/版本与签名说明；`00-总纲.md §8` 补 applicationId 与 namespace 的区分；本文件补 M11、§3/§6/§7。
- **第 15 轮（2026-12-04，任务详情弹层 + 正式签名 + 0.3.6）**
  - **任务详情弹层（二级菜单）**：`TaskRow` / `LongTermCard` / 首页 `TodayTaskRow` 整体可点，弹出 `TaskDetailDialog`，显示 标题 + 等级徽标（低/中/高/紧急）+ 状态 + 计划（长期目标显示起止区间）+ 备注（空则「无备注」）。点右上角 ×、点卡片外空白、返回键任一都关闭。新增 `ui/component/TaskDetailDialog.kt`；`priorityColor()` 抽到 `Common.kt` 供 `PriorityDot` 与徽标共用配色。
  - **正式签名**：`keytool` 生成 `keystore/infinite-release.jks`；`app/build.gradle.kts` 新增 `signingConfigs.release`（读不入库的 `keystore.properties`，缺失则回退不签名）；`keystore/`、`keystore.properties` 加入 `.gitignore`。release 产物由 `app-release-unsigned.apk` 变为签名的 `app-release.apk`。
  - **版本**：versionCode 6→7，versionName 0.3.5→**0.3.6**；关于页 `VersionLog` 顶部新增 0.3.6 条目。
  - **文档**：`04-打卡与待办.md` 新增 §10 任务详情弹层；`00-总纲.md §8` 补签名与发布；`06-更多与设置.md` 补关于页版本记录维护；README 更新产物与签名。
  - **验证（measured）**：debug/release 均 BUILD SUCCESSFUL；`apksigner verify` 通过（正式证书 `CN=Infinite Progress`）、badging `versionCode=7 / versionName=0.3.6`；真机 `uiautomator dump` 核对弹层开合与等级/备注显示（详见 §6）。
- **第 14 轮（2026-12-04，语音/文本加任务 + 周计划 + 0.3.5）**
  - **默认顺序改为 今日待办 → 热力图 → 贴片卡片**；老默认值（贴片卡片在热力图前）自动迁移到新默认，避免用户停在旧顺序上。
  - **语音 / 文本加任务**（首页「今日待办」标题旁麦克风、打卡页顶栏麦克风）：
    - 点麦克风说话 → `SpeechRecognizer` 转文字（zh-CN，运行时申请 `RECORD_AUDIO`；设备无语音服务时按钮禁用，不崩）；
    - 或直接粘贴第三方 AI 文案 / Markdown 清单，`TaskTextParser` 自动解析成任务；
    - 支持列表符号（`-` `*` `1.` `- [ ]` `>`）、日期（`2026-12-05`、`12月5日`、今天/明天/后天/大后天）、优先级（`紧急`/`高优先级`/`!!!`）、跳过标题与分隔线、同标题去重；
    - 弹窗内先给预览（「将添加 N 条」+ 前 8 条），确认后才建任务，建完仍可正常编辑。
  - **运动打卡按周递进计划**：动作菜单新增「训练计划」，按周设置组数（第 1 周 1 组、第 2 周 3 组…），未设置的周沿用上一周；本周目标自动取「week ≤ 当前周」的最大一条，进度条与自动训练计时器都按它算。schema 升 **v7**（`exercise_plan` 表），导入导出同步支持。
  - **验证（measured）**：Rust `cargo test` **26/26**（新增 plan 覆盖/删除）；JVM **18/18**（新增 TaskTextParser 4 项、WorkoutPlan 3 项）；release `install -r` **Success**，versionCode **6** / **0.3.5**，`firstInstallTime` 未变。真机走查：默认顺序 工作台(400) → 今日待办(1118) → 热力图(1870)；粘贴「- buy 2026-12-06」→ 预览 1 条 → 添加后出现在「未来」组（测试项已删除）；训练计划弹窗把第 2 周改成 4 组、关闭再打开仍为 4 组（3,4,4,4），清除后回到 3 组。
- **第 13 轮（2026-12-04，模块排序 + 叠层动效 + 4 点规则 + 0.3.4）**
  - **首页模块可排序**：设置→首页模块支持**长按拖动**调整顺序（拖拽期间只改本地顺序，松手才落库，避免异步回写打断手势）。默认顺序：今日待办 → 贴片卡片 → 热力图。
  - **今日工作台固定在最上面**：Hero（问候/头像/百分比）不参与排序，始终第一屏。
  - **热力图切换改成叠层动效**：原来是左右平移，现在新卡从下方顶上来（`scaleIn` 0.86 + 轻微上移），旧卡缩回层里（`scaleOut` 0.94），和"叠在一起"的视觉一致。
  - **百分比更醒目**：字号提到 `displaySmall`，数值用 `animateIntAsState` 整数步进（0→…→100 一格一格涨），变化时 1.28 倍放大回弹，不做平滑插值。
  - **明日 TOP5 改造**：改成**单行内联填写**（`BasicTextField`，失焦提交，不再弹窗），5 行一条分隔线，占用高度从约 600dp 降到约 280dp；**凌晨 4 点才转换**（`DateUtils.logicalToday()`：4 点前算前一天，到次日 4 点 `convert_top5` 才把事件变成普通任务）。
  - **打卡页顺序调整**：长期目标 → 今天打卡 → 明日 TOP5（TOP5 挪到最后，不抢第一屏）。
  - **任务行更紧凑**：图标按钮 48→40dp、行内边距 8→4dp，逾期任务的「今日继续做」收进 ⋯ 菜单，任务多时不再一条占三行。
  - **关于页重做**：开发进度按版本记录（v0.3.1–v0.3.4），每条一句话，**可折叠**，当前版本默认展开；开源许可列全 12 类组件（AndroidX、Compose、Navigation、SplashScreen、WebKit、DataStore、Kotlin/Coroutines、kotlinx.serialization、Coil3/OkHttp、Rust 的 rusqlite/serde/chrono/uuid/jni/zip/sha2/log）；删掉「非网页套壳」。
  - **UI 文案全量导出**：`docs/ui-strings.md` 从源码直接抽取**430 条**用户可见文案（含中文标点），带「文件:行」定位；外部改完按定位写回，再重新导出。
  - **验证（measured）**：JVM 单测 **11/11**；release `install -r` **Success**，versionCode **5** / **0.3.4**，`firstInstallTime` 未变。真机走查：默认顺序为 工作台(400) → 今日待办(1118) → 贴片卡片(2091) → 热力图(2355)；长按拖动热力图到首位生效并持久化（今日待办 1753 → 贴片卡片 1909 → 热力图 1597），再拖回末位恢复默认；打卡页顺序为 长期目标 → 今天打卡 → 明日 TOP5（内联输入行）；关于页版本折叠列表与 12 项许可正常。
- **第 12 轮（2026-12-04，预测式返回开关 + 运动计时 + 明日 TOP5 + 0.3.3）**
  - **预测式返回回来了，并做成开关（默认开）**：manifest 恢复 `enableOnBackInvokedCallback=true`；设置→动效里新增「预测式返回」。关闭时用 `BackHandler` 接管返回（自己 pop，栈底则结束 Activity），系统预览层不参与，避免"半渲染"观感。
  - **显示名优先**：GitHub 有登录名（@hpQc）和自定义显示名（QWQ）两个名字，现在从 `api.github.com/users/{login}` 的 `name` 字段取显示名，Hero 问候变成「下午好，QWQ」，右上角头像旁也显示显示名。
  - **可退出 GitHub 关联**：首页头像点开有「退出 @hpQc」；设置→GitHub 账号也有「退出」，清掉缓存的登录名/显示名/头像。
  - **卡片等高**：首页三张统计卡与练习页三张指标卡改用 `height(IntrinsicSize.Max)` + `fillMaxHeight()`，标签换行不再造成高度参差。
  - **首页热力图叠层 + 切换**：打卡 / 练习 / 运动三张热力图叠在一起（下方两条错位"叠片"露边），顶部 chip 切换，切换用 `AnimatedContent`（淡入 + 轻微横移）。
  - **运动打卡加「训练计时器」**：选动作 → 按「每组时长」倒计时 → 到点自动记一组 → 自动进入组间休息 → 下一组，循环到组数完成；支持暂停/继续、结束。`Exercise` 新增 `workSec`（schema v6，默认 45 秒），编辑弹窗可调。倒计时只写独立的 `auto: StateFlow`，只有计时卡重组。
  - **明日 TOP5 事件**：打卡页「长期目标」下方新增 5 个槽位，今天先定明天最重要的 5 件事；新增 `top5_event` 表，到期（日期 ≤ 今天）自动转成普通任务（`convert_top5`，`task_id` 非空即已转换，只转一次），带 `TOP5` 标签、优先级高。空槽不落库，可撤销式改写。
  - **验证（measured）**：Rust `cargo test` **25/25**（新增 TOP5 保存/转换/只转一次、workSec 默认值）；JVM **11/11**；release `install -r` **Success**，versionCode **4** / **0.3.3**，`firstInstallTime` 未变。真机走查：Hero 显示「下午好，QWQ」+ 真实头像；三张统计卡等高；热力图 chip 切到「练习」后文案变「已练习 0 分钟」；TOP5 填第 1 项保存生效；训练计时器运行到 0:17 → 暂停 3.5 秒数字不变 → 继续 → 到点自动记 1 组并进入 60 秒休息。
  - **未验证**：预测式返回的"预览层"画面无法用 adb 截图复现（`input motionevent` 不被系统识别为返回手势），开关已按默认开启；如观感仍不对可在设置里关掉。
- **第 11 轮（2026-12-04，运动打卡 + 转场修复 + 0.3.2）**
  - **返回手势不再做动画**：`enableOnBackInvokedCallback=false`，彻底关掉预测式返回。之前"更多页在返回预览里没渲染完"就是预测式返回的预览层导致（无 insets、带灰罩），关掉后返回是普通切换，页面样式完整。
  - **留言板进入改为扩散铺满**：`expandIn(expandFrom = BottomEnd, initialSize = 1/6 屏, clip)` + 淡入，360ms，从底栏右侧按钮的位置向外铺满，不再是瞬切。
  - **第 3 页补标题 + 模式切换**：`PracticeScreen` = 标题「练习」+ 副标题「节拍器 · 运动打卡」+ 两个 chip；底栏该项改名「练习」。切到运动打卡会停掉节拍器音频。
  - **新增运动打卡（schema v5）**：`exercise`（名称/每组个数/每天组数/组间休息秒/排序）+ `workout_log`（每次「完成一组」一条，id 由 Kotlin 生成便于精确撤销）；内置仰卧起坐/平板支撑/深蹲三个动作。动作可增删改，热力图按"组"分档，统计累计组数/训练天数/累计次数。
  - **组间休息计时器只局部重组**：倒计时放在独立的 `rest: StateFlow<RestState?>`，只有 `RestTimerBar` 订阅它；每秒 tick 不会让动作列表/热力图/统计重组（节拍器当初的全局刷新问题不再重演）。
  - **撤销**：内存撤销栈（最多 10 步），覆盖「完成一组 / 改动作 / 删动作 / 加动作」，撤销打卡同时取消休息计时。
  - **导出/导入补齐**：`data.json` 增加 `workoutLog` 与 `exercises`；导入改为**按列名交集复制**，老版本导出包（缺 plan_end_date/daily/practice/workout 表）也能导入而不是整包失败；`practice`/`exercise`/`workout_log` 一并参与替换；`clear_all` 同时清 practice 与 workout_log。
  - **首页右上角补 GitHub 身份**：Hero 标题行右侧显示头像 + `@用户名`。头像走 `api.github.com/users/{login}` 取 `avatar_url`（`github.com/{login}.png` 已失效，实测无响应；`avatars.githubusercontent.com` 可访问）。未关联时显示「关联 GitHub」，点开填一次用户名；头像加载失败退回首字母圆标，角落不会空着。
  - **关于页文案**：Token 进度长句改为「开发进度：本版新增运动打卡与界面优化。」
  - **UI 文案表**：新增 `docs/ui-strings.md`，按页面列出「原文 / 优化后」，作为文案改动的唯一对照表；本轮已把优化后的文案回写到源码（主页、打卡页、运动、更多、关于、留言板、节拍器提示）。
  - **验证（measured）**：Rust `cargo test` **23/23**（新增 workout 4 项 + 老包导入 1 项 + 导出含新表 1 项）；JVM 单测 **11/11**；release 签名后 `install -r` **Success**，versionCode **3** / versionName **0.3.2**，`firstInstallTime` 未变（数据保留）。真机走查：运动打卡完成一组→休息 0:59 倒计时→撤销回 0%（计时同时取消）；编辑动作 3→4 组保存后「目标 9→10 组」、撤销恢复；首页 Hero 显示真实 GitHub 头像与 @hpQc。
  - **ADB 产物统一目录**：设备端 `/sdcard/Download/ip-verify/`，主机端 `D:\AIWork\_verify\`，不再往 `/sdcard` 根目录丢文件。
- **第 10 轮（2026-12-03，UI 重构 + 版本 0.3.1）**
  - **主页改「云端仪表盘」风格并响应式**：Hero（问候 + 日期 + 今日进度，柔和渐变）、带图标统计卡，卡片化热力图 / 今日待办 / 归档；手机单栏、平板·大屏两栏（左任务流、右热力图）+ NavigationRail。修复空「今日已完成」占位卡。
  - **打卡与待办页重构**：上块「长期目标」（有起止区间的进行中任务，卡片显示区间与剩余天数），下块「今天打卡」为主；「逾期 / 未来 / 已完成 / 归档 / 放弃」下移为可折叠次要分组。
  - **新增单任务「改时间」**：行内菜单 / 详情 / 长期目标卡均可改起止时间（单日或区间），落库 `planEndDate`。数据模型新增 `planEndDate`，schema 升 **v4**（ALTER 加列、平滑升级不丢数据）；Rust 单测 18/18。
  - **GitHub 留言板入口转场**：改为从右下角 `scaleIn/scaleOut`（锚点 `TransformOrigin(1,1)`）扩散铺满，不再瞬切。
  - **修留言板返回「配色/元素没加载」**：根容器统一铺主题底色（预测式返回揭示上一页时不再露系统窗口底色），WebView 退出即 `destroy`。
  - **版本管理集中化**：`buildConfig=true`，界面版本统一读 `BuildConfig.VERSION_NAME`；versionCode 1→2，versionName 0.3.0→**0.3.1**。
  - **构建与真机验证（release，覆盖安装 `install -r`，数据保留）**：Android 16(SDK36) 真机；冷启动 132–152ms；切 4 Tab×3 轮 **janky 0.13%**（旧基线 0.61%），95 分位 14ms；JVM 单测 11/11（含 TaskGrouping 4/4）。
- **第 9 轮（2026-12-03，性能专项）**
  - **导航图标"点击时全部亮"**：根因是着色用了共享的 `tintProgress` 交叉淡入，点击瞬间 progress=0 时"未选中"分支取的是 `selectedTint`（亮色），于是所有图标先亮一下。改为每个图标各自 `animateColorAsState(sel ? selected : unselected)`，互不影响。
  - **打开闪一下屏**：根因是 `AppRoot` 用 `initialValue = Settings()`（默认白色主题）先渲染一帧，DataStore 到达后切成深色。改为设置未读到时**不渲染内容**，并让系统 splash 的 `keepOnScreen` 同时等 `AppBootstrap.ready` 与 `settingsRepository.loaded`；`AppBootstrap` 里主动预热一次设置（带 3s 超时兜底，防止 DataStore 异常卡在启动页）。
  - **卡顿（核心优化）**：
    - 之前每次写操作会触发 **11 次 JNI 全表查询 + JSON 反序列化**（首页 5 个 collector + 打卡页 6 个）。改为仓库只维护**一份全量快照**，写操作后查一次，各页面在内存里过滤（任务量级是个人待办，内存过滤远便宜于跨 JNI 往返）。
    - 首页/打卡页的多个 collector 合并为**一条派生流**：设置 + 快照 → 一次算出所有分组，一次打卡只触发 1 次重组（原来 5 次）。
    - `rollDaily()` 改为**每天只跑一次**（切回主页会重建 ViewModel，原来每次都白跑一次写库 + 全量重查）。
    - 节拍器把「当前拍」拆成独立 StateFlow，只在拍变化时更新；之前每次 tick（最高 20 次/秒）都会让整页（圆盘/拍号/统计/热力图）重组。
  - **节拍器记住上次设置**：`Settings` 新增 `metronomeBpm / metronomeBeats / metronomeNoteValue / metronomeSubdivision`，调整即持久化，下次打开沿用。
- **第 8 轮（2026-12-03，真机反馈第三轮）**
  - **完成率不更新**：根因是 `completion_rate` 用的是"已完成总数 ÷ 任务总数"，而每日任务永远不写 `completed_at`，所以分子不涨。改为**今日完成率** = 今日已完成 ÷（今日已完成 + 今日待办），分子用 `checkin` 当天条数（天然含每日任务）。顺带修了 SQL 的 NULL 陷阱：`NOT (daily=1 AND last_done_date = ?)` 在 `last_done_date IS NULL` 时整体为 NULL 会漏行，改用 `COALESCE`。首页卡片文案改为「今日完成」。
  - **节拍器重做**：
    - 轮盘失效根因：`pointerInput(Unit)` 捕获了首次的 `bpm`，后续拖动都用旧值。改用 `rememberUpdatedState` 读最新值（实测拖动 100 → 91 生效）。
    - **拍号**：新增 2/4、3/4、4/4、5/4、6/8、7/8、9/8、12/8 快选 + 自定义分子(1–16)/分母(1/4、1/8、1/16)；新增**每拍细分** 1/2/3/4（三连音等）。
    - **布局**：播放键从圆心移出，改为圆盘下方大按钮（− / 开始 / ＋ / Tap）；圆盘中心只显示 BPM 与拍号。
    - **指示器**：改为沿外圈排布的拍点，当前拍放大高亮 + 光晕，正拍(第 1 拍)常亮区分。
    - **横屏**：`BoxWithConstraints` 判断横屏，改为左圆盘右控制的双栏，圆盘 `sizeIn(max 300dp)` 封顶，右侧内容可滚动。
    - 新增 **Tap tempo**（连点测速）。
  - **笔形按钮改为 GitHub 留言板**：底部右侧独立按钮改为消息图标，点击进 `giscus` 页。
  - **Giscus 配置填好并核实**：经 GitHub API 核对 `category_id: DIC_kwDOPK8D9c4Cs0-Y` 对应的分类名是 **Announcements**（此前 App 默认 "General"，名称与 id 不一致导致 giscus 报错/绑定不上）。已把 `repo=hpQc/discuss`、`repoId=R_kgDOPK8D9Q`、`category=Announcements`、`categoryId` 作为默认值内置，开箱即可用。
  - **HEXO 博客**：`hexo-8.1.0/_config.fomalhaut.yml` 的 `comments.use` 从 `Twikoo` 改为 `Giscus`（giscus 段配置本就正确）。
  - **导出全量数据**：导出 zip 新增 `data.json`，包含 tasks / checkins / taskLogs / practice 四张表的完整内容（此前只有 app.db 与 settings.json）。
  - **导航图标**：节拍器用新画的「节拍器」图标（替代星星）、打卡用「清单勾」图标；**每个图标按压效果不同**（主页上弹、打卡左右摆、节拍器倾斜、更多气泡缩放），不再统一抖动。
- **第 7 轮（2026-12-03，真机反馈第二轮）**
  - **修 bug：每日任务完成后无法移入「今日已完成」**。根因：每日任务打卡后仍是 `ACTIVE`（只写 `lastDoneDate`），而「已完成」查的是 `status=COMPLETED`，两边都不命中。改为用 `combine` 联合三路查询（今日 ACTIVE / 今日 COMPLETED / 全部每日任务），待办里排除「今天已完成的每日任务」，已完成里并入它们。
  - **导航栏**：①关掉 `selectable` 的默认水波纹（深色底上会显示成一圈白框），`indication = null`；②新增按压反馈——按下缩放 0.82 + 旋转 -12°，松手 spring 回弹；③指示器弹簧从 `DampingRatioMediumBouncy` 改为 `LowBouncy` + `StiffnessMedium`，并给胶囊加 `clip`，过冲不再"溢"出边界。
  - **Giscus 评论对不上**：`data-term` 之前没传给 client.js；且 `mapping=pathname` 在 WebView 里路径恒为 `/`，与 GitHub 上的 discussion 标题不一致。补上 `data-term`，并在配置里加 mapping 选择（pathname/specific/url/number）+ 说明文案。
  - **Tab3 从占位页改为节拍器**（参考 GitHub 开源实现：[Kr0oked/Metronome](https://github.com/Kr0oked/Metronome)、Oboe 低延迟 Compose 方案）：
    - 轮盘调 BPM：拖动旋转，角度↔BPM 线性映射（30–300），进度弧随动；刻度数 = 每小节拍数，当前拍高亮。
    - 拍数可增减（1–16），中间按钮播放/停止。
    - 音频：`AudioTrack` 静态缓冲预渲染两段衰减正弦 click（重拍 1500Hz / 弱拍 1000Hz），`nanoTime` 校正循环防漂移。
    - 统计：**陪伴天数**（首次练习起）、练习天数、累计时长（<60 秒显示秒）、**练习热力图**（复用热力图组件，按分钟分档）。
  - 数据：schema 升 **v3**，新增 `practice(date, seconds, sessions)` 表；新增 `logPractice / practiceSummary / practiceDays` 三个 JNI。
  - 修显示：短练习 17 秒原本显示「0 分钟」→ 分钟改为向上取整、累计时长 <60 秒显示秒；练习热力图文案从「已完成 N 项」改为「已练习 N 分钟」。
- **第 6 轮（2026-12-03，真机反馈第一轮）**：删启动动画与像素字；修 Giscus 404（`client.html` 不存在，改 `client.js`）；热力图移首屏 + 月份/星期标识 + 今天高亮；今日已完成可撤销；日期区间选择；每日必做；单 Scaffold 消除底栏重建闪烁；切换转场 + 指示器延迟到位。
  - **删除启动动画 + 像素字功能**：移除 `ui/splash/`（SplashOverlay/SplashController/PixelWordmark，已归档到 `_archive/20261203-splash-removed`）、Settings 的 pixel 字段与设置分组、`AppRoot` 的 SplashGate。系统 splash 保留（仅用于盖住初始化）。
  - **修复 Giscus 404**：实测 `https://giscus.app/client.html` 返回 **404**（该端点不存在）——这是"配置完却打不开"的根因。改为生成 `client.js` 加参地址 + `loadDataWithBaseURL`（origin 非 null，否则 giscus 拒绝服务），并只在主文档失败时提示错误。
  - **热力图首屏可见**：从"下滑到底"移到贴片下方第一位；默认滚动到**今天所在列**；新增月份标识（顶部）、星期标识（左侧一/三/五/日）；**今天格子描边高亮**；上方一行「今天 M月d日 · 已完成 N 项」。
  - **今日已完成可撤销**：主页新增「今日已完成」分区，点「撤销」即改回未完成；打卡页已完成行也有「撤销」与菜单「撤销完成」。Rust 新增 `uncomplete_task`（回滚状态 + 删除当日 CheckIn）。
  - **日期区间选择**：打卡页顶部「按日期查看」→ Material3 `DateRangePicker`，可选**单日**或**一段区间**；命中结果单独成组展示；`TaskQuery.rangeFrom/rangeTo` 下推 SQLite。
  - **每日必做（循环任务）**：Task 新增 `daily` / `lastDoneDate`；schema 升到 **v2**（`ALTER TABLE` 加列，事务内、幂等、不 DROP，老库可平滑升级）；新建/编辑对话框有「每日必做」开关；每日任务打卡后保持 ACTIVE（只记 lastDoneDate），进入打卡页/主页时 `rollDailyForward` 把 plan_date 推到今天，因此**不用每天重复添加**。
  - **修复切换页面闪烁**：原来每个 Tab 各自套一层 `Shell/Scaffold`，切 Tab 时整条底栏被销毁重建 → 闪一下。改为 **单 Scaffold 承载 NavHost**，底栏只组合一次且常驻。
  - **切换不再生硬**：Tab 间用 `fadeIn + scaleIn(0.97→1)` 轻转场；指示器**延迟 90ms 再弹到新位置**（先看到页面转场），图标着色用 lerp 跟着指示器渐进；底栏颜色提到组合外一次取好，避免重取色闪动。
  - 编译与测试：Kotlin `assembleDebug` 通过；Rust **12/12** 单测通过（新增 v1→v2 迁移、每日任务不终态且可滚动、撤销完成、区间查询）；JVM **7/7** 通过。
- **第 5 轮（2026-12-02）**：合并进度文档；工具链装于 `D:\AIWork\toolchain`；打通 `assembleDebug`/`assembleRelease`/`cargo test`；产出含原生库 APK。
- **第 4 轮**：新增「逾期」分组（修复逾期 ACTIVE 任务 UI 不可达）；新增 `docs/规格覆盖对照.md`。
- **第 3 轮**：新增「已完成」分组；新增 JVM 单测（DateUtils/AppJson）；导入时恢复设置。
- **第 2 轮**：Coil3 DiskCache 改 okio Path + `SingletonImageLoader.Factory`；导出改 `VACUUM INTO`；新增 Rust 单测；补 `@OptIn`；去 ImageLoader `runBlocking`。
- **第 1 轮**：初始全量源码 + M0–M7。

## 10. 当前待办（下一步）
1. **Giscus 评论对齐**：若留言板里仍看不到你在 GitHub 上的评论，去「更多 → 设置 → 关于 → Giscus 评论配置」，把 mapping 切成 `specific`，term 填 GitHub Discussions 里那条 discussion 的**标题**。
2. 导航栏按压动效/指示器手感按真机观感再微调（缩放幅度、旋转角度、90ms 延迟）。
3. 节拍器可继续加：重音/弱音开关、速度术语（Andante/Allegro）、振动反馈、A-B 循环。
4. 无障碍/深色/纯黑主题走查（Release 签名已完成，见 §3）。
5. 已知小瑕疵：部分页面左侧有一条系统滚动条竖线（HyperOS 绘制，非 App 绘制）。

## 11. 归档说明
- 原 `docs/progress/进度-…-第N份.md`（第 1–4 份，两处副本）已移动（非删除）至 `D:\AIWork\_archive\20261202-progress-merge\`，可随时恢复。
