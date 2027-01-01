package com.infinite.progress.ui.screen.about

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.BuildConfig
import com.infinite.progress.R
import com.infinite.progress.data.DebugConfig
import com.infinite.progress.data.Updater
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.component.CollapsibleSection
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.util.DateUtils
import kotlinx.coroutines.launch

private data class VersionEntry(val version: String, val date: String, val items: List<String>)

/** 每次版本都记一笔，条目尽量短；关于页折叠展示，不占篇幅。 */
private val VersionLog = listOf(
    VersionEntry(
        "0.5.1", "01-01",
        listOf(
            "DSH 协同桥重构：改为手机主动连接电脑端 WebSocket（局域网直连），前台服务常驻 + 断线自动重连，覆盖安装与重启后自动恢复连接；旧版配对升级后重新扫描电脑端二维码即可",
            "协同桥省电优化：长间隔退避重连、去掉轮询与 Wi-Fi 锁；息屏且电脑端离线约 30 秒后暂停重试（夜间关电脑零网络请求），亮屏 / 解锁 / 切网立即重连",
            "主页提醒区升级：有逾期任务时在 NEW 同位置显示同款「逾期 N 项」胶囊（NEW 不显示也照常显示，两者同在时纵向排列：逾期在上、NEW 在下）；点击直达任务页并自动滚到逾期分组",
            "主页日期增强：加入当前年份与农历（如「冬月廿四」「腊八」「春节」），问候语与日期同放左侧容器，布局不再被右侧标签顶开",
            "设置项「锁定竖屏方向」简化为「锁定方向」：开启时锁定竖屏（不再区分手机 / 平板宽度），关闭后不限制方向，需要转动时在 GMI 左下角点击安卓旋转按钮即可",
            "修复协同桥断线后反复重试耗电、任务页筛选后跳转逾期位置等问题",
        ),
    ),
    VersionEntry(
        "0.5.0", "12-27",
        listOf(
            "热力图与标记配色自定义：平常打卡主热力图、隐藏打卡独立热力图及主热力图叠加标记支持分别切换「使用主题色 / 自定义颜色」，内置预设色板与 Hex 色值手动输入",
            "主页热力图界面精简：开启「标记到主热力图」时仅在格子上显示叠加标记，不再显示标题栏的「· 标记」图例文字",
            "新增「日记」功能：支持按日期记录与补记、全文卡片查看、关键字搜索与排序、分页加载，以及编辑自动保存与空稿保护；打卡页右下角拆分「写日记 / 新建任务」双按钮",
            "新增「隐藏打卡（私密习惯）」：独立本机数据表与年度热力图（默认折叠），支持一键打卡、补打卡、历史记录分页查看与删除，并可按需叠加标记到主热力图",
            "新增「晚间任务提醒」：每天 20:00–22:00 省电闹钟触发一次灵动岛提醒（常驻 5 分钟，可预览测试），汇总今日未做与明日待办",
            "交互与显示优化：新建任务表单引入弹性分段选择条与日期快捷预设；新增「锁定竖屏方向」开关（平板 / 折叠屏宽屏自动允许旋转）",
            "仓库许可说明更新：基于 Apache License 2.0 附加 NO CLAUDE / #DeClaude 排除条款",
        ),
    ),
    VersionEntry(
        "0.4.9", "12-24",
        listOf(
            "练习页单手重构：底部球形 FAB 一键切换节拍器 / 运动打卡，节拍器改为全屏对称三键，统计与热力图按钮统一到右上角",
            "练习页统计浮层升级：改用任务详情同款容器变换展开动效，并挂载到顶层全局宿主，彻底修复误触底栏切页的问题",
            "灵动岛实时活动 v2：拆分「灵动岛实时活动与任务播报」与「常驻进度通知」两项独立开关；进行中支持番茄钟 / 节拍器 / 运动打卡上岛与快捷控制",
            "早间任务短暂播报：首次解锁（06:30–11:30）或约 08:30 自动弹出 25 秒今日任务提醒后自动收起，零后台常驻保活",
            "优化灵动岛与点击恢复：MainActivity 改为 singleTop，修复点开或暂停节拍器后进度重置；缩短上岛短文案并补充应用大图标",
            "猫猫提醒息屏省电：监听息屏 / 亮屏自动暂停与恢复轮询，空闲轮询间隔放宽至 8 秒",
            "新增新手引导浮层：5 步只读图文演示并拦截误触（含双击底栏图标平滑回顶提示），可在「设置 → 关于」重新查看",
            "新增趣味成就徽章（入口位于「设置 → 关于」）：短 / 中 / 长期共 15 条梗标题成就，纯本地计算并配顶部轻量解锁横幅；修复莫奈色暗色模式文字对比度与 3D 抽签成就计数，运动打卡成就改为按天数统计",
            "默认开关精简：莫奈取色、完成特效、完成音效与烟花音效默认改为关闭，按需开启更清爽省电",
        ),
    ),
    VersionEntry(
        "0.4.8", "12-21",
        listOf(
            "任务详情升级为正式二级页面：接入整页推入与预测返回双层跟手过渡，保留备注复制与编辑 / 完成 / 撤回 / 删除等操作",
            "猫猫提醒补齐四项权限与后台限制（使用情况访问、悬浮窗、忽略电池优化、后台自启动），精确统计今日真实前台用时（04:00 起算）并支持拦截暂停媒体",
            "设置页系统权限与后台限制统一归类，精简提示文案并在返回时自动刷新授权状态；优化二级页导航防抖与返回手势",
            "新增 DSH 局域网联动面板：支持扫码反向配对（动态申请摄像机权限）、开关持久化自动恢复、离线缓存防空数据覆盖与权限精细控制",
            "留言板与设置对齐：默认 Client ID 改为本机构建注入且界面不回显，填写自定义 ID 可覆盖；槽位 1 内置默认只读、槽位 2 可编辑双向同步",
            "节拍器体验打磨：新增拍点节拍灯与专注放大模式，优化 360° 连续 6 圈细调滑块、对称控制栏，支持暂停续计与一键重置，热力图统一卡片底座",
            "打卡页「按日期与关键字找任务」改为默认收起的放大镜搜索，已完成列表按完成日期降序并支持流畅滚动",
            "数据页「每日任务 · 补签」防误触优化：支持范围筛选、任务默认折叠、二次确认与撤回提示",
            "签到表改为半月一页并统一透明印章盖章动效；全局弹出动画起点对齐，修复返回时深色残影",
            "全局统一凌晨 04:00 日切，每日任务历史完成记录并入逐任务统计；精简 SOP 日历统计与删除确认，统一底栏与更多页图标",
            "修复首页归档卡片底部空白条、返回主页与其他视图不再闪烁重载，SOP / PEST·SWOT / 4P 支持预测返回滚动位置预览与双击底栏回顶",
            "新增「任务瀑布流」外观开关：首页今日待办、今日已完成与打卡待办任务卡支持切换为两列紧凑卡片",
            "优化短列表双击底栏回顶动画，修复「更多」页回顶过快的问题",
        ),
    ),
    VersionEntry(
        "0.4.7", "12-10",
        listOf(
            "设置新增「开发者 / Debug」模式：支持顶部 DEBUG 提示、独立空测试库与导出调试日志",
            "修复桌面小组件：已完成的每日任务不再重复计入待办，次日可自动刷新今日任务",
            "番茄钟新增 OLED 纯黑省电模式：无操作超时后纯黑低亮防烧屏，轻触即可恢复",
            "番茄钟记录迁入 SQLite 并按天聚合：到点即刻保存，清理历史明细后长期统计仍完整保留",
            "优化首页 NEW 徽标位置与关于页自动更新展示：点进关于页自动显示新版本与下载入口",
            "二级页改为整页推入与预测返回跟手过渡，双击底栏平滑回顶",
            "新增「猫猫提醒」：使用情况监控 + 全屏猫猫视频通话拦截；数据页新增番茄钟汇总、猫猫用时与缓存清理",
        ),
    ),
    VersionEntry(
        "0.4.6", "12-08",
        listOf(
            "每日任务支持次日结算：每次打卡都会留下一条永久完成记录，第二天回看依然清楚，过去的打卡不再直接消失",
            "长期任务只在结束当天计入首页「今日要完成」，中间几天不再虚增待办数量",
            "新建每日任务支持自选「开始日期」，定在明天的任务会自动归入「未来」，不会提前混进今天打卡里",
            "交互手感打磨：底栏支持双击平滑回顶，首页顶部支持下拉刷新；进入二级页直接由右侧滑入覆盖底栏，返回手势跟手不闪烁",
            "修复夜间模式下「练习」与「更多」页主标题看不清的问题",
            "数据页与首页统计新增「全部」时间区间，随时查看累计数据",
            "任务详情页的备注支持一键复制",
            "更多页新增「番茄闹钟」与「猫猫提醒」入口",
            "重做 2×2 桌面小组件：支持日/夜双配色，按小组件尺寸自适应显示更多任务，点击整块即可打开 App",
            "关于页新增「检查更新」与 GitHub 仓库入口；正式启用英文名 Meow Pace",
            "番茄闹钟正式上线：支持关联具体任务专注、一键勾选完成，还能把大任务临时拆成带备注的子任务；自带记录统计与雨声/海浪/风扇背景音",
            "每日任务升级为逐项统计：打卡页底部清晰展示每个任务的「已完成 / 逾期」次数；逾期任务当天补做也算今日完成",
            "首页「今日工作台」新增新版本「NEW」提醒，点击直接跳转关于页查看更新",
        ),
    ),
    VersionEntry(
        "0.4.5", "12-06",
        listOf(
            "外观设置调整：新增「跟随手机主题」开关；精简主题选项，保留日间白、夜间深灰与纯黑模式（莫奈动态取色支持在日间与深灰下开启）",
            "打卡页底部新增「每日任务」总览区，方便查看所有每日必做；待办与已完成自动归类，修复完成后偶发残留空白行的问题",
            "撤回打卡更防误触：撤回非今天完成的任务会弹出二次确认，当天的任务则直接撤回",
            "数据页统计区间新增「去年」，优化区间日期显示位置",
            "四个主页面统一加入右下角「回到顶部」按钮，长列表一键直达顶部",
            "首页「今日待办」的添加按钮图标与打卡页统一",
            "训练计时器显示每组预设时长，完成本组后按实际用时快慢显示绿/红提示",
            "重做返回手势体验：二级页侧滑返回时上一页与底栏跟手滑出，修复松手瞬间闪回的问题；支持 Android 15+ 返回桌面预测动画",
        ),
    ),
    VersionEntry(
        "0.4.5", "12-05",
        listOf(
            "数据页调整：「练习」更名为「音乐练习」并计入节拍器时长；「训练汇总」独立为「运动训练」",
            "优化任务完成反馈：修复快速连续点击时动效或音效偶发丢失、低频烟花声听不清的问题",
            "改进任务排序与输入体验：长按卡片即可直接拖动排序，松手再落位，拖动过程更跟手；修复输入框文字被遮挡的问题",
            "今日待办完成动效改为原地淡出、列表平滑让位",
            "每日抽签升级为 3D 签筒界面：全屏显示并跟随系统明暗主题，支持摇一摇抽签与手机震动反馈，抽完自动展开签文",
            "精简任务添加方式：专注文本与清单粘贴批量识别，移除语音输入",
        ),
    ),
    VersionEntry(
        "0.4.4", "12-05",
        listOf(
            "精简数据页结构：聚焦展示区间汇总（打卡/练习/训练）、节拍器汇总与本地存储占用",
            "练习页自动记住上次停留的标签页（节拍器或运动打卡）",
            "打卡页的「长期目标」与「今天打卡」支持长按拖动排序，并自动同步到首页列表",
            "新增任务完成反馈设置：支持切换无动效、破碎或溶解效果，搭配专属音效与今日全清烟花",
            "修正桌面小组件默认尺寸，适配标准 2×2 格子",
            "完善灵动岛设置说明：如实标注需系统白名单授权，未授权时自动降级为普通常驻通知",
        ),
    ),
    VersionEntry(
        "0.4.3", "12-05",
        listOf(
            "首页贴片卡片视觉优化：去掉整块大底座，三张卡片独立展示并带有叠层效果",
            "调整统计卡片布局：将运动打卡页的训练汇总移至数据页，与节拍器汇总统一查看",
        ),
    ),
    VersionEntry(
        "0.4.2", "12-05",
        listOf(
            "首页贴片卡片支持切换叠层，新增本周、本月、今年与自定义时间区间，与数据页保持同步",
            "桌面小组件支持显示 3 条待办任务与今日进度；留言板自动跟随明暗主题",
            "优化每日抽签拟物光影与摇一摇交互；修复图片缓存过期不生效的问题",
        ),
    ),
    VersionEntry(
        "0.4.1", "12-04",
        listOf(
            "新增「每日抽签」功能：支持单抽、十连抽与最近 100 条抽签历史记录",
            "新增只读「数据」统计页、桌面小组件以及灵动岛常驻通知",
            "动效总开关全面接管页面切换与百分比跳动动画",
            "明日 TOP5 支持输入后自动保存；运动计时自动滚动定位到当前动作；新增「隔天做」训练周期",
        ),
    ),
    VersionEntry(
        "0.4.0", "12-04",
        listOf(
            "启用全新正式包名并配置正式签名发布",
        ),
    ),
    VersionEntry(
        "0.3.6", "12-04",
        listOf(
            "点击任务卡片可弹出详情层，查看任务等级与备注信息",
            "首页今日待办与打卡页的任务卡都能打开详情",
            "Release 版本切换为正式签名打包",
        ),
    ),
    VersionEntry(
        "0.3.5", "12-04",
        listOf(
            "调整首页默认模块顺序为：今日待办 → 热力图 → 贴片卡片",
            "首页与打卡页支持粘贴文本清单批量加任务",
            "运动打卡新增「按周递进计划」，可按周自动递增训练组数",
        ),
    ),
    VersionEntry(
        "0.3.4", "12-04",
        listOf(
            "首页模块支持长按自由拖动调整顺序（今日工作台固定在最上方）",
            "热力图切换改用平滑叠层过渡，今日完成率支持数字跳动与回弹动效",
            "明日 TOP5 改为单行直接填写，次日凌晨 4 点自动转为今日待办",
            "优化任务列表行距，逾期任务的操作统一收纳进更多菜单",
        ),
    ),
    VersionEntry(
        "0.3.3", "12-04",
        listOf(
            "个人资料支持显示 GitHub 昵称并可随时退出关联",
            "统一首页卡片高度，热力图支持一键切换打卡、练习与运动数据",
            "运动打卡新增训练计时器，支持自动计组与自动进入组间休息",
        ),
    ),
    VersionEntry(
        "0.3.2", "12-04",
        listOf(
            "新增「运动打卡」模块，支持记录动作、组数、休息时间与独立热力图",
            "备份导入功能兼容旧版本导出的数据包",
        ),
    ),
    VersionEntry(
        "0.3.1", "12-03",
        listOf(
            "重做主页仪表盘布局，同时适配手机与平板屏幕",
            "打卡页拆分为「长期目标」与「今天打卡」，并支持自定义统计时间区间",
        ),
    ),
)


