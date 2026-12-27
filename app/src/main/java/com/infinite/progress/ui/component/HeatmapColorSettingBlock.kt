@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.infinite.progress.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.infinite.progress.util.HEATMAP_COLOR_PRESETS
import com.infinite.progress.util.normalizeHexColor
import com.infinite.progress.util.parseHexColorOrNull

/**
 * 热力图 / 标记颜色选择块：
 * 支持「主题色 ↔ 自定义颜色」切换；选择自定义后显示预设色板 + Hex 手动输入框。
 */
@Composable
fun HeatmapColorSettingBlock(
    title: String,
    useCustom: Boolean,
    hexValue: String,
    themePreviewColor: Color,
    onUseCustomChange: (Boolean) -> Unit,
    onHexChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeHex = normalizeHexColor(hexValue) ?: "#2E7D32"
    val previewColor = if (useCustom) {
        parseHexColorOrNull(activeHex) ?: themePreviewColor
    } else {
        themePreviewColor
    }
    var draft by remember(activeHex) { mutableStateOf(activeHex) }
    LaunchedEffect(activeHex) {
        if (normalizeHexColor(draft) != activeHex) draft = activeHex
    }
    val draftNormalized = normalizeHexColor(draft)
    val isInvalid = draft.isNotBlank() && draftNormalized == null

    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(previewColor)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (useCustom) activeHex else "主题色",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !useCustom,
                onClick = { onUseCustomChange(false) },
                label = { Text("使用主题色", maxLines = 1, softWrap = false) },
            )
            FilterChip(
                selected = useCustom,
                onClick = { onUseCustomChange(true) },
                label = { Text("自定义颜色", maxLines = 1, softWrap = false) },
            )
        }
        if (useCustom) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HEATMAP_COLOR_PRESETS.forEach { preset ->
                    val swatch = parseHexColorOrNull(preset.hex) ?: return@forEach
                    val selected = activeHex.equals(preset.hex, ignoreCase = true)
                    Surface(
                        shape = CircleShape,
                        color = swatch,
                        border = BorderStroke(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable {
                                draft = preset.hex
                                onHexChange(preset.hex)
                            }
                            .semantics { contentDescription = "${title}预设：${preset.label}" },
                    ) {}
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { input ->
                        draft = input.take(7)
                        normalizeHexColor(draft)?.let { valid ->
                            onHexChange(valid)
                        }
                    },
                    label = { Text("Hex 色值（如 #2E7D32）") },
                    singleLine = true,
                    isError = isInvalid,
                    supportingText = if (isInvalid) {
                        { Text("请输入有效的 #RGB 或 #RRGGBB 色值") }
                    } else null,
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(draftNormalized?.let { parseHexColorOrNull(it) } ?: previewColor)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp)),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
                if (draftNormalized != null && draftNormalized != activeHex) {
                    TextButton(onClick = { onHexChange(draftNormalized) }) {
                        Text("应用")
                    }
                }
            }
        }
    }
}
