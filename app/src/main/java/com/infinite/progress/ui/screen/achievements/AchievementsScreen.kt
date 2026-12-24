package com.infinite.progress.ui.screen.achievements

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.infinite.progress.data.AchievementDef
import com.infinite.progress.data.AchievementMetrics
import com.infinite.progress.data.AchievementTier
import com.infinite.progress.data.achievementDefs
import com.infinite.progress.data.progressFraction
import com.infinite.progress.ui.icons.AppIcons
import com.infinite.progress.ui.theme.LocalMotionEnabled
import kotlin.math.roundToInt

/** 徽章墙的筛选 Tab：全部 + 三个档位。 */
private data class AchievementFilterOption(val label: String, val tier: AchievementTier?)

private val AchievementFilterOptions = listOf(
    AchievementFilterOption("全部", null),
    AchievementFilterOption(AchievementTier.SHORT.label, AchievementTier.SHORT),
    AchievementFilterOption(AchievementTier.MID.label, AchievementTier.MID),
    AchievementFilterOption(AchievementTier.LONG.label, AchievementTier.LONG),
)

/**
 * 成就徽章墙：总进度卡片（X / 15 + 进度条 + 分档小计数）→ 档位筛选 → 成就卡片列表。
 * 解锁状态完全由调用方传入的 [unlockedIds] 决定，这里只做展示，不写任何数据。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AchievementsScreen(
    metrics: AchievementMetrics,
    unlockedIds: Set<String>,
    onBack: () -> Unit,
) {
    val motion = LocalMotionEnabled.current
    var filterIndex by rememberSaveable { mutableIntStateOf(0) }
    val total = achievementDefs.size
    val unlockedCount = achievementDefs.count { it.id in unlockedIds }
    val selectedTier = AchievementFilterOptions[filterIndex].tier
    val visible = if (selectedTier == null) achievementDefs else achievementDefs.filter { it.tier == selectedTier }
    val totalProgress by animateFloatAsState(
        targetValue = if (total == 0) 0f else unlockedCount.toFloat() / total,
        animationSpec = tween(durationMillis = if (motion) 420 else 0),
        label = "achievementTotalProgress",
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("成就徽章") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(AppIcons.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "overall") {
                OverallProgressCard(
                    unlockedCount = unlockedCount,
                    total = total,
                    progress = totalProgress,
                    unlockedIds = unlockedIds,
                )
            }
            item(key = "filters") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AchievementFilterOptions.forEachIndexed { index, option ->
                        FilterChip(
                            selected = index == filterIndex,
                            onClick = { filterIndex = index },
                            label = { Text(option.label) },
                        )
                    }
                }
            }
            if (visible.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "这个档位还没有成就",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                items(visible, key = { it.id }) { def ->
                    AchievementCard(
                        def = def,
                        metrics = metrics,
                        unlocked = def.id in unlockedIds,
                    )
                }
            }
        }
    }
}

/** 总进度卡片：已解锁 X / 15 + 进度条 + 短期 / 中期 / 长期分档小计数。 */
@Composable
private fun OverallProgressCard(
    unlockedCount: Int,
    total: Int,
    progress: Float,
    unlockedIds: Set<String>,
) {
    val pct = if (total == 0) 0 else (unlockedCount * 100f / total).roundToInt()
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = AppIcons.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "总进度",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("已解锁 $unlockedCount / $total", style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    "$pct%",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = MaterialTheme.colorScheme.primary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AchievementTier.entries.forEach { tier ->
                    val all = achievementDefs.count { it.tier == tier }
                    val got = achievementDefs.count { it.tier == tier && it.id in unlockedIds }
                    TierCount(tier = tier, got = got, all = all, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** 分档小计数：短期 3 / 5 这样的三格。 */
@Composable
private fun TierCount(tier: AchievementTier, got: Int, all: Int, modifier: Modifier = Modifier) {
    val fg = tierOnContainer(tier)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = tierContainer(tier),
        contentColor = fg,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(tier.label, style = MaterialTheme.typography.labelSmall, color = fg)
            Text("$got / $all", style = MaterialTheme.typography.titleSmall, color = fg)
        }
    }
}

/** 成就卡片：档位标签、梗标题、副标 memeTag、条件说明、进度条 current / target、解锁状态。 */
@Composable
private fun AchievementCard(def: AchievementDef, metrics: AchievementMetrics, unlocked: Boolean) {
    val accent = tierAccent(def.tier)
    val raw = def.current(metrics).coerceAtLeast(0)
    val shown = raw.coerceAtMost(def.target).coerceAtLeast(0)
    val achieved = if (unlocked) 1f else def.progressFraction(metrics)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription =
                    "成就：${def.title}，${def.memeTag}，${def.description}，进度 $shown / ${def.target}，${if (unlocked) "已解锁" else "未解锁"}"
                stateDescription = if (unlocked) "已解锁" else "未解锁"
            },
        shape = RoundedCornerShape(20.dp),
        color = if (unlocked) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (unlocked) accent.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val badgeFg = tierOnContainer(def.tier)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = tierContainer(def.tier),
                    contentColor = badgeFg,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = tierIcon(def.tier),
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(def.tier.label, style = MaterialTheme.typography.labelSmall, color = badgeFg)
                    }
                }
                Spacer(Modifier.weight(1f))
                Icon(
                    imageVector = if (unlocked) AppIcons.CheckCircle else AppIcons.Star,
                    contentDescription = null,
                    tint = if (unlocked) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (unlocked) "已解锁" else "未解锁",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (unlocked) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(def.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("「${def.memeTag}」", style = MaterialTheme.typography.labelMedium, color = accent)
            Text(
                def.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearProgressIndicator(
                progress = { achieved },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = if (unlocked) accent else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "当前进度",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "$shown / ${def.target}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun tierAccent(tier: AchievementTier): Color = when (tier) {
    AchievementTier.SHORT -> MaterialTheme.colorScheme.tertiary
    AchievementTier.MID -> MaterialTheme.colorScheme.secondary
    AchievementTier.LONG -> MaterialTheme.colorScheme.primary
}

@Composable
private fun tierContainer(tier: AchievementTier): Color = when (tier) {
    AchievementTier.SHORT -> MaterialTheme.colorScheme.tertiaryContainer
    AchievementTier.MID -> MaterialTheme.colorScheme.secondaryContainer
    AchievementTier.LONG -> MaterialTheme.colorScheme.primaryContainer
}

@Composable
private fun tierOnContainer(tier: AchievementTier): Color = when (tier) {
    AchievementTier.SHORT -> MaterialTheme.colorScheme.onTertiaryContainer
    AchievementTier.MID -> MaterialTheme.colorScheme.onSecondaryContainer
    AchievementTier.LONG -> MaterialTheme.colorScheme.onPrimaryContainer
}

private fun tierIcon(tier: AchievementTier): ImageVector = when (tier) {
    AchievementTier.SHORT -> AppIcons.Bolt
    AchievementTier.MID -> AppIcons.Timer
    AchievementTier.LONG -> AppIcons.Star
}
