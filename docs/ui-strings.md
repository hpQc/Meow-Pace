# 喵步同行 · UI 文案全量导出（v0.4.0）

> App 里**所有用户可见文案**的完整清单，直接从源码抽取（含中文标点）。
>
> **改法**：只改「文案」这一列，「文件:行」是定位用的别动。改完告诉我，我按定位写回源码，然后重新导出这份文件。
>
> 带 \$ 的是 Kotlin 模板变量（如 \），保留花括号内容。

| # | 文件:行 | 文案 |
|---|---|---|
| 1 | `data\ExportImportManager.kt:23` | 导出失败了喵 |
| 2 | `data\ExportImportManager.kt:24` | 写不进目标文件喵 |
| 3 | `data\ExportImportManager.kt:38` | 读不了所选文件喵 |
| 4 | `data\ExportImportManager.kt:42` | 导入失败：格式 / schema / 校验和没过 |
| 5 | `data\ExportImportManager.kt:52` | 配置可以读取喵 |
| 6 | `data\model\Filters.kt:8` | 本月活跃天数 |
| 7 | `data\model\Filters.kt:8` | 天 |
| 8 | `data\model\Filters.kt:9` | 连续天数 |
| 9 | `data\model\Filters.kt:9` | 天 |
| 10 | `data\model\Filters.kt:10` | 完成率 |
| 11 | `data\model\Models.kt:140` | 按日期区间 |
| 12 | `data\Prefs.kt:60` | 贴片卡片 |
| 13 | `data\Prefs.kt:61` | 今日待办 |
| 14 | `data\Prefs.kt:62` | 热力图 |
| 15 | `data\Prefs.kt:90` | 切深色偶现闪白 |
| 16 | `data\TaskRepository.kt:29` | 按分组监听 |
| 17 | `data\TaskRepository.kt:52` | 分组独立查询 |
| 18 | `ui\AppNavHost.kt:75` | 过渡中 |
| 19 | `ui\AppNavHost.kt:95` | 立即切换 |
| 20 | `ui\AppNavHost.kt:174` | GitHub 留言板 |
| 21 | `ui\AppRoot.kt:24` | 启动闪屏 |
| 22 | `ui\component\Common.kt:43` | 低 |
| 23 | `ui\component\Common.kt:44` | 中 |
| 24 | `ui\component\Common.kt:45` | 高 |
| 25 | `ui\component\Common.kt:46` | 紧急 |
| 26 | `ui\component\Common.kt:50` | 进行中 |
| 27 | `ui\component\Common.kt:51` | 已完成 |
| 28 | `ui\component\Common.kt:52` | 已归档 |
| 29 | `ui\component\Common.kt:53` | 已放弃 |
| 30 | `ui\component\Common.kt:57` | ${t.title}，优先级${t.priority.zh()}，计划${t.planDate} |
| 31 | `ui\component\Common.kt:78` | 每日 |
| 32 | `ui\component\Common.kt:97` | $title（$count） |
| 33 | `ui\component\Common.kt:138` | 已展开 |
| 34 | `ui\component\Common.kt:138` | 已收起 |
| 35 | `ui\component\Common.kt:199` | $label，$subtitle |
| 36 | `ui\component\Common.kt:200` | 已开启 |
| 37 | `ui\component\Common.kt:200` | 已关闭 |
| 38 | `ui\component\Heatmap.kt:51` | 一 |
| 39 | `ui\component\Heatmap.kt:51` | 二 |
| 40 | `ui\component\Heatmap.kt:51` | 三 |
| 41 | `ui\component\Heatmap.kt:51` | 四 |
| 42 | `ui\component\Heatmap.kt:51` | 五 |
| 43 | `ui\component\Heatmap.kt:51` | 六 |
| 44 | `ui\component\Heatmap.kt:51` | 日 |
| 45 | `ui\component\Heatmap.kt:70` | 年度热力图，共活跃 $active 天，累计完成 $total 次；点击格子查看详情 |
| 46 | `ui\component\Heatmap.kt:157` | ${date.monthValue}月 |
| 47 | `ui\component\Heatmap.kt:217` | 已完成 |
| 48 | `ui\component\Heatmap.kt:218` | 项 |
| 49 | `ui\component\Heatmap.kt:229` | 今天 ${LocalDate.now().format(DateTimeFormatter.ofPattern( |
| 50 | `ui\component\Heatmap.kt:235` | $year 年 |
| 51 | `ui\component\QuickAddDialog.kt:43` | 语音 / 文本加任务 |
| 52 | `ui\component\QuickAddDialog.kt:52` | 说一句，或粘贴清单 / Markdown 吧 |
| 53 | `ui\component\QuickAddDialog.kt:65` | 点麦克风说话，识别后会帮填进框里喵 |
| 54 | `ui\component\QuickAddDialog.kt:76` | 将添加 ${parsed.size} 条 |
| 55 | `ui\component\QuickAddDialog.kt:81` | · ${p.title}（${p.planDate}） |
| 56 | `ui\component\QuickAddDialog.kt:88` | … 还有 ${parsed.size - 8} 条 |
| 57 | `ui\component\QuickAddDialog.kt:97` | 添加 |
| 58 | `ui\component\QuickAddDialog.kt:99` | 取消 |
| 59 | `ui\component\VoiceInput.kt:46` | 这台设备不支持语音识别喵 |
| 60 | `ui\component\VoiceInput.kt:62` | 没听清喵，再说一次吧 |
| 61 | `ui\component\VoiceInput.kt:63` | 语音识别需要网络 |
| 62 | `ui\component\VoiceInput.kt:64` | 没有录音权限 |
| 63 | `ui\component\VoiceInput.kt:65` | 语音识别失败（$error） |
| 64 | `ui\component\VoiceInput.kt:73` | 没听清喵，再说一次吧 |
| 65 | `ui\component\VoiceInput.kt:79` | 语音识别没启动起来喵 |
| 66 | `ui\component\VoiceInput.kt:85` | 要先给录音权限才能听你说喵 |
| 67 | `ui\component\VoiceInput.kt:103` | 正在听… |
| 68 | `ui\component\VoiceInput.kt:103` | 语音输入 |
| 69 | `ui\nav\FloatingCapsuleBar.kt:82` | 超出 |
| 70 | `ui\nav\FloatingCapsuleBar.kt:95` | GitHub 留言板 |
| 71 | `ui\nav\FloatingCapsuleBar.kt:162` | 未选中 |
| 72 | `ui\nav\NavItem.kt:14` | 主页 |
| 73 | `ui\nav\NavItem.kt:15` | 打卡待办 |
| 74 | `ui\nav\NavItem.kt:16` | 练习 |
| 75 | `ui\nav\NavItem.kt:17` | 更多 |
| 76 | `ui\screen\about\AboutScreen.kt:29` | 默认顺序改为：今日待办 → 热力图 → 贴片卡片 |
| 77 | `ui\screen\about\AboutScreen.kt:30` | 首页与打卡页支持语音输入 / 粘贴清单批量加任务 |
| 78 | `ui\screen\about\AboutScreen.kt:31` | 运动打卡支持按周递进计划（第 1 周 1 组、第 2 周 3 组…） |
| 79 | `ui\screen\about\AboutScreen.kt:37` | 首页模块可长按拖动排序（默认：今日待办 → 热力图 → 贴片卡片；工作台固定最上） |
| 80 | `ui\screen\about\AboutScreen.kt:38` | 热力图切换改为叠层动效，不再是左右平移 |
| 81 | `ui\screen\about\AboutScreen.kt:39` | 今日完成百分比改为整数跳动 + 放大回弹 |
| 82 | `ui\screen\about\AboutScreen.kt:40` | 明日 TOP5 改为单行内联填写，凌晨 4 点才转换 |
| 83 | `ui\screen\about\AboutScreen.kt:41` | 任务行更紧凑，逾期任务的操作收进菜单 |
| 84 | `ui\screen\about\AboutScreen.kt:47` | 预测式返回做成开关（默认开） |
| 85 | `ui\screen\about\AboutScreen.kt:48` | 显示 GitHub 显示名（QWQ）并可退出关联 |
| 86 | `ui\screen\about\AboutScreen.kt:49` | 卡片等高；热力图可切打卡/练习/运动 |
| 87 | `ui\screen\about\AboutScreen.kt:50` | 运动打卡新增训练计时器（自动记组 + 自动休息） |
| 88 | `ui\screen\about\AboutScreen.kt:56` | 第 3 页补标题，新增运动打卡（动作/组数/休息/热力图/撤销） |
| 89 | `ui\screen\about\AboutScreen.kt:57` | 留言板改为右下角扩散进入 |
| 90 | `ui\screen\about\AboutScreen.kt:58` | 导出导入支持新表，老备份也能导入 |
| 91 | `ui\screen\about\AboutScreen.kt:64` | 主页改云端仪表盘，适配手机/平板 |
| 92 | `ui\screen\about\AboutScreen.kt:65` | 打卡页分长期目标与今天打卡，支持改时间区间 |
| 93 | `ui\screen\about\AboutScreen.kt:71` | AndroidX Core / Activity / Lifecycle（Apache-2.0） |
| 94 | `ui\screen\about\AboutScreen.kt:72` | Jetpack Compose：UI、Foundation、Material3、WindowSizeClass（Apache-2.0） |
| 95 | `ui\screen\about\AboutScreen.kt:73` | Navigation Compose（Apache-2.0） |
| 96 | `ui\screen\about\AboutScreen.kt:74` | AndroidX SplashScreen（Apache-2.0） |
| 97 | `ui\screen\about\AboutScreen.kt:75` | AndroidX WebKit（Apache-2.0） |
| 98 | `ui\screen\about\AboutScreen.kt:76` | DataStore Preferences（Apache-2.0） |
| 99 | `ui\screen\about\AboutScreen.kt:77` | Kotlin 标准库 / Kotlin Coroutines（Apache-2.0） |
| 100 | `ui\screen\about\AboutScreen.kt:78` | kotlinx.serialization（Apache-2.0） |
| 101 | `ui\screen\about\AboutScreen.kt:79` | Coil3 及 OkHttp 网络层（Apache-2.0） |
| 102 | `ui\screen\about\AboutScreen.kt:80` | Rust：rusqlite（MIT）、serde / serde_json（MIT/Apache-2.0） |
| 103 | `ui\screen\about\AboutScreen.kt:81` | Rust：chrono（MIT/Apache-2.0）、uuid（MIT/Apache-2.0）、jni（MIT/Apache-2.0） |
| 104 | `ui\screen\about\AboutScreen.kt:82` | Rust：zip（MIT）、sha2（MIT/Apache-2.0）、log / android_logger（MIT/Apache-2.0） |
| 105 | `ui\screen\about\AboutScreen.kt:91` | 关于 |
| 106 | `ui\screen\about\AboutScreen.kt:94` | 返回 |
| 107 | `ui\screen\about\AboutScreen.kt:108` | 喵步同行 |
| 108 | `ui\screen\about\AboutScreen.kt:109` | 版本 $versionName |
| 109 | `ui\screen\about\AboutScreen.kt:111` | 开发进度 |
| 110 | `ui\screen\about\AboutScreen.kt:115` | 当前版本 |
| 111 | `ui\screen\about\AboutScreen.kt:130` | 开源许可 |
| 112 | `ui\screen\about\AboutScreen.kt:131` | 使用的开源组件 |
| 113 | `ui\screen\about\AboutScreen.kt:131` | 共 ${Licenses.size} 项 |
| 114 | `ui\screen\feature3\PlaceholderScreen.kt:17` | 暂未开放 |
| 115 | `ui\screen\feature3\PlaceholderScreen.kt:25` | 敬请期待 |
| 116 | `ui\screen\feature3\PlaceholderScreen.kt:27` | 第三功能正在规划中 |
| 117 | `ui\screen\feature3\PlaceholderScreen.kt:34` | 暂未开放 |
| 118 | `ui\screen\feature3\PlaceholderScreen.kt:35` | 暂未开放 |
| 119 | `ui\screen\giscus\GiscusScreen.kt:44` | GitHub 留言板 |
| 120 | `ui\screen\giscus\GiscusScreen.kt:47` | 返回 |
| 121 | `ui\screen\giscus\GiscusScreen.kt:64` | 加载失败喵，检查下网络或留言板配置吧 |
| 122 | `ui\screen\giscus\GiscusScreen.kt:65` | 重新加载 |
| 123 | `ui\screen\giscus\GiscusScreen.kt:127` | 尚未配置 Giscus |
| 124 | `ui\screen\giscus\GiscusScreen.kt:129` | 还没配好留言板喵，去「更多 → 设置」填 repo / repoId / categoryId 吧 |
| 125 | `ui\screen\home\HomeScreen.kt:244` | 夜深了喵，早点休息哦 |
| 126 | `ui\screen\home\HomeScreen.kt:245` | 早上好 |
| 127 | `ui\screen\home\HomeScreen.kt:246` | 下午好 |
| 128 | `ui\screen\home\HomeScreen.kt:247` | 晚上好 |
| 129 | `ui\screen\home\HomeScreen.kt:250` | 周一 |
| 130 | `ui\screen\home\HomeScreen.kt:250` | 周二 |
| 131 | `ui\screen\home\HomeScreen.kt:250` | 周三 |
| 132 | `ui\screen\home\HomeScreen.kt:250` | 周四 |
| 133 | `ui\screen\home\HomeScreen.kt:250` | 周五 |
| 134 | `ui\screen\home\HomeScreen.kt:250` | 周六 |
| 135 | `ui\screen\home\HomeScreen.kt:250` | 周日 |
| 136 | `ui\screen\home\HomeScreen.kt:251` | ${today.monthValue}月${today.dayOfMonth}日 · $dow |
| 137 | `ui\screen\home\HomeScreen.kt:285` | 喵步同行工作台，$greeting，今天已完成 $doneToday 项，点击展开任务列表 |
| 138 | `ui\screen\home\HomeScreen.kt:291` | 喵步同行 · 今日工作台 |
| 139 | `ui\screen\home\HomeScreen.kt:302` | $greeting，${profile.displayName} |
| 140 | `ui\screen\home\HomeScreen.kt:310` | 今天已完成 $doneToday / $planned 项 |
| 141 | `ui\screen\home\HomeScreen.kt:310` | 今天的任务栏还是空空的喵，要加点计划吗？ |
| 142 | `ui\screen\home\HomeScreen.kt:314` | 今天的任务全清啦！好耶，给自己放个假吧~ |
| 143 | `ui\screen\home\HomeScreen.kt:314` | 挑一件最想完成的事，慢慢推进吧 |
| 144 | `ui\screen\home\HomeScreen.kt:340` | 关联 GitHub |
| 145 | `ui\screen\home\HomeScreen.kt:349` | 关联 GitHub |
| 146 | `ui\screen\home\HomeScreen.kt:353` | 填好 GitHub 用户名，右上角就会亮出头像喵 |
| 147 | `ui\screen\home\HomeScreen.kt:359` | GitHub 用户名 |
| 148 | `ui\screen\home\HomeScreen.kt:365` | 保存 |
| 149 | `ui\screen\home\HomeScreen.kt:367` | 取消 |
| 150 | `ui\screen\home\HomeScreen.kt:380` | 打卡 |
| 151 | `ui\screen\home\HomeScreen.kt:380` | 已完成 |
| 152 | `ui\screen\home\HomeScreen.kt:380` | 项 |
| 153 | `ui\screen\home\HomeScreen.kt:381` | 练习 |
| 154 | `ui\screen\home\HomeScreen.kt:381` | 已练习 |
| 155 | `ui\screen\home\HomeScreen.kt:381` | 分钟 |
| 156 | `ui\screen\home\HomeScreen.kt:382` | 运动 |
| 157 | `ui\screen\home\HomeScreen.kt:382` | 已练 |
| 158 | `ui\screen\home\HomeScreen.kt:382` | 组 |
| 159 | `ui\screen\home\HomeScreen.kt:387` | 热力图 |
| 160 | `ui\screen\home\HomeScreen.kt:429` | 叠片 |
| 161 | `ui\screen\home\HomeScreen.kt:464` | 已关联 GitHub：${profile.displayName}，点击可退出 |
| 162 | `ui\screen\home\HomeScreen.kt:501` | 退出 @${profile.login} |
| 163 | `ui\screen\home\HomeScreen.kt:520` | 本月活跃 |
| 164 | `ui\screen\home\HomeScreen.kt:520` | 天 |
| 165 | `ui\screen\home\HomeScreen.kt:523` | 连续 |
| 166 | `ui\screen\home\HomeScreen.kt:523` | 天 |
| 167 | `ui\screen\home\HomeScreen.kt:526` | 今日完成 |
| 168 | `ui\screen\home\HomeScreen.kt:547` | $label $value $unit，点击查看详情 |
| 169 | `ui\screen\home\HomeScreen.kt:555` | $label（$unit） |
| 170 | `ui\screen\home\HomeScreen.kt:573` | 今日待办（${tasks.size}） |
| 171 | `ui\screen\home\HomeScreen.kt:578` | 语音或文本添加任务 |
| 172 | `ui\screen\home\HomeScreen.kt:580` | 全部 |
| 173 | `ui\screen\home\HomeScreen.kt:583` | 今天还没任务喵，去「打卡待办」加一个吧 |
| 174 | `ui\screen\home\HomeScreen.kt:631` | 完成任务：${task.title} |
| 175 | `ui\screen\home\HomeScreen.kt:643` | 今日已完成 |
| 176 | `ui\screen\home\HomeScreen.kt:655` | 已完成：${task.title}，点击撤销完成 |
| 177 | `ui\screen\home\HomeScreen.kt:674` | 撤销 |
| 178 | `ui\screen\home\HomeScreen.kt:685` | 归档 |
| 179 | `ui\screen\home\HomeScreen.kt:686` | 归档任务不在今日待办里，这里可以翻看喵 |
| 180 | `ui\screen\home\HomeScreen.kt:690` | 还没有归档任务喵 |
| 181 | `ui\screen\home\HomeScreen.kt:702` | 查看全部归档 |
| 182 | `ui\screen\home\HomeScreen.kt:712` | 已放弃 |
| 183 | `ui\screen\home\HomeScreen.kt:712` | 可恢复到今日待办喵 |
| 184 | `ui\screen\home\HomeScreen.kt:719` | 恢复 |
| 185 | `ui\screen\metronome\MetronomeScreen.kt:91` | 练习热力图 |
| 186 | `ui\screen\metronome\MetronomeScreen.kt:93` | 已练习 |
| 187 | `ui\screen\metronome\MetronomeScreen.kt:93` | 分钟 |
| 188 | `ui\screen\metronome\MetronomeScreen.kt:131` | 练习热力图 |
| 189 | `ui\screen\metronome\MetronomeScreen.kt:133` | 已练习 |
| 190 | `ui\screen\metronome\MetronomeScreen.kt:133` | 分钟 |
| 191 | `ui\screen\metronome\MetronomeScreen.kt:138` | 转圆盘或点 +/− 调 BPM，跟拍子连点 Tap 可测速喵 |
| 192 | `ui\screen\metronome\MetronomeScreen.kt:149` | 中心按钮有点抽象喵 |
| 193 | `ui\screen\metronome\MetronomeScreen.kt:163` | BPM 减 1 |
| 194 | `ui\screen\metronome\MetronomeScreen.kt:176` | 停止 |
| 195 | `ui\screen\metronome\MetronomeScreen.kt:176` | 开始 |
| 196 | `ui\screen\metronome\MetronomeScreen.kt:179` | BPM 加 1 |
| 197 | `ui\screen\metronome\MetronomeScreen.kt:195` | 拍号 |
| 198 | `ui\screen\metronome\MetronomeScreen.kt:199` | 当前拍号 ${ui.signature} |
| 199 | `ui\screen\metronome\MetronomeScreen.kt:214` | 每小节拍数 |
| 200 | `ui\screen\metronome\MetronomeScreen.kt:216` | 减少每小节拍数 |
| 201 | `ui\screen\metronome\MetronomeScreen.kt:225` | 增加每小节拍数 |
| 202 | `ui\screen\metronome\MetronomeScreen.kt:229` | 以几分音符为一拍 |
| 203 | `ui\screen\metronome\MetronomeScreen.kt:240` | 每拍细分 |
| 204 | `ui\screen\metronome\MetronomeScreen.kt:245` | 无 |
| 205 | `ui\screen\metronome\MetronomeScreen.kt:257` | 秒 |
| 206 | `ui\screen\metronome\MetronomeScreen.kt:257` | 分钟 |
| 207 | `ui\screen\metronome\MetronomeScreen.kt:262` | 陪伴 |
| 208 | `ui\screen\metronome\MetronomeScreen.kt:262` | 天 |
| 209 | `ui\screen\metronome\MetronomeScreen.kt:263` | 练习天数 |
| 210 | `ui\screen\metronome\MetronomeScreen.kt:263` | 天 |
| 211 | `ui\screen\metronome\MetronomeScreen.kt:264` | 累计时长 |
| 212 | `ui\screen\metronome\MetronomeScreen.kt:278` | $label（$unit） |
| 213 | `ui\screen\metronome\MetronomeScreen.kt:335` | BPM 圆盘，当前 ${ui.bpm}，拖动调节 |
| 214 | `ui\screen\metronome\MetronomeScreen.kt:397` | 细分 ${ui.subdivision} |
| 215 | `ui\screen\metronome\MetronomeViewModel.kt:51` | 拍 |
| 216 | `ui\screen\metronome\MetronomeViewModel.kt:53` | 偶尔有点卡喵 |
| 217 | `ui\screen\more\MoreScreen.kt:40` | 设置 |
| 218 | `ui\screen\more\MoreScreen.kt:40` | 外观、动效、数据与缓存 |
| 219 | `ui\screen\more\MoreScreen.kt:41` | GitHub 留言板 |
| 220 | `ui\screen\more\MoreScreen.kt:41` | 讨论与留言 |
| 221 | `ui\screen\more\MoreScreen.kt:42` | 关于 |
| 222 | `ui\screen\more\MoreScreen.kt:42` | 版本与开发进度 |
| 223 | `ui\screen\more\MoreScreen.kt:52` | 更多 |
| 224 | `ui\screen\more\MoreScreen.kt:61` | ${e.title}，${e.subtitle}，进入二级页面 |
| 225 | `ui\screen\practice\PracticeScreen.kt:47` | 练习 |
| 226 | `ui\screen\practice\PracticeScreen.kt:49` | 节拍器 · 运动打卡 |
| 227 | `ui\screen\practice\PracticeScreen.kt:61` | 节拍器 |
| 228 | `ui\screen\practice\PracticeScreen.kt:66` | 运动打卡 |
| 229 | `ui\screen\settings\SettingsScreen.kt:100` | 设置 |
| 230 | `ui\screen\settings\SettingsScreen.kt:103` | 返回 |
| 231 | `ui\screen\settings\SettingsScreen.kt:117` | 动效 |
| 232 | `ui\screen\settings\SettingsScreen.kt:118` | 动效 |
| 233 | `ui\screen\settings\SettingsScreen.kt:118` | 开启 Q 弹动画与转场（受系统减少动画影响） |
| 234 | `ui\screen\settings\SettingsScreen.kt:120` | 预测式返回 |
| 235 | `ui\screen\settings\SettingsScreen.kt:121` | 返回手势可预览上一页，显示异常可关掉喵 |
| 236 | `ui\screen\settings\SettingsScreen.kt:130` | 数据 |
| 237 | `ui\screen\settings\SettingsScreen.kt:132` | 导出/导入含 app.db 与 settings.json，导入前校验 schema 与校验和 |
| 238 | `ui\screen\settings\SettingsScreen.kt:140` | 导出数据 |
| 239 | `ui\screen\settings\SettingsScreen.kt:143` | 导入数据 |
| 240 | `ui\screen\settings\SettingsScreen.kt:145` | 清空数据 |
| 241 | `ui\screen\settings\SettingsScreen.kt:158` | 清空业务数据？ |
| 242 | `ui\screen\settings\SettingsScreen.kt:159` | 会删掉全部任务、打卡记录与历史日志（保留设置与 schema），不可撤销哦 |
| 243 | `ui\screen\settings\SettingsScreen.kt:162` | 清空 |
| 244 | `ui\screen\settings\SettingsScreen.kt:165` | 取消 |
| 245 | `ui\screen\settings\SettingsScreen.kt:182` | 外观 |
| 246 | `ui\screen\settings\SettingsScreen.kt:184` | 主题 |
| 247 | `ui\screen\settings\SettingsScreen.kt:190` | 日间白 |
| 248 | `ui\screen\settings\SettingsScreen.kt:191` | 夜间深灰 |
| 249 | `ui\screen\settings\SettingsScreen.kt:192` | 纯黑 |
| 250 | `ui\screen\settings\SettingsScreen.kt:193` | 莫奈 |
| 251 | `ui\screen\settings\SettingsScreen.kt:204` | 莫奈动态取色 |
| 252 | `ui\screen\settings\SettingsScreen.kt:205` | Android 12+ 从壁纸取色（日夜可用） |
| 253 | `ui\screen\settings\SettingsScreen.kt:208` | Android 12 以下用不了喵 |
| 254 | `ui\screen\settings\SettingsScreen.kt:210` | 明暗（莫奈/跟随系统时生效） |
| 255 | `ui\screen\settings\SettingsScreen.kt:213` | 跟随系统 |
| 256 | `ui\screen\settings\SettingsScreen.kt:214` | 浅色 |
| 257 | `ui\screen\settings\SettingsScreen.kt:215` | 深色 |
| 258 | `ui\screen\settings\SettingsScreen.kt:237` | 首页模块 |
| 259 | `ui\screen\settings\SettingsScreen.kt:239` | 「今日工作台」固定最上；下面三项长按拖动排序，取消勾选可隐藏（不删数据），至少留 1 个喵 |
| 260 | `ui\screen\settings\SettingsScreen.kt:290` | ${m.label}，长按可拖动排序 |
| 261 | `ui\screen\settings\SettingsScreen.kt:291` | 至少保留一个模块 |
| 262 | `ui\screen\settings\SettingsScreen.kt:291` | 已显示 |
| 263 | `ui\screen\settings\SettingsScreen.kt:291` | 已隐藏 |
| 264 | `ui\screen\settings\SettingsScreen.kt:311` | GitHub 账号 |
| 265 | `ui\screen\settings\SettingsScreen.kt:314` | 还没关联喵，在首页点「关联 GitHub」填登录名就能显示头像 |
| 266 | `ui\screen\settings\SettingsScreen.kt:322` | ${s.githubName}（@${s.githubLogin}） |
| 267 | `ui\screen\settings\SettingsScreen.kt:326` | 退出 |
| 268 | `ui\screen\settings\SettingsScreen.kt:336` | 图片缓存 |
| 269 | `ui\screen\settings\SettingsScreen.kt:338` | 缓存大小 |
| 270 | `ui\screen\settings\SettingsScreen.kt:343` | 缓存上限 ${s.imageCacheMaxMb}MB |
| 271 | `ui\screen\settings\SettingsScreen.kt:346` | 过期天数 |
| 272 | `ui\screen\settings\SettingsScreen.kt:351` | 缓存 ${s.imageCacheDays} 天后过期 |
| 273 | `ui\screen\settings\SettingsScreen.kt:356` | 清除图片缓存 |
| 274 | `ui\screen\settings\SettingsScreen.kt:362` | 关于 |
| 275 | `ui\screen\settings\SettingsScreen.kt:364` | 版本 |
| 276 | `ui\screen\settings\SettingsScreen.kt:367` | Giscus 评论配置 |
| 277 | `ui\screen\settings\SettingsScreen.kt:369` | 开发进度与开源许可见「更多 → 关于」喵 |
| 278 | `ui\screen\settings\SettingsScreen.kt:393` | Giscus 配置 |
| 279 | `ui\screen\settings\SettingsScreen.kt:399` | repo（owner/name） |
| 280 | `ui\screen\settings\SettingsScreen.kt:400` | repoId（R_…） |
| 281 | `ui\screen\settings\SettingsScreen.kt:402` | categoryId（DIC_…） |
| 282 | `ui\screen\settings\SettingsScreen.kt:403` | GitHub 有但 App 里没看到喵 |
| 283 | `ui\screen\settings\SettingsScreen.kt:406` | pathname 按页面路径匹配（App 内固定为 /） |
| 284 | `ui\screen\settings\SettingsScreen.kt:407` | 对不上就选 specific，把 term 填成 GitHub Discussions 标题喵 |
| 285 | `ui\screen\settings\SettingsScreen.kt:420` | term（specific 时填 discussion 标题） |
| 286 | `ui\screen\settings\SettingsScreen.kt:433` | 保存 |
| 287 | `ui\screen\settings\SettingsScreen.kt:435` | 取消 |
| 288 | `ui\screen\settings\SettingsViewModel.kt:50` | 已导出到所选位置 |
| 289 | `ui\screen\settings\SettingsViewModel.kt:51` | 导出失败：${it.message} |
| 290 | `ui\screen\settings\SettingsViewModel.kt:58` | 导入成功，数据已刷新 |
| 291 | `ui\screen\settings\SettingsViewModel.kt:59` | 导入失败：${it.message} |
| 292 | `ui\screen\settings\SettingsViewModel.kt:66` | 已清空业务数据 |
| 293 | `ui\screen\settings\SettingsViewModel.kt:66` | 清空失败：${it.message} |
| 294 | `ui\screen\settings\SettingsViewModel.kt:72` | 已清除图片缓存 |
| 295 | `ui\screen\stats\StatsDetailScreen.kt:58` | 本自然月有打卡记录的天数喵 |
| 296 | `ui\screen\stats\StatsDetailScreen.kt:59` | 截至今天或昨天的连续活跃天数（今天没打卡也不断档喵） |
| 297 | `ui\screen\stats\StatsDetailScreen.kt:61` | 今日完成率 = 今日已完成 ÷（今日已完成 + 今日待办） |
| 298 | `ui\screen\stats\StatsDetailScreen.kt:62` | 「每日必做」每天打卡后计入已完成，完成率会跟着实时变喵 |
| 299 | `ui\screen\stats\StatsDetailScreen.kt:71` | 返回 |
| 300 | `ui\screen\stats\StatsDetailScreen.kt:83` | 逐日明细 |
| 301 | `ui\screen\stats\StatsDetailScreen.kt:91` | ${d.date} 活跃 ${d.count} 次 |
| 302 | `ui\screen\stats\StatsDetailScreen.kt:95` | ${d.count} 次 |
| 303 | `ui\screen\tasks\TasksScreen.kt:102` | 打卡与待办 |
| 304 | `ui\screen\tasks\TasksScreen.kt:105` | 语音或文本添加任务 |
| 305 | `ui\screen\tasks\TasksScreen.kt:108` | 新建任务 |
| 306 | `ui\screen\tasks\TasksScreen.kt:115` | 新建任务 |
| 307 | `ui\screen\tasks\TasksScreen.kt:169` | 逾期 |
| 308 | `ui\screen\tasks\TasksScreen.kt:170` | 未来 |
| 309 | `ui\screen\tasks\TasksScreen.kt:171` | 已完成 |
| 310 | `ui\screen\tasks\TasksScreen.kt:172` | 已归档 |
| 311 | `ui\screen\tasks\TasksScreen.kt:173` | 已放弃 |
| 312 | `ui\screen\tasks\TasksScreen.kt:185` | 从左侧挑个任务看详情吧 |
| 313 | `ui\screen\tasks\TasksScreen.kt:254` | 按日期查看 |
| 314 | `ui\screen\tasks\TasksScreen.kt:255` | 日期：$from |
| 315 | `ui\screen\tasks\TasksScreen.kt:266` | 清除 |
| 316 | `ui\screen\tasks\TasksScreen.kt:279` | 单个日期 |
| 317 | `ui\screen\tasks\TasksScreen.kt:279` | 一段时间 |
| 318 | `ui\screen\tasks\TasksScreen.kt:312` | 确定 |
| 319 | `ui\screen\tasks\TasksScreen.kt:314` | 取消 |
| 320 | `ui\screen\tasks\TasksScreen.kt:329` | 当天 |
| 321 | `ui\screen\tasks\TasksScreen.kt:331` | 按日期查看（$count，共 ${tasks.size} 条） |
| 322 | `ui\screen\tasks\TasksScreen.kt:332` | 含每日必做任务，清除筛选可回分组视图 |
| 323 | `ui\screen\tasks\TasksScreen.kt:336` | 这段时间没有任务喵 |
| 324 | `ui\screen\tasks\TasksScreen.kt:345` | M月d日 |
| 325 | `ui\screen\tasks\TasksScreen.kt:364` | 未开始 |
| 326 | `ui\screen\tasks\TasksScreen.kt:365` | 已到期 |
| 327 | `ui\screen\tasks\TasksScreen.kt:368` | 今天截止 |
| 328 | `ui\screen\tasks\TasksScreen.kt:368` | 剩 $left 天 |
| 329 | `ui\screen\tasks\TasksScreen.kt:390` | 长期目标 |
| 330 | `ui\screen\tasks\TasksScreen.kt:392` | ${tasks.size} 个 |
| 331 | `ui\screen\tasks\TasksScreen.kt:401` | 还没有长期目标喵，给任务设个起止时间就会冒出来 |
| 332 | `ui\screen\tasks\TasksScreen.kt:440` | 更多操作：${task.title} |
| 333 | `ui\screen\tasks\TasksScreen.kt:446` | 改时间 |
| 334 | `ui\screen\tasks\TasksScreen.kt:451` | 编辑 |
| 335 | `ui\screen\tasks\TasksScreen.kt:456` | 归档 |
| 336 | `ui\screen\tasks\TasksScreen.kt:461` | 不做了 |
| 337 | `ui\screen\tasks\TasksScreen.kt:466` | 删除 |
| 338 | `ui\screen\tasks\TasksScreen.kt:490` | 完成长期目标：${task.title} |
| 339 | `ui\screen\tasks\TasksScreen.kt:516` | 今天打卡 |
| 340 | `ui\screen\tasks\TasksScreen.kt:518` | ${tasks.size} 项 |
| 341 | `ui\screen\tasks\TasksScreen.kt:525` | 今天没有打卡任务喵，加一个或设个长期目标吧 |
| 342 | `ui\screen\tasks\TasksScreen.kt:567` | 明日 TOP5 |
| 343 | `ui\screen\tasks\TasksScreen.kt:575` | 直接填就好，凌晨 4 点前都能改，到点自动变任务喵 |
| 344 | `ui\screen\tasks\TasksScreen.kt:620` | 第 ${slot + 1} 件事 |
| 345 | `ui\screen\tasks\TasksScreen.kt:625` | 点击填写 |
| 346 | `ui\screen\tasks\TasksScreen.kt:645` | $title（${tasks.size}） |
| 347 | `ui\screen\tasks\TasksScreen.kt:647` | 逾期 |
| 348 | `ui\screen\tasks\TasksScreen.kt:650` | 还没有任务喵 |
| 349 | `ui\screen\tasks\TasksScreen.kt:680` | 撤销 |
| 350 | `ui\screen\tasks\TasksScreen.kt:682` | 撤销 |
| 351 | `ui\screen\tasks\TasksScreen.kt:686` | 打卡完成：${task.title} |
| 352 | `ui\screen\tasks\TasksScreen.kt:692` | 更多操作：${task.title} |
| 353 | `ui\screen\tasks\TasksScreen.kt:698` | 今日继续做 |
| 354 | `ui\screen\tasks\TasksScreen.kt:704` | 编辑 |
| 355 | `ui\screen\tasks\TasksScreen.kt:709` | 改时间 |
| 356 | `ui\screen\tasks\TasksScreen.kt:716` | 归档 |
| 357 | `ui\screen\tasks\TasksScreen.kt:721` | 不做了 |
| 358 | `ui\screen\tasks\TasksScreen.kt:727` | 撤销完成 |
| 359 | `ui\screen\tasks\TasksScreen.kt:732` | 取消归档 |
| 360 | `ui\screen\tasks\TasksScreen.kt:737` | 恢复 |
| 361 | `ui\screen\tasks\TasksScreen.kt:744` | 删除 |
| 362 | `ui\screen\tasks\TasksScreen.kt:777` | 状态：${statusLabel(task.status)} |
| 363 | `ui\screen\tasks\TasksScreen.kt:778` | 计划：${taskTimeLabel(task)} |
| 364 | `ui\screen\tasks\TasksScreen.kt:779` | 优先级：${task.priority.name} |
| 365 | `ui\screen\tasks\TasksScreen.kt:780` | 备注：${task.note} |
| 366 | `ui\screen\tasks\TasksScreen.kt:788` | 打卡完成 |
| 367 | `ui\screen\tasks\TasksScreen.kt:791` | 今日继续做 |
| 368 | `ui\screen\tasks\TasksScreen.kt:793` | 编辑 |
| 369 | `ui\screen\tasks\TasksScreen.kt:794` | 改时间 |
| 370 | `ui\screen\tasks\TasksScreen.kt:799` | 归档 |
| 371 | `ui\screen\tasks\TasksScreen.kt:800` | 不做了 |
| 372 | `ui\screen\tasks\TasksScreen.kt:802` | 取消归档 |
| 373 | `ui\screen\tasks\TasksScreen.kt:803` | 恢复 |
| 374 | `ui\screen\tasks\TasksScreen.kt:806` | 删除 |
| 375 | `ui\screen\tasks\TasksScreen.kt:818` | 已完成 |
| 376 | `ui\screen\tasks\TasksScreen.kt:821` | 已完成（每日） |
| 377 | `ui\screen\tasks\TasksScreen.kt:822` | 每日必做 |
| 378 | `ui\screen\tasks\TasksScreen.kt:837` | ， |
| 379 | `ui\screen\tasks\TasksScreen.kt:844` | 新建任务 |
| 380 | `ui\screen\tasks\TasksScreen.kt:844` | 编辑任务 |
| 381 | `ui\screen\tasks\TasksScreen.kt:850` | 标题（必填） |
| 382 | `ui\screen\tasks\TasksScreen.kt:852` | 任务标题，必填 |
| 383 | `ui\screen\tasks\TasksScreen.kt:857` | 备注 |
| 384 | `ui\screen\tasks\TasksScreen.kt:875` | 每日必做 |
| 385 | `ui\screen\tasks\TasksScreen.kt:877` | 每天自动出现在今日待办，不用反复加喵 |
| 386 | `ui\screen\tasks\TasksScreen.kt:886` | 开始日期：$planDate |
| 387 | `ui\screen\tasks\TasksScreen.kt:890` | 结束日期（长期目标）：${planEnd ?:  |
| 388 | `ui\screen\tasks\TasksScreen.kt:893` | 清除 |
| 389 | `ui\screen\tasks\TasksScreen.kt:900` | 标签（逗号分隔） |
| 390 | `ui\screen\tasks\TasksScreen.kt:924` | 保存 |
| 391 | `ui\screen\tasks\TasksScreen.kt:926` | 取消 |
| 392 | `ui\screen\tasks\TasksScreen.kt:970` | 确定 |
| 393 | `ui\screen\tasks\TasksScreen.kt:972` | 取消 |
| 394 | `ui\screen\tasks\TasksScreen.kt:1004` | 确定 |
| 395 | `ui\screen\tasks\TasksScreen.kt:1006` | 取消 |
| 396 | `ui\screen\tasks\TasksScreen.kt:1016` | 删除任务？ |
| 397 | `ui\screen\tasks\TasksScreen.kt:1017` | 「${task.title}」会被永久删除，打卡记录和历史日志一起清掉，没法恢复哦 |
| 398 | `ui\screen\tasks\TasksScreen.kt:1020` | 永久删除 |
| 399 | `ui\screen\tasks\TasksScreen.kt:1023` | 取消 |
| 400 | `ui\screen\workout\WorkoutScreen.kt:94` | 新增动作 |
| 401 | `ui\screen\workout\WorkoutScreen.kt:100` | 运动热力图 |
| 402 | `ui\screen\workout\WorkoutScreen.kt:102` | 已练 |
| 403 | `ui\screen\workout\WorkoutScreen.kt:102` | 组 |
| 404 | `ui\screen\workout\WorkoutScreen.kt:109` | 每完成一组点一下，休息自动倒计时（可跳过）喵 |
| 405 | `ui\screen\workout\WorkoutScreen.kt:128` | 删除动作？ |
| 406 | `ui\screen\workout\WorkoutScreen.kt:129` | 「${ex.name}」会移出清单，历史打卡留着，点「撤销」可恢复喵 |
| 407 | `ui\screen\workout\WorkoutScreen.kt:132` | 删除 |
| 408 | `ui\screen\workout\WorkoutScreen.kt:135` | 取消 |
| 409 | `ui\screen\workout\WorkoutScreen.kt:174` | 训练计时器 |
| 410 | `ui\screen\workout\WorkoutScreen.kt:177` | 第 ${a.setIndex}/${a.totalSets} 组 |
| 411 | `ui\screen\workout\WorkoutScreen.kt:177` | 休息 |
| 412 | `ui\screen\workout\WorkoutScreen.kt:186` | 选个动作按「每组时长」倒计时，到点自动记一组再休息，不用一直按喵 |
| 413 | `ui\screen\workout\WorkoutScreen.kt:203` | 开始自动训练 |
| 414 | `ui\screen\workout\WorkoutScreen.kt:208` | 已完成全部组数 |
| 415 | `ui\screen\workout\WorkoutScreen.kt:220` | 暂停 |
| 416 | `ui\screen\workout\WorkoutScreen.kt:220` | 继续 |
| 417 | `ui\screen\workout\WorkoutScreen.kt:224` | 结束 |
| 418 | `ui\screen\workout\WorkoutScreen.kt:248` | 组间休息 |
| 419 | `ui\screen\workout\WorkoutScreen.kt:262` | 剩余 ${r.remaining} 秒 |
| 420 | `ui\screen\workout\WorkoutScreen.kt:264` | 跳过 |
| 421 | `ui\screen\workout\WorkoutScreen.kt:283` | 今日训练 |
| 422 | `ui\screen\workout\WorkoutScreen.kt:285` | 目标 $target 组 · 已完成 $done 组 |
| 423 | `ui\screen\workout\WorkoutScreen.kt:285` | 先加个动作，再开始训练吧 |
| 424 | `ui\screen\workout\WorkoutScreen.kt:319` | 撤销 |
| 425 | `ui\screen\workout\WorkoutScreen.kt:355` | 更多操作：${exercise.name} |
| 426 | `ui\screen\workout\WorkoutScreen.kt:359` | 训练计划 |
| 427 | `ui\screen\workout\WorkoutScreen.kt:364` | 编辑 |
| 428 | `ui\screen\workout\WorkoutScreen.kt:369` | 删除 |
| 429 | `ui\screen\workout\WorkoutScreen.kt:377` | $targetSets 组 × $targetReps 个 · 休息 ${exercise.restSec} 秒 |
| 430 | `ui\screen\workout\WorkoutScreen.kt:378` |  · 第 $week 周 |
| 431 | `ui\screen\workout\WorkoutScreen.kt:389` | $doneToday/$targetSets 组 |
| 432 | `ui\screen\workout\WorkoutScreen.kt:405` | 今天已完成 |
| 433 | `ui\screen\workout\WorkoutScreen.kt:405` | 完成一组 |
| 434 | `ui\screen\workout\WorkoutScreen.kt:414` | 累计组数 |
| 435 | `ui\screen\workout\WorkoutScreen.kt:414` | 组 |
| 436 | `ui\screen\workout\WorkoutScreen.kt:415` | 训练天数 |
| 437 | `ui\screen\workout\WorkoutScreen.kt:415` | 天 |
| 438 | `ui\screen\workout\WorkoutScreen.kt:416` | 累计次数 |
| 439 | `ui\screen\workout\WorkoutScreen.kt:416` | 次 |
| 440 | `ui\screen\workout\WorkoutScreen.kt:426` | $label（$unit） |
| 441 | `ui\screen\workout\WorkoutScreen.kt:448` | 训练计划 · ${exercise.name} |
| 442 | `ui\screen\workout\WorkoutScreen.kt:455` | 按周递进，没设的周沿用上一周（比如第 1 周 1 组，第 2 周 3 组） |
| 443 | `ui\screen\workout\WorkoutScreen.kt:463` | 第 $w 周 |
| 444 | `ui\screen\workout\WorkoutScreen.kt:469` | 第 $w 周减少一组 |
| 445 | `ui\screen\workout\WorkoutScreen.kt:471` | $current 组 |
| 446 | `ui\screen\workout\WorkoutScreen.kt:481` | 第 $w 周增加一组 |
| 447 | `ui\screen\workout\WorkoutScreen.kt:483` | 清除 |
| 448 | `ui\screen\workout\WorkoutScreen.kt:489` | 完成 |
| 449 | `ui\screen\workout\WorkoutScreen.kt:507` | 新增动作 |
| 450 | `ui\screen\workout\WorkoutScreen.kt:507` | 编辑动作 |
| 451 | `ui\screen\workout\WorkoutScreen.kt:513` | 动作名称（必填） |
| 452 | `ui\screen\workout\WorkoutScreen.kt:516` | 每天组数 |
| 453 | `ui\screen\workout\WorkoutScreen.kt:517` | 每组个数 |
| 454 | `ui\screen\workout\WorkoutScreen.kt:518` | 每组时长（秒） |
| 455 | `ui\screen\workout\WorkoutScreen.kt:519` | 组间休息（秒） |
| 456 | `ui\screen\workout\WorkoutScreen.kt:540` | 保存 |
| 457 | `ui\screen\workout\WorkoutScreen.kt:542` | 取消 |
| 458 | `ui\screen\workout\WorkoutScreen.kt:560` | 减少$label |
| 459 | `ui\screen\workout\WorkoutScreen.kt:571` | 增加$label |
| 460 | `ui\screen\workout\WorkoutViewModel.kt:78` | 已记录 1 组「$exerciseName」 |
| 461 | `ui\screen\workout\WorkoutViewModel.kt:82` | 已修改「${before.name}」 |
| 462 | `ui\screen\workout\WorkoutViewModel.kt:86` | 已删除「${exercise.name}」 |
| 463 | `ui\screen\workout\WorkoutViewModel.kt:90` | 已新增「$name」 |
| 464 | `util\TaskTextParser.kt:28` | (\\d{1,2})月(\\d{1,2})日 |
| 465 | `util\TaskTextParser.kt:70` | 大后天 |
| 466 | `util\TaskTextParser.kt:70` | 后天 |
| 467 | `util\TaskTextParser.kt:70` | 明天 |
| 468 | `util\TaskTextParser.kt:70` | 今天 |
| 469 | `util\TaskTextParser.kt:70` | 今日 |
| 470 | `util\TaskTextParser.kt:71` | 明天…，后天… |
| 471 | `util\TaskTextParser.kt:85` | 紧急 |
| 472 | `util\TaskTextParser.kt:87` | 紧急 |
| 473 | `util\TaskTextParser.kt:88` | 高优先级 |
| 474 | `util\TaskTextParser.kt:90` | 高优先级 |
| 475 | `util\TaskTextParser.kt:91` | 低优先级 |
| 476 | `util\TaskTextParser.kt:93` | 低优先级 |
| 477 | `ui\component\TaskDetailDialog.kt:46` | 任务详情：${task.title} |
| 478 | `ui\component\TaskDetailDialog.kt:56` | 关闭任务详情 |
| 479 | `ui\component\TaskDetailDialog.kt:65` | 状态：${statusLabel(task.status)} |
| 480 | `ui\component\TaskDetailDialog.kt:71` | 计划：${taskPlanText(task)} |
| 481 | `ui\component\TaskDetailDialog.kt:77` | 备注 |
| 482 | `ui\component\TaskDetailDialog.kt:82` | 无备注 |
| 483 | `ui\component\TaskDetailDialog.kt:107` | 等级 · ${priority.zh()} |
| 484 | `ui\screen\about\AboutScreen.kt:29` | 包名变更为 top.qwqsky.index，正式签名发布 |
| 485 | `ui\screen\about\AboutScreen.kt:30` | 任务卡点开显示等级与备注（0.3.6 起） |

共 **485** 条。