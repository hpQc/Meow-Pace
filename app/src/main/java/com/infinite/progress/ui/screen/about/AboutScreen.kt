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
import com.infinite.progress.BuildConfig
import com.infinite.progress.R
import com.infinite.progress.data.Updater
import com.infinite.progress.ui.component.CollapsibleSection
import com.infinite.progress.ui.icons.AppIcons
import kotlinx.coroutines.launch

private data class VersionEntry(val version: String, val date: String, val items: List<String>)

/** 每次版本都记一笔，条目尽量短；关于页折叠展示，不占篇幅。 */
private val VersionLog = listOf(
    VersionEntry(
        "0.4.6", "12-08",
        listOf(
            "每日任务次日结算：每次打卡生成一条永久「已完成」记录，次日照样在「已完成」里看得到当天，过去的每日任务不再直接消失",
            "长期任务只在结束日计入首页「今日要完成」数量，中间几天不再虚增",
            "新建每日任务可选「开始日期」；开始日设成明天的每日任务不再跑到今天打卡里（移到「未来」）",
            "底栏「双击当前 Tab 图标」平滑回到顶部；右下角「回到顶部」按钮改为平滑动画；首页顶部下拉刷新「今日工作台」",
            "底栏进出改平滑动画，修点右下角 GitHub 留言板时底栏「先闪一下」的问题",
            "修夜间模式下「练习」「更多」页主标题看不见",
            "数据页与首页统计区间新增「全部」，一次看全部记录",
            "任务详情备注增加「复制」按钮",
            "更多页新增「番茄闹钟」「猫猫提醒」二级页（入口先放，功能稍后实现）",
            "小组件重做为 2×2 日/夜双配色，理顺内部内容排布，点整块进 App",
            "关于页新增「检查更新」（GitHub Releases 自动检测、手动下载安装）；英文名 Meow Pace",
            "底栏最终：进入二级页改为页面从右往左滑入、直接盖住底栏（不再先消失/同时缩）；预测返回镜像底栏独立、取消时不闪；底部留白只给主 Tab，二级页铺满整屏",
            "首页下拉刷新重做为自绘可回弹（修偶尔一直转圈）；小组件恢复圆角、按尺寸自适应显示更多任务、修透明占格/卡桌面；留言板延迟创建 WebView 以保留滑入动画",
            "番茄钟从占位改为完整「任务导向」：选任务专注、番茄计入所选任务、勾选完成、可把大任务内部临时拆成子任务(带备注,全完成才完成原任务)、记录/统计、背景音；记录/统计在顶栏",
            "每日任务改为逐任务统计：打卡页底部逐任务显示「已完成 X / 逾期 Y」(卡片背景、删除不残留)；逾期累计不可撤销、已完成＝应完成−逾期反推；逾期任务今天完成算入今日、无留白",
            "首页「今日工作台」新增「NEW」新版本提示（每日最多检测 2 次，点击进关于页）；关于页新增 GitHub 仓库名+链接(外部浏览器)+图标；预测返回预览滚动位置与真实一致(含练习页)",
        ),
    ),
    VersionEntry(
        "0.4.5", "12-06",
        listOf(
            "设置外观：新增「跟随手机主题」开关（开启后屏蔽日间白/夜间深灰/纯黑）；删除「莫奈」主题按钮，「莫奈动态取色」仅日间白/夜间深灰可开、纯黑禁用",
            "打卡与待办：底部新增「每日任务」分类（全部每日必做总览）；今天待做的每日必做进入「今天打卡」可打卡，完成进「已完成」（修复完成后残留空白行）",
            "撤回任务：非今天完成的任务弹二次确认，今天的任务直接撤回",
            "数据页：日期从「打卡」副标题移到「区间汇总」标题后；区间选择新增「去年」",
            "四个主页面（首页/打卡待办/练习/更多）新增「回到顶部」浮钮：滚动到一定距离出现、一次性直达顶部、位置统一，打卡页与「新建任务」并排成组",
            "首页「今日待办」的「文本添加任务」图标改为笔，与打卡页一致",
            "训练计时器：显示配置的每组时长；点「完成本组」按实际用时对设计时长显示红/绿，休息期把该数字固定显示",
            "预测返回重做：全局唯一底栏 + 上一页双层跟手滑入；修复慢速返回松手闪回二级页；启用「返回桌面」预测返回（Android 15+）",
            "二级页不再有底部导航栏留白遮挡内容；主 Tab 返回首页恢复过渡动画",
        ),
    ),
    VersionEntry(
        "0.4.5", "12-05",
        listOf(
            "数据页：「练习」改「音乐练习」并并入节拍器总量；「训练汇总」独立为「运动训练」，去掉副标题时间",
            "完成反馈：修复快速点击偶发不播放、破碎/溶解闪烁、烟花音被吞且低频听不见",
            "修复任务拖动只能挪一格、语音输入误报无录音权限、语音/文本加任务输入框文字被遮",
            "任务排序改用行首拖动手柄；今日待办完成改为保尺寸淡出、列表平滑让位",
            "每日抽签改用 WebView 接入 omikuji-3d（全屏铺满、跟随主题、去掉十连），抽签按钮放回网页内底部",
            "修复抽签 WebView 黑屏/暗色标题看不清、抽完自动展开签文；修复预测返回后一级页空白、底栏丢失；完成动效补收尾帧消除残影",
            "移除语音输入：加任务只保留文本/Markdown 解析，删除录音权限与 VoiceInput 组件",
            "抽签摇一摇改原生传感器 + 设置开关控制；网页「启用手机震动反馈」接通原生震动（VIBRATE）",
            "底栏改回单一共享 Shell（只在 4 个主 Tab 显示，避免每页重建跳动）；二级页预测返回时镜像底栏",
            "任务拖动改为整行长按 + 行内手柄，修复首/末项拖动鬼畜",
            "拖动改为「按下快照 + 累计位移」：拖动中不重排、松手才落位；去掉行首拖动把柄，直接拖卡片；预测返回镜像底栏按手势进度显示",
        ),
    ),
    VersionEntry(
        "0.4.4", "12-05",
        listOf(
            "数据页精简：只留区间汇总（打卡/练习/训练）+ 节拍器汇总 + 存储",
            "首页统计卡去掉点击下钻（及残留死代码）；练习页记住上次的节拍器/运动打卡",
            "打卡与待办：长期目标、今天打卡可长按拖动排序，顺序同步到首页待办与已完成",
            "完成任务新增动效（无/破碎/溶解）+ 程序化音效 + 今日全清烟花，均可在设置切换",
            "修正小组件尺寸：minWidth/minHeight 110dp，真正 2×2（原来 180×160 实际是 3×3）",
            "灵动岛设置项改为如实说明：第三方需系统白名单，未授权仅普通常驻通知",
        ),
    ),
    VersionEntry(
        "0.4.3", "12-05",
        listOf(
            "首页贴片卡片去掉整块大底座，三张卡各自独立 + 各自叠 2 层下沿",
            "运动打卡页移除训练汇总卡，改到数据页；数据页新增训练汇总卡与节拍器汇总卡",
        ),
    ),
    VersionEntry(
        "0.4.2", "12-05",
        listOf(
            "贴片卡片改叠层可切，加本周/本月/今年/自定义区间；数据页与训练汇总同步",
            "小组件显示 3 条任务 + 进度；留言板跟随明暗主题",
            "抽签更拟物 + 结果弹窗压暗 + 摇一摇（设置开启）；修复图片缓存过期不生效",
        ),
    ),
    VersionEntry(
        "0.4.1", "12-04",
        listOf(
            "新增每日抽签：程序化竹筒 + 单抽/十连/历史 100 条/重置",
            "新增数据页（只读）与桌面/负一屏小组件、灵动岛常驻",
            "移除预测返回开关（平台限制无法真正关闭）；动效开关接管导航与百分比动画",
            "明日 TOP5 自动保存；运动计时自动滚到动作卡；隔天训练",
        ),
    ),
    VersionEntry(
        "0.4.0", "12-04",
        listOf(
            "包名变更为 top.qwqsky.index，正式签名发布",
            "任务卡点开显示等级与备注（0.3.6 起）",
        ),
    ),
    VersionEntry(
        "0.3.6", "12-04",
        listOf(
            "点任务卡片弹出详情：展示等级与备注，点叉或点空白处自动关闭",
            "首页今日待办与打卡页的任务卡都能打开详情",
            "Release 改用正式签名（独立 keystore），可正常发布",
        ),
    ),
    VersionEntry(
        "0.3.5", "12-04",
        listOf(
            "默认顺序改为：今日待办 → 热力图 → 贴片卡片",
            "首页与打卡页支持语音输入 / 粘贴清单批量加任务",
            "运动打卡支持按周递进计划（第 1 周 1 组、第 2 周 3 组…）",
        ),
    ),
    VersionEntry(
        "0.3.4", "12-04",
        listOf(
            "首页模块可长按拖动排序（默认：今日待办 → 热力图 → 贴片卡片；工作台固定最上）",
            "热力图切换改为叠层动效，不再是左右平移",
            "今日完成百分比改为整数跳动 + 放大回弹",
            "明日 TOP5 改为单行内联填写，凌晨 4 点才转换",
            "任务行更紧凑，逾期任务的操作收进菜单",
        ),
    ),
    VersionEntry(
        "0.3.3", "12-04",
        listOf(
            "预测式返回做成开关（默认开）",
            "显示 GitHub 显示名（QWQ）并可退出关联",
            "卡片等高；热力图可切打卡/练习/运动",
            "运动打卡新增训练计时器（自动记组 + 自动休息）",
        ),
    ),
    VersionEntry(
        "0.3.2", "12-04",
        listOf(
            "第 3 页补标题，新增运动打卡（动作/组数/休息/热力图/撤销）",
            "留言板改为右下角扩散进入",
            "导出导入支持新表，老备份也能导入",
        ),
    ),
    VersionEntry(
        "0.3.1", "12-03",
        listOf(
            "主页改云端仪表盘，适配手机/平板",
            "打卡页分长期目标与今天打卡，支持改时间区间",
        ),
    ),
)

