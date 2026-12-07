@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.infinite.progress.ui.screen.practice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.infinite.progress.ui.screen.metronome.MetronomeScreen
import com.infinite.progress.ui.screen.metronome.MetronomeViewModel
import com.infinite.progress.ui.screen.workout.WorkoutScreen
import com.infinite.progress.ui.screen.workout.WorkoutViewModel

/**
 * Tab3「练习」：节拍器 + 运动打卡。
 * 之前这页没有标题，从底栏进来不知道是什么功能；补上标题与模式切换。
 */
@Composable
fun PracticeScreen(
    metroVm: MetronomeViewModel = viewModel(),
    workoutVm: WorkoutViewModel = viewModel(),
    practiceVm: PracticeViewModel = viewModel(),
) {
    val tab by practiceVm.tab.collectAsStateWithLifecycle()

    // 切到运动打卡时停掉节拍器，避免音频在后台一直响
    LaunchedEffect(tab) {
        if (tab != 0) metroVm.stopIfRunning()
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
            Text("练习", style = MaterialTheme.typography.headlineSmall)
            Text(
                "节拍器 · 运动打卡",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = tab == 0,
                onClick = { practiceVm.setTab(0) },
                label = { Text("节拍器") },
            )
            FilterChip(
                selected = tab == 1,
                onClick = { practiceVm.setTab(1) },
                label = { Text("运动打卡") },
            )
        }
        Box(Modifier.weight(1f)) {
            if (tab == 0) MetronomeScreen(metroVm) else WorkoutScreen(workoutVm)
        }
    }
}
