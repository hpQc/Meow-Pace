package com.infinite.progress.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import com.infinite.progress.util.ParsedTask
import com.infinite.progress.util.TaskTextParser

/**
 * 文本批量加任务：
 * - 直接粘贴 AI 生成的清单 / Markdown，自动解析成任务；
 * - 语音输入功能已移除（之前不可用）。
 */
@Composable
fun QuickAddDialog(
    origin: Rect = Rect.Zero,
    onDismiss: () -> Unit,
    onCreate: (List<ParsedTask>) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    val parsed = remember(text) { if (text.isBlank()) emptyList() else TaskTextParser.parse(text) }

    ContainerTransformOverlay(origin = origin, onDismiss = onDismiss) { maxHeight, close ->
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("文本加任务", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("粘贴清单 / Markdown，自动拆成任务") },
                minLines = 3,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
            if (parsed.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "将添加 ${parsed.size} 条",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    parsed.take(8).forEach { p ->
                        Text(
                            "· ${p.title}（${p.planDate}）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (parsed.size > 8) {
                        Text(
                            "… 还有 ${parsed.size - 8} 条",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(enabled = parsed.isNotEmpty(), onClick = { onCreate(parsed) }) { Text("添加") }
            }
        }
    }
}
