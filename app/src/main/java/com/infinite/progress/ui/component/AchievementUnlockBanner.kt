package com.infinite.progress.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.infinite.progress.data.AchievementDef
import com.infinite.progress.data.AchievementMetrics
import com.infinite.progress.data.computeNewlyUnlocked
import com.infinite.progress.data.encodeUnlocked
import com.infinite.progress.data.parseUnlocked
import com.infinite.progress.di.ServiceLocator
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.screen.pomodoro.PomodoroPhase
import com.infinite.progress.ui.screen.pomodoro.PomodoroResult
import com.infinite.progress.ui.theme.LocalMotionEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 轻量「成就解锁机」总线：
 * 在纯本地汇总现有统计指标，发现新达标成就时写入 DataStore 并推入顶部横幅队列。
 */
object AchievementUnlockBus {
    private val _current = MutableStateFlow<AchievementDef?>(null)
    val current: StateFlow<AchievementDef?> = _current.asStateFlow()

    private val queue = ArrayDeque<AchievementDef>()

    @Synchronized
    fun enqueue(defs: List<AchievementDef>) {
        if (defs.isEmpty()) return
        defs.forEach { def ->
            if (_current.value?.id != def.id && queue.none { it.id == def.id }) {
                queue.addLast(def)
            }
        }
        if (_current.value == null && queue.isNotEmpty()) {
            _current.value = queue.removeFirst()
        }
    }

    @Synchronized
    fun dismissCurrent() {
        _current.value = if (queue.isNotEmpty()) queue.removeFirst() else null
    }

    /** 汇总本地仓库指标（不联网、不改 schema），返回本次指标。 */
    suspend fun collectMetrics(): AchievementMetrics {
        val overview = runCatching { ServiceLocator.taskRepository.statsOverview() }.getOrNull()
        val practice = runCatching { ServiceLocator.practiceRepository.summary() }.getOrNull()
        val workout = runCatching { ServiceLocator.workoutRepository.summary() }.getOrNull()
        val omikujiStats = runCatching { ServiceLocator.omikujiRepository.stats() }.getOrNull()
        val pomoDone = runCatching {
            ServiceLocator.pomodoroController.records.value.count {
                it.phase == PomodoroPhase.FOCUS && it.result == PomodoroResult.COMPLETED
            }
        }.getOrDefault(0)
        return AchievementMetrics(
            totalCompleted = overview?.completedTasks ?: 0,
            todayCompleted = overview?.todayCompleted ?: 0,
            currentStreak = overview?.streak ?: 0,
            pomodoroTotal = pomoDone,
            practiceMinutes = (practice?.totalSeconds ?: 0L) / 60L,
            workoutSessions = workout?.totalDays ?: 0,
            omikujiDraws = omikujiStats?.omikuji ?: 0,
        )
    }

    /** 检查并持久化新解锁成就；如有新增则自动触发顶部提示横幅。 */
    suspend fun checkNow(): AchievementMetrics {
        val m = collectMetrics()
        val existing = runCatching {
            parseUnlocked(ServiceLocator.settingsRepository.snapshot().unlockedAchievements)
        }.getOrDefault(emptySet())
        val newly = computeNewlyUnlocked(m, existing)
        if (newly.isNotEmpty()) {
            val merged = existing + newly.map { it.id }
            runCatching {
                ServiceLocator.settingsRepository.setUnlockedAchievements(encodeUnlocked(merged))
            }
            enqueue(newly)
        }
        return m
    }

    /** 给非 suspend 回调（如 JS Bridge）使用的触发入口。 */
    fun checkAsync() {
        ServiceLocator.appScope.launch {
            runCatching { checkNow() }
        }
    }
}

/**
 * 全局顶部「成就解锁」轻量横幅：自动弹出、3.2 秒后收起，点击可立即关闭，不拦截底下页面操作。
 */
@Composable
fun AchievementUnlockHost(modifier: Modifier = Modifier) {
    val item by AchievementUnlockBus.current.collectAsStateWithLifecycle()
    val motion = LocalMotionEnabled.current

    LaunchedEffect(item?.id) {
        if (item != null) {
            delay(3200L)
            AchievementUnlockBus.dismissCurrent()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visible = item != null,
            enter = if (motion) {
                slideInVertically { -it } + fadeIn()
            } else {
                fadeIn()
            },
            exit = if (motion) {
                slideOutVertically { -it } + fadeOut()
            } else {
                fadeOut()
            },
        ) {
            val def = item ?: return@AnimatedVisibility
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shadowElevation = 6.dp,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ),
                modifier = Modifier.clickable { AchievementUnlockBus.dismissCurrent() },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "成就解锁 · ${def.tier.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                        )
                        Text(
                            text = "${def.title} 「${def.memeTag}」",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }
    }
}