private val Licenses = listOf(
    "本项目自身：喵步同行 / Meow Pace（Infinite Progress，Apache-2.0）",
    "AndroidX Core / Activity / Lifecycle（Apache-2.0）",
    "Jetpack Compose：UI、Foundation、Material3、WindowSizeClass（Apache-2.0）",
    "Navigation Compose（Apache-2.0）",
    "AndroidX SplashScreen（Apache-2.0）",
    "DataStore Preferences（Apache-2.0）",
    "Kotlin 标准库 / Kotlin Coroutines（Apache-2.0）",
    "kotlinx.serialization（Apache-2.0）",
    "Coil3 图片加载（Apache-2.0）",
    "OkHttp 网络层（全 App 共用一个 client，Apache-2.0）",
    "AndroidX Lifecycle / ViewModel Compose（Apache-2.0）",
    "JUnit 4（EPL-1.0，单元测试）",
    "SQLite（Public Domain，随 rusqlite bundled 编译引入）",
    "Rust：rusqlite（MIT）、serde / serde_json（MIT/Apache-2.0）",
    "Rust：chrono（MIT/Apache-2.0）、uuid（MIT/Apache-2.0）、jni（MIT/Apache-2.0）",
    "Rust：zip（MIT）、sha2（MIT/Apache-2.0）、log / android_logger（MIT/Apache-2.0）",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(versionName: String, onBack: () -> Unit) {
    // 主页每日检测到新版本时会把版本号写进设置；这里读出来，让关于页无需手动点「检查更新」也能看到。
    val settings by ServiceLocator.settingsRepository.settings
        .collectAsStateWithLifecycle(initialValue = null)
    val today = DateUtils.logicalToday()
    val knownNewVersion = settings?.let {
        if (it.updateCheckDate == today) {
            // 调试模式已关时，残留的模拟 9.9.9 不算更新
            it.newVersionAvailable?.takeUnless { v -> v == "9.9.9" && !DebugConfig.enabled }
        } else null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("关于") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("喵步同行", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Meow Pace",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("版本 $versionName", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "更新 2026-12-14",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RepoLink()
            }

            UpdateSection(versionName, knownNewVersion)

            Text("开发进度", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            // 只保留最近 5 条：进度越积越多，全列出来会占满整页
            VersionLog.take(5).forEachIndexed { index, entry ->
                CollapsibleSection(
                    title = "v${entry.version} · ${entry.date}",
                    subtitle = if (index == 0) "当前版本" else null,
                    initiallyExpanded = index == 0,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        entry.items.forEach { line ->
                            Text(
                                "· $line",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Text("开源许可", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            CollapsibleSection(title = "使用的开源组件", subtitle = "共 ${Licenses.size} 项", initiallyExpanded = false) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Licenses.forEach { line ->
                        Text(
                            "· $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 早期版本（页面最近 5 条之外）改动汇总：只写做了什么，不写版本号
            val historyItems = VersionLog.drop(5).flatMap { it.items }
            CollapsibleSection(
                title = "历史修改记录",
                subtitle = "早期版本改动（共 ${historyItems.size} 条）",
                initiallyExpanded = false,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    historyItems.forEach { line ->
                        Text(
                            "· $line",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** 关于页右上角：GitHub 仓库名 + 链接（点开用外部浏览器打开仓库）。 */
@Composable
private fun RepoLink() {
    val ctx = LocalContext.current
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainer,
        onClick = {
            runCatching {
                ctx.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/hpQc/Meow-Pace"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        },
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                AppIcons.GitHub,
                contentDescription = "GitHub 仓库",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Column {
                Text(
                    "GitHub",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("Meow-Pace", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: Updater.ReleaseInfo) : UpdateState
    data class Downloading(val info: Updater.ReleaseInfo) : UpdateState
    data class Failed(val message: String) : UpdateState
}

private fun statusText(s: UpdateState): String = when (s) {
    UpdateState.Idle -> "点按钮检查 GitHub 上有没有新版本"
    UpdateState.Checking -> "正在检查…"
    UpdateState.UpToDate -> "已是最新版本"
    is UpdateState.Available -> "发现新版本 v${s.info.version}"
    is UpdateState.Downloading -> "正在下载 v${s.info.version}…"
    is UpdateState.Failed -> s.message
}

/** 关于页的「检查更新」卡片：自动检测 + 手动下载安装（不静默更新）。 */
@Composable
private fun UpdateSection(currentVersion: String, knownNewVersion: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 主页当天检测到新版本（NEW）时，进关于页直接以上面已知的版本号作为初始状态，
    // 不用再手动点「检查更新」。随后后台再联网补全 apk 下载地址。
    var state by remember(knownNewVersion) {
        mutableStateOf<UpdateState>(
            if (knownNewVersion != null && Updater.isNewer(knownNewVersion, currentVersion)) {
                UpdateState.Available(Updater.ReleaseInfo(knownNewVersion, "", null))
            } else {
                UpdateState.Idle
            },
        )
    }
    var autoTried by remember(knownNewVersion) { mutableStateOf(false) }
    LaunchedEffect(knownNewVersion) {
        if (!autoTried && knownNewVersion != null && Updater.isNewer(knownNewVersion, currentVersion)) {
            autoTried = true
            Updater.fetchLatest().onSuccess { info ->
                // 只在仍处于「发现新版本」时补全，避免覆盖用户已经点下的「下载中」等状态。
                if (Updater.isNewer(info.version, currentVersion) && state is UpdateState.Available) {
                    state = UpdateState.Available(info)
                }
            }
        }
    }

    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("版本更新", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    "当前 $currentVersion",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                statusText(state),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when (val s = state) {
                    is UpdateState.Available -> {
                        Button(onClick = {
                            val url = s.info.apkUrl
                            if (url == null) {
                                Updater.openReleasesPage(context)
                            } else {
                                scope.launch {
                                    state = UpdateState.Downloading(s.info)
                                    val file = Updater.downloadApk(context, url)
                                    if (file != null) {
                                        Updater.installApk(context, file)
                                        state = UpdateState.Idle
                                    } else {
                                        state = UpdateState.Failed("下载失败，请稍后重试，或到 Releases 页手动下载")
                                    }
                                }
                            }
                        }) { Text("下载并安装 v${s.info.version}") }
                        TextButton(onClick = { Updater.openReleasesPage(context) }) { Text("浏览器打开") }
                    }
                    is UpdateState.Downloading -> {
                        Button(onClick = {}, enabled = false) { Text("下载中…") }
                    }
                    else -> {
                        Button(
                            enabled = state != UpdateState.Checking,
                            onClick = {
                                scope.launch {
                                    state = UpdateState.Checking
                                    val r = Updater.fetchLatest()
                                    state = r.fold(
                                        onSuccess = { info ->
                                            if (Updater.isNewer(info.version, currentVersion)) {
                                                UpdateState.Available(info)
                                            } else {
                                                UpdateState.UpToDate
                                            }
                                        },
                                        onFailure = { e ->
                                            UpdateState.Failed(
                                                "检查失败：${e.message ?: "网络错误"}（仓库还没发布 Release 时也会这样）",
                                            )
                                        },
                                    )
                                }
                            },
                        ) { Text(if (state == UpdateState.Checking) "检查中…" else "检查更新") }
                    }
                }
            }
        }
    }
}