private val Licenses = listOf(
    "AndroidX Core / Activity / Lifecycle（Apache-2.0）",
    "Jetpack Compose：UI、Foundation、Material3、WindowSizeClass（Apache-2.0）",
    "Navigation Compose（Apache-2.0）",
    "AndroidX SplashScreen（Apache-2.0）",
    "AndroidX WebKit（Apache-2.0）",
    "DataStore Preferences（Apache-2.0）",
    "Kotlin 标准库 / Kotlin Coroutines（Apache-2.0）",
    "kotlinx.serialization（Apache-2.0）",
    "Coil3 图片加载（Apache-2.0）",
    "OkHttp 网络层（全 App 共用一个 client，Apache-2.0）",
    "AndroidX Core SplashScreen / Activity Result（Apache-2.0）",
    "AndroidX Lifecycle / ViewModel Compose（Apache-2.0）",
    "Rust：rusqlite（MIT）、serde / serde_json（MIT/Apache-2.0）",
    "Rust：chrono（MIT/Apache-2.0）、uuid（MIT/Apache-2.0）、jni（MIT/Apache-2.0）",
    "Rust：zip（MIT）、sha2（MIT/Apache-2.0）、log / android_logger（MIT/Apache-2.0）",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(versionName: String, onBack: () -> Unit) {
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
                        "更新 2026-12-08",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RepoLink()
            }

            UpdateSection(versionName)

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
private fun UpdateSection(currentVersion: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }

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
