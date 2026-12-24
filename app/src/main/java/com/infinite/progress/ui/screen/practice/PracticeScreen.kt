package com.infinite.progress.ui.screen.practice

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.ui.component.ContainerTransformOverlay
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.screen.metronome.MetronomeOverlayState
import com.infinite.progress.ui.screen.metronome.MetronomeScreen
import com.infinite.progress.ui.screen.metronome.MetronomeTopBarActions
import com.infinite.progress.ui.screen.metronome.MetronomeViewModel
import com.infinite.progress.ui.screen.workout.WorkoutOverlayState
import com.infinite.progress.ui.screen.workout.WorkoutScreen
import com.infinite.progress.ui.screen.workout.WorkoutTopBarActions
import com.infinite.progress.ui.screen.workout.WorkoutViewModel

/**
 * Tab3「练习」：节拍器 + 运动打卡。
 * 顶部为固定高度的单行头部（右侧 actions 按当前 tab 收口对应页面入口），
 * 右下角 56dp 悬浮球打开子模式切换浮层（对齐首页 viewFabBounds + ContainerTransformOverlay）。
 */
@Composable
fun PracticeScreen(
    metroVm: MetronomeViewModel = viewModel(),
    workoutVm: WorkoutViewModel = viewModel(),
    practiceVm: PracticeViewModel = viewModel(),
) {
    val tab by practiceVm.tab.collectAsStateWithLifecycle()
    // 节拍器专注放大模式由 MetronomeScreen 切换；开启时藏掉顶栏和右下角 FAB，让专注模式铺满。
    val metronomeOverlay = remember { MetronomeOverlayState() }
    val workoutOverlay = remember { WorkoutOverlayState() }
    val focusMode = tab == 0 && metronomeOverlay.focusMode

    var modeMenuOpen by remember { mutableStateOf(false) }
    var fabBounds by remember { mutableStateOf(Rect.Zero) }

    // 切到运动打卡时停掉节拍器，避免音频在后台一直响
    LaunchedEffect(tab) {
        if (tab != 0) {
            metroVm.stopIfRunning()
            metronomeOverlay.focusMode = false
        }
    }
    LaunchedEffect(focusMode) {
        if (focusMode) modeMenuOpen = false
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (!focusMode) {
                PracticeHeader(
                    tab = tab,
                    actions = {
                        if (tab == 0) MetronomeTopBarActions(metronomeOverlay, metroVm)
                        else WorkoutTopBarActions(workoutOverlay, workoutVm)
                    },
                )
            }
            Box(Modifier.weight(1f)) {
                if (tab == 0) {
                    MetronomeScreen(vm = metroVm, overlay = metronomeOverlay)
                } else {
                    WorkoutScreen(vm = workoutVm, overlay = workoutOverlay)
                }
            }
        }
        // 右下角 56dp 悬浮切换球：点开子模式选择（对齐首页 viewFabBounds + ContainerTransformOverlay）
        if (!focusMode) {
            FloatingActionButton(
                onClick = { modeMenuOpen = true },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .onGloballyPositioned { fabBounds = it.boundsInRoot() },
            ) {
                Icon(AppIcons.Checklist, contentDescription = "切换练习模式")
            }
        }
        if (modeMenuOpen) {
            PracticeModeSwitchOverlay(
                origin = fabBounds,
                current = tab,
                onSelect = practiceVm::setTab,
                onDismiss = { modeMenuOpen = false },
            )
        }
    }
}

/** 固定高度的紧凑单行头部：左侧「练习」+ 当前子页小副标，右侧留给当前子页的顶栏功能入口。 */
@Composable
private fun PracticeHeader(
    tab: Int,
    actions: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("练习", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.width(8.dp))
        Text(
            if (tab == 0) "节拍器" else "运动打卡",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.weight(1f))
        actions()
    }
}

/** 右下角 FAB 打开的「练习子模式」切换浮层：与首页视图切换同一套容器变换样式。 */
@Composable
private fun PracticeModeSwitchOverlay(
    origin: Rect,
    current: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("切换练习模式", style = MaterialTheme.typography.titleLarge)
            Text(
                "选择要进入的子模式",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val modes = listOf(
                Triple("节拍器", "BPM 圆环 · 拍号细分 · 统计热力图", AppIcons.Metronome),
                Triple("运动打卡", "动作清单 · 每组打卡 · 组间休息", AppIcons.Checklist),
            )
            modes.forEachIndexed { index, (label, subtitle, icon) ->
                val selected = current == index
                Surface(
                    onClick = {
                        onSelect(index)
                        close()
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                label,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        if (selected) {
                            Icon(
                                AppIcons.Check,
                                contentDescription = "当前模式",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("关闭") }
            }
        }
    }
}
