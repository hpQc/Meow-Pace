@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.infinite.progress.ui.screen.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.component.ScrollToTopEffect
import com.infinite.progress.ui.nav.Routes
import com.infinite.progress.ui.nav.rememberTabLazyState

private data class MoreEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val route: String,
)

private val MoreEntries = listOf(
    MoreEntry("omikuji", "每日抽签", "摇一摇竹筒，看看今天的签", AppIcons.Omikuji, Routes.OMIKUJI),
    MoreEntry("diary", "日记", "记录每天的心情与故事", AppIcons.Edit, Routes.DIARY),
    MoreEntry("settings", "设置", "外观、动效、数据与缓存", AppIcons.Settings, Routes.SETTINGS),
    MoreEntry("data", "数据", "看看现在存了些什么", AppIcons.Database, Routes.DATA),
    MoreEntry("pomodoro", "番茄闹钟", "专注计时与休息节奏", AppIcons.Timer, Routes.POMODORO),
    MoreEntry("cat", "猫猫提醒", "屏幕使用时长管控", AppIcons.CatFace, Routes.CAT_REMIND),
    MoreEntry("agent_plugins", "Agent 插件", "DSH 局域网联动与权限开关", AppIcons.Bolt, Routes.AGENT_PLUGINS),
    MoreEntry("giscus", "GitHub 留言板", "讨论与留言", AppIcons.Message, Routes.GISCUS),
    MoreEntry("about", "关于", "版本与开发进度", AppIcons.Info, Routes.ABOUT),
)

/** Tab4「更多」= 功能入口列表（06 §1），非内容页。 */
@Composable
fun MoreScreen(onOpen: (String) -> Unit) {
    val listState = rememberTabLazyState(Routes.MORE)
    ScrollToTopEffect(listState)
    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Text("更多", style = MaterialTheme.typography.headlineSmall) }
        items(MoreEntries, key = { it.id }) { e ->
            Surface(
                onClick = { onOpen(e.route) },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        contentDescription = "${e.title}，${e.subtitle}，进入二级页面"
                    },
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(e.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            e.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(AppIcons.ChevronRight, contentDescription = null)
                }
            }
        }
    }
    }
}
